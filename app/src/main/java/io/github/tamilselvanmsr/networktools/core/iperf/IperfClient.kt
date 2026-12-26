package io.github.tamilselvanmsr.networktools.core.iperf

import io.github.tamilselvanmsr.networktools.core.iperf.Wire.json
import io.github.tamilselvanmsr.networktools.core.iperf.Wire.state
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.net.openTcp
import java.io.DataInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject

/** An iperf3 client that speaks the real protocol, so it works with any standard iperf3 server. */
class IperfClient(private val config: IperfConfig, private val binder: NetBinder = NetBinder.Default, private val onInterval: (IperfInterval) -> Unit = {}) : AutoCloseable {
    private val sockets = CopyOnWriteArrayList<AutoCloseable>()
    private val streams = CopyOnWriteArrayList<Stream>()
    private var workers = emptyList<Thread>()

    @Volatile
    private var closed = false

    /** Stops a running test. [run] then cleans up and returns with an error. */
    override fun close() {
        closed = true
        streams.forEach { it.running = false }
        sockets.forEach { it.wake() }
    }

    private fun <T : AutoCloseable> track(socket: T): T {
        sockets += socket
        if (closed) socket.closeQuietly()
        return socket
    }

    fun run(): IperfReport {
        try {
            return test()
        } catch (error: ConnectException) {
            throw IOException("No iperf3 server answered at ${config.host}:${config.port}", error)
        } catch (error: SocketTimeoutException) {
            throw IOException("The iperf3 server at ${config.host}:${config.port} did not answer in time", error)
        } finally {
            closed = true
            release(sockets, streams, workers)
        }
    }

    private fun test(): IperfReport {
        val control = track(binder.openTcp(config.host, config.port, 6000))
        control.soTimeout = 15_000
        val input = DataInputStream(control.getInputStream())
        val output = control.getOutputStream()
        val cookie = Wire.newCookie()
        output.write(cookie)

        val blockSize = if (config.blockSize > 0) config.blockSize else if (config.udp) 1400 else 131_072
        val rate = if (config.udp && config.bitsPerSecond == 0L) 10_000_000L else config.bitsPerSecond
        var seconds = config.seconds.toDouble()
        var remote: JSONObject? = null

        while (true) {
            when (val state = input.state()) {
                Wire.PARAM_EXCHANGE -> output.json(parameters(blockSize, rate))
                Wire.CREATE_STREAMS -> {
                    val sending = if (config.direction == IperfDirection.DOWNLOAD) 0 else config.streams
                    val receiving = if (config.direction == IperfDirection.UPLOAD) 0 else config.streams
                    for (index in 0 until sending + receiving) streams += connect(index, index < sending, cookie, blockSize)
                }
                Wire.TEST_START -> Unit
                Wire.TEST_RUNNING -> {
                    seconds = transfer(control, streams, rate)
                    output.state(Wire.TEST_END)
                }
                Wire.EXCHANGE_RESULTS -> {
                    output.json(resultsJson(streams, seconds))
                    remote = input.json()
                }
                Wire.DISPLAY_RESULTS -> {
                    output.state(Wire.IPERF_DONE)
                    return report(streams, remote ?: JSONObject(), seconds)
                }
                Wire.ACCESS_DENIED -> throw IOException("The server is busy with another test. Try again shortly")
                Wire.SERVER_TERMINATE -> throw IOException("The server stopped the test")
                Wire.SERVER_ERROR -> throw IOException("The server reported error ${input.readInt()}")
                else -> throw IOException("Unexpected answer ($state); is this an iperf3 server?")
            }
        }
    }

    private fun parameters(blockSize: Int, rate: Long) = JSONObject().apply {
        put(if (config.udp) "udp" else "tcp", true)
        put("omit", 0)
        put("time", config.seconds)
        put("num", 0)
        put("blockcount", 0)
        put("parallel", config.streams)
        if (config.direction == IperfDirection.DOWNLOAD) put("reverse", true)
        if (config.direction == IperfDirection.BOTH) put("bidirectional", true)
        put("len", blockSize)
        if (rate > 0) put("bandwidth", rate / config.streams)
        put("pacing_timer", 1000)
        put("client_version", "3.17")
    }

