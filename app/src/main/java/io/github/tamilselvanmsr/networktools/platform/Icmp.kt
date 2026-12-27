package io.github.tamilselvanmsr.networktools.platform

import android.net.Network
import android.os.Build
import android.system.Os
import android.system.OsConstants
import android.system.StructMsghdr
import android.system.StructPollfd
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.tamilselvanmsr.networktools.core.lan.LinkLayer
import io.github.tamilselvanmsr.networktools.core.lan.Neighbour
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.ping.PingParser
import io.github.tamilselvanmsr.networktools.core.trace.ProbeReply
import io.github.tamilselvanmsr.networktools.core.trace.TraceEngine
import java.io.FileDescriptor
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Linux constants that Android's OsConstants leaves out. */
private object Linux {
    const val IPPROTO_IP = 0
    const val IPPROTO_IPV6 = 41
    const val IP_RECVERR = 11
    const val IP_RECVTTL = 12
    const val IPV6_RECVERR = 25
    const val IPV6_UNICAST_HOPS = 16
    const val MSG_ERRQUEUE = 0x2000
    const val AF_NETLINK = 16
    const val NETLINK_ROUTE = 0
}

private inline fun <T> FileDescriptor.useFd(block: (FileDescriptor) -> T): T = try {
    block(this)
} finally {
    runCatching { Os.close(this) }
}

private fun waitFor(fd: FileDescriptor, timeoutMs: Int): Int {
    val poll = StructPollfd().apply {
        this.fd = fd
        events = OsConstants.POLLIN.toShort()
    }
    return if (Os.poll(arrayOf(poll), timeoutMs) > 0) poll.revents.toInt() else 0
}

/** Sends one ping with somebody else's contents and returns those of the answer. Null if none arrives in time. */
fun echo(target: InetAddress, sequence: Int, payload: ByteArray, timeoutMs: Int): ByteArray? = runCatching {
    val ipv6 = target is Inet6Address
    Os.socket(if (ipv6) OsConstants.AF_INET6 else OsConstants.AF_INET, OsConstants.SOCK_DGRAM, if (ipv6) OsConstants.IPPROTO_ICMPV6 else OsConstants.IPPROTO_ICMP).useFd { fd ->
        val request = echoRequest(sequence, ipv6).copyOf(8) + payload
        Os.sendto(fd, request, 0, request.size, 0, target, 0)
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        val answer = ByteArray(payload.size + 512)
        while (true) {
            val left = ((deadline - System.nanoTime()) / 1_000_000).toInt()
            if (left <= 0 || waitFor(fd, left) and OsConstants.POLLIN == 0) return null
            val size = Os.recvfrom(fd, answer, 0, answer.size, 0, null)
            if (size >= 8 && answer[0].toInt() and 0xFF == (if (ipv6) 129 else 0)) return answer.copyOfRange(8, size)
        }
        @Suppress("UNREACHABLE_CODE")
        null
    }
}.getOrNull()

/** Pings through an unprivileged ICMP socket, and reads MAC addresses straight from the kernel. */
class AndroidLinkLayer(private val network: Network?, private val interfaceName: String = "") : LinkLayer {
    override suspend fun sweep(addresses: List<Int>, timeoutMs: Int, onReply: (address: Int, rttMs: Double, ttl: Int?) -> Unit) {
        withContext(Dispatchers.IO) {
            runCatching {
                Os.socket(OsConstants.AF_INET, OsConstants.SOCK_DGRAM, OsConstants.IPPROTO_ICMP).useFd { fd ->
                    runCatching { network?.bindSocket(fd) }
                    runCatching { Os.setsockoptInt(fd, Linux.IPPROTO_IP, Linux.IP_RECVTTL, 1) }
                    val sent = HashMap<Int, Long>(addresses.size * 2)
                    val buffer = ByteBuffer.allocateDirect(1500)
                    fun drain(waitMs: Int) {
                        var wait = waitMs
                        while (waitFor(fd, wait) and OsConstants.POLLIN != 0) {
                            wait = 0
                            val (address, ttl) = receive(fd, buffer) ?: continue
                            sent.remove(address)?.let { onReply(address, (System.nanoTime() - it) / 1e6, ttl) }
                        }
                    }
                    for ((index, address) in addresses.withIndex()) {
                        ensureActive()
                        val echo = echoRequest(index, ipv6 = false)
                        sent[address] = System.nanoTime()
                        runCatching { Os.sendto(fd, echo, 0, echo.size, 0, Ip.toInet(address), 0) }
                        // Phones drop packets that are queued faster than the radio can send them.
                        if (index % 8 == 7) drain(4)
                    }
                    val deadline = System.nanoTime() + timeoutMs * 1_000_000L
                    while (sent.isNotEmpty() && System.nanoTime() < deadline) {
                        ensureActive()
                        drain(50)
                    }
                }
            }
            ensureActive()
        }
    }

