package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.Tls
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.net.openTcp
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.math.BigInteger
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** The remote control that Google builds into Android TV and Google TV. It speaks over TLS, and both sides know each other by their certificates. */
class AndroidTvLine(gadget: Gadget, binder: NetBinder, private val remotePort: Int = 6466, private val pairingPort: Int = 6467) : Line(gadget, binder) {
    private var socket: SSLSocket? = null
    private val writing = Any()

    @Volatile
    private var started = CountDownLatch(1)

    @Volatile
    private var features = WANTED

    @Volatile
    private var imeCounter = 0L

    @Volatile
    private var fieldCounter = 0L

    @Volatile
    private var loudest = 0L

    /** The package of the app that the TV shows, as far as it tells. "" until it has said so. */
    @Volatile
    private var front = ""
    private val fronts = Object()

    /** Counts the errors that the TV has sent back. */
    @Volatile
    private var errors = 0

    @Volatile
    private var voice: CompletableFuture<Long>? = null

    /** Which way opened an app the last time, by its package. */
    private var remembered: (String) -> String? = { null }
    private var remember: (String, String) -> Unit = { _, _ -> }

    /** Turns a finger that stays into repeated or long presses. */
    private val timer = lazy { Executors.newSingleThreadScheduledExecutor { work -> Thread(work, "android-tv-hold").apply { isDaemon = true } } }

    @Volatile
    private var holding: Holding? = null

    private class Holding(val code: Int, val repeats: Boolean) {
        var next: ScheduledFuture<*>? = null
        var isLong = false
    }

    override val isAlive: Boolean get() = socket?.isClosed == false

    override fun open(host: Host) {
        val known = host[IDENTITY]?.let(Identity::read)
        val identity = known ?: Identity.make("Network Tools").also { host[IDENTITY] = it.write() }
        if (known == null || host[PAIRED] == null || !connect(identity)) {
            pair(identity, host)
            host[PAIRED] = "yes"
            if (!connect(identity)) throw NotAllowed("The TV does not accept this phone, although the code was right. Try again.")
        }
        remembered = { app -> host["opens $app"] }
        remember = { app, link -> host["opens $app"] = link }
        can(Skills(codes.keys, switches = true, volume = false, text = true, links = true, voice = features and VOICE != 0, choices = apps.map { Choice(it.id, it.name, "Apps") }))
    }

    /** False when the TV does not know this phone, or no longer. */
    private fun connect(identity: Identity): Boolean {
        val plain = try {
            binder.openTcp(gadget.address, remotePort, PATIENCE)
        } catch (error: ConnectException) {
            throw IOException("The TV does not answer. It has to be on, or on standby with its network on.", error)
        }
        val secure = try {
            Tls.wrap(plain, gadget.address, remotePort, PATIENCE, identity = identity.keyManager)
        } catch (error: IOException) {
            plain.closeQuietly()
            if (error is SSLException || error is EOFException) return false
            throw error
        }
        socket = secure
        started = CountDownLatch(1)
        val input = secure.inputStream.buffered()
        fun next() = readMessage(input).also { bytes -> tellOf(bytes, Note.HEARD, secure, messages) }
        // A TV that does not know the phone hangs up only now.
        try {
            handle(ProtoReader(next()))
        } catch (error: IOException) {
            secure.closeQuietly()
            if (error is SocketTimeoutException) throw error
            return false
        }
        thread(name = "android-tv", isDaemon = true) {
            try {
                // It says something every five seconds.
                secure.soTimeout = 20_000
                while (!secure.isClosed) handle(ProtoReader(next()))
            } catch (_: Exception) {
                // Closed, or it said something that makes no sense.
            } finally {
                secure.closeQuietly()
                started.countDown()
            }
        }
        started.await(PATIENCE.toLong(), TimeUnit.MILLISECONDS)
        return true
    }

