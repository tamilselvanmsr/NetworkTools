package io.github.tamilselvanmsr.networktools.core.iperf

import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Socket
import java.net.SocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport
import kotlin.math.abs
import kotlin.math.ceil
import org.json.JSONArray
import org.json.JSONObject

/** The parts of the iperf3 protocol that the client and the server share. */
internal object Wire {
    const val TEST_START = 1
    const val TEST_RUNNING = 2
    const val TEST_END = 4
    const val PARAM_EXCHANGE = 9
    const val CREATE_STREAMS = 10
    const val SERVER_TERMINATE = 11
    const val CLIENT_TERMINATE = 12
    const val EXCHANGE_RESULTS = 13
    const val DISPLAY_RESULTS = 14
    const val IPERF_DONE = 16
    const val ACCESS_DENIED = -1
    const val SERVER_ERROR = -2

    const val COOKIE_SIZE = 37

    /** The first datagram of a UDP stream, and the answer to it. iperf3 sends them in native, little-endian order. */
    val udpHello = byteArrayOf(0x39, 0x38, 0x37, 0x36)
    val udpWelcome = byteArrayOf(0x36, 0x37, 0x38, 0x39)

    fun newCookie(): ByteArray {
        val alphabet = "abcdefghijklmnopqrstuvwxyz234567"
        return ByteArray(COOKIE_SIZE) { if (it < COOKIE_SIZE - 1) alphabet.random().code.toByte() else 0 }
    }

    fun OutputStream.state(value: Int) {
        write(value)
        flush()
    }

    fun DataInputStream.state(): Int = try {
        readByte().toInt()
    } catch (_: EOFException) {
        throw IOException("The other side closed the connection")
    }

    fun OutputStream.json(value: JSONObject) {
        val body = value.toString().toByteArray()
        write(ByteBuffer.allocate(4 + body.size).putInt(body.size).put(body).array())
        flush()
    }

    fun DataInputStream.json(): JSONObject {
        val size = readInt()
        if (size !in 1..1_000_000) throw IOException("Unexpected answer; is this an iperf3 server?")
        return JSONObject(String(ByteArray(size).also { readFully(it) }))
    }

    /** iperf3 numbers its streams 1, 3, 4, 5... and refuses results that do not match. */
    fun streamId(index: Int): Int = if (index == 0) 1 else index + 2
}

/** Ends whatever a thread is doing with this socket. An open connection is only shut down: [release] closes it later. */
internal fun AutoCloseable.wake() {
    if (this is Socket && isConnected) {
        runCatching { shutdownInput() }
        runCatching { shutdownOutput() }
    } else if (this !is DatagramSocket) {
        closeQuietly()
    }
}

/**
 * Closes the sockets once nothing uses them any more. Closing one under a thread that is still sending lets the system
 * give its handle to the next connection, and the leftover data then ends up in there.
 */
internal fun release(sockets: MutableList<AutoCloseable>, streams: List<Stream>, workers: List<Thread>) {
    streams.forEach { it.running = false }
    sockets.forEach { it.wake() }
    val deadline = System.nanoTime() + 3_000_000_000L
    workers.forEach { it.join(maxOf(1L, (deadline - System.nanoTime()) / 1_000_000)) }
    sockets.forEach { it.closeQuietly() }
    sockets.clear()
}

/** One data connection. The counters are read from other threads while the test runs. */
internal class Stream(val id: Int, val sending: Boolean, private val tcp: Socket?, private val udp: DatagramSocket?, private val peer: SocketAddress?, private val blockSize: Int) {
    val bytes = AtomicLong()
    val packets = AtomicLong()
    val lost = AtomicLong()

    @Volatile
    var jitterMs = 0.0

    @Volatile
    var running = true

    private var highest = 0L
    private var previousTransit: Double? = null

    fun send(bitsPerSecond: Long) {
        val block = ByteArray(blockSize).also { java.util.Random(1).nextBytes(it) }
        val started = System.nanoTime()
        try {
            val output = tcp?.getOutputStream()
            val packet = if (tcp == null) DatagramPacket(block, block.size, peer) else null
            val header = ByteBuffer.wrap(block)
            while (running) {
                if (bitsPerSecond > 0) {
                    val ahead = bytes.get() * 8e9 / bitsPerSecond - (System.nanoTime() - started)
                    if (ahead > 500_000) {
                        LockSupport.parkNanos(minOf(ahead.toLong(), 20_000_000))
                        continue
                    }
                }
                if (output != null) {
                    output.write(block)
                } else {
                    val now = System.currentTimeMillis() * 1000 + System.nanoTime() / 1000 % 1000
                    header.putInt(0, (now / 1_000_000).toInt()).putInt(4, (now % 1_000_000).toInt()).putInt(8, packets.incrementAndGet().toInt())
                    udp!!.send(packet)
                }
                bytes.addAndGet(block.size.toLong())
            }
        } catch (error: IOException) {
            if (running) throw error
        }
    }

