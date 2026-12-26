package io.github.tamilselvanmsr.networktools.core.capture

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Where the packets of all apps come out, and where the answers go in. One whole IP packet per call. */
interface Tun : AutoCloseable {
    /** Waits for a packet and returns its size, or -1 once the tunnel is closed. */
    fun read(into: ByteBuffer): Int

    fun write(packet: ByteBuffer)
}

/** What the tunnel has to ask the phone. */
interface TunnelHost {
    /** The DNS servers of the network in use. */
    val dnsServers: List<InetSocketAddress>

    /** Whose connection it is. May take a moment, so this is called on a thread of its own. */
    fun appOf(flow: Flow): FlowApp?

    /** Called once the app is known and again when the name is. Null lets the connection pass. */
    fun judge(flow: Flow): Verdict?

    /** Sends a ping and waits for what comes back. Null if nothing does. */
    fun ping(target: InetAddress, sequence: Int, payload: ByteArray): ByteArray?
}

fun interface PacketSink {
    /** @param flow null for packets that belong to no connection */
    fun packet(data: ByteBuffer, size: Int, flow: Flow?, outgoing: Boolean, micros: Long)
}

/** A packet on its way. [until] is the receipt that lets go of it. */
internal class Parcel(size: Int) {
    val data: ByteBuffer = ByteBuffer.allocateDirect(size)
    var micros = 0L
    var until = 0
}

/**
 * Stands between the apps and the internet without root. Android hands over the apps' packets. For each connection in them this
 * opens a real one and passes the contents along. All of it happens on the thread that calls [run].
 *
 * @param virtualDns the addresses that apps take for their DNS servers. They stand for whichever servers the network has.
 */
class Tunnel(private val tun: Tun, private val host: TunnelHost, val log: FlowLog, val names: NameCache, private val virtualDns: List<InetAddress>, internal val mtu: Int) {
    /** Sees every packet, in both directions. */
    @Volatile var sink: PacketSink? = null

    internal val selector: Selector = Selector.open()
    private val arrivals = ArrayBlockingQueue<Parcel>(QUEUE)
    private val tasks = ConcurrentLinkedQueue<() -> Unit>()
    private val spare = ArrayBlockingQueue<Parcel>(QUEUE + 64)
    private val asleep = AtomicBoolean()
    @Volatile private var open = true

    private val links = HashMap<FlowKey, Link>()
    private val lookup = FlowKey()
    private val view = PacketView()
    private val owing = ArrayList<TcpLink>()
    private val doors = HashMap<Int, UdpDoor>()
    private val refused = HashMap<String, Flow>()
    private var recorded = 0L
    private val startMicros = System.currentTimeMillis() * 1000
    private val startNanos = System.nanoTime()

    /** Asking Android about an owner takes up to a millisecond, too long for the thread that moves the packets. */
    private val helpers = pool("tunnel-helper", 2, LinkedBlockingQueue())
    private val pingers = pool("tunnel-ping", 16, SynchronousQueue())

    private fun pool(name: String, size: Int, queue: java.util.concurrent.BlockingQueue<Runnable>) =
        ThreadPoolExecutor(size, size, 10, TimeUnit.SECONDS, queue) { work -> Thread(work, name).apply { isDaemon = true } }.apply { allowCoreThreadTimeOut(true) }

    internal fun micros(): Long = startMicros + (System.nanoTime() - startNanos) / 1000

    internal fun now(): Long = micros() / 1000

    internal fun take(): Parcel = (spare.poll() ?: Parcel(mtu)).also { it.data.clear() }

    internal fun give(parcel: Parcel) {
        spare.offer(parcel)
    }

    /** Runs [task] on the tunnel's thread. */
    private fun post(task: () -> Unit) {
        tasks += task
        if (asleep.compareAndSet(true, false)) selector.wakeup()
    }

    fun stop() {
        open = false
        selector.wakeup()
    }

    /** Asks about every open connection again, after the rules or the network have changed. */
    fun reconsider() = post { for (link in links.values.toList()) if (link.admitted && !link.barred) judge(link) }

    /** Works until [stop], or until Android closes the tunnel. */
    fun run() {
        val reader = thread(name = "tunnel-reader", isDaemon = true) { receive() }
        var nextRound = now() + ROUND
        try {
            while (open) {
                asleep.set(true)
                val wait = nextRound - now()
                if (arrivals.isEmpty() && tasks.isEmpty() && wait > 0) selector.select(wait) else selector.selectNow()
                asleep.set(false)
                while (true) (tasks.poll() ?: break)()
                var left = QUEUE
                while (left-- > 0) handle(arrivals.poll() ?: break)
                val ready = selector.selectedKeys()
                for (key in ready) serve(key)
                ready.clear()
                // One receipt for everything an app has sent in this turn.
                for (link in owing) guarded(link) { link.acknowledge() }
                owing.clear()
                if (now() >= nextRound) {
                    round()
                    nextRound = now() + ROUND
                }
            }
        } finally {
            open = false
            // The apps are told that their connections are gone. In a file that would look as if the servers had broken them off.
            sink = null
            for (link in links.values.toList()) link.abandon()
            doors.values.forEach { it.close() }
            helpers.shutdownNow()
            pingers.shutdownNow()
            runCatching { selector.close() }
            runCatching { tun.close() }
            reader.interrupt()
            log.sockets = 0
        }
    }