    private fun handle(message: ProtoReader) {
        when {
            1 in message -> {
                val offer = message.message(1)!!
                features = WANTED and offer.number(1).toInt()
                offer.message(2)?.let { info -> now { it.copy(facts = listOf("Maker" to info.text(2), "Model" to info.text(1), "Remote service" to info.text(6)).filter { (_, value) -> value.isNotEmpty() }) } }
                send {
                    message(1) {
                        number(1, features)
                        message(2) {
                            number(3, 1)
                            text(4, "1")
                            text(5, "network-tools")
                            text(6, "1.0.0")
                        }
                    }
                }
            }
            2 in message -> send { message(2) { number(1, features) } }
            3 in message -> errors++
            8 in message -> send { message(9) { number(1, message.message(8)!!.number(1)) } }
            20 in message -> message.message(20)!!.let { key ->
                key.message(1)?.let { app ->
                    if (1 in app) imeCounter = app.number(1)
                    val name = app.text(12)
                    if (name.isNotEmpty()) synchronized(fronts) {
                        front = name
                        fronts.notifyAll()
                    }
                    now { it.copy(source = apps.firstOrNull { app -> app.id == name }?.name ?: name.takeIf { "launcher" !in name }.orEmpty(), scene = name) }
                }
                key.message(2)?.let { if (1 in it) fieldCounter = it.number(1) }
            }
            21 in message -> message.message(21)!!.let {
                if (imeCounter == 0L) imeCounter = it.number(1)
                if (fieldCounter == 0L) fieldCounter = it.number(2)
            }
            22 in message -> {
                message.message(22)!!.message(2)?.let { fieldCounter = it.number(1) }
                now { it.copy(wantsText = true) }
            }
            30 in message -> voice?.complete(message.message(30)!!.number(1))
            40 in message -> {
                now { it.copy(on = message.message(40)!!.number(1) == 1L) }
                started.countDown()
            }
            50 in message -> message.message(50)!!.let { volume ->
                loudest = volume.number(6)
                now { it.copy(volume = if (loudest > 0) (volume.number(7) * 100 / loudest).toInt() else null, muted = volume.number(8) == 1L) }
            }
        }
    }

    private fun send(fill: ProtoWriter.() -> Unit) = write(socket ?: throw IOException("Not connected"), ProtoWriter().apply(fill).bytes)
    private fun write(socket: SSLSocket, bytes: ByteArray) = synchronized(writing) {
        // What somebody says is nobody's business, not even the journal's.
        if (!isSpeech(bytes)) tellOf(bytes, Note.SENT, socket, if (socket === this.socket) messages else pairing)
        try {
            socket.outputStream.write(framed(bytes))
            socket.outputStream.flush()
        } catch (error: IOException) {
            socket.closeQuietly()
            throw error
        }
    }

    /** Tells the journal what a message is for. */
    private fun tellOf(bytes: ByteArray, kind: Note, socket: SSLSocket, names: Map<Int, String>) {
        val message = runCatching { ProtoReader(bytes) }.getOrNull()
        val what = names.entries.firstOrNull { message?.contains(it.key) == true }?.value ?: "Message"
        val key = if (names === messages) message?.message(10)?.takeIf { kind == Note.SENT } else null
        val title = if (key == null) what else "Key ${key.number(1)}" + codes.entries.firstOrNull { it.value.toLong() == key.number(1) }?.let { " (${it.key.label})" }.orEmpty() + when (key.number(2)) {
            1L -> ", down"
            2L -> ", up"
            else -> ""
        }
        fun write() = if (kind == Note.SENT) Journal.sent(gadget.address, Journal.path(socket), title) { ProtoReader.show(bytes) } else Journal.heard(gadget.address, Journal.path(socket), title) { ProtoReader.show(bytes) }
        if (what == PING || what == PONG) Journal.routinely(::write) else write()
    }

