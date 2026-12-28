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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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

    override val isAlive: Boolean get() = socket?.isClosed == false

    override fun open(host: Host) {
        val known = host[IDENTITY]?.let(Identity::read)
        val identity = known ?: Identity.make("Network Tools").also { host[IDENTITY] = it.write() }
        if (known == null || host[PAIRED] == null || !connect(identity)) {
            pair(identity, host)
            host[PAIRED] = "yes"
            if (!connect(identity)) throw NotAllowed("The TV does not accept this phone, although the code was right. Try again.")
        }
        can(
            Skills(
                codes.keys, switches = true, volume = false, text = true, links = true,
                choices = apps.map { (id, name) -> Choice("market://launch?id=$id", name, "Apps") },
            ),
        )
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
            8 in message -> send { message(9) { number(1, message.message(8)!!.number(1)) } }
            20 in message -> message.message(20)!!.let { key ->
                key.message(1)?.let { app ->
                    if (1 in app) imeCounter = app.number(1)
                    val name = app.text(12)
                    now { it.copy(source = apps.toMap()[name] ?: name.takeIf { "launcher" !in name && "tvlauncher" !in name }.orEmpty(), scene = "market://launch?id=$name") }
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
        tellOf(bytes, Note.SENT, socket, if (socket === this.socket) messages else pairing)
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

    override fun press(key: Key, touch: Touch) {
        val code = codes[key] ?: throw CannotDo()
        send {
            message(10) {
                number(1, code)
                number(
                    2,
                    when (touch) {
                        Touch.TAP -> 3
                        Touch.DOWN -> 1
                        Touch.UP -> 2
                    },
                )
            }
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

    override fun choose(choice: Choice) = show(choice.id)
    override fun show(link: String) = send { message(90) { text(1, link) } }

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

    private fun key(code: Int) = send {
        message(10) {
            number(1, code)
            number(2, 3)
        }
    }

    override fun close() {
        socket?.closeQuietly()
    }

    internal companion object {
        private const val IDENTITY = "identity"
        private const val PAIRED = "paired"
        private const val PING = "Ping: is anybody there?"
        private const val PONG = "Answer to the ping"

        /** What the fields of the messages are for. */
        private val messages = mapOf(1 to "Who I am and what I can do", 2 to "Ready for these features", 3 to "Error", 8 to PING, 9 to PONG, 10 to "Key", 20 to "App and text field in front", 21 to "Text for a field", 22 to "A text field wants input", 40 to "Turned on or off", 50 to "Volume", 90 to "Open a link or an app")
        private val pairing = mapOf(10 to "Pairing: may I?", 11 to "Pairing: go ahead", 20 to "Pairing: which kinds of code", 30 to "Pairing: a code of 6 hexadecimal digits", 31 to "Pairing: agreed", 40 to "Pairing: proof that I know the code", 41 to "Pairing: done")

        /** Answering pings, keys, text, power, volume and links to apps. */
        const val WANTED = 1 or 2 or 4 or 32 or 64 or 512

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
            put(Key.INFO, 165); put(Key.GUIDE, 172); put(Key.SOURCE, 178); put(Key.SETTINGS, 176); put(Key.SEARCH, 84); put(Key.ASSISTANT, 219); put(Key.APPS, 187)
            put(Key.PLAY, 126); put(Key.PAUSE, 127); put(Key.PLAY_PAUSE, 85); put(Key.STOP, 86); put(Key.NEXT, 87); put(Key.PREVIOUS, 88); put(Key.REWIND, 89); put(Key.FORWARD, 90); put(Key.RECORD, 130)
            put(Key.RED, 183); put(Key.GREEN, 184); put(Key.YELLOW, 185); put(Key.BLUE, 186)
            for (digit in Key.digits) put(digit, 7 + digit.digit!!)
            put(Key.LAST, 229); put(Key.SUBTITLE, 175); put(Key.AUDIO, 222); put(Key.TELETEXT, 233); put(Key.ASPECT, 255); put(Key.LIVE_TV, 170); put(Key.HDMI, 243)
        }

        val apps = listOf(
            "com.google.android.youtube.tv" to "YouTube", "com.netflix.ninja" to "Netflix", "com.amazon.amazonvideo.livingroom" to "Prime Video", "com.disney.disneyplus" to "Disney+", "in.startv.hotstar" to "JioHotstar", "com.sonyliv" to "Sony LIV", "com.graymatrix.did" to "ZEE5",
            "com.spotify.tv.android" to "Spotify", "com.google.android.youtube.tvmusic" to "YouTube Music", "com.apple.atve.androidtv.appletv" to "Apple TV", "com.plexapp.android" to "Plex", "org.xbmc.kodi" to "Kodi", "org.videolan.vlc" to "VLC", "com.stremio.one" to "Stremio",
            "tv.twitch.android.app" to "Twitch", "com.wbd.stream" to "HBO Max", "com.hulu.livingroomplus" to "Hulu", "org.smarttube.stable" to "SmartTube", "org.jellyfin.androidtv" to "Jellyfin", "com.android.vending" to "Play Store", "com.android.tv.settings" to "Settings",
        )
    }
}
