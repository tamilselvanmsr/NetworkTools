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
import java.util.Locale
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

    /** How often the TV has said what is in front. */
    private var tellings = 0

    /** Counts the errors that the TV has sent back. */
    @Volatile
    private var errors = 0

    @Volatile
    private var voice: CompletableFuture<Long>? = null

    /** The app that listens on the TV, or "" when the TV does not name it. */
    @Volatile
    private var assistant = ""

    /** The number of the question that is being asked, which the TV has given it. */
    @Volatile
    private var speaking = 0L

    /** Whether the TV has heard enough. */
    @Volatile
    private var hasHeard = false

    /** Where it is written down how each app opens on this TV. */
    @Volatile
    private var person: Host? = null
    private var identity: Identity? = null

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
        person = host
        val known = host[IDENTITY]?.let(Identity::read)
        val identity = known ?: Identity.make("Network Tools").also { host[IDENTITY] = it.write() }
        this.identity = identity
        if (known == null || host[PAIRED] == null || !connect(identity)) {
            if (!host.mayPair()) throw NotPaired()
            pair(identity, host)
            host[PAIRED] = "yes"
            if (!connect(identity)) throw NotAllowed("The TV does not accept this phone, although the code was right. Try again.")
        }
        can(Skills(codes.keys, switches = true, volume = false, text = true, links = true, voice = features and VOICE != 0, choices = choices()))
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
        // Of its own, since the thread of the last connection may still be on its way out.
        val started = CountDownLatch(1)
        this.started = started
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
                    if (name.isNotEmpty()) {
                        synchronized(fronts) {
                            front = name
                            tellings++
                            fronts.notifyAll()
                        }
                        // Somebody may have opened it with the TV's own remote. Then it is there after all, and its links get another chance.
                        val isNews = apps.any { app -> app.id == name } && person?.let { it[SEEN + name] == null || it[MISSING + name] != null } == true
                        // Before everything is known, nobody needs a part of it.
                        if (isNews && skills.value.keys.isEmpty()) person?.set(SEEN + name, "yes") else if (isNews) {
                            person?.set(SEEN + name, "yes")
                            person?.set(MISSING + name, null)
                            person?.set(BAD + name, null)
                            can(skills.value.copy(choices = choices()))
                        }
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
            30 in message -> message.message(30)!!.let {
                assistant = it.text(2)
                voice?.complete(it.number(1))
            }
            // It has noticed the end of the sentence by itself. An answer to an earlier question does not count.
            31 in message -> if (message.message(31)?.number(1) == speaking) hasHeard = true
            32 in message -> hasHeard = true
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

    private fun choices(): List<Choice> = apps.map { app ->
        val isMissing = person?.get(MISSING + app.id) != null
        Choice(app.id, app.name, "Apps", isMissing, isThere = !isMissing && (app.ways.first().startsWith(KEY) || person?.let { it[SEEN + app.id] ?: it[OPENS + app.id] } != null))
    }

    /**
     * Finds out which of the apps are on the TV, by opening each that nobody knows about for a moment. There is no other way to learn that. Ends
     * on the home screen.
     *
     * @param isWanted whether somebody still waits for it
     */
    fun findApps(isWanted: () -> Boolean) {
        try {
            val unknown = skills.value.choices.filter { it.group == "Apps" && !it.isThere && !it.isMissing }
            for ((index, choice) in unknown.withIndex()) {
                if (!isWanted()) break
                person?.hint("Looking for ${choice.title}, ${index + 1} of ${unknown.size}")
                val app = apps.first { it.id == choice.id }
                val isThere = opens(app, SLOWLY)
                person?.set((if (isThere) SEEN else MISSING) + app.id, "yes")
                can(skills.value.copy(choices = choices()))
            }
            inject(codes.getValue(Key.HOME), SHORT)
        } finally {
            person?.hint("")
        }
    }

    /**
     * Opens an app. Google has broken the way by the name of its package, which was the same for all of them, so each has links of its own. The TV
     * tells which app is in front, and as long as it is not the right one, the next way gets its turn.
     *
     * A TV that finds nobody for a link hangs up. That way is never taken again on this TV, and the connection comes back without a word.
     */
    override fun choose(choice: Choice) {
        // Scenes from before may still have the old way.
        val app = apps.firstOrNull { it.id == choice.id.removePrefix(MARKET) } ?: return show(choice.id)
        if (person?.get(MISSING + app.id) == null && opens(app, ARRIVES)) return
        person?.set(MISSING + app.id, "yes")
        can(skills.value.copy(choices = choices()))
        throw CannotDo(
            if (opensStore(app)) "${app.name} did not open. The TV shows its page in the Play Store now: press OK there to open or to install it."
            else "${app.name} did not open. It does not seem to be on this TV. Open it once with the TV's own remote, and this button tries again.",
        )
    }

    /** Tries one way after the other. @param patience how long the app may take to come to the front, in milliseconds @return whether it is there now */
    private fun opens(app: App, patience: Long): Boolean {
        var first = front
        val host = person
        val bad = host?.get(BAD + app.id).orEmpty().split(' ').toHashSet()
        val best = host?.get(OPENS + app.id)
        val ways = app.ways.filter { it !in bad && !(it.startsWith(MARKET) && host?.get(NO_MARKET) != null) }.sortedByDescending { it == best }
        for ((index, way) in ways.withIndex()) {
            if (index == 1) host?.hint("Trying another way to open ${app.name}…")
            try {
                val before = errors
                val isSent = runCatching { go(way) }.isSuccess
                // Some TVs never say what is in front. Then the first way has to do.
                if (isSent && way.startsWith(KEY)) return true
                val isThere = isSent && if (front.isEmpty()) staysOpen() else arrives(app.id, first, before, patience)
                if (isThere) {
                    if (first != app.id && host?.get(OPENS + app.id) != way) {
                        host?.set(OPENS + app.id, way)
                        can(skills.value.copy(choices = choices()))
                    }
                    return true
                }
                if (isAlive) continue
                bad += way
                host?.set(BAD + app.id, bad.filter { it.isNotEmpty() }.joinToString(" "))
                // This one fails for all apps or for none.
                if (way.startsWith(MARKET)) host?.set(NO_MARKET, "yes")
                reopen()
                first = front
            } finally {
                if (index > 0) host?.hint("")
            }
        }
        return false
    }

    /** Shows the page of an app in the TV's Play Store, unless this TV hangs up at that as well. */
    private fun opensStore(app: App): Boolean {
        if (person?.get(NO_STORE) != null) return false
        val first = front
        runCatching { send { message(90) { text(1, "market://details?id=${app.id}") } } }
        if (staysOpen()) return front.isEmpty() || front != first || "vending" in front
        person?.set(NO_STORE, "yes")
        reopen()
        return false
    }

    /** Whether the TV keeps the line after a link. It takes a moment to hang up. */
    private fun staysOpen(): Boolean {
        val end = System.nanoTime() + HANGS_UP * 1_000_000L
        while (System.nanoTime() < end) if (isAlive) Thread.sleep(50) else return false
        return isAlive
    }

    /** Connects again after the TV has hung up. Its service needs a moment to come back. */
    private fun reopen() {
        val identity = identity ?: throw IOException("Not connected")
        Journal.step(gadget.address, gadget.way.label, "The TV has hung up, since it knows nobody for this link. The connection comes back by itself")
        for (pause in listOf(300L, 700L, 1_200L, 2_000L)) {
            Thread.sleep(pause)
            val before = synchronized(fronts) { tellings }
            if (!runCatching { connect(identity) }.getOrDefault(false)) continue
            // It tells anew what is in front, which may have changed when it stumbled.
            synchronized(fronts) {
                val end = System.nanoTime() + 1_200_000_000L
                while (tellings == before && isAlive) fronts.wait(((end - System.nanoTime()) / 1_000_000).takeIf { it > 0 } ?: break)
            }
            return
        }
        throw IOException("The TV has closed the connection")
    }

    private fun go(way: String) = when {
        way.startsWith(KEY) -> inject(way.removePrefix(KEY).toInt(), SHORT)
        way.startsWith(CAST) -> CastLine(gadget.copy(way = Way.CAST, port = 8009), binder).use { line ->
            line.open(Nobody)
            line.choose(Choice(way.removePrefix(CAST), ""))
        }
        else -> send { message(90) { text(1, way) } }
    }

    /** Waits until an app is in front, or a relative of it with another name. False when it does not come, or when the TV has refused. */
    private fun arrives(app: String, first: String, errorsBefore: Int, patience: Long): Boolean = synchronized(fronts) {
        val end = System.nanoTime() + patience * 1_000_000L
        while (front != app && (front == first || strangers.any { it in front } || front == "android")) {
            val left = (end - System.nanoTime()) / 1_000_000
            if (left <= 0 || errors != errorsBefore || !isAlive) return@synchronized false
            fronts.wait(minOf(left, 200))
        }
        true
    }

    override fun show(link: String) {
        send { message(90) { text(1, link) } }
        if (staysOpen()) return
        reopen()
        throw CannotDo("Nothing on the TV opens this link")
    }

    /**
     * Lets the TV hear what somebody says, as its own remote does with the microphone.
     *
     * Its assistant takes about a second to open, and silences the film only then. Until that moment the TV gets silence, so that it does not take
     * its own sound for the question. After the last word it gets silence as well, until it says that it has understood: ending before that calls
     * the whole question off.
     *
     * The sound goes out bare. The TV takes everything in the message for sound, so anything in front of it would shift each value by some bytes
     * and leave nothing but noise.
     *
     * @param onListening once the TV listens, and somebody can speak
     * @param onSpoken once nobody speaks any more, and the TV thinks about it
     * @param next waits for the next piece of sound, 16 bit with 8000 values a second, and returns null at the end
     */
    fun talk(onListening: () -> Unit = {}, onSpoken: () -> Unit = {}, next: () -> ByteArray?) {
        val answer = CompletableFuture<Long>()
        voice = answer
        hasHeard = false
        try {
            inject(codes.getValue(Key.ASSISTANT), SHORT)
            val session = listens(answer) ?: run {
                // Some TVs have another key for it.
                inject(ASSIST, SHORT)
                listens(answer)
            } ?: throw CannotDo("The TV does not listen to the phone. Its search may be open now, so type there or use the TV's own remote.")
            speaking = session
            send { message(30) { number(1, session) } }
            var pieces = 0
            var loudest = 0f
            var isReady = false
            var away = 0
            val latest = System.nanoTime() + OPENS_UP * 1_000_000L
            try {
                while (!hasHeard) {
                    val isOpen = assistant.isEmpty() || front == assistant
                    if (!isReady && (isOpen || System.nanoTime() > latest)) {
                        isReady = true
                        // Some TVs never say that it is open, and then its end is no news either.
                        if (!isOpen) assistant = ""
                        onListening()
                    }
                    // Something else may flash up for a moment, which is not the end.
                    away = if (isReady && !isOpen) away + 1 else 0
                    if (away > AWAY) break
                    val heard = next() ?: break
                    val sound = if (isReady) heard.also { loudest = maxOf(loudest, Speech.level(it)) } else ByteArray(heard.size)
                    for (from in sound.indices step MOST_SOUND) {
                        send { data(31, sound.copyOfRange(from, minOf(from + MOST_SOUND, sound.size))) }
                        pieces++
                    }
                }
                if (isReady && !hasHeard && away <= AWAY) {
                    onSpoken()
                    val enough = System.nanoTime() + THINKS * 1_000_000L
                    while (!hasHeard && isAlive && System.nanoTime() < enough) {
                        send { data(31, ByteArray(SOUND)) }
                        Thread.sleep(SOUND / 16L)
                    }
                }
            } finally {
                Journal.step(gadget.address, gadget.way.label, "Speech: $pieces pieces went to the TV, the loudest at ${"%.1f".format(Locale.ROOT, loudest * 100)} %. ${if (hasHeard) "The TV has heard the end of the sentence" else if (away > AWAY) "The TV has closed its assistant" else if (isReady) "The TV has not said that it has understood" else "Somebody has ended it before the assistant was open"}")
                // The TV still looks for an answer when it has heard enough, and the end would call that off.
                fun end() = runCatching { if (isAlive) send { message(32) { number(1, session) } } }
                if (hasHeard) timer.value.schedule({ end() }, AFTER, TimeUnit.MILLISECONDS) else end()
            }
        } finally {
            voice = null
        }
    }

    private fun listens(answer: CompletableFuture<Long>): Long? = try {
        answer.get(LISTENS, TimeUnit.MILLISECONDS)
    } catch (_: TimeoutException) {
        null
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
        private val messages = mapOf(1 to "Who I am and what I can do", 2 to "Ready for these features", 3 to "Error", 8 to PING, 9 to PONG, 10 to "Key", 20 to "App and text field in front", 21 to "Text for a field", 22 to "A text field wants input", 30 to "Speech begins", 31 to "Heard the end of the sentence", 32 to "Speech ends", 40 to "Turned on or off", 50 to "Volume", 90 to "Open a link or an app")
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

        /** How long the assistant may take to open, in milliseconds. */
        private const val OPENS_UP = 2_500L

        /** For how many pieces of a fifth of a second something else may be in front of the assistant. */
        private const val AWAY = 6

        /** How long an app may take to come to the front, and the TV to listen. In milliseconds. */
        private const val ARRIVES = 2_500L

        /** The same for a search, where a wrong "no" would stay. Cheap boxes take their time with an app that has not been used for long. */
        private const val SLOWLY = 6_000L
        private const val LISTENS = 3_000L

        /** In bytes. */
        const val SOUND = 3_200

        /** How long to wait for the TV to notice the end of a sentence, and how long it may look for the answer after that. In milliseconds. */
        private const val THINKS = 4_000L
        private const val AFTER = 3_000L
        private const val MOST_SOUND = 20 * 1024

        /** What the TV does with a link it cannot open shows within this time, in milliseconds. */
        private const val HANGS_UP = 900L
        private const val ASSIST = 219

        /** How the notes about an app begin: which way opens it, which ways make the TV hang up, and that it is not there. */
        private const val OPENS = "opens "
        private const val BAD = "bad "
        private const val SEEN = "seen "
        private const val MISSING = "missing "
        private const val NO_MARKET = "no market"
        private const val NO_STORE = "no store"
        private const val KEY = "key:"
        private const val CAST = "cast:"
        private const val MARKET = "market://launch?id="

        /** Whoever comes to the front with one of these in the name has only asked what to do, or shows the web page instead. */
        private val strangers = listOf("launcher", "vending", "browser", "chrome", "packageinstaller", "tvweb", "systemui", "katniss")

        private fun isSpeech(bytes: ByteArray): Boolean = bytes.size > 100 && runCatching { 31 in ProtoReader(bytes) }.getOrDefault(false)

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
            App("com.google.android.youtube.tv", "YouTube", "vnd.youtube://", "cast:233637DE", "https://www.youtube.com"), App("com.netflix.ninja", "Netflix", "netflix://", "cast:CA5E8412", "https://www.netflix.com/title"),
            App("com.amazon.amazonvideo.livingroom", "Prime Video", "https://app.primevideo.com"), App("com.disney.disneyplus", "Disney+", "https://www.disneyplus.com"), App("in.startv.hotstar", "JioHotstar", "https://www.hotstar.com"),
            App("com.sonyliv", "Sony LIV", "https://www.sonyliv.com"), App("com.graymatrix.did", "ZEE5", "https://www.zee5.com"), App("com.spotify.tv.android", "Spotify", "spotify://", "cast:CC32E753", "https://open.spotify.com"),
            App("com.google.android.youtube.tvmusic", "YouTube Music", "https://music.youtube.com"), App("com.apple.atve.androidtv.appletv", "Apple TV", "https://tv.apple.com"), App("com.plexapp.android", "Plex", "plex://"), App("org.xbmc.kodi", "Kodi"),
            App("org.videolan.vlc", "VLC", "vlc://"), App("com.stremio.one", "Stremio", "stremio://"), App("tv.twitch.android.app", "Twitch", "twitch://home"), App("com.wbd.stream", "HBO Max", "https://play.hbomax.com"), App("com.hulu.livingroomplus", "Hulu", "https://www.hulu.com"),
            App("org.smarttube.stable", "SmartTube"), App("org.jellyfin.androidtv", "Jellyfin"), App("com.android.vending", "Play Store", "https://play.google.com/store/"), App("com.android.tv.settings", "Settings", "key:176"),
        )
    }
}
