package io.github.tamilselvanmsr.networktools.core.capture

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.StandardSocketOptions
import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.SocketChannel
import kotlin.random.Random

/**
 * One TCP connection. The app talks to this end of it, which speaks TCP by hand, and the server to a socket of the phone's own.
 * The app hears that it is connected only once the server has agreed, so refusals and delays reach it unchanged.
 */
internal class TcpLink(tunnel: Tunnel, flow: Flow, greeting: PacketView) : Link(tunnel, flow) {
    private enum class Phase { NEW, CONNECTING, GREETED, OPEN, OVER }

    private var phase = Phase.NEW
    private var channel: SocketChannel? = null
    private var registration: SelectionKey? = null
    val isConnected: Boolean get() = channel != null && phase != Phase.OVER

    /** The number of the app's next byte. */
    private var expected = greeting.sequence + 1

    /** The number of the next byte for the app, and of the first one it has not confirmed. */
    private var sent = Random.nextInt()
    private var confirmed = sent

    /** How many bytes the app takes at the moment, and the factor it counts them in. */
    private var window = greeting.window
    private val scale = greeting.tcpOption(PacketView.OPTION_WINDOW_SCALE).coerceAtMost(14)
    private val segment = minOf(greeting.tcpOption(PacketView.OPTION_SEGMENT_SIZE).takeIf { it > 0 } ?: 536, tunnel.mtu - answers.headers)

    /** From the app, and not taken by the socket yet. */
    private val upload = ArrayDeque<Parcel>()
    private var uploadBytes = 0

    /** At the app, and not confirmed yet. */
    private val flying = ArrayDeque<Parcel>()
    private var progressAt = 0L
    private var retries = 0
    private var probedAt = 0L

    private var appFinished = false
    private var serverFinished = false
    private var owesReceipt = false
    private var offered = WINDOW

    /** The connection's first bytes, until they have told what it is. */
    private var opening: ByteArrayOutputStream? = ByteArrayOutputStream()
    private var answered = false

    override fun fromApp(view: PacketView, parcel: Parcel): Boolean {
        if (phase == Phase.OVER) return false
        if (view.flags and TcpFlag.RST != 0) {
            hangUp()
            // Many apps end a connection that has done its work like this.
            close(if (phase == Phase.OPEN) FlowState.CLOSED else FlowState.RESET, "The app broke off the connection")
            return false
        }
        if (view.flags and TcpFlag.SYN != 0) {
            val repeated = view.sequence + 1 == expected
            when {
                phase == Phase.NEW -> connect()
                repeated && phase == Phase.GREETED -> greet()
                !repeated -> {
                    // The app has given up on this connection and uses the port for another one.
                    hangUp()
                    close(FlowState.CLOSED)
                    tunnel.begin(parcel)
                    return true
                }
            }
            return false
        }
        if (phase != Phase.GREETED && phase != Phase.OPEN) return false
        if (view.flags and TcpFlag.ACK != 0) confirm(view)
        if (phase == Phase.OVER) return false
        return receive(view, parcel)
    }

    private fun connect() {
        phase = Phase.CONNECTING
        flow.state = FlowState.CONNECTING
        val channel = SocketChannel.open()
        this.channel = channel
        channel.configureBlocking(false)
        // The app has already decided when its data should go out.
        channel.setOption(StandardSocketOptions.TCP_NODELAY, true)
        val connected = channel.connect(tunnel.serverFor(flow))
        registration = channel.register(tunnel.selector, if (connected) 0 else SelectionKey.OP_CONNECT, this)
        if (connected) greet()
    }

    /** Tells the app that the server has agreed. */
    private fun greet() {
        if (phase == Phase.CONNECTING) {
            phase = Phase.GREETED
            flow.state = FlowState.OPEN
            progressAt = tunnel.now()
            registration?.interestOps(0)
            sent++
        }
        val size = tunnel.mtu - answers.headers
        val options = byteArrayOf(2, 4, (size ushr 8).toByte(), size.toByte()) + if (scale >= 0) byteArrayOf(1, 3, 3, OWN_SCALE.toByte()) else byteArrayOf()
        say(TcpFlag.SYN or TcpFlag.ACK, sent - 1, options)
    }

    private fun confirm(view: PacketView) {
        val receipt = view.acknowledgment
        window = if (scale > 0) view.window shl scale else view.window
        if (window == 0) probedAt = tunnel.now()
        if (receipt - confirmed > 0 && receipt - sent <= 0) {
            confirmed = receipt
            while (flying.isNotEmpty() && flying.first().until - receipt <= 0) tunnel.give(flying.removeFirst())
            progressAt = tunnel.now()
            retries = 0
            if (phase == Phase.GREETED) phase = Phase.OPEN
            finishIfDone()
        }
        listen()
    }

