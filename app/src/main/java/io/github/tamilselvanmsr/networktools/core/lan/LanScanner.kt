package io.github.tamilselvanmsr.networktools.core.lan

import io.github.tamilselvanmsr.networktools.core.net.DnsClient
import io.github.tamilselvanmsr.networktools.core.net.HttpProbe
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.net.Mdns
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.NetBios
import io.github.tamilselvanmsr.networktools.core.net.OuiDatabase
import io.github.tamilselvanmsr.networktools.core.net.Smb
import io.github.tamilselvanmsr.networktools.core.net.Snmp
import io.github.tamilselvanmsr.networktools.core.net.Ssdp
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.net.WsDiscovery
import io.github.tamilselvanmsr.networktools.core.net.openUdp
import io.github.tamilselvanmsr.networktools.core.scan.PortCatalog
import io.github.tamilselvanmsr.networktools.core.scan.PortScanner
import io.github.tamilselvanmsr.networktools.core.scan.PortState
import io.github.tamilselvanmsr.networktools.core.scan.ServiceDetector
import java.net.DatagramPacket
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** ICMP and the neighbour table need system calls that only the platform layer can make. */
interface LinkLayer {
    /** Pings every address at once and reports each reply as it arrives. */
    suspend fun sweep(addresses: List<Int>, timeoutMs: Int, onReply: (address: Int, rttMs: Double, ttl: Int?) -> Unit)

    /** IP to MAC address for every neighbour the kernel has resolved. Empty where Android withholds it. */
    fun neighbours(): Map<String, String>
}

data class LanTarget(
    val subnet: Subnet,
    val selfIp: String,
    val gateway: String?,
    val dnsServers: List<String>,
)

data class LanProgress(val stage: String, val fraction: Float)

