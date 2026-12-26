package io.github.tamilselvanmsr.networktools.core.iperf

import io.github.tamilselvanmsr.networktools.core.iperf.Wire.json
import io.github.tamilselvanmsr.networktools.core.iperf.Wire.state
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import java.io.DataInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import org.json.JSONObject

/** An iperf3 server, so another phone or a computer can run "iperf3 -c <this phone>". */
class IperfServer(
    private val port: Int = 5201,
    private val onEvent: (String) -> Unit = {},
    private val onInterval: (IperfInterval) -> Unit = {},
    private val onReport: (IperfReport) -> Unit = {},
) : AutoCloseable {
    private val sockets = CopyOnWriteArrayList<AutoCloseable>()
    private val streams = CopyOnWriteArrayList<Stream>()
    private var workers = emptyList<Thread>()

    @Volatile
    private var closed = false
    private lateinit var listener: ServerSocket

    override fun close() {
        closed = true
        if (::listener.isInitialized) listener.closeQuietly()
        streams.forEach { it.running = false }
        sockets.forEach { it.wake() }
    }

    /** Serves one test after another until it is closed. */
    fun run() {
        listener = ServerSocket()
        listener.reuseAddress = true
        listener.bind(InetSocketAddress(port), 16)
        onEvent("Waiting for a client")
        while (!closed) {
            listener.soTimeout = 0
            val control = try {
                listener.accept()
            } catch (error: IOException) {
                if (closed) return else throw error
            }
            sockets += control
            val peer = control.inetAddress.hostAddress.orEmpty()
            try {
                control.soTimeout = 15_000
                serve(control, peer)
            } catch (error: Exception) {
                if (closed) return
                onEvent("Test with $peer failed: ${error.message}")
            } finally {
                release(sockets, streams, workers)
                streams.clear()
                workers = emptyList()
            }
            if (!closed) onEvent("Waiting for a client")
        }
    }

    private fun serve(control: Socket, peer: String) {
        val input = DataInputStream(control.getInputStream())
        val output = control.getOutputStream()
        val cookie = ByteArray(Wire.COOKIE_SIZE).also { input.readFully(it) }
        onEvent("$peer connected")
        output.state(Wire.PARAM_EXCHANGE)
        val parameters = input.json()
        val udp = parameters.optBoolean("udp")
        val count = parameters.optInt("parallel", 1).coerceIn(1, 128)
        val reverse = parameters.optBoolean("reverse")
        val both = parameters.optBoolean("bidirectional")
        val blockSize = parameters.optInt("len").takeIf { it in 16..1_048_576 } ?: if (udp) 1400 else 131_072
        val rate = parameters.optLong("bandwidth")
        val receiving = if (reverse) 0 else count
        val sending = if (reverse || both) count else 0

        val datagrams = if (udp) DatagramSocket(null).also {
            sockets += it
            it.reuseAddress = true
            runCatching { it.receiveBufferSize = 2 * 1024 * 1024 }
            it.bind(InetSocketAddress(port))
        } else null
        output.state(Wire.CREATE_STREAMS)
        val byPeer = HashMap<SocketAddress, Stream>()
        streams += (0 until receiving + sending).map { index ->
            val id = Wire.streamId(index)
            if (datagrams != null) {
                acceptUdp(datagrams, byPeer.keys).let { address -> Stream(id, index >= receiving, null, datagrams, address, blockSize).also { byPeer[address] = it } }
            } else {
                Stream(id, index >= receiving, acceptTcp(cookie), null, null, blockSize)
            }
        }
        output.state(Wire.TEST_START)
        output.state(Wire.TEST_RUNNING)
        onEvent("Testing with $peer")

        datagrams?.soTimeout = 500
        workers = streams.filter { it.sending || !udp }.map { stream ->
            Thread({ runCatching { if (stream.sending) stream.send(rate) else stream.receiveTcp() } }, "iperf-server-${stream.id}")
        } + if (datagrams != null) listOf(Thread({ receiveAll(datagrams, byPeer) }, "iperf-server-udp")) else emptyList()
        workers.forEach {
            it.isDaemon = true
            it.start()
        }
        val seconds = waitForEnd(control, input, streams, parameters.optInt("time", 10))
        streams.forEach { it.running = false }

        output.state(Wire.EXCHANGE_RESULTS)
        control.soTimeout = 15_000
        val remote = input.json()
        output.json(resultsJson(streams, seconds))
        output.state(Wire.DISPLAY_RESULTS)
        runCatching { input.state() }
        onReport(report(peer, udp, count, streams, remote, seconds))
    }

    private fun acceptTcp(cookie: ByteArray): Socket {
        listener.soTimeout = 10_000
        while (true) {
            val socket = listener.accept()
            socket.soTimeout = 5000
            val received = ByteArray(Wire.COOKIE_SIZE)
            val ours = runCatching { DataInputStream(socket.getInputStream()).readFully(received) }.isSuccess && received.contentEquals(cookie)
            if (ours) {
                socket.soTimeout = 0
                sockets += socket
                return socket
            }
            runCatching { socket.getOutputStream().state(Wire.ACCESS_DENIED) }
            socket.closeQuietly()
        }
    }

    /** All UDP streams share this socket and are told apart by the client's port. */
    private fun acceptUdp(socket: DatagramSocket, known: Set<SocketAddress>): SocketAddress {
        socket.soTimeout = 500
        val deadline = System.nanoTime() + 10_000_000_000L
        while (true) {
            val packet = DatagramPacket(ByteArray(2048), 2048)
            try {
                socket.receive(packet)
            } catch (timeout: SocketTimeoutException) {
                if (closed || System.nanoTime() > deadline) throw timeout else continue
            }
            if (packet.socketAddress in known) continue
            socket.send(DatagramPacket(Wire.udpWelcome, Wire.udpWelcome.size, packet.socketAddress))
            return packet.socketAddress
        }
    }

    private fun receiveAll(socket: DatagramSocket, streams: Map<SocketAddress, Stream>) {
        val buffer = ByteArray(65_536)
        val packet = DatagramPacket(buffer, buffer.size)
        try {
            while (streams.values.any { it.running }) {
                packet.length = buffer.size
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                streams[packet.socketAddress]?.takeIf { !it.sending }?.received(buffer, packet.length)
            }
        } catch (_: IOException) {
            // Closed when the test ends.
        }
    }

    private fun waitForEnd(control: Socket, input: DataInputStream, streams: List<Stream>, expectedSeconds: Int): Double {
        control.soTimeout = 500
        val started = System.nanoTime()
        val limit = started + (expectedSeconds + 30) * 1_000_000_000L
        var previous = started
        var sentBefore = 0L
        var receivedBefore = 0L
        while (System.nanoTime() < limit) {
            val state = try {
                input.state()
            } catch (_: SocketTimeoutException) {
                null
            }
            val now = System.nanoTime()
            val sent = streams.filter { it.sending }.sumOf { it.bytes.get() }
            val received = streams.filter { !it.sending }.sumOf { it.bytes.get() }
            val elapsed = (now - previous) / 1e9
            if (elapsed > 0.2) onInterval(IperfInterval((now - started) / 1e9, (sent - sentBefore) * 8 / elapsed, (received - receivedBefore) * 8 / elapsed))
            previous = now
            sentBefore = sent
            receivedBefore = received
            when (state) {
                null -> Unit
                Wire.TEST_END -> return (now - started) / 1e9
                Wire.CLIENT_TERMINATE -> throw IOException("the client stopped the test")
                else -> throw IOException("unexpected message $state")
            }
        }
        throw IOException("the client went quiet")
    }

    private fun report(peer: String, udp: Boolean, count: Int, streams: List<Stream>, remote: JSONObject, seconds: Double): IperfReport {
        val far = HashMap<Int, JSONObject>()
        remote.optJSONArray("streams")?.let { array -> for (index in 0 until array.length()) array.getJSONObject(index).let { far[it.getInt("id")] = it } }
        val up = streams.filter { it.sending }
        val down = streams.filter { !it.sending }
        return IperfReport(
            peer, udp, count,
            upload = if (up.isEmpty()) null else IperfSide(
                up.sumOf { it.bytes.get() }, up.sumOf { far[it.id]?.optLong("bytes") ?: 0 }, seconds, up.map { (far[it.id]?.optDouble("jitter", 0.0) ?: 0.0) * 1000 }.average(),
                up.sumOf { far[it.id]?.optLong("errors") ?: 0 }, up.sumOf { far[it.id]?.optLong("packets") ?: 0 },
            ),
            download = if (down.isEmpty()) null else IperfSide(
                down.sumOf { far[it.id]?.optLong("bytes") ?: 0 }, down.sumOf { it.bytes.get() }, seconds, down.map { it.jitterMs }.average(),
                down.sumOf { it.lost.get() }, down.sumOf { it.packets.get() },
            ),
        )
    }
}