    private fun receive(fd: FileDescriptor, buffer: ByteBuffer): Pair<Int, Int?>? = runCatching {
        buffer.clear()
        if (Build.VERSION.SDK_INT >= 31) {
            val message = StructMsghdr(InetSocketAddress(0), arrayOf(buffer), null, 0)
            Os.recvmsg(fd, message, 0)
            val ttl = message.msg_control?.firstOrNull { it.cmsg_level == Linux.IPPROTO_IP && it.cmsg_type == OsConstants.IP_TTL }
                ?.let { ByteBuffer.wrap(it.cmsg_data).order(ByteOrder.nativeOrder()).int }
            Ip.fromInet((message.msg_name as InetSocketAddress).address)?.let { it to ttl }
        } else {
            val from = InetSocketAddress(0)
            Os.recvfrom(fd, buffer, 0, from)
            Ip.fromInet(from.address)?.let { it to null }
        }
    }.getOrNull()

    override fun neighbours(): List<Neighbour> = NeighbourTable.read()

    override suspend fun greetIpv6(timeoutMs: Int): List<String> = withContext(Dispatchers.IO) {
        val found = LinkedHashSet<String>()
        runCatching {
            val index = Os.if_nametoindex(interfaceName)
            if (index == 0) return@runCatching
            // ff02::1, which every IPv6 device on the link listens to.
            val everyone = Inet6Address.getByAddress(null, ByteArray(16).also {
                it[0] = 0xFF.toByte()
                it[1] = 2
                it[15] = 1
            }, index)
            Os.socket(OsConstants.AF_INET6, OsConstants.SOCK_DGRAM, OsConstants.IPPROTO_ICMPV6).useFd { fd ->
                runCatching { network?.bindSocket(fd) }
                val buffer = ByteBuffer.allocateDirect(1500)
                repeat(2) { attempt ->
                    val echo = echoRequest(attempt, ipv6 = true)
                    Os.sendto(fd, echo, 0, echo.size, 0, everyone, 0)
                    val deadline = System.nanoTime() + timeoutMs * 500_000L
                    while (System.nanoTime() < deadline) {
                        ensureActive()
                        if (waitFor(fd, 50) and OsConstants.POLLIN == 0) continue
                        buffer.clear()
                        val from = InetSocketAddress(0)
                        Os.recvfrom(fd, buffer, 0, from)
                        from.address?.hostAddress?.let { found += it.substringBefore('%') }
                    }
                }
            }
        }
        ensureActive()
        found.toList()
    }
}

private fun echoRequest(sequence: Int, ipv6: Boolean): ByteArray = ByteArray(40).also {
    // The kernel fills in the identifier and checksum on this kind of socket.
    it[0] = if (ipv6) 128.toByte() else 8
    it[6] = (sequence ushr 8).toByte()
    it[7] = sequence.toByte()
}

/**
 * The kernel's list of link-layer neighbours (ARP, and its IPv6 counterpart). Android hides the usual files, and hides this too from apps
 * that target API 32 or later, which is one reason for the older target of the "full" build.
 */
object NeighbourTable {
    fun read(): List<Neighbour> = runCatching { netlink() }.onFailure { Log.w("NetworkTools", "The kernel's neighbour table is out of reach", it) }.getOrNull()?.takeIf { it.isNotEmpty() }
        ?: runCatching { command() }.getOrNull()?.takeIf { it.isNotEmpty() }
        ?: runCatching { procFile() }.getOrDefault(emptyList())

    private fun netlink(): List<Neighbour> = dump(OsConstants.AF_INET) + runCatching { dump(OsConstants.AF_INET6) }.getOrDefault(emptyList())

    private fun dump(family: Int): List<Neighbour> {
        val result = mutableListOf<Neighbour>()
        Os.socket(Linux.AF_NETLINK, OsConstants.SOCK_DGRAM, Linux.NETLINK_ROUTE).useFd { fd ->
            // RTM_GETNEIGH, as a dump of the whole table.
            val request = ByteBuffer.allocate(28).order(ByteOrder.nativeOrder()).putInt(28).putShort(30).putShort(0x301).putInt(1).putInt(0).put(family.toByte())
            Os.write(fd, request.array(), 0, 28)
            val bytes = ByteArray(65_536)
            while (waitFor(fd, 1000) and OsConstants.POLLIN != 0) {
                val size = Os.read(fd, bytes, 0, bytes.size)
                val data = ByteBuffer.wrap(bytes, 0, size).order(ByteOrder.nativeOrder())
                var offset = 0
                while (offset + 16 <= size) {
                    val length = data.getInt(offset)
                    val type = data.getShort(offset + 4).toInt()
                    if (length < 16 || type == 3 || type == 2) return result
                    if (type == 28) neighbour(bytes, data, offset, minOf(offset + length, size))?.let { result += it }
                    offset += (length + 3) and 3.inv()
                }
            }
        }
        return result
    }

