package io.github.tamilselvanmsr.networktools.core.scan

import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.net.openUdp
import java.io.IOException
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketTimeoutException
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Protocol { TCP, UDP }

enum class PortState(val label: String) {
    OPEN("Open"),
    CLOSED("Closed"),
    FILTERED("No reply"),
    OPEN_OR_FILTERED("Open or filtered"),
}

data class PortResult(
    val host: String,
    val port: Int,
    val protocol: Protocol,
    val state: PortState,
    val rttMs: Double? = null,
    val service: ServiceInfo? = null,
    val reply: ByteArray? = null,
) {
    val serviceName: String get() = service?.name?.ifEmpty { null } ?: PortCatalog.nameOf(port, protocol)

    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
}

/** How hard to push. More connections finish sooner; a longer timeout and retries find more on slow or lossy links. */
enum class ScanSpeed(val label: String, val connections: Int, val timeoutMs: Int, val retries: Int, val pauseMs: Long) {
    GENTLE("Gentle", 8, 3000, 1, 40),
    NORMAL("Normal", 96, 1500, 1, 0),
    FAST("Fast", 256, 900, 0, 0),
    AGGRESSIVE("Aggressive", 512, 1500, 2, 0),
}

object PortScanner {
    /** Sockets opened between two looks at the ones already waiting. Opening hundreds at once would spoil their timings. */
    private const val BATCH = 16

    /**
     * TCP connect scan on a single thread. A refused connection means "closed" and proves the host is up,
     * silence means a firewall is dropping packets or nothing is there.
     */
    suspend fun tcp(
        address: InetAddress,
        ports: IntArray,
        connections: Int,
        timeoutMs: Int,
        retries: Int = 0,
        pauseMs: Long = 0,
        binder: NetBinder = NetBinder.Default,
        onResult: (PortResult) -> Unit,
    ) = multi(listOf(address), ports, connections, timeoutMs, retries, pauseMs, binder, onResult = onResult)

    private class Attempt(val address: InetAddress, val port: Int, val attempt: Int, val started: Long, val deadline: Long)

    /** Scans [ports] on many hosts at once, spreading the connections over all of them. */
    suspend fun multi(
        addresses: List<InetAddress>,
        ports: IntArray,
        connections: Int,
        timeoutMs: Int,
        retries: Int = 0,
        pauseMs: Long = 0,
        binder: NetBinder = NetBinder.Default,
        isDone: (InetAddress) -> Boolean = { false },
        onResult: (PortResult) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val total = addresses.size.toLong() * ports.size
        var cursor = 0L
        val retry = ArrayDeque<Triple<InetAddress, Int, Int>>()
        var limit = connections
        val selector = Selector.open()

        fun finish(attempt: Attempt, state: PortState) {
            if (state == PortState.FILTERED && attempt.attempt < retries && !isDone(attempt.address)) {
                retry.addLast(Triple(attempt.address, attempt.port, attempt.attempt + 1))
            } else {
                val rtt = if (state == PortState.FILTERED) null else (System.nanoTime() - attempt.started) / 1e6
                onResult(PortResult(attempt.address.hostAddress.orEmpty(), attempt.port, Protocol.TCP, state, rtt))
            }
        }

        fun open(address: InetAddress, port: Int, number: Int): Boolean {
            val channel = try {
                SocketChannel.open()
            } catch (_: IOException) {
                // Out of file descriptors: carry on with fewer connections.
                limit = maxOf(4, limit / 2)
                retry.addFirst(Triple(address, port, number))
                return false
            }
            var attempt = Attempt(address, port, number, System.nanoTime(), 0)
            try {
                channel.configureBlocking(false)
                binder.bind(channel.socket())
                val now = System.nanoTime()
                attempt = Attempt(address, port, number, now, now + timeoutMs * 1_000_000L)
                if (channel.connect(InetSocketAddress(address, port))) {
                    channel.closeQuietly()
                    finish(attempt, PortState.OPEN)
                } else {
                    channel.register(selector, SelectionKey.OP_CONNECT, attempt)
                }
            } catch (error: Exception) {
                channel.closeQuietly()
                finish(attempt, stateOf(error))
            }
            return true
        }

        try {
            while (cursor < total || retry.isNotEmpty() || selector.keys().isNotEmpty()) {
                ensureActive()
                var opening = 0
                while (opening < BATCH && selector.keys().size < limit && (retry.isNotEmpty() || cursor < total)) {
                    opening++
                    val again = retry.removeFirstOrNull()
                    val opened = if (again != null) {
                        open(again.first, again.second, again.third)
                    } else {
                        val address = addresses[(cursor % addresses.size).toInt()]
                        val port = ports[(cursor / addresses.size).toInt()]
                        cursor++
                        if (isDone(address)) true else open(address, port, 0)
                    }
                    if (!opened) break
                    if (pauseMs > 0) {
                        delay(pauseMs)
                        break
                    }
                }
                if (opening == BATCH) selector.selectNow() else selector.select(20)
                val ready = selector.selectedKeys().iterator()
                while (ready.hasNext()) {
                    val key = ready.next()
                    ready.remove()
                    val attempt = key.attachment() as Attempt
                    val channel = key.channel() as SocketChannel
                    val state = try {
                        if (channel.finishConnect()) PortState.OPEN else null
                    } catch (error: Exception) {
                        stateOf(error)
                    }
                    if (state != null) {
                        key.cancel()
                        channel.closeQuietly()
                        finish(attempt, state)
                    }
                }
                val now = System.nanoTime()
                for (key in selector.keys().toList()) {
                    if (!key.isValid) continue
                    val attempt = key.attachment() as Attempt
                    if (now > attempt.deadline || isDone(attempt.address)) {
                        key.cancel()
                        key.channel().closeQuietly()
                        finish(attempt, PortState.FILTERED)
                    }
                }
                // Cancelled keys only leave the key set during a select.
                selector.selectNow()
                selector.selectedKeys().clear()
            }
        } finally {
            selector.keys().toList().forEach { it.channel().closeQuietly() }
            selector.closeQuietly()
        }
    }