    private fun receive() {
        try {
            while (open) {
                val parcel = take()
                val size = tun.read(parcel.data)
                if (size < 0) break
                parcel.data.clear().limit(size)
                parcel.micros = micros()
                arrivals.put(parcel)
                if (asleep.compareAndSet(true, false)) selector.wakeup()
            }
        } catch (_: InterruptedException) {
        } catch (_: IOException) {
        }
        stop()
    }

    private fun handle(parcel: Parcel) {
        val size = parcel.data.limit()
        if (size == 0) return give(parcel)
        if (!view.read(parcel.data, 0, size) || view.fragment) return drop(parcel)
        val link = links[lookup.of(view)]
        when {
            link == null -> begin(parcel)
            link.admitted -> pass(link, parcel)
            !link.hold(parcel) -> give(parcel)
        }
    }

    /** [view] must have read the parcel. */
    private fun pass(link: Link, parcel: Parcel) {
        count(link.flow, parcel, outgoing = true)
        val kept = guarded(link) { if (link.barred) link.refuse(view).let { false } else link.fromApp(view, parcel) }
        if (kept != true) give(parcel)
    }

    /** One broken connection must not take the others down. */
    internal fun <T> guarded(link: Link, work: () -> T): T? = try {
        work()
    } catch (problem: Exception) {
        link.fail(problem)
        null
    }

    private fun serve(key: SelectionKey) {
        if (!key.isValid) return
        when (val owner = key.attachment()) {
            is TcpLink -> guarded(owner) { owner.ready(key) }
            is UdpDoor -> owner.ready()
        }
    }

    /** The first packet of something new. [view] must have read the parcel. */
    internal fun begin(parcel: Parcel) {
        val isNew = when (view.protocol) {
            Proto.TCP -> view.flags and (TcpFlag.SYN or TcpFlag.ACK or TcpFlag.RST) == TcpFlag.SYN
            Proto.UDP -> view.targetPort != 0
            Proto.ICMP, Proto.ICMP6 -> view.isEchoRequest
            else -> false
        }
        if (!isNew) return if (view.protocol == Proto.TCP) dismiss(parcel) else drop(parcel)
        if (view.targetPort == 853 && view.target().let { target -> virtualDns.any { it.address.contentEquals(target) } }) return turnDown(parcel)
        val flow = Flow(log.nextId(), view.protocol, InetAddress.getByAddress(view.source()), view.sourcePort, InetAddress.getByAddress(view.target()), view.targetPort, now())
        val link = when (view.protocol) {
            Proto.TCP -> TcpLink(this, flow, view)
            Proto.UDP -> UdpLink(this, flow, if (view.targetPort == 53) Inspector.dns(view.contents()) else null)
            else -> PingLink(this, flow)
        }
        link.key = lookup.of(view).copy()
        links[link.key] = link
        link.hold(parcel)
        try {
            helpers.execute {
                val app = runCatching { host.appOf(flow) }.getOrNull()
                post {
                    flow.app = app
                    if (links[link.key] === link) admit(link)
                }
            }
        } catch (_: RejectedExecutionException) {
            // Closing down.
        }
    }

    /**
     * Android tries encrypted DNS on every server. Turning it down for the virtual ones keeps the questions readable. That is
     * between Android and the tunnel, so no list mentions it.
     */
    private fun turnDown(parcel: Parcel) {
        val answer = take()
        if (view.protocol == Proto.TCP) Envelope(view.target(), view.targetPort, view.source(), view.sourcePort, Proto.TCP).tcp(answer.data, 0, view.sequence + 1, TcpFlag.RST or TcpFlag.ACK, 0, 0)
        else Envelope.unreachable(view, answer.data)
        tun.write(answer.data)
        give(answer)
        give(parcel)
    }

    /** A packet left over from a connection that has ended. The other end would say so, and so does this. */
    private fun dismiss(parcel: Parcel) {
        record(parcel, null, outgoing = true)
        if (view.flags and TcpFlag.RST == 0) {
            val answer = take()
            val length = view.payloadSize + if (view.flags and TcpFlag.FIN != 0) 1 else 0
            Envelope(view.target(), view.targetPort, view.source(), view.sourcePort, Proto.TCP).tcp(answer.data, view.acknowledgment, view.sequence + length, TcpFlag.RST or TcpFlag.ACK, 0, 0)
            send(answer, null)
            give(answer)
        }
        give(parcel)
    }