    private fun neighbour(bytes: ByteArray, data: ByteBuffer, start: Int, end: Int): Neighbour? {
        val state = data.getShort(start + 24).toInt()
        // Skip entries that are still being resolved or that failed.
        if (state and (0x01 or 0x20) != 0) return null
        var address: String? = null
        var mac: String? = null
        var offset = start + 28
        while (offset + 4 <= end) {
            val length = data.getShort(offset).toInt() and 0xFFFF
            if (length < 4) break
            when (data.getShort(offset + 2).toInt()) {
                1 -> if (length == 8) address = Ip.format(Ip.fromBytes(bytes, offset + 4)) else if (length == 20) address = InetAddress.getByAddress(bytes.copyOfRange(offset + 4, offset + 20)).hostAddress
                2 -> if (length == 10) mac = Mac.format(bytes, offset + 4)
            }
            offset += (length + 3) and 3.inv()
        }
        // Reachable or permanent, rather than merely known from earlier.
        return if (address != null && mac != null && Mac.isUsable(mac)) Neighbour(address, mac, state and (0x02 or 0x80) != 0) else null
    }

    private fun command(): List<Neighbour> {
        val process = ProcessBuilder("/system/bin/ip", "neigh", "show").redirectErrorStream(true).start()
        return process.inputStream.bufferedReader().useLines { lines ->
            lines.mapNotNull { Regex("""^(\S+) .*lladdr (\S+) .*?([A-Z]+)$""").find(it.trim()) }.filter { it.groupValues[3] != "FAILED" && it.groupValues[3] != "INCOMPLETE" }
                .map { Neighbour(it.groupValues[1], it.groupValues[2].uppercase(), it.groupValues[3] == "REACHABLE" || it.groupValues[3] == "PERMANENT") }.toList()
        }
    }

    private fun procFile(): List<Neighbour> = java.io.File("/proc/net/arp").readLines().drop(1).map { it.split(Regex("\\s+")) }
        .filter { it.size >= 4 && Mac.isUsable(it[3]) }.map { Neighbour(it[0], it[3].uppercase(), true) }
}

enum class TraceMethod(val label: String) { ICMP("ICMP"), UDP("UDP") }

/** Reads the "time exceeded" errors routers send back from the socket's error queue, which gives true timings. */
@RequiresApi(31)
class SocketTraceEngine(private val method: TraceMethod, private val network: Network? = null) : TraceEngine {
    override val exactTiming = true

    override suspend fun probe(target: InetAddress, ttl: Int, timeoutMs: Int): ProbeReply = withContext(Dispatchers.IO) {
        try {
            send(target, ttl, timeoutMs)
        } catch (error: Exception) {
            ensureActive()
            ProbeReply(null, null, false, error.message.orEmpty().substringAfter("failed: "))
        }
    }

    private fun send(target: InetAddress, ttl: Int, timeoutMs: Int): ProbeReply {
        val ipv6 = target is Inet6Address
        val protocol = if (method == TraceMethod.UDP) 0 else if (ipv6) OsConstants.IPPROTO_ICMPV6 else OsConstants.IPPROTO_ICMP
        Os.socket(if (ipv6) OsConstants.AF_INET6 else OsConstants.AF_INET, OsConstants.SOCK_DGRAM, protocol).useFd { fd ->
            network?.bindSocket(fd)
            val level = if (ipv6) Linux.IPPROTO_IPV6 else Linux.IPPROTO_IP
            Os.setsockoptInt(fd, level, if (ipv6) Linux.IPV6_UNICAST_HOPS else OsConstants.IP_TTL, ttl)
            Os.setsockoptInt(fd, level, if (ipv6) Linux.IPV6_RECVERR else Linux.IP_RECVERR, 1)
            val payload = if (method == TraceMethod.UDP) ByteArray(32) else echoRequest(ttl, ipv6)
            val started = System.nanoTime()
            Os.sendto(fd, payload, 0, payload.size, 0, target, if (method == TraceMethod.UDP) 33_434 + ttl else 0)
            return listen(fd, level, ipv6, target, started, started + timeoutMs * 1_000_000L)
        }
    }

