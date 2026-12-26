package io.github.tamilselvanmsr.networktools.core.trace

import io.github.tamilselvanmsr.networktools.core.net.DnsClient
import io.github.tamilselvanmsr.networktools.core.net.DnsType
import io.github.tamilselvanmsr.networktools.core.net.Ip
import java.net.InetAddress
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class ProbeReply(val address: String?, val rttMs: Double?, val reached: Boolean, val problem: String = "")

/** Sends one probe that is allowed to travel [ttl] hops, and says who answered. */
interface TraceEngine {
    val exactTiming: Boolean
    suspend fun probe(target: InetAddress, ttl: Int, timeoutMs: Int): ProbeReply
}

data class AsnInfo(val number: Int, val prefix: String, val country: String, val owner: String)

data class Hop(
    val ttl: Int,
    val addresses: Map<String, Int> = emptyMap(),
    val sent: Int = 0,
    val received: Int = 0,
    val last: Double? = null,
    val best: Double? = null,
    val worst: Double? = null,
    val total: Double = 0.0,
    val reached: Boolean = false,
    val problem: String = "",
    val name: String = "",
    val asn: AsnInfo? = null,
    val location: String = "",
) {
    val address: String? get() = addresses.maxByOrNull { it.value }?.key
    val average: Double? get() = if (received == 0) null else total / received
    val lossPercent: Double get() = if (sent == 0) 0.0 else 100.0 * (sent - received) / sent

    fun with(reply: ProbeReply): Hop {
        val rtt = reply.rttMs
        return copy(
            addresses = if (reply.address == null) addresses else addresses + (reply.address to (addresses[reply.address] ?: 0) + 1),
            sent = sent + 1,
            received = if (reply.address == null) received else received + 1,
            last = rtt ?: last,
            best = if (rtt == null) best else minOf(rtt, best ?: rtt),
            worst = if (rtt == null) worst else maxOf(rtt, worst ?: rtt),
            total = total + (rtt ?: 0.0),
            reached = reached || reply.reached,
            problem = reply.problem.ifEmpty { problem },
        )
    }
}

class Traceroute(private val target: InetAddress, private val engine: TraceEngine, private val maxHops: Int, private val timeoutMs: Int) {
    private val hops = sortedMapOf<Int, Hop>()
    private var last = maxHops

    /** Hops up to the destination, or up to one past the last router that answered. */
    val route: List<Hop>
        get() = synchronized(hops) {
            val lastAnswer = hops.values.lastOrNull { it.address != null }?.ttl ?: 0
            val end = if (hops.values.any { it.reached }) last else minOf(last, lastAnswer + 1)
            hops.values.filter { it.ttl <= end }
        }

    val reached: Boolean get() = synchronized(hops) { hops.values.any { it.reached } }

    /** Probes every hop once. The first round finds the route, later ones build up loss and latency figures. */
    suspend fun round(onChange: () -> Unit) = coroutineScope {
        val end = last
        for (ttl in 1..end) {
            if (ttl > last) break
            launch {
                val reply = engine.probe(target, ttl, timeoutMs)
                synchronized(hops) {
                    // The destination answers every probe that gets that far; only the shortest one is a hop.
                    if (reply.reached && ttl < last) {
                        last = ttl
                        hops.keys.filter { it > ttl }.forEach { hops.remove(it) }
                    }
                    if (ttl <= last) hops[ttl] = (hops[ttl] ?: Hop(ttl)).with(reply)
                }
                onChange()
            }
            delay(if (engine.exactTiming) 25 else 60)
        }
    }

    fun describe(address: String, change: (Hop) -> Hop) = synchronized(hops) {
        for ((ttl, hop) in hops.toMap()) if (hop.address == address) hops[ttl] = change(hop)
    }
}

/** Which network an address belongs to, from Team Cymru's public DNS service. */
object AsnLookup {
    fun find(address: String, dnsServer: String): AsnInfo? = runCatching {
        if (!Ip.isPublic(address)) return null
        val inet = InetAddress.getByName(address)
        val reversed = Ip.reverseName(inet)
        val zone = if (inet.address.size == 4) reversed.removeSuffix("in-addr.arpa") + "origin.asn.cymru.com" else reversed.removeSuffix("ip6.arpa") + "origin6.asn.cymru.com"
        val origin = txt(zone, dnsServer)?.split('|')?.map { it.trim() } ?: return null
        val number = origin[0].substringBefore(' ').toInt()
        val owner = txt("AS$number.asn.cymru.com", dnsServer)?.split('|')?.lastOrNull()?.trim().orEmpty()
        AsnInfo(number, origin.getOrElse(1) { "" }, origin.getOrElse(2) { "" }, tidy(owner))
    }.getOrNull()

    private fun txt(name: String, server: String): String? = DnsClient.query(server, name, DnsType.TXT.code).message.answers.firstOrNull { it.type == DnsType.TXT.code }?.data

    /** "GOOGLE - Google LLC, US" becomes "Google LLC". */
    internal fun tidy(owner: String): String = owner.substringAfter(" - ").replace(Regex(", [A-Z]{2}$"), "")
}