    /** Now that the app is known: may it go on? */
    private fun admit(link: Link) {
        val flow = link.flow
        if (flow.host.isEmpty()) flow.host = names.of(flow.remote)
        link.admitted = true
        val verdict = host.judge(flow)
        val blocked = verdict?.blocks == true
        // An app that keeps trying what is blocked gets one line with a count.
        val attempt = "${flow.app?.uid}|${flow.protocol}|${flow.address}|${flow.remotePort}|${link.topic}"
        val before = if (blocked) refused[attempt]?.takeIf { flow.started - it.lastSeen < SAME_ATTEMPT } else null
        if (before != null) {
            before.attempts++
            link.merge(before)
        } else {
            log.add(flow)
            if (blocked) refused[attempt] = flow
        }
        apply(verdict, link)
        for (parcel in link.release()) {
            view.read(parcel.data, 0, parcel.data.limit())
            pass(link, parcel)
        }
    }

    private fun apply(verdict: Verdict?, link: Link) {
        val flow = link.flow
        val isNews = verdict != flow.verdict || link.flow.attempts > 1
        flow.verdict = verdict
        if (verdict == null) return
        if (isNews && verdict.isThreat) log.threats++
        if (!verdict.blocks) return
        if (isNews) log.blocked++
        flow.state = FlowState.BLOCKED
        flow.note = verdict.reason
        link.barred = true
    }

    /** Asks the rules once more. False if they have ended the connection. */
    internal fun judge(link: Link): Boolean {
        apply(host.judge(link.flow), link)
        if (link.barred) link.cut()
        return !link.barred
    }

    /** Whether a name may be looked up. The conversation with the DNS server goes on either way. */
    internal fun mayAsk(flow: Flow): Boolean {
        val verdict = host.judge(flow)
        flow.verdict = verdict
        flow.note = verdict?.reason.orEmpty()
        if (verdict?.isThreat == true) log.threats++
        if (verdict?.blocks == true) log.blocked++
        return verdict?.blocks != true
    }

    internal fun forget(link: Link) {
        links.remove(link.key, link)
    }

    internal fun owes(link: TcpLink) {
        owing += link
    }

    /** Who really answers for the other end of [flow]. */
    internal fun serverFor(flow: Flow): InetSocketAddress {
        val index = virtualDns.indexOf(flow.remote)
        val servers = host.dnsServers
        if (index < 0 || servers.isEmpty()) return InetSocketAddress(flow.remote, flow.remotePort)
        val server = servers[index % servers.size]
        flow.server = server.address?.hostAddress.orEmpty().substringBefore('%')
        return if (flow.remotePort == 53) server else InetSocketAddress(server.address, flow.remotePort)
    }

    /** The socket that everything from one port of an app leaves through, so that others see it come from one place. */
    internal fun door(link: UdpLink): UdpDoor {
        val ipv6 = link.flow.local.address.size == 16
        val outside = link.target.address.address.size == 16
        return doors.getOrPut(link.flow.localPort * 4 + (if (ipv6) 2 else 0) + if (outside) 1 else 0) { UdpDoor(this, outside, link.headers) }
    }

    /** A conversation begun by the other side: another player, or a device that heard a broadcast. */
    internal fun guest(known: UdpLink, from: InetSocketAddress): UdpLink? {
        val flow = Flow(log.nextId(), Proto.UDP, known.flow.local, known.flow.localPort, from.address, from.port, now())
        if (flow.remote.address.size != flow.local.address.size) return null
        flow.app = known.flow.app
        val link = UdpLink(this, flow)
        link.key = FlowKey.of(flow)
        if (links.containsKey(link.key)) return null
        links[link.key] = link
        link.release()
        admit(link)
        if (link.barred) return null
        link.enter(door(link))
        return link
    }

    internal fun ping(flow: Flow, sequence: Int, payload: ByteArray, onReply: (ByteArray) -> Unit) {
        try {
            pingers.execute { runCatching { host.ping(flow.remote, sequence, payload) }.getOrNull()?.let { reply -> post { onReply(reply) } } }
        } catch (_: RejectedExecutionException) {
            // Sixteen are under way, which is plenty.
        }
    }

    /** Hands a packet to an app. The parcel stays with the caller. */
    internal fun send(parcel: Parcel, flow: Flow?) {
        parcel.micros = micros()
        if (flow != null) count(flow, parcel, outgoing = false) else record(parcel, null, outgoing = false)
        tun.write(parcel.data)
        parcel.data.position(0)
    }