@OptIn(ExperimentalCoroutinesApi::class)
class LanScanner(
    private val target: LanTarget,
    private val link: LinkLayer,
    private val vendors: OuiDatabase,
    private val aggressive: Boolean,
    private val binder: NetBinder = NetBinder.Default,
    private val onProgress: (LanProgress) -> Unit = {},
    private val onDevices: (List<LanDevice>) -> Unit = {},
) {
    private val devices = ConcurrentHashMap<String, LanDevice>()
    private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(if (aggressive) 64 else 32)

    private fun update(ip: String, foundBy: String? = null, change: (LanDevice) -> LanDevice = { it }) {
        val value = Ip.parseV4(ip) ?: return
        if (value !in target.subnet || value == target.subnet.network && target.subnet.prefix < 31 || value == target.subnet.broadcast && target.subnet.prefix < 31) return
        synchronized(devices) {
            val before = devices[ip] ?: LanDevice(ip, isGateway = ip == target.gateway, isSelf = ip == target.selfIp)
            var after = change(before)
            if (foundBy != null) after = after.copy(foundBy = after.foundBy + foundBy)
            if (after.mac != before.mac) after = after.copy(vendor = after.mac?.let { vendors.lookup(it) })
            if (after == before && devices.containsKey(ip)) return
            devices[ip] = DeviceClassifier.classify(after)
        }
        publish()
    }

    @Volatile
    private var publishedAt = 0L

    private fun publish(force: Boolean = false) {
        val now = System.nanoTime()
        if (!force && now - publishedAt < 150_000_000) return
        publishedAt = now
        onDevices(devices.values.sortedWith(compareBy(Ip.comparator) { it.ip }))
    }

    private fun setMac(ip: String, mac: String?) {
        val clean = mac?.let { Mac.normalize(it) }?.takeIf(Mac::isUsable) ?: return
        update(ip) { it.copy(mac = clean) }
    }

    private fun readNeighbours() {
        for ((ip, mac) in link.neighbours()) {
            val value = Ip.parseV4(ip) ?: continue
            if (value in target.subnet && Mac.isUsable(mac)) {
                update(ip, "ARP")
                setMac(ip, mac)
            }
        }
    }

    /** Safe to call from any thread. The work never runs on the caller's: Android refuses network calls on its main thread. */
    suspend fun run(): List<LanDevice> = withContext(Dispatchers.IO) {
        val hosts = target.subnet.hosts().toList()
        update(target.selfIp, "This device")
        onProgress(LanProgress("Looking for devices", 0.02f))

        val listening = if (aggressive) 9000L else 4500L
        val alive = { isActive }
        val announcements = listOf(
            launch(io) {
                Mdns.browse(listening, binder, alive) { result ->
                    for ((ip, services) in result.services.groupBy { it.address }) update(ip, "mDNS") { it.copy(services = services) }
                    for ((ip, name) in result.hostNames) update(ip, "mDNS") { it.copy(mdnsName = name) }
                    for ((ip, mac) in result.macs) if (devices[ip]?.mac == null) setMac(ip, mac)
                }
            },
            launch(io) {
                val replies = Ssdp.discover(listening * 2 / 3, binder, alive)
                for (reply in replies.values) update(reply["source"].orEmpty(), "UPnP")
                for (group in replies.values.groupBy { it["source"].orEmpty() }) {
                    launch(io) {
                        val described = group.value.filter { it["location"].orEmpty().isNotEmpty() }.distinctBy { it["location"] }.take(6).map { Ssdp.describe(it, binder) }
                        if (described.isNotEmpty()) update(group.key) { it.copy(upnp = described) }
                    }
                }
            },
            launch(io) {
                for (reply in WsDiscovery.discover(listening / 2, binder, alive)) update(reply.address, "WS-Discovery") { it.copy(wsd = reply) }
            },
        )

        sweep(hosts)
        onProgress(LanProgress("Asking devices for their names", if (aggressive) 0.35f else 0.6f))
        val identified = ConcurrentHashMap.newKeySet<String>()
        identifyNew(identified).joinAll()

        if (aggressive) {
            target.gateway?.let { gateway ->
                launch(io) {
                    for ((ip, mac) in Snmp.arpTable(gateway, binder = binder)) {
                        if (Ip.parseV4(ip)?.let { it in target.subnet } == true) {
                            update(ip, "Router's ARP table")
                            setMac(ip, mac)
                        }
                    }
                }.join()
            }
            probePorts()
        }

        onProgress(LanProgress("Waiting for slow devices", 0.92f))
        announcements.joinAll()
        readNeighbours()
        // mDNS and SSDP turn up sleeping devices that never answered the sweep.
        identifyNew(identified).joinAll()
        publish(force = true)
        onProgress(LanProgress("Done", 1f))
        devices.values.sortedWith(compareBy(Ip.comparator) { it.ip })
    }

    private suspend fun sweep(hosts: List<Int>) = coroutineScope {
        val passes = if (aggressive) 3 else 2
        for (pass in 1..passes) {
            val missing = hosts.filter { devices[Ip.format(it)]?.rttMs == null }
            // Any datagram makes the kernel resolve the address, which shows devices that ignore every ping.
            launch(io) { nudge(missing) }
            link.sweep(missing, if (aggressive) 1200 else 900) { address, rtt, ttl ->
                update(Ip.format(address), "Ping") { it.copy(rttMs = minOf(rtt, it.rttMs ?: rtt), ttl = ttl ?: it.ttl) }
            }
            readNeighbours()
            onProgress(LanProgress("Looking for devices", 0.02f + 0.2f * pass / passes))
        }
        val silent = hosts.filter { !devices.containsKey(Ip.format(it)) }
        val ports = if (aggressive) PortCatalog.discovery else PortCatalog.discovery.copyOf(4)
        val answered = ConcurrentHashMap.newKeySet<String>()
        PortScanner.multi(
            silent.map(Ip::toInet), ports, connections = if (aggressive) 400 else 200, timeoutMs = if (aggressive) 900 else 600, binder = binder,
            isDone = { it.hostAddress in answered },
        ) { result ->
            if (result.state == PortState.OPEN || result.state == PortState.CLOSED) {
                answered += result.host
                update(result.host, "TCP") { it.copy(rttMs = it.rttMs ?: result.rttMs) }
            }
        }
        readNeighbours()
    }

    private suspend fun nudge(hosts: List<Int>) {
        runCatching {
            binder.openUdp().use { socket ->
                for ((index, host) in hosts.withIndex()) {
                    // NetBIOS names come back on the same datagram that wakes the ARP cache.
                    runCatching { socket.send(DatagramPacket(NetBios.request, NetBios.request.size, Ip.toInet(host), 137)) }
                    if (index % 32 == 31) delay(5)
                }
            }
        }
    }

    private fun kotlinx.coroutines.CoroutineScope.identifyNew(done: MutableSet<String>): List<Job> =
        devices.keys.filter { done.add(it) }.flatMap { ip ->
            buildList {
                add(launch(io) {
                    NetBios.query(ip, binder = binder)?.let { found ->
                        update(ip, "NetBIOS") { it.copy(netbios = found) }
                        if (devices[ip]?.mac == null) setMac(ip, found.mac)
                    }
                })
                add(launch(io) { Mdns.reverse(ip, binder = binder)?.let { name -> update(ip, "mDNS") { it.copy(mdnsName = name) } } })
                add(launch(io) {
                    val address = Ip.toInet(Ip.parseV4(ip) ?: return@launch)
                    val servers = (listOfNotNull(target.gateway) + target.dnsServers.filter { Ip.parseV4(it) != null }).distinct().take(2)
                    servers.firstNotNullOfOrNull { DnsClient.reverse(it, address, 1200, binder) }?.let { name -> update(ip) { it.copy(dnsName = name) } }
                })
                if (aggressive) {
                    add(launch(io) { Snmp.system(ip, binder = binder)?.let { info -> update(ip, "SNMP") { it.copy(snmp = info) } } })
                    add(launch(io) { Smb.probe(ip, timeoutMs = 1500, binder = binder)?.let { info -> update(ip, "SMB") { it.copy(smb = info) } } })
                }
            }
        }

    private suspend fun probePorts() = coroutineScope {
        val hosts = devices.keys.filter { it != target.selfIp }.mapNotNull { Ip.parseV4(it) }.map(Ip::toInet)
        if (hosts.isEmpty()) return@coroutineScope
        val total = hosts.size * PortCatalog.fingerprint.size
        var finished = 0
        PortScanner.multi(hosts, PortCatalog.fingerprint, connections = 400, timeoutMs = 1200, retries = 1, binder = binder) { result ->
            finished++
            if (finished % 50 == 0) onProgress(LanProgress("Checking ports on ${hosts.size} devices", 0.4f + 0.3f * finished / total))
            if (result.state == PortState.OPEN) update(result.host) { device -> device.copy(ports = (device.ports + result).sortedBy { it.port }) }
        }
        val open = devices.values.flatMap { device -> device.ports.map { device.ip to it } }
        val identified = java.util.concurrent.atomic.AtomicInteger()
        open.map { (ip, result) ->
            launch(io) {
                ServiceDetector.detect(ip, result.port, 2000, binder)?.let { service ->
                    update(ip) { device -> device.copy(ports = device.ports.map { if (it.port == result.port) it.copy(service = service) else it }) }
                }
                onProgress(LanProgress("Identifying services", 0.7f + 0.2f * identified.incrementAndGet() / open.size))
            }
        }.joinAll()
        devices.values.map { device -> launch(io) { askInfoPage(device) } }.joinAll()
    }

    /** Several product families describe themselves on a local page that needs no login. */
    private fun askInfoPage(device: LanDevice) {
        val open = device.ports.map { it.port }.toSet()
        fun json(port: Int, path: String): JSONObject? = runCatching { JSONObject(HttpProbe.fetch(device.ip, port, false, path, 2000, binder).body) }.getOrNull()
        fun apply(name: String, model: String, mac: String) {
            if (name.isEmpty() && model.isEmpty() && mac.isEmpty()) return
            update(device.ip) { it.copy(apiName = name.ifEmpty { it.apiName }, apiModel = model.ifEmpty { it.apiModel }) }
            if (devices[device.ip]?.mac == null) setMac(device.ip, mac)
        }
        if (8008 in open) {
            json(8008, "/setup/eureka_info?params=name,device_info")?.let { info ->
                val details = info.optJSONObject("device_info")
                apply(info.optString("name"), listOf(details?.optString("manufacturer").orEmpty(), details?.optString("model_name").orEmpty()).filter { it.isNotEmpty() }.joinToString(" "), details?.optString("mac_address").orEmpty())
            }
        }
        if (8001 in open) {
            json(8001, "/api/v2/")?.optJSONObject("device")?.let { apply(it.optString("name"), "Samsung ${it.optString("modelName")}".trim(), it.optString("wifiMac")) }
        }
        if (80 in open && (device.vendor.orEmpty().contains("Philips Lighting") || device.vendor.orEmpty().contains("Signify"))) {
            json(80, "/api/config")?.let { apply(it.optString("name"), it.optString("modelid"), it.optString("mac")) }
        }
        if (80 in open && (device.vendor.orEmpty().contains("Espressif") || device.mdnsName.startsWith("shelly", ignoreCase = true))) {
            json(80, "/shelly")?.let { apply(it.optString("name").takeIf { name -> name != "null" }.orEmpty(), "Shelly ${it.optString("model").ifEmpty { it.optString("type") }}".trim(), it.optString("mac")) }
        }
    }
}