    private fun receive(view: PacketView, parcel: Parcel): Boolean {
        val size = view.payloadSize
        val finishes = view.flags and TcpFlag.FIN != 0
        if (size == 0 && !finishes) {
            // Only asks whether anyone is still here.
            if (view.sequence != expected) oweReceipt()
            return false
        }
        oweReceipt()
        val known = expected - view.sequence
        // Something before this is missing, or all of it has been here already.
        if (known < 0 || known > size || appFinished) return false
        var kept = false
        if (known < size) {
            if (!inspect(view.data, view.payload + known, view.end)) return false
            expected += size - known
            view.data.limit(view.end).position(view.payload + known)
            if (upload.isEmpty()) channel?.write(view.data)
            if (view.data.hasRemaining()) {
                upload += parcel
                uploadBytes += view.data.remaining()
                kept = true
                listen()
            }
        }
        if (finishes) {
            expected++
            appFinished = true
            if (upload.isEmpty()) channel?.shutdownOutput()
            finishIfDone()
        }
        return kept
    }

    /** Looks for the name of the server in what the app says first. False if the rules forbid that server. */
    private fun inspect(data: ByteBuffer, from: Int, to: Int): Boolean {
        val seen = opening ?: return true
        for (at in from until minOf(to, from + Inspector.ENOUGH - seen.size())) seen.write(data.get(at).toInt())
        val found = Inspector.read(seen.toByteArray()) ?: if (seen.size() >= Inspector.ENOUGH) Finding("") else return true
        opening = null
        // The port's own name says more than "tls" does.
        if (found.service.isNotEmpty() && (found.service != "tls" || flow.service.isEmpty())) flow.detected = found.service
        if (found.detail.isNotEmpty()) flow.detail = found.detail
        if (found.host.isEmpty() || found.host == flow.host) return true
        flow.host = found.host
        return tunnel.judge(this)
    }

    fun ready(key: SelectionKey) {
        if (key.isConnectable) {
            channel?.finishConnect()
            return greet()
        }
        if (key.isWritable) push()
        if (key.isValid && key.isReadable) pull()
    }

    /** From the app to the server. */
    private fun push() {
        while (upload.isNotEmpty()) {
            val data = upload.first().data
            uploadBytes -= channel?.write(data) ?: 0
            if (data.hasRemaining()) break
            tunnel.give(upload.removeFirst())
        }
        if (upload.isEmpty() && appFinished) channel?.shutdownOutput()
        if (offered < WINDOW / 2 && WINDOW - uploadBytes >= WINDOW / 2) oweReceipt()
        finishIfDone()
        listen()
    }

    /** From the server to the app, as much as it has room for. */
    private fun pull() {
        for (turn in 1..16) {
            val room = room()
            if (room <= 0) break
            val parcel = tunnel.take()
            parcel.data.position(answers.headers).limit(answers.headers + room)
            val size = try {
                channel?.read(parcel.data) ?: -1
            } catch (problem: IOException) {
                tunnel.give(parcel)
                throw problem
            }
            if (size <= 0) {
                tunnel.give(parcel)
                if (size < 0) finish()
                break
            }
            if (!answered) readAnswer(parcel.data, size)
            if (flying.isEmpty()) progressAt = tunnel.now()
            sent += size
            parcel.until = sent
            flying += parcel
            answers.tcp(parcel.data, sent - size, expected, TcpFlag.ACK or TcpFlag.PSH, offer(), size)
            tunnel.send(parcel, flow)
            if (size < room) break
        }
        listen()
    }

    /** The first line of a web server's answer, and the banner of a service that speaks first. */
    private fun readAnswer(data: ByteBuffer, size: Int) {
        answered = true
        val line = StringBuilder()
        for (index in 0 until minOf(size, 120)) line.append((data.get(answers.headers + index).toInt() and 0xFF).toChar().takeIf { it >= ' ' } ?: break)
        if (flow.detected == "http" && line.startsWith("HTTP/")) flow.detail += " → ${line.substring(line.indexOf(" ") + 1)}"
        if (line.startsWith("SSH-")) {
            flow.detected = "ssh"
            flow.detail = line.toString()
        }
    }

    /** The server has nothing more to say. */
    private fun finish() {
        serverFinished = true
        progressAt = tunnel.now()
        say(TcpFlag.FIN or TcpFlag.ACK, sent++)
        finishIfDone()
    }

    private fun finishIfDone() {
        if (!appFinished || !serverFinished || confirmed != sent || upload.isNotEmpty()) return
        acknowledge()
        close(FlowState.CLOSED)
    }