    private fun count(flow: Flow, parcel: Parcel, outgoing: Boolean) {
        flow.count(parcel.data.limit(), outgoing, parcel.micros / 1000)
        record(parcel, flow, outgoing)
    }

    private fun record(parcel: Parcel, flow: Flow?, outgoing: Boolean) {
        log.count(parcel.data.limit(), outgoing)
        // A connection's first packet waits until its app is known. In a file, time must not run backwards because of that.
        recorded = maxOf(recorded, parcel.micros)
        sink?.packet(parcel.data, parcel.data.limit(), flow, outgoing, recorded)
    }

    private fun drop(parcel: Parcel) {
        log.dropped++
        record(parcel, null, outgoing = true)
        give(parcel)
    }

    private fun round() {
        val now = now()
        for (link in links.values.toList()) if (link.admitted) guarded(link) { link.check(now) }
        doors.values.removeAll { door -> door.isEmpty.also { if (it) door.close() } }
        if (refused.size > 500) refused.values.removeAll { now - it.lastSeen > SAME_ATTEMPT }
        log.sockets = doors.size + links.values.count { it is TcpLink && it.isConnected }
    }

    private companion object {
        const val QUEUE = 256
        const val ROUND = 500L
        const val SAME_ATTEMPT = 120_000L
    }
}

/** The tunnel's side of one connection. */
internal abstract class Link(protected val tunnel: Tunnel, flow: Flow) {
    var flow = flow
        private set
    lateinit var key: FlowKey

    /** The name that a DNS server is asked for. Empty for everything else, where the address says what it is about. */
    open val topic: String get() = ""

    /** Whether the app and the rules have been looked up. */
    var admitted = false

    /** Whether the rules forbid it as a whole. */
    var barred = false
    private var held: MutableList<Parcel>? = mutableListOf()
    protected val answers = Envelope(flow.remote.address, flow.remotePort, flow.local.address, flow.localPort, flow.protocol)

    /** Keeps a packet until [admitted]. False when there are too many already. */
    fun hold(parcel: Parcel): Boolean = held?.takeIf { it.size < 32 }?.add(parcel) == true

    fun release(): List<Parcel> = held.orEmpty().also { held = null }

    fun merge(other: Flow) {
        flow = other
    }

    /** @return whether the link keeps the parcel */
    abstract fun fromApp(view: PacketView, parcel: Parcel): Boolean

    /** Tells the app that a packet got nowhere, so that it does not wait for an answer. */
    open fun refuse(view: PacketView) {
        val answer = tunnel.take()
        Envelope.unreachable(view, answer.data)
        tunnel.send(answer, flow)
        tunnel.give(answer)
    }

    /** Called twice a second. */
    abstract fun check(now: Long)

    /** Ends what is under way after the rules have turned against it. */
    abstract fun cut()

    /** The tunnel is about to go away. */
    open fun abandon() = close(FlowState.CLOSED, "The monitor was turned off")

    open fun fail(problem: Exception) = close(FlowState.FAILED, reasonOf(problem))

    open fun close(state: FlowState, note: String = "") {
        if (flow.state.isActive) {
            flow.state = state
            if (note.isNotEmpty()) flow.note = note
        }
        held?.forEach(tunnel::give)
        held = null
        tunnel.forget(this)
    }

    /** What went wrong, in words for people. */
    protected fun reasonOf(problem: Exception): String {
        val text = problem.message.orEmpty()
        fun says(vararg words: String) = words.any { text.contains(it, ignoreCase = true) }
        return when {
            problem is java.net.NoRouteToHostException || says("unreachable", "No route") -> "There is no way to this address"
            says("refused") -> "The server refused the connection"
            says("timed out", "ETIMEDOUT") -> "The server did not answer"
            says("reset", "Broken pipe", "aborted", "forcibly closed") -> "The server broke off the connection"
            else -> text.substringBefore('(').trim().ifEmpty { problem.javaClass.simpleName }
        }
    }
}

/** Pings by other apps. */
internal class PingLink(tunnel: Tunnel, flow: Flow) : Link(tunnel, flow) {
    override fun fromApp(view: PacketView, parcel: Parcel): Boolean {
        flow.state = FlowState.OPEN
        val sequence = view.sequence
        tunnel.ping(flow, sequence, view.contents()) { reply ->
            if (reply.size > tunnel.mtu - answers.headers) return@ping
            val packet = tunnel.take()
            for (index in reply.indices) packet.data.put(answers.headers + index, reply[index])
            answers.icmp(packet.data, if (flow.protocol == Proto.ICMP6) 129 else 0, 0, (flow.localPort shl 16) or sequence, reply.size)
            tunnel.send(packet, flow)
            tunnel.give(packet)
        }
        return false
    }

    override fun check(now: Long) {
        if (now - flow.lastSeen > 15_000) close(FlowState.CLOSED)
    }

    override fun cut() = Unit
}