    private fun pair(identity: Identity, host: Host) {
        Journal.step(gadget.address, "TCP $pairingPort · TLS", "Pairing: this phone shows its certificate, and the TV shows a code") { "Certificate of this phone: RSA ${identity.publicKey.modulus.bitLength()} bit" }
        val plain = binder.openTcp(gadget.address, pairingPort, PATIENCE)
        try {
            val secure = Tls.wrap(plain, gadget.address, pairingPort, PATIENCE, identity = identity.keyManager)
            val input = secure.inputStream.buffered()
            fun tell(field: Int, fill: ProtoWriter.() -> Unit) = write(
                secure,
                ProtoWriter().apply {
                    number(1, 2)
                    number(2, 200)
                    message(field, fill)
                }.bytes,
            )

            fun hear(field: Int) {
                val answer = ProtoReader(readMessage(input).also { bytes -> tellOf(bytes, Note.HEARD, secure, pairing) })
                if (answer.number(2) != 200L || field !in answer) throw NotAllowed(if (answer.number(2) == 402L) "That was not the code on the TV." else "The TV does not let this phone in (${answer.number(2)}).")
            }
            tell(10) {
                text(1, "network-tools")
                text(2, "Network Tools")
            }
            hear(11)
            val encoding: ProtoWriter.() -> Unit = {
                number(1, 3)
                number(2, 6)
            }
            tell(20) {
                message(1, encoding)
                number(3, 1)
            }
            hear(20)
            tell(30) {
                message(1, encoding)
                number(2, 1)
            }
            hear(31)
            // The TV shows it for some minutes.
            val code = host.code("Code on the TV", "The TV shows a code of six letters and digits. Type it in here.", 6, true) ?: throw NotAllowed("Not connected, because there was no code.")
            val secret = secret(identity.publicKey, (secure.session.peerCertificates.first() as X509Certificate).publicKey as RSAPublicKey, code) ?: throw NotAllowed("That was not the code on the TV.")
            tell(40) { data(1, secret) }
            hear(41)
        } finally {
            plain.closeQuietly()
        }
    }

    override val holds: Boolean get() = true

    /**
     * A touch is one short press. The TV takes "down" and "up" for a long one, which many apps and menus do not answer, so those only go out when
     * the finger really stays. Arrows and the volume go on step by step instead.
     */
    override fun press(key: Key, touch: Touch) {
        val code = codes[key] ?: throw CannotDo()
        when (touch) {
            Touch.TAP -> inject(code, SHORT)
            Touch.DOWN -> {
                letGo()
                val hold = Holding(code, key.repeats)
                holding = hold
                if (hold.repeats) inject(code, SHORT)
                hold.next = timer.value.schedule({ stays(hold) }, LONG, TimeUnit.MILLISECONDS)
            }
            Touch.UP -> letGo()
        }
    }

    private fun stays(hold: Holding): Unit = synchronized(hold) {
        if (holding !== hold) return
        // Whoever has lost the connection finds out with the next touch.
        runCatching {
            if (hold.repeats) {
                inject(hold.code, SHORT)
                hold.next = timer.value.schedule({ stays(hold) }, STEP, TimeUnit.MILLISECONDS)
            } else {
                hold.isLong = true
                inject(hold.code, LONG_BEGINS)
            }
        }
        Unit
    }

    private fun letGo() {
        val hold = holding ?: return
        synchronized(hold) {
            holding = null
            hold.next?.cancel(false)
            if (hold.isLong) inject(hold.code, LONG_ENDS) else if (!hold.repeats) inject(hold.code, SHORT)
        }
    }

    private fun inject(code: Int, direction: Int) = send {
        message(10) {
            number(1, code)
            number(2, direction)
        }
    }

    override fun power(on: Boolean) {
        if (state.value.on != on) press(Key.POWER)
    }

    /** It only knows louder and quieter. */
    override fun turn(dial: Dial, value: Int) {
        if (dial != Dial.VOLUME || loudest <= 0) throw CannotDo()
        val steps = (value - (state.value.volume ?: return)) * loudest.toInt() / 100
        repeat(minOf(kotlin.math.abs(steps), 40)) { press(if (steps > 0) Key.VOLUME_UP else Key.VOLUME_DOWN) }
    }