    private fun listen(fd: FileDescriptor, level: Int, ipv6: Boolean, target: InetAddress, started: Long, deadline: Long): ProbeReply {
        while (true) {
            val left = ((deadline - System.nanoTime()) / 1_000_000).toInt()
            if (left <= 0) return ProbeReply(null, null, false)
            val events = waitFor(fd, left)
            val rtt = (System.nanoTime() - started) / 1e6
            if (events and OsConstants.POLLERR != 0) {
                problem(fd, level, ipv6, target, rtt)?.let { return it }
            } else if (events and OsConstants.POLLIN != 0) {
                return ProbeReply(target.hostAddress, rtt, true)
            }
        }
    }

    private fun problem(fd: FileDescriptor, level: Int, ipv6: Boolean, target: InetAddress, rtt: Double): ProbeReply? {
        val message = StructMsghdr(InetSocketAddress(0), arrayOf(ByteBuffer.allocateDirect(512)), null, 0)
        Os.recvmsg(fd, message, Linux.MSG_ERRQUEUE)
        val wanted = if (ipv6) Linux.IPV6_RECVERR else Linux.IP_RECVERR
        val data = message.msg_control?.firstOrNull { it.cmsg_level == level && it.cmsg_type == wanted }?.cmsg_data ?: return null
        // struct sock_extended_err: errno (4), origin, type, code, pad, info (4), data (4), then the sender's sockaddr.
        val type = data[5].toInt() and 0xFF
        val code = data[6].toInt() and 0xFF
        val from = if (ipv6) InetAddress.getByAddress(data.copyOfRange(24, 40)) else InetAddress.getByAddress(data.copyOfRange(20, 24))
        val exceeded = type == if (ipv6) 3 else 11
        // A UDP probe has arrived when the destination says nothing listens on that port.
        val arrived = from == target || method == TraceMethod.UDP && type == (if (ipv6) 1 else 3) && code == (if (ipv6) 4 else 3)
        val problem = when {
            exceeded || arrived -> ""
            code == 1 || code == 0 -> "Host unreachable"
            code == 9 || code == 10 || code == 13 -> "Blocked by a filter"
            else -> "Unreachable (code $code)"
        }
        return ProbeReply(from.hostAddress, rtt, !exceeded && arrived, problem)
    }
}

/** For Android 11 and older: one ping command per hop. Its timings include starting the command. */
class CommandTraceEngine : TraceEngine {
    override val exactTiming = false

    override suspend fun probe(target: InetAddress, ttl: Int, timeoutMs: Int): ProbeReply = withContext(Dispatchers.IO) {
        val program = if (target is Inet6Address) "/system/bin/ping6" else "/system/bin/ping"
        val started = System.nanoTime()
        val process = ProcessBuilder(program, "-n", "-c", "1", "-W", maxOf(1, timeoutMs / 1000).toString(), "-t", ttl.toString(), target.hostAddress).redirectErrorStream(true).start()
        val reply = process.inputStream.bufferedReader().useLines { lines -> lines.map { PingParser.parse(it) }.filterIsInstance<PingParser.Line.Reply>().firstOrNull()?.reply }
        val elapsed = (System.nanoTime() - started) / 1e6
        process.destroy()
        when {
            reply == null -> ProbeReply(null, null, false)
            reply.received -> ProbeReply(reply.from, reply.rttMs, true)
            else -> ProbeReply(reply.from, elapsed, false, if (reply.problem == "Hop limit reached") "" else reply.problem)
        }
    }
}

fun traceEngine(method: TraceMethod): TraceEngine = if (Build.VERSION.SDK_INT >= 31) SocketTraceEngine(method) else CommandTraceEngine()

/** Addresses that answer pings all over the world. */
val ANCHORS = listOf("1.1.1.1", "8.8.8.8")
private const val MAX_HOPS = 8

/** One quick look at the first routers on the way to the internet. Traceroute has the full picture. */
suspend fun firstRouters(engine: TraceEngine): List<ProbeReply> = coroutineScope {
    val target = InetAddress.getByName(ANCHORS.first())
    val replies = (1..MAX_HOPS).map { ttl ->
        async {
            delay(ttl * 20L)
            var reply = ProbeReply(null, null, false)
            repeat(2) { if (reply.address == null) reply = engine.probe(target, ttl, 1200) }
            reply
        }
    }.awaitAll()
    val end = replies.indexOfFirst { it.reached }.let { if (it < 0) replies.size else it }
    replies.take(end).filter { it.address != null && it.address !in ANCHORS }.distinctBy { it.address }
}
