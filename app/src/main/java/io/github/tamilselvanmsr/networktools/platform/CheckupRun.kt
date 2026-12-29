package io.github.tamilselvanmsr.networktools.platform

import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.checkup.Delay
import io.github.tamilselvanmsr.networktools.core.checkup.Medium
import io.github.tamilselvanmsr.networktools.core.checkup.Readings
import io.github.tamilselvanmsr.networktools.core.checkup.Stage
import io.github.tamilselvanmsr.networktools.core.net.DnsClient
import io.github.tamilselvanmsr.networktools.core.net.DnsType
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.ServiceHealth
import io.github.tamilselvanmsr.networktools.core.net.WebService
import io.github.tamilselvanmsr.networktools.core.net.WebServiceCheck
import io.github.tamilselvanmsr.networktools.core.speed.SpeedPhase
import io.github.tamilselvanmsr.networktools.core.speed.SpeedServer
import io.github.tamilselvanmsr.networktools.core.speed.SpeedTest
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How far a check-up has got. @param stage the link that it looks at now */
data class CheckupStep(val stage: Stage, val text: String, val fraction: Float)

/** Measures every link between the phone and the internet, first at rest and then with the line full. */
class CheckupRun(private val network: NetworkMonitor, private val isFull: Boolean, private val onStep: (CheckupStep) -> Unit) {
    suspend fun run(): Readings = withContext(Dispatchers.IO) {
        onStep(CheckupStep(Stage.PHONE, "Looking at your connection", 0.02f))
        val link = network.active()
        val medium = when (link.kind) {
            LinkKind.WIFI -> Medium.WIFI
            LinkKind.MOBILE -> Medium.MOBILE
            LinkKind.VPN -> Medium.VPN
            LinkKind.NONE -> Medium.NONE
            LinkKind.ETHERNET, LinkKind.OTHER -> Medium.CABLE
        }
        val wifi = link.wifi
        val air = wifi?.let { attempt { network.rivals(it) } }
        val base = Readings(
            System.currentTimeMillis(), link.title, medium, link.captivePortal, wifi?.rssi, wifi?.frequency ?: 0, wifi?.downMbps?.takeIf { it > 0 }, air?.first, air?.second == true,
        )
        if (medium == Medium.NONE || link.captivePortal) return@withContext base

        val way = AndroidLinkLayer(network.defaultNetwork())
        // Mobile networks and VPNs have no router that answers.
        val router = link.gateway.takeIf { medium == Medium.WIFI || medium == Medium.CABLE }?.let(Ip::parseV4)
        val anchor = ANCHORS.mapNotNull(Ip::parseV4).firstOrNull { ping(way, it) != null } ?: Ip.parseV4(ANCHORS.first())!!
        onStep(CheckupStep(if (medium == Medium.WIFI) Stage.WIFI else Stage.PROVIDER, if (router == null) "Pinging the internet" else "Pinging the router and the internet", 0.08f))
        val calm = coroutineScope {
            val near = router?.let { async { pings(way, it, PINGS) } }
            val far = async { pings(way, anchor, PINGS) { done -> if (done == PINGS / 2) onStep(CheckupStep(Stage.PROVIDER, "Pinging the internet", 0.2f)) } }
            base.copy(router = near?.await(), internet = far.await())
        }

        onStep(CheckupStep(Stage.INTERNET, "Looking up names and opening websites", 0.34f))
        val reached = coroutineScope {
            val own = async { names(network.dnsServer()) }
            val public = async { names(PUBLIC_DNS) }
            val sites = sites.map { site -> async { site to (attempt { WebServiceCheck.check(site.url) }?.state ?: ServiceHealth.State.DOWN) } }.awaitAll()
            val down = sites.filter { it.second == ServiceHealth.State.DOWN }.map { it.first.title }
            calm.copy(ownDns = own.await(), ownDnsFails = own.await() == null, publicDns = public.await(), sitesUp = sites.size - down.size, sites = sites.size, sitesDown = down)
        }
        if (!isFull || reached.sitesUp == 0) return@withContext reached
        busy(reached, way, router, anchor)
    }

    /** Fills the line in both directions and keeps pinging meanwhile. */
    private suspend fun busy(calm: Readings, way: AndroidLinkLayer, router: Int?, anchor: Int): Readings = coroutineScope {
        var phase = SpeedPhase.IDLE
        var share = 0f
        val near = SpeedPhase.entries.associateWith { Collections.synchronizedList(mutableListOf<Double?>()) }
        val far = SpeedPhase.entries.associateWith { Collections.synchronizedList(mutableListOf<Double?>()) }
        fun watch(target: Int, into: Map<SpeedPhase, MutableList<Double?>>) = launch {
            while (isActive) {
                val at = phase
                val isWarm = share > 0.2f
                val time = ping(way, target)
                // One that began in one phase and ended in another belongs to neither.
                if (isWarm && at == phase) into.getValue(at) += time
                delay(120)
            }
        }
        val watchers = listOfNotNull(router?.let { watch(it, near) }, watch(anchor, far))
        val speed = try {
            SpeedTest(SpeedServer.Cloudflare, 6, SECONDS) { state ->
                if (state.phase != phase) share = 0f
                phase = state.phase
                share = state.fraction
                when (state.phase) {
                    SpeedPhase.DOWNLOAD -> onStep(CheckupStep(Stage.PROVIDER, "Filling the line: download", 0.5f + 0.25f * state.fraction))
                    SpeedPhase.UPLOAD -> onStep(CheckupStep(Stage.ROUTER, "Filling the line: upload", 0.75f + 0.25f * state.fraction))
                    else -> Unit
                }
            }.run()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The test server may be out of reach or limit requests. What is known already still counts.
            null
        }
        watchers.forEach { it.cancel() }
        // The worse direction is the one that people notice.
        fun worst(all: Map<SpeedPhase, List<Double?>>) = listOf(SpeedPhase.DOWNLOAD, SpeedPhase.UPLOAD).map { Delay.of(all.getValue(it).toList()) }.filter { it.received > 0 }.maxByOrNull { it.median }
        if (speed == null) calm else calm.copy(busyRouter = worst(near), busyInternet = worst(far), downBps = speed.downloadBps, upBps = speed.uploadBps)
    }

    private suspend fun ping(way: AndroidLinkLayer, target: Int): Double? {
        var time: Double? = null
        way.sweep(listOf(target), 1000) { _, rtt, _ -> time = rtt }
        return time
    }

    private suspend fun pings(way: AndroidLinkLayer, target: Int, count: Int, onDone: (Int) -> Unit = {}): Delay {
        val times = (1..count).map { number ->
            ping(way, target).also {
                onDone(number)
                delay(150)
            }
        }
        return Delay.of(times)
    }

    /** How long a name server takes for a name, in the middle of three. Null if it answers none. */
    private suspend fun names(server: String): Double? = coroutineScope {
        lookups.map { name -> async { runCatching { DnsClient.query(server, name, DnsType.A.code, 2000).elapsedMs }.getOrNull() } }.awaitAll().filterNotNull().sorted().let { it.getOrNull(it.size / 2) }
    }

    private companion object {
        const val PINGS = 25
        const val SECONDS = 5
        const val PUBLIC_DNS = "1.1.1.1"
        val lookups = listOf("www.wikipedia.org", "www.example.com", "www.google.com")
        val sites = listOf(WebService.CLOUDFLARE, WebService.GOOGLE, WebService.MICROSOFT, WebService.AWS)
    }
}