    private fun connect(index: Int, sending: Boolean, cookie: ByteArray, blockSize: Int): Stream {
        val id = Wire.streamId(index)
        if (!config.udp) {
            val socket = track(Socket())
            binder.bind(socket)
            socket.connect(InetSocketAddress(config.host, config.port), 6000)
            socket.getOutputStream().write(cookie)
            return Stream(id, sending, socket, null, null, blockSize)
        }
        val socket = track(DatagramSocket())
        binder.bind(socket)
        runCatching { socket.receiveBufferSize = 2 * 1024 * 1024 }
        val peer = InetSocketAddress(config.host, config.port)
        socket.connect(peer)
        socket.soTimeout = 5000
        socket.send(DatagramPacket(Wire.udpHello, Wire.udpHello.size))
        try {
            socket.receive(DatagramPacket(ByteArray(64), 64))
        } catch (_: SocketTimeoutException) {
            throw IOException("UDP is blocked between this phone and the server")
        }
        socket.soTimeout = 500
        return Stream(id, sending, null, socket, peer, blockSize)
    }

    private fun transfer(control: Socket, streams: List<Stream>, rate: Long): Double {
        val failure = AtomicReference<Throwable>()
        workers = streams.map { stream ->
            Thread({
                try {
                    when {
                        stream.sending -> stream.send(rate / config.streams)
                        config.udp -> stream.receiveUdp()
                        else -> stream.receiveTcp()
                    }
                } catch (error: Throwable) {
                    failure.compareAndSet(null, error)
                }
            }, "iperf-${stream.id}").apply { isDaemon = true }
        }
        val started = System.nanoTime()
        workers.forEach { it.start() }
        var previous = started
        var sentBefore = 0L
        var receivedBefore = 0L
        val end = started + config.seconds * 1_000_000_000L
        while (System.nanoTime() < end) {
            Thread.sleep(minOf(250L, maxOf(1L, (end - System.nanoTime()) / 1_000_000)))
            if (closed) throw IOException("Stopped")
            failure.get()?.let { throw IOException("The connection to the server was lost", it) }
            // The server only speaks up during a test when something has gone wrong.
            if (control.getInputStream().available() > 0) break
            val now = System.nanoTime()
            // The last sample is whatever is left, so that the samples add up to the whole test.
            if (now - previous < (if (now >= end) 100_000_000 else 490_000_000)) continue
            val sent = streams.filter { it.sending }.sumOf { it.bytes.get() }
            val received = streams.filter { !it.sending }.sumOf { it.bytes.get() }
            val elapsed = (now - previous) / 1e9
            onInterval(IperfInterval((now - started) / 1e9, (sent - sentBefore) * 8 / elapsed, (received - receivedBefore) * 8 / elapsed))
            previous = now
            sentBefore = sent
            receivedBefore = received
        }
        streams.forEach { it.running = false }
        return (System.nanoTime() - started) / 1e9
    }

    private fun report(streams: List<Stream>, remote: JSONObject, seconds: Double): IperfReport {
        val remoteStreams = HashMap<Int, JSONObject>()
        remote.optJSONArray("streams")?.let { array -> for (index in 0 until array.length()) array.getJSONObject(index).let { remoteStreams[it.getInt("id")] = it } }
        val up = streams.filter { it.sending }
        val down = streams.filter { !it.sending }
        val upload = if (up.isEmpty()) null else {
            val far = up.mapNotNull { remoteStreams[it.id] }
            IperfSide(
                up.sumOf { it.bytes.get() }, far.sumOf { it.optLong("bytes") }, seconds, far.map { it.optDouble("jitter", 0.0) * 1000 }.average().takeUnless { it.isNaN() } ?: 0.0,
                far.sumOf { it.optLong("errors") }, far.sumOf { it.optLong("packets") },
            )
        }
        val download = if (down.isEmpty()) null else {
            IperfSide(
                down.mapNotNull { remoteStreams[it.id] }.sumOf { it.optLong("bytes") }, down.sumOf { it.bytes.get() }, seconds, down.map { it.jitterMs }.average(),
                down.sumOf { it.lost.get() }, down.sumOf { it.packets.get() },
            )
        }
        return IperfReport("${config.host}:${config.port}", config.udp, config.streams, upload, download)
    }
}