    /**
     * Opens an app. Google has broken the way by the name of its package, which was the same for all of them, so each has links of its own. The TV
     * tells which app is in front, and as long as it is not the right one, the next way gets its turn.
     */
    override fun choose(choice: Choice) {
        // Scenes from before may still have the old way.
        val app = apps.firstOrNull { it.id == choice.id.removePrefix(MARKET) } ?: return show(choice.id)
        val first = front
        val known = remembered(app.id)?.takeIf { it in app.ways }
        val ways = if (known == null) app.ways else listOf(known) + (app.ways - known)
        for (way in ways) {
            val before = errors
            if (runCatching { go(way) }.isFailure) if (isAlive) continue else throw IOException("The TV has closed the connection")
            // Some TVs never say what is in front. Then the first way has to do.
            if (front.isEmpty() || way.startsWith(KEY)) return
            if (arrives(app.id, first, before)) {
                if (first != app.id) remember(app.id, way)
                return
            }
        }
        runCatching { show("market://details?id=${app.id}") }
        throw CannotDo("The TV did not open ${app.name}. If it is not installed, its page in the Play Store may be open now.")
    }

    private fun go(way: String) = when {
        way.startsWith(KEY) -> inject(way.removePrefix(KEY).toInt(), SHORT)
        way.startsWith(CAST) -> CastLine(gadget.copy(way = Way.CAST, port = 8009), binder).use { line ->
            line.open(Nobody)
            line.choose(Choice(way.removePrefix(CAST), ""))
        }
        else -> show(way)
    }

    /** Waits until an app is in front, or a relative of it with another name. False when it does not come, or when the TV has refused. */
    private fun arrives(app: String, first: String, errorsBefore: Int): Boolean = synchronized(fronts) {
        val end = System.nanoTime() + ARRIVES * 1_000_000L
        while (front != app && (front == first || strangers.any { it in front } || front == "android")) {
            val left = (end - System.nanoTime()) / 1_000_000
            if (left <= 0 || errors != errorsBefore || !isAlive) return@synchronized false
            fronts.wait(minOf(left, 200))
        }
        true
    }

    override fun show(link: String) = send { message(90) { text(1, link) } }