    private fun stateOf(error: Exception): PortState = when {
        error is NoRouteToHostException -> PortState.FILTERED
        error is ConnectException && listOf("refused", "reset").any { error.message.orEmpty().contains(it, ignoreCase = true) } -> PortState.CLOSED
        error is IOException && error.message.orEmpty().contains("reset", ignoreCase = true) -> PortState.CLOSED
        else -> PortState.FILTERED
    }

    /**
     * UDP has no handshake: a reply means open, an ICMP "port unreachable" means closed, and silence could be
     * either. Each well-known port gets a question its service understands, since most ignore anything else.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun udp(
        address: InetAddress,
        ports: IntArray,
        connections: Int,
        timeoutMs: Int,
        retries: Int = 1,
        pauseMs: Long = 0,
        binder: NetBinder = NetBinder.Default,
        onResult: (PortResult) -> Unit,
    ) = coroutineScope {
        // Most systems send only a few ICMP errors per second, so going faster turns "closed" into "no reply".
        val dispatcher = Dispatchers.IO.limitedParallelism(connections.coerceIn(1, 48))
        for (port in ports) {
            launch(dispatcher) {
                currentCoroutineContext().ensureActive()
                if (pauseMs > 0) Thread.sleep(pauseMs)
                onResult(udpPort(address, port, timeoutMs, retries, binder))
            }
        }
    }

    private fun udpPort(address: InetAddress, port: Int, timeoutMs: Int, retries: Int, binder: NetBinder): PortResult {
        val host = address.hostAddress.orEmpty()
        val payload = UdpProbes.payload(port)
        val buffer = ByteArray(2048)
        val started = System.nanoTime()
        try {
            binder.openUdp(timeoutMs).use { socket ->
                socket.connect(InetSocketAddress(address, port))
                repeat(retries + 1) {
                    socket.send(DatagramPacket(payload, payload.size))
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                        val reply = buffer.copyOf(packet.length)
                        return PortResult(host, port, Protocol.UDP, PortState.OPEN, (System.nanoTime() - started) / 1e6, UdpProbes.describe(port, reply), reply)
                    } catch (_: SocketTimeoutException) {
                        // Try again, then give up.
                    }
                }
            }
        } catch (_: PortUnreachableException) {
            return PortResult(host, port, Protocol.UDP, PortState.CLOSED, (System.nanoTime() - started) / 1e6)
        } catch (_: IOException) {
            return PortResult(host, port, Protocol.UDP, PortState.FILTERED)
        }
        return PortResult(host, port, Protocol.UDP, PortState.OPEN_OR_FILTERED)
    }
}