    /** How much may go to the app in one packet now. */
    private fun room(): Int {
        val room = minOf(window, IN_FLIGHT) - (sent - confirmed)
        // A row of tiny packets takes longer than waiting until there is room for a proper one.
        return if (room >= minOf(segment, window / 2) || sent == confirmed) minOf(room, segment) else 0
    }

    private fun listen() {
        val key = registration?.takeIf { it.isValid } ?: return
        if (phase != Phase.OPEN && phase != Phase.GREETED) return
        val wanted = (if (upload.isNotEmpty()) SelectionKey.OP_WRITE else 0) or if (phase == Phase.OPEN && !serverFinished && room() > 0) SelectionKey.OP_READ else 0
        if (key.interestOps() != wanted) key.interestOps(wanted)
    }

    private fun oweReceipt() {
        if (owesReceipt) return
        owesReceipt = true
        tunnel.owes(this)
    }

    fun acknowledge() {
        if (owesReceipt && phase != Phase.OVER) say(TcpFlag.ACK, sent)
    }

    /** The space left for the app's data, as the header wants it. Any packet that carries it is a receipt as well. */
    private fun offer(): Int {
        owesReceipt = false
        offered = maxOf(0, WINDOW - uploadBytes)
        return minOf(if (scale >= 0) offered ushr OWN_SCALE else offered, 0xFFFF)
    }

    /** A packet without contents. */
    private fun say(flags: Int, sequence: Int, options: ByteArray? = null) {
        val parcel = tunnel.take()
        val space = offer()
        // The very first one is sent before both sides have agreed on a factor.
        answers.tcp(parcel.data, sequence, expected, flags, if (flags and TcpFlag.SYN != 0) minOf(offered, 0xFFFF) else space, 0, options)
        tunnel.send(parcel, flow)
        tunnel.give(parcel)
    }

    override fun refuse(view: PacketView) {
        say(TcpFlag.RST or TcpFlag.ACK, sent)
        close(FlowState.BLOCKED)
    }

    override fun cut() {
        say(TcpFlag.RST or TcpFlag.ACK, sent)
        hangUp()
        close(FlowState.BLOCKED)
    }

    override fun abandon() {
        if (phase != Phase.OVER) runCatching { say(TcpFlag.RST or TcpFlag.ACK, sent) }
        super.abandon()
    }

    /** Makes the server see the end as it is: broken off. */
    private fun hangUp() {
        runCatching { channel?.setOption(StandardSocketOptions.SO_LINGER, 0) }
    }

    override fun fail(problem: Exception) {
        if (phase == Phase.OVER) return
        runCatching { say(TcpFlag.RST or TcpFlag.ACK, sent) }
        close(if (phase == Phase.NEW || phase == Phase.CONNECTING) FlowState.FAILED else FlowState.RESET, reasonOf(problem))
    }

    /** Packets do not get lost on this short way, but a connection must not hang for good if one does. */
    override fun check(now: Long) {
        val waited = now - progressAt
        val due = waited > RETRY shl retries
        val idle = now - flow.lastSeen
        when {
            phase == Phase.OVER || phase == Phase.CONNECTING -> Unit
            (phase == Phase.GREETED || confirmed != sent) && due -> {
                if (++retries > 6) {
                    hangUp()
                    close(FlowState.RESET, "The app no longer answers")
                } else if (phase == Phase.GREETED) {
                    greet()
                } else {
                    val parcel = flying.firstOrNull() ?: return say(TcpFlag.FIN or TcpFlag.ACK, sent - 1)
                    val size = parcel.data.limit() - answers.headers
                    answers.tcp(parcel.data, parcel.until - size, expected, TcpFlag.ACK or TcpFlag.PSH, offer(), size)
                    tunnel.send(parcel, flow)
                }
            }
            // The app was full. Ask whether that has changed, in case its message got lost.
            phase == Phase.OPEN && window == 0 && now - probedAt > 5_000 -> {
                probedAt = now
                say(TcpFlag.ACK, sent - 1)
            }
            appFinished && !serverFinished && idle > 120_000 || serverFinished && !appFinished && idle > 600_000 -> {
                say(TcpFlag.RST or TcpFlag.ACK, sent)
                hangUp()
                close(FlowState.CLOSED)
            }
        }
    }

    override fun close(state: FlowState, note: String) {
        phase = Phase.OVER
        registration?.cancel()
        runCatching { channel?.close() }
        upload.forEach(tunnel::give)
        upload.clear()
        flying.forEach(tunnel::give)
        flying.clear()
        super.close(state, note)
    }

    private companion object {
        /** How much an app may send ahead of the server. */
        const val WINDOW = 512 * 1024
        const val OWN_SCALE = 5

        /** How much may be on its way to the app. */
        const val IN_FLIGHT = 1024 * 1024
        const val RETRY = 1_000L
    }
}