    /**
     * Lets the TV hear what somebody says, as its own remote does with the microphone.
     *
     * @param next waits for the next piece of sound, 16 bit with 8000 values a second, and returns null at the end. It is only asked once the TV listens
     */
    fun talk(next: () -> ByteArray?) {
        val answer = CompletableFuture<Long>()
        voice = answer
        try {
            inject(codes.getValue(Key.ASSISTANT), SHORT)
            val session = try {
                answer.get(LISTENS, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                throw CannotDo("The TV does not listen to the phone. Its search may be open now, so type or use the TV's own remote.")
            }
            send { message(30) { number(1, session) } }
            try {
                while (true) {
                    val sound = next() ?: break
                    for (from in sound.indices step MOST_SOUND) {
                        val piece = sound.copyOfRange(from, minOf(from + MOST_SOUND, sound.size))
                        // Some TVs hang up on shorter pieces.
                        send {
                            message(31) {
                                number(1, session)
                                data(2, if (piece.size < LEAST_SOUND) piece.copyOf(LEAST_SOUND) else piece)
                            }
                        }
                    }
                }
            } finally {
                send { message(32) { number(1, session) } }
            }
        } finally {
            voice = null
        }
    }

    override fun type(text: String) {
        when (text) {
            "\n" -> return key(66)
            "\b" -> return key(67)
        }
        send {
            message(21) {
                number(1, imeCounter)
                number(2, fieldCounter)
                message(3) {
                    number(1, 1)
                    message(2) {
                        number(1, text.length)
                        number(2, text.length)
                        text(3, text)
                    }
                }
            }
        }
    }

    private fun key(code: Int) = inject(code, SHORT)

    override fun close() {
        holding = null
        if (timer.isInitialized()) timer.value.shutdownNow()
        socket?.closeQuietly()
    }

    internal companion object {
        private const val IDENTITY = "identity"
        private const val PAIRED = "paired"
        private const val PING = "Ping: is anybody there?"
        private const val PONG = "Answer to the ping"

        /** What the fields of the messages are for. */
        private val messages = mapOf(1 to "Who I am and what I can do", 2 to "Ready for these features", 3 to "Error", 8 to PING, 9 to PONG, 10 to "Key", 20 to "App and text field in front", 21 to "Text for a field", 22 to "A text field wants input", 30 to "Speech begins", 32 to "Speech ends", 40 to "Turned on or off", 50 to "Volume", 90 to "Open a link or an app")
        private val pairing = mapOf(10 to "Pairing: may I?", 11 to "Pairing: go ahead", 20 to "Pairing: which kinds of code", 30 to "Pairing: a code of 6 hexadecimal digits", 31 to "Pairing: agreed", 40 to "Pairing: proof that I know the code", 41 to "Pairing: done")

        /** Listening to the phone. */
        const val VOICE = 8

        /** Answering pings, keys, text, speech, power, volume and links to apps. */
        const val WANTED = 1 or 2 or 4 or VOICE or 32 or 64 or 512
        private const val LONG_BEGINS = 1
        private const val LONG_ENDS = 2
        private const val SHORT = 3

        /** After so long, a finger stays, and then it steps so often. In milliseconds. */
        private const val LONG = 450L
        private const val STEP = 120L

        /** How long an app may take to come to the front, and the TV to listen. In milliseconds. */
        private const val ARRIVES = 2_500L
        private const val LISTENS = 3_000L

        /** In bytes. */
        const val LEAST_SOUND = 8 * 1024
        private const val MOST_SOUND = 20 * 1024
        private const val KEY = "key:"
        private const val CAST = "cast:"
        private const val MARKET = "market://launch?id="

        /** Whoever comes to the front with one of these in the name has only asked what to do, or shows the web page instead. */
        private val strangers = listOf("launcher", "vending", "browser", "chrome", "packageinstaller", "tvweb", "systemui", "katniss")

        private fun isSpeech(bytes: ByteArray): Boolean = bytes.size > LEAST_SOUND && runCatching { 31 in ProtoReader(bytes) }.getOrDefault(false)

        /** For a connection that nobody has to be asked about. */
        private object Nobody : Host {
            override fun hint(text: String) = Unit
            override fun code(title: String, text: String, length: Int, isHex: Boolean): String? = null
            override fun login(title: String, text: String): Pair<String, String>? = null
            override fun get(name: String): String? = null
            override fun set(name: String, value: String?) = Unit
        }

        fun framed(bytes: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            var size = bytes.size
            while (size >= 0x80) {
                out.write((size and 0x7F) or 0x80)
                size = size ushr 7
            }
            out.write(size)
            out.write(bytes)
            return out.toByteArray()
        }

        fun readMessage(input: InputStream): ByteArray {
            var size = 0
            var shift = 0
            while (true) {
                val byte = input.read()
                if (byte < 0) throw EOFException("The TV has closed the connection")
                size = size or ((byte and 0x7F) shl shift)
                if (byte and 0x80 == 0) break
                shift += 7
                if (shift > 21) throw IOException("The TV sent something that makes no sense")
            }
            val bytes = ByteArray(size)
            var at = 0
            while (at < size) {
                val count = input.read(bytes, at, size - at)
                if (count < 0) throw EOFException("The TV has closed the connection")
                at += count
            }
            return bytes
        }

        /** Proves that somebody has read the code. Its first byte belongs to the rest, so a mistake shows right away. Null for a wrong code. */
        fun secret(client: RSAPublicKey, server: RSAPublicKey, code: String): ByteArray? {
            val bytes = code.trim().takeIf { it.length == 6 }?.chunked(2)?.map { (it.toIntOrNull(16) ?: return null).toByte() }?.toByteArray() ?: return null
            fun plain(number: BigInteger) = number.toByteArray().let { if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }
            val digest = MessageDigest.getInstance("SHA-256")
            for (number in listOf(client.modulus, client.publicExponent, server.modulus, server.publicExponent)) digest.update(plain(number))
            digest.update(bytes, 1, 2)
            return digest.digest().takeIf { it[0] == bytes[0] }
        }

        val codes: Map<Key, Int> = buildMap {
            put(Key.POWER, 26); put(Key.POWER_ON, 224); put(Key.POWER_OFF, 223); put(Key.SLEEP, 223)
            put(Key.VOLUME_UP, 24); put(Key.VOLUME_DOWN, 25); put(Key.MUTE, 164); put(Key.CHANNEL_UP, 166); put(Key.CHANNEL_DOWN, 167)
            put(Key.UP, 19); put(Key.DOWN, 20); put(Key.LEFT, 21); put(Key.RIGHT, 22); put(Key.OK, 23); put(Key.BACK, 4); put(Key.HOME, 3); put(Key.MENU, 82); put(Key.EXIT, 111)
            put(Key.INFO, 165); put(Key.GUIDE, 172); put(Key.SOURCE, 178); put(Key.SETTINGS, 176); put(Key.ASSISTANT, 84); put(Key.APPS, 187)
            put(Key.PLAY, 126); put(Key.PAUSE, 127); put(Key.PLAY_PAUSE, 85); put(Key.STOP, 86); put(Key.NEXT, 87); put(Key.PREVIOUS, 88); put(Key.REWIND, 89); put(Key.FORWARD, 90); put(Key.RECORD, 130)
            put(Key.RED, 183); put(Key.GREEN, 184); put(Key.YELLOW, 185); put(Key.BLUE, 186)
            for (digit in Key.digits) put(digit, 7 + digit.digit!!)
            put(Key.LAST, 229); put(Key.SUBTITLE, 175); put(Key.AUDIO, 222); put(Key.TELETEXT, 233); put(Key.ASPECT, 255); put(Key.LIVE_TV, 170); put(Key.HDMI, 243)
        }

        /**
         * An app and the ways to open it, the most promising first.
         *
         * @param id the name of its package, by which the TV tells that it is in front
         */
        class App(val id: String, val name: String, vararg links: String) {
            // It still works on TVs whose Play Store is older.
            val ways: List<String> = links.toList() + (MARKET + id)
        }

        val apps = listOf(
            App("com.google.android.youtube.tv", "YouTube", "vnd.youtube://", "https://www.youtube.com", "cast:233637DE"), App("com.netflix.ninja", "Netflix", "netflix://", "https://www.netflix.com/title", "cast:CA5E8412"),
            App("com.amazon.amazonvideo.livingroom", "Prime Video", "https://app.primevideo.com"), App("com.disney.disneyplus", "Disney+", "https://www.disneyplus.com"), App("in.startv.hotstar", "JioHotstar", "https://www.hotstar.com", "hotstar://"),
            App("com.sonyliv", "Sony LIV", "https://www.sonyliv.com", "sonyliv://"), App("com.graymatrix.did", "ZEE5", "https://www.zee5.com", "zee5://"), App("com.spotify.tv.android", "Spotify", "spotify://", "https://open.spotify.com", "cast:CC32E753"),
            App("com.google.android.youtube.tvmusic", "YouTube Music", "https://music.youtube.com"), App("com.apple.atve.androidtv.appletv", "Apple TV", "https://tv.apple.com"), App("com.plexapp.android", "Plex", "plex://"), App("org.xbmc.kodi", "Kodi"),
            App("org.videolan.vlc", "VLC", "vlc://"), App("com.stremio.one", "Stremio", "stremio://"), App("tv.twitch.android.app", "Twitch", "twitch://home"), App("com.wbd.stream", "HBO Max", "https://play.hbomax.com"), App("com.hulu.livingroomplus", "Hulu", "https://www.hulu.com"),
            App("org.smarttube.stable", "SmartTube"), App("org.jellyfin.androidtv", "Jellyfin"), App("com.android.vending", "Play Store", "https://play.google.com/store/"), App("com.android.tv.settings", "Settings", "key:176"),
        )
    }
}
