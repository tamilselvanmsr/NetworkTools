package io.github.tamilselvanmsr.networktools.ui

import android.app.Application
import android.net.TrafficStats
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import io.github.tamilselvanmsr.networktools.core.net.DnsClient
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.IpInfoClient
import io.github.tamilselvanmsr.networktools.core.net.Nat
import io.github.tamilselvanmsr.networktools.core.net.NatKind
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.PublicAddress
import io.github.tamilselvanmsr.networktools.core.net.PublicAddressClient
import io.github.tamilselvanmsr.networktools.core.net.RouterWan
import io.github.tamilselvanmsr.networktools.core.net.ServiceHealth
import io.github.tamilselvanmsr.networktools.core.net.WebService
import io.github.tamilselvanmsr.networktools.core.net.WebServiceCheck
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.net.openTcp
import io.github.tamilselvanmsr.networktools.core.trace.ProbeReply
import io.github.tamilselvanmsr.networktools.platform.AndroidLinkLayer
import io.github.tamilselvanmsr.networktools.platform.Connection
import io.github.tamilselvanmsr.networktools.platform.LinkKind
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp
import io.github.tamilselvanmsr.networktools.platform.TraceMethod
import io.github.tamilselvanmsr.networktools.platform.traceEngine
import io.github.tamilselvanmsr.networktools.ui.components.PathHop
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A delay that is measured again and again. */
data class Pulse(val rttMs: Double? = null, val lost: Boolean = false, val beat: Int = 0) {
    /** One lost packet is normal on Wi-Fi, so the last good reading stays until the second. */
    fun next(measured: Double?): Pulse = when {
        measured != null -> Pulse(measured, false, beat + 1)
        rttMs != null && !lost -> copy(lost = true, beat = beat + 1)
        else -> Pulse(null, true, beat + 1)
    }

    val isDown: Boolean get() = lost && rttMs == null
}

data class Traffic(val received: Double, val sent: Double)

/** The state of this phone's own connection, shared by the home, information and device pages. Works only while one of them is on screen. */
class OverviewModel(application: Application) : AndroidViewModel(application) {
    private val services = (application as NetworkToolsApp).services
    val monitor get() = services.network

    /** Everything this phone is connected to, the active connection first. */
    var connections by mutableStateOf<List<Connection>>(emptyList())
        private set
    var connection by mutableStateOf(Connection())
        private set
    var phoneModel by mutableStateOf(Build.MODEL)
        private set
    var public by mutableStateOf<PublicAddress?>(null)
        private set
    /** Starts out true, because nothing has been looked for yet. */
    var looking by mutableStateOf(true)
        private set
    var nat by mutableStateOf(NatKind.UNKNOWN)
        private set
    /** The routers between the local one and the public internet. */
    var hops by mutableStateOf<List<PathHop>>(emptyList())
        private set
    var gateway by mutableStateOf(Pulse())
        private set
    var internet by mutableStateOf(Pulse())
        private set
    var signal by mutableStateOf<List<Double?>>(emptyList())
        private set
    var traffic by mutableStateOf<List<Traffic>>(emptyList())
        private set
    var health by mutableStateOf<Map<WebService, ServiceHealth>>(emptyMap())
        private set

    private var examined: Triple<LinkKind, String, String>? = null
    private var checkedAt = 0L

    /** @param dashboard also samples the signal, the traffic and the big web services, which only the home page shows */
    suspend fun watch(dashboard: Boolean): Unit = coroutineScope {
        launch { services.models().lookup(Build.MODEL)?.let { phoneModel = it.name } }
        launch {
            monitor.changes().map { all ->
                connections = all
                connection = all.firstOrNull { it.isActive } ?: Connection()
                Triple(connection.kind, connection.ipv4, connection.gateway)
            }.distinctUntilChanged().collectLatest { key ->
                if (key == examined && public != null) return@collectLatest
                looking = key.first != LinkKind.NONE
                // Settings arrive one after another when a network comes up.
                delay(300)
                examine()
                examined = key
            }
        }
        launch { measure() }
        if (dashboard) {
            launch { sample() }
            launch {
                while (true) {
                    val wait = checkedAt + CHECK_EVERY - SystemClock.elapsedRealtime()
                    if (checkedAt != 0L && wait > 0) delay(wait)
                    snapshotFlow { connection.kind }.first { it != LinkKind.NONE }
                    checkServices()
                    checkedAt = SystemClock.elapsedRealtime()
                }
            }
        }
    }

