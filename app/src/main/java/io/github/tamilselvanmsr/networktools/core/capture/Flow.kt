package io.github.tamilselvanmsr.networktools.core.capture

import io.github.tamilselvanmsr.networktools.core.scan.PortCatalog
import io.github.tamilselvanmsr.networktools.core.scan.Protocol
import java.net.InetAddress

/** The app behind a connection. */
data class FlowApp(val uid: Int, val label: String, val packageName: String)

enum class FlowState(val label: String, val isActive: Boolean = false) {
    WAITING("Waiting", true),
    CONNECTING("Connecting", true),
    OPEN("Open", true),
    CLOSED("Closed"),
    RESET("Broken off"),
    FAILED("Failed"),
    BLOCKED("Blocked"),
}

/** Why a connection was stopped or marked. */
data class Verdict(val reason: String, val blocks: Boolean, val isThreat: Boolean = false)

/** One connection of an app, or one conversation where the protocol knows no connections. Written by one thread and read by others. */
class Flow(val id: Int, val protocol: Int, val local: InetAddress, val localPort: Int, val remote: InetAddress, val remotePort: Int, val started: Long) {
    @Volatile var app: FlowApp? = null
    /** The name behind the address, from the DNS answer that led here or from the connection's first bytes. */
    @Volatile var host = ""
    /** The DNS server that really answers, where [remote] only stands for it. */
    @Volatile var server = ""
    /** What it turned out to carry, such as "https". Empty until then. */
    @Volatile var detected = ""
    /** The first request, the question asked, or the encryption agreed on. */
    @Volatile var detail = ""
    @Volatile var state = FlowState.WAITING
    /** Why it ended or failed. */
    @Volatile var note = ""
    @Volatile var verdict: Verdict? = null
    @Volatile var sentBytes = 0L
    @Volatile var receivedBytes = 0L
    @Volatile var sentPackets = 0
    @Volatile var receivedPackets = 0
    @Volatile var lastSeen = started
    /** Blocked apps try again and again. That counts here instead of filling the list. */
    @Volatile var attempts = 1

    val bytes: Long get() = sentBytes + receivedBytes
    val packets: Int get() = sentPackets + receivedPackets
    val address: String get() = remote.hostAddress.orEmpty().substringBefore('%')
    val hasPorts: Boolean get() = protocol == Proto.TCP || protocol == Proto.UDP

    /** "https", "dns", or nothing for an unknown port. */
    val service: String
        get() = detected.ifEmpty {
            when (protocol) {
                Proto.TCP -> PortCatalog.nameOf(remotePort, Protocol.TCP)
                Proto.UDP -> PortCatalog.nameOf(remotePort, Protocol.UDP)
                else -> "ping"
            }
        }

    internal fun count(size: Int, outgoing: Boolean, now: Long) {
        if (outgoing) {
            sentBytes += size
            sentPackets++
        } else {
            receivedBytes += size
            receivedPackets++
        }
        lastSeen = now
    }
}

/** Every connection of a session, with the totals. Old ones leave when there are too many; the totals keep counting them. */
class FlowLog(private val capacity: Int = 5_000) {
    private val flows = ArrayDeque<Flow>()

    @Volatile var total = 0
        private set
    @Volatile var sentBytes = 0L
        private set
    @Volatile var receivedBytes = 0L
        private set
    @Volatile var sentPackets = 0L
        private set
    @Volatile var receivedPackets = 0L
        private set
    @Volatile var dnsQueries = 0
        internal set
    @Volatile var blocked = 0
        internal set
    @Volatile var threats = 0
        internal set
    /** Packets of protocols that cannot be passed on without root. */
    @Volatile var dropped = 0
        internal set
    @Volatile var sockets = 0
        internal set

    private var lastId = 0

    /** Numbers go on when one tunnel takes over from another. */
    @Synchronized
    internal fun nextId(): Int = ++lastId

    @Synchronized
    fun add(flow: Flow) {
        total++
        flows += flow
        if (flows.size > capacity) flows.remove(flows.firstOrNull { !it.state.isActive } ?: flows.first())
    }

    /** Newest last. */
    @Synchronized
    fun snapshot(): List<Flow> = flows.toList()

    @Synchronized
    fun find(id: Int): Flow? = flows.lastOrNull { it.id == id }

    internal fun count(size: Int, outgoing: Boolean) {
        if (outgoing) {
            sentBytes += size
            sentPackets++
        } else {
            receivedBytes += size
            receivedPackets++
        }
    }
}

/** Finds the connection a packet belongs to. The one used for looking up is filled again for every packet. */
internal class FlowKey(private var ports: Long = 0, private var high: Long = 0, private var low: Long = 0) {
    /** @param reply whether the packet comes from the remote side */
    fun of(view: PacketView, reply: Boolean = false): FlowKey {
        val (near, far) = if (reply) view.targetPort to view.sourcePort else view.sourcePort to view.targetPort
        val at = if (reply) view.sourceAt else view.targetAt
        ports = (view.protocol.toLong() shl 33) or (if (view.ipv6) 1L shl 32 else 0L) or (near.toLong() shl 16) or far.toLong()
        high = if (view.ipv6) view.data.getLong(at) else 0
        low = if (view.ipv6) view.data.getLong(at + 8) else view.data.getInt(at).toLong()
        return this
    }

    fun copy(): FlowKey = FlowKey(ports, high, low)

    companion object {
        fun of(flow: Flow): FlowKey {
            val bytes = flow.remote.address
            val data = java.nio.ByteBuffer.wrap(bytes)
            val ports = (flow.protocol.toLong() shl 33) or (if (bytes.size == 16) 1L shl 32 else 0L) or (flow.localPort.toLong() shl 16) or flow.remotePort.toLong()
            return if (bytes.size == 16) FlowKey(ports, data.getLong(0), data.getLong(8)) else FlowKey(ports, 0, data.getInt(0).toLong())
        }
    }

    override fun hashCode(): Int {
        val mixed = (ports * -0x61c8864680b583ebL) xor (high * -0x3d4d51c2d82b14b1L) xor (low * 0x165667b19e3779f9L)
        return (mixed xor (mixed ushr 32)).toInt()
    }

    override fun equals(other: Any?): Boolean = other is FlowKey && other.ports == ports && other.low == low && other.high == high
}