    fun receiveTcp() {
        val buffer = ByteArray(maxOf(blockSize, 131_072))
        try {
            val input = tcp!!.getInputStream()
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                // Keep draining after the end so the sender is never stuck, but stop counting.
                if (running) bytes.addAndGet(count.toLong())
            }
        } catch (_: IOException) {
            // The socket is closed at the end of the test.
        }
    }

    fun received(data: ByteArray, length: Int) {
        if (!running || length < 12) return
        bytes.addAndGet(length.toLong())
        val header = ByteBuffer.wrap(data)
        val sequence = header.getInt(8).toLong() and 0xFFFFFFFFL
        if (sequence > highest) {
            lost.addAndGet(sequence - highest - 1)
            highest = sequence
            packets.set(sequence)
        } else if (lost.get() > 0) {
            // Late rather than lost.
            lost.decrementAndGet()
        }
        val sent = (header.getInt(0).toLong() and 0xFFFFFFFFL) * 1e3 + header.getInt(4) / 1e3
        val transit = System.nanoTime() / 1e6 - sent
        previousTransit?.let { jitterMs += (abs(transit - it) - jitterMs) / 16 }
        previousTransit = transit
    }

    fun receiveUdp() {
        val buffer = ByteArray(65_536)
        val packet = DatagramPacket(buffer, buffer.size)
        try {
            while (running) {
                packet.length = buffer.size
                try {
                    udp!!.receive(packet)
                } catch (_: java.net.SocketTimeoutException) {
                    continue
                }
                received(buffer, packet.length)
            }
        } catch (_: IOException) {
            // The socket is closed at the end of the test.
        }
    }

    fun toJson(seconds: Double): JSONObject = JSONObject()
        .put("id", id)
        .put("bytes", bytes.get())
        .put("retransmits", if (sending) 0 else -1)
        .put("jitter", jitterMs / 1000)
        .put("errors", lost.get())
        .put("omitted_errors", 0)
        .put("packets", packets.get())
        .put("omitted_packets", 0)
        .put("start_time", 0)
        .put("end_time", seconds)
}

internal fun resultsJson(streams: List<Stream>, seconds: Double): JSONObject = JSONObject()
    .put("cpu_util_total", 0.0)
    .put("cpu_util_user", 0.0)
    .put("cpu_util_system", 0.0)
    .put("sender_has_retransmits", 0)
    .put("streams", JSONArray().also { array -> streams.forEach { array.put(it.toJson(seconds)) } })

enum class IperfDirection(val label: String) { UPLOAD("Upload"), DOWNLOAD("Download"), BOTH("Both ways") }

data class IperfConfig(
    val host: String,
    val port: Int = 5201,
    val udp: Boolean = false,
    val direction: IperfDirection = IperfDirection.DOWNLOAD,
    val streams: Int = 1,
    val seconds: Int = 10,
    /** Total target rate. Zero means as fast as possible, which UDP does not allow. */
    val bitsPerSecond: Long = 0,
    val blockSize: Int = 0,
)

data class IperfInterval(val second: Double, val sentBps: Double, val receivedBps: Double)

/** What went through between [second] − 1 and [second]. */
data class IperfSecond(val second: Int, val length: Double, val sentBytes: Double, val receivedBytes: Double) {
    val sentBps: Double get() = sentBytes * 8 / length
    val receivedBps: Double get() = receivedBytes * 8 / length
}

/** Joins the samples, which come faster than that, into whole seconds like the lines iperf3 prints. */
fun List<IperfInterval>.perSecond(): List<IperfSecond> {
    val seconds = LinkedHashMap<Int, IperfSecond>()
    var from = 0.0
    for (sample in this) {
        val length = sample.second - from
        from = sample.second
        if (length <= 0) continue
        // Samples come a little late, so one taken at 3.02 s still belongs to the third second.
        val second = maxOf(1, ceil(sample.second - 0.25).toInt())
        val before = seconds[second] ?: IperfSecond(second, 0.0, 0.0, 0.0)
        seconds[second] = IperfSecond(second, before.length + length, before.sentBytes + sample.sentBps / 8 * length, before.receivedBytes + sample.receivedBps / 8 * length)
    }
    return seconds.values.toList()
}

data class IperfSide(
    val bytesSent: Long,
    val bytesReceived: Long,
    val seconds: Double,
    val jitterMs: Double = 0.0,
    val lost: Long = 0,
    val packets: Long = 0,
) {
    val bitsPerSecond: Double get() = if (seconds <= 0) 0.0 else (if (bytesReceived > 0) bytesReceived else bytesSent) * 8 / seconds
    val lossPercent: Double get() = if (packets == 0L) 0.0 else 100.0 * lost / packets
}

data class IperfReport(val peer: String, val udp: Boolean, val streams: Int, val upload: IperfSide?, val download: IperfSide?)