    suspend fun examine(now: Connection = connection) = coroutineScope {
        public = null
        nat = NatKind.UNKNOWN
        hops = emptyList()
        gateway = Pulse()
        internet = Pulse()
        if (now.kind == LinkKind.NONE) return@coroutineScope
        looking = true
        try {
            val wan = async(Dispatchers.IO) { now.gateway.takeIf { it.isNotEmpty() && now.kind != LinkKind.MOBILE && now.kind != LinkKind.VPN }?.let { RouterWan.find(it) } }
            val route = async(Dispatchers.IO) { route(now) }
            val ipv6 = async(Dispatchers.IO) { if (now.ipv6.any { Ip.isPublic(it) }) PublicAddressClient.ipv6() else "" }
            val ipv4 = withContext(Dispatchers.IO) { PublicAddressClient.ipv4() }
            var found = PublicAddress(ipv4, ipv6.await())
            if (found.any.isNotEmpty()) {
                public = found
                nat = Nat.classify(now.ipv4, ipv4, null, emptyList(), now.kind == LinkKind.MOBILE)
                found = found.copy(provider = withContext(Dispatchers.IO) { runCatching { IpInfoClient.lookup(found.any) }.getOrNull() })
                public = found
            }
            hops = route.await()
            nat = Nat.classify(now.ipv4, ipv4, wan.await(), hops.map { it.address }, now.kind == LinkKind.MOBILE)
        } finally {
            looking = false
        }
    }

    /** One quick look at the first routers. Traceroute has the full picture. */
    private suspend fun route(now: Connection): List<PathHop> = coroutineScope {
        val target = InetAddress.getByName(ANCHORS.first())
        val engine = traceEngine(TraceMethod.ICMP)
        val replies = (1..MAX_HOPS).map { ttl ->
            async {
                delay(ttl * 20L)
                var reply = ProbeReply(null, null, false)
                repeat(2) { if (reply.address == null) reply = engine.probe(target, ttl, 1200) }
                reply
            }
        }.awaitAll()
        val end = replies.indexOfFirst { it.reached }.let { if (it < 0) replies.size else it }
        val routers = replies.take(end).filter { it.address != null && it.address != now.gateway && it.address !in ANCHORS }.distinctBy { it.address }
        val server = monitor.dnsServer()
        routers.map { reply ->
            async { PathHop(reply.address!!, reply.rttMs.takeIf { engine.exactTiming }, runCatching { DnsClient.reverse(server, InetAddress.getByName(reply.address), 1200) }.getOrNull().orEmpty()) }
        }.awaitAll()
    }

    private suspend fun measure() = withContext(Dispatchers.IO) {
        while (true) {
            val now = connection
            if (now.kind != LinkKind.NONE) {
                val link = AndroidLinkLayer(monitor.defaultNetwork())
                val local = Ip.parseV4(now.gateway)?.takeIf { now.kind != LinkKind.VPN }
                val anchors = ANCHORS.mapNotNull { Ip.parseV4(it) }
                val times = java.util.concurrent.ConcurrentHashMap<Int, Double>()
                link.sweep(listOfNotNull(local) + anchors, 1200) { address, rtt, _ -> times[address] = rtt }
                val away = anchors.firstNotNullOfOrNull { times[it] } ?: handshake()
                if (connection == now) {
                    if (local != null) gateway = gateway.next(times[local])
                    internet = internet.next(away)
                }
            }
            delay(2000)
        }
    }

    /** Some networks drop pings, so a TCP connection stands in for one. */
    private fun handshake(): Double? = runCatching {
        val started = System.nanoTime()
        NetBinder.Default.openTcp(ANCHORS.first(), 443, 1500).closeQuietly()
        (System.nanoTime() - started) / 1e6
    }.getOrNull()

    private suspend fun sample() {
        var before = TrafficStats.getTotalRxBytes() to TrafficStats.getTotalTxBytes()
        var at = SystemClock.elapsedRealtime()
        // The page was away, so the old samples no longer join up with the new ones.
        traffic = emptyList()
        signal = emptyList()
        while (true) {
            delay(1000)
            val now = SystemClock.elapsedRealtime()
            val totals = TrafficStats.getTotalRxBytes() to TrafficStats.getTotalTxBytes()
            val seconds = maxOf(1L, now - at) / 1000.0
            traffic = (traffic + Traffic(maxOf(0L, totals.first - before.first) / seconds, maxOf(0L, totals.second - before.second) / seconds)).takeLast(SAMPLES)
            before = totals
            at = now
            if (connection.kind == LinkKind.WIFI) {
                val rssi = withContext(Dispatchers.IO) { monitor.wifiLink()?.rssi }
                signal = (signal + rssi?.toDouble()).takeLast(SAMPLES)
            }
        }
    }

    suspend fun checkServices() = coroutineScope {
        if (health.isEmpty()) health = WebService.entries.associateWith { ServiceHealth(ServiceHealth.State.CHECKING) }
        WebService.entries.forEach { service ->
            launch {
                val result = withContext(Dispatchers.IO) { WebServiceCheck.check(service.url) }
                health = health + (service to result)
            }
        }
    }

    companion object {
        const val SAMPLES = 60
        private const val CHECK_EVERY = 60_000L
        private const val MAX_HOPS = 8

        /** Addresses that answer pings all over the world. */
        private val ANCHORS = listOf("1.1.1.1", "8.8.8.8")
    }
}

/** Wi-Fi strength as a share of what is useful: −50 dBm and better is full, −100 dBm is nothing. */
fun signalPercent(rssi: Int): Int = (2 * (rssi + 100)).coerceIn(0, 100)
