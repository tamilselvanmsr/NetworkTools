package io.github.tamilselvanmsr.networktools.core.capture

import io.github.tamilselvanmsr.networktools.core.net.DnsMessage
import java.io.IOException
import java.net.InetSocketAddress
import java.net.StandardProtocolFamily
import java.net.StandardSocketOptions
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey

/**
 * A real UDP socket. All conversations of one app port share it, because calls and games depend on being seen from one address.
 *
 * @param headers how much room the app's side needs in front of what arrives
 */
internal class UdpDoor(private val tunnel: Tunnel, ipv6: Boolean, private val headers: Int) {
    private val channel = DatagramChannel.open(if (ipv6) StandardProtocolFamily.INET6 else StandardProtocolFamily.INET)
    private val visitors = HashMap<InetSocketAddress, UdpLink>()
    val isEmpty: Boolean get() = visitors.isEmpty()

    init {
        channel.configureBlocking(false)
        runCatching { channel.setOption(StandardSocketOptions.SO_BROADCAST, true) }
        channel.register(tunnel.selector, SelectionKey.OP_READ, this)
    }

    fun admit(link: UdpLink) {
        visitors[link.target] = link
    }

    fun leave(link: UdpLink) {
        visitors.remove(link.target, link)
    }

    fun send(data: ByteBuffer, target: InetSocketAddress) {
        channel.send(data, target)
    }

    fun ready() {
        repeat(32) {
            val parcel = tunnel.take()
            parcel.data.position(headers)
            // A server that refused an earlier packet shows up as an error here. The next call reads on.
            val from = runCatching { channel.receive(parcel.data) as InetSocketAddress? }.getOrNull()
            val size = parcel.data.position() - headers
            if (from != null) {
                val link = visitors[from] ?: visitors.values.firstOrNull()?.takeIf { !it.isDns && visitors.size < 256 }?.let { tunnel.guest(it, from) }
                // Something that fills the whole buffer has lost its end.
                if (link != null && parcel.data.hasRemaining()) tunnel.guarded(link) { link.deliver(parcel, size) }
            }
            tunnel.give(parcel)
            if (from == null) return
        }
    }

    fun close() {
        for (link in visitors.values.toList()) link.close(FlowState.CLOSED)
        runCatching { channel.close() }
    }
}

/** @param greeting the question that a conversation with a DNS server begins with */
internal class UdpLink(tunnel: Tunnel, flow: Flow, private val greeting: DnsMessage? = null) : Link(tunnel, flow) {
    val isDns = flow.remotePort == 53
    override val topic: String get() = greeting?.questions?.firstOrNull()?.name.orEmpty().lowercase()
    val headers: Int get() = answers.headers
    val target = tunnel.serverFor(flow)
    private var door: UdpDoor? = null
    private var unanswered = 0

    fun enter(door: UdpDoor) {
        this.door = door
        door.admit(this)
        flow.state = FlowState.OPEN
    }

    override fun fromApp(view: PacketView, parcel: Parcel): Boolean {
        if (isDns && !ask(view.contents())) return false
        if (door == null) {
            // The long header of QUIC, which carries HTTP/3.
            if (view.payloadSize > 5 && view.u8(view.payload) and 0xC0 == 0xC0 && view.data.getInt(view.payload + 1).let { it == 1 || it == QUIC_2 }) flow.detected = "quic"
            enter(tunnel.door(this))
        }
        view.data.limit(view.end).position(view.payload)
        try {
            door?.send(view.data, target)
        } catch (problem: IOException) {
            refuse(view)
            throw problem
        }
        return false
    }

    /** False if the question has been answered here. */
    private fun ask(query: ByteArray): Boolean {
        tunnel.log.dnsQueries++
        show(Inspector.dns(query) ?: return true)
        if (tunnel.mayAsk(flow) || !deny(query)) {
            unanswered++
            return true
        }
        flow.state = FlowState.BLOCKED
        return false
    }

    private fun show(question: DnsMessage) {
        flow.host = question.questions.firstOrNull()?.name.orEmpty().lowercase()
        flow.detail = Inspector.describe(question)
    }

    /** Answers that there is no such name. False if [query] makes no sense. */
    private fun deny(query: ByteArray): Boolean {
        val denial = Inspector.denial(query) ?: return false
        val packet = tunnel.take()
        for (index in denial.indices) packet.data.put(headers + index, denial[index])
        answers.udp(packet.data, denial.size)
        tunnel.send(packet, flow)
        tunnel.give(packet)
        return true
    }

    /** Android blames the DNS server for questions that get no proper answer, and then other apps wait as well. */
    override fun refuse(view: PacketView) {
        if (!isDns) return super.refuse(view)
        val query = view.contents()
        Inspector.dns(query)?.let(::show)
        if (!barred || !deny(query)) super.refuse(view)
    }

    fun deliver(parcel: Parcel, size: Int) {
        if (isDns) {
            unanswered--
            Inspector.dns(ByteArray(size) { parcel.data.get(headers + it) })?.let { answer ->
                tunnel.names.learn(answer)
                flow.detail = Inspector.describe(answer)
            }
        }
        answers.udp(parcel.data, size)
        tunnel.send(parcel, flow)
    }

    override fun check(now: Long) {
        val idle = now - flow.lastSeen
        when {
            barred -> if (idle > 10_000) close(FlowState.BLOCKED)
            isDns -> if (idle > if (unanswered > 0) 15_000 else 1_500) close(FlowState.CLOSED, if (unanswered > 0) "The DNS server did not answer" else "")
            idle > 120_000 -> close(FlowState.CLOSED)
        }
    }

    override fun cut() {
        door?.leave(this)
        door = null
    }

    override fun close(state: FlowState, note: String) {
        super.close(state, note)
        cut()
    }

    private companion object {
        const val QUIC_2 = 0x6b3343cf
    }
}
