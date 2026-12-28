package io.github.tamilselvanmsr.networktools.core.lan

import io.github.tamilselvanmsr.networktools.core.net.AddressRanges
import io.github.tamilselvanmsr.networktools.core.net.AddressScope
import io.github.tamilselvanmsr.networktools.core.net.AirPlay
import io.github.tamilselvanmsr.networktools.core.net.DnsClient
import io.github.tamilselvanmsr.networktools.core.net.HttpProbe
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.net.Mdns
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.NetBios
import io.github.tamilselvanmsr.networktools.core.net.OuiDatabase
import io.github.tamilselvanmsr.networktools.core.net.SmartHome
import io.github.tamilselvanmsr.networktools.core.net.Smb
import io.github.tamilselvanmsr.networktools.core.net.Snmp
import io.github.tamilselvanmsr.networktools.core.net.Ssdp
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.net.Ubiquiti
import io.github.tamilselvanmsr.networktools.core.net.WsDiscovery
import io.github.tamilselvanmsr.networktools.core.net.openUdp
import io.github.tamilselvanmsr.networktools.core.net.unescapeXml
import io.github.tamilselvanmsr.networktools.core.scan.PortCatalog
import io.github.tamilselvanmsr.networktools.core.scan.PortScanner
import io.github.tamilselvanmsr.networktools.core.scan.PortState
import io.github.tamilselvanmsr.networktools.core.scan.ServiceDetector
import java.net.DatagramPacket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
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

/** An address the kernel has matched to a MAC address. [confirmed] means it heard from it within the last seconds. */
data class Neighbour(val ip: String, val mac: String, val confirmed: Boolean)

/** ICMP and the neighbour table need system calls that only the platform layer can make. */
interface LinkLayer {
    /** Pings every address at once and reports each reply as it arrives. */
    suspend fun sweep(addresses: List<Int>, timeoutMs: Int, onReply: (address: Int, rttMs: Double, ttl: Int?) -> Unit)

    /** IPv4 and IPv6 neighbours. Empty where Android withholds them. */
    fun neighbours(): List<Neighbour>

    /** Greets every IPv6 device at once and returns the link-local addresses that answer. Their MAC addresses land in [neighbours]. */
    suspend fun greetIpv6(timeoutMs: Int): List<String> = emptyList()
}

/** What the phone knows about itself without asking anybody. */
data class SelfInfo(val name: String = "", val maker: String = "", val modelCode: String = "", val os: String = "", val ipv6: List<String> = emptyList(), /** What other devices on this network see it as. */ val mac: String? = null)

data class LanTarget(
    val subnet: Subnet,
    val selfIp: String,
    val gateway: String?,
    val dnsServers: List<String>,
    val self: SelfInfo = SelfInfo(),
    /** Addresses that belong to the network but lie outside its block, and what each of them is. */
    val more: Map<String, String> = emptyMap(),
    /** Whether the others are strangers, as on a mobile network. They are greeted, and their ports are left alone. */
    val isShared: Boolean = false,
    /** The Wi-Fi that the phone is on, if this network is the one behind it. */
    val wifi: WifiPoint? = null,
) {
    operator fun contains(address: Int): Boolean = address in subnet || Ip.format(address) in more

    /** Whether something can have this address. The first and the last of a block stand for all of it, except between two ends of a line. */
    fun isHost(address: Int): Boolean = address in this && (subnet.prefix >= 31 || address != subnet.network && address != subnet.broadcast || Ip.format(address).let { it == selfIp || it in more })
}

data class LanProgress(val stage: String, val fraction: Float)

/** The name that this network's own DNS servers have for an address. */
suspend fun reverseName(ip: String, target: LanTarget, binder: NetBinder): String? {
    val address = Ip.toInet(Ip.parseV4(ip) ?: return null)
    val servers = (listOfNotNull(target.gateway) + target.dnsServers.filter { Ip.parseV4(it) != null }).distinct().take(2)
    return servers.firstNotNullOfOrNull { DnsClient.reverse(it, address, 1200, binder) }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LanScanner(
    private val target: LanTarget,
    private val link: LinkLayer,
    private val vendors: OuiDatabase,
    private val models: ModelDatabase,
    private val aggressive: Boolean,
    private val book: DeviceBook = DeviceBook(),
    private val binder: NetBinder = NetBinder.Default,
    private val report: (LanProgress) -> Unit = {},
    private val onDevices: (List<LanDevice>) -> Unit = {},
) {
    private val devices = ConcurrentHashMap<String, LanDevice>()
    private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(if (aggressive) 64 else 32)

    private fun update(ip: String, foundBy: String? = null, change: (LanDevice) -> LanDevice = { it }) {
        val value = Ip.parseV4(ip) ?: return
        if (!target.isHost(value)) return
        synchronized(devices) {
            val before = devices[ip] ?: LanDevice(ip, isGateway = ip == target.gateway, isSelf = ip == target.selfIp, role = target.more[ip].orEmpty(), remembered = book.find(ip, null)?.details)
            var after = change(before)
            if (foundBy != null) after = after.copy(foundBy = after.foundBy + foundBy)
            if (after.mac != before.mac) after = after.copy(vendor = after.mac?.let { vendors.lookup(it) }, remembered = book.find(ip, after.mac)?.details)
            if (after.product == null && after != before) after = after.copy(product = after.identityTexts().firstNotNullOfOrNull { models.find(it) })
            if (after == before && devices.containsKey(ip)) return
            devices[ip] = DeviceClassifier.classify(after)
        }
        publish()
    }

    @Volatile
    private var furthest = 0f

    /** Stages overlap, and a bar that moves back looks broken. */
    private fun onProgress(progress: LanProgress) {
        furthest = maxOf(furthest, progress.fraction)
        report(progress.copy(fraction = furthest))
    }

    @Volatile
    private var publishedAt = 0L

    private fun publish(force: Boolean = false) {
        val now = System.nanoTime()
        if (!force && now - publishedAt < 150_000_000) return
        publishedAt = now
        onDevices(everybody())
    }

    private val wifi: WifiPoint? = target.wifi?.let { point -> point.copy(vendor = point.vendor.ifEmpty { (vendors.lookup(point.bssid) ?: RouterSurroundings.registered(point.bssid)?.let(vendors::lookup)).orEmpty() }) }

    private fun everybody(): List<LanDevice> = RouterSurroundings.arrange(devices.values.sortedWith(compareBy(Ip.comparator) { it.ip }), wifi)

    private fun setMac(ip: String, mac: String?) {
        val clean = mac?.let { Mac.normalize(it) }?.takeIf { Mac.isUsable(it) && Ip.parseV4(ip)?.let { value -> value in target } == true } ?: return
        update(ip) { it.copy(mac = clean) }
    }

    /** An old table entry may belong to a device that has left, so on its own it proves nothing. */
    private fun readNeighbours() {
        val neighbours = link.neighbours().filter { Mac.isUsable(it.mac) }
        for (neighbour in neighbours) {
            val value = Ip.parseV4(neighbour.ip) ?: continue
            if (value !in target) continue
            if (neighbour.confirmed || devices.containsKey(neighbour.ip)) {
                update(neighbour.ip, "ARP".takeIf { neighbour.confirmed })
                setMac(neighbour.ip, neighbour.mac)
            }
        }
        val byMac = neighbours.filter { it.ip.contains(':') }.groupBy({ Mac.normalize(it.mac) }, { it.ip })
        for (device in devices.values.toList()) byMac[device.mac ?: continue]?.let { addIpv6(device.ip, it) }
    }

    private fun addIpv6(ip: String, addresses: Collection<String>) {
        val clean = addresses.map { it.substringBefore('%') }.filter { AddressRanges.scopeOf(it) in listOf(AddressScope.PUBLIC, AddressScope.UNIQUE_LOCAL, AddressScope.LINK_LOCAL) }
        if (clean.isNotEmpty()) update(ip) { it.copy(ipv6 = (it.ipv6 + clean).distinct().sortedBy { address -> address.startsWith("fe80") }) }
    }

    /** Safe to call from any thread. The work never runs on the caller's: Android refuses network calls on its main thread. */
    suspend fun run(): List<LanDevice> = withContext(Dispatchers.IO) {
        val hosts = (target.subnet.hosts() + target.more.keys.asSequence().mapNotNull(Ip::parseV4)).distinct().toList()
        val self = target.self
        update(target.selfIp, "This device") { it.copy(apiName = self.name, apiMaker = self.maker, apiModel = self.modelCode, apiOs = self.os, product = models.lookup(self.modelCode), ipv6 = self.ipv6) }
        setMac(target.selfIp, self.mac)
        onProgress(LanProgress("Looking for devices", 0.02f))
        if (target.isShared) {
            sweep(hosts)
            onProgress(LanProgress("Looking up their names", 0.7f))
            identifyNew(identified).joinAll()
            publish(force = true)
            onProgress(LanProgress("Done", 1f))
            return@withContext everybody()
        }

        val listening = if (aggressive) 9000L else 6000L
        val alive = { isActive }
        val announcements = mutableListOf(
            launch(io) {
                Mdns.browse(listening, binder, alive) { result ->
                    for ((ip, services) in result.services.groupBy { it.address }) update(ip, "mDNS") { it.copy(services = services) }
                    for ((ip, name) in result.hostNames) update(ip, "mDNS") { it.copy(mdnsName = name) }
                    for ((ip, mac) in result.macs) if (devices[ip]?.mac == null) setMac(ip, mac)
                    for ((ip, addresses) in result.ipv6) if (devices.containsKey(ip)) addIpv6(ip, addresses)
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
        announcements += launch(io) {
            val everyone = if (hosts.size <= 1024) hosts else devices.keys.mapNotNull { Ip.parseV4(it) }
            SmartHome.discover(listOf(InetAddress.getByName("255.255.255.255"), Ip.toInet(target.subnet.broadcast)), everyone.map(Ip::toInet), listening - 1000, binder) { found ->
                update(found.address, found.brand) { device -> device.copy(smart = device.smart?.plus(found) ?: found) }
                if (devices[found.address]?.mac == null) setMac(found.address, found.mac)
            }
        }
        announcements += launch(io) {
            link.greetIpv6(1500)
            readNeighbours()
        }
        announcements += launch(io) {
            val likely = devices.values.filter { it.isGateway || it.vendor.orEmpty().startsWith("Ubiquiti") }.map { it.ip }
            val addresses = (likely + Ip.format(target.subnet.broadcast)).mapNotNull(Ip::parseV4).map(Ip::toInet) + InetAddress.getByName("255.255.255.255")
            Ubiquiti.discover(addresses, 3000, binder, isActive = alive) { found ->
                update(found.address, "Ubiquiti discovery") { it.copy(ubiquiti = found) }
                if (devices[found.address]?.mac == null) setMac(found.address, found.mac)
            }
        }
        onProgress(LanProgress("Asking devices for their names", if (aggressive) 0.2f else 0.4f))
        identifyNew(identified).joinAll()

        if (aggressive) {
            target.gateway?.let { gateway ->
                launch(io) {
                    for ((ip, mac) in Snmp.arpTable(gateway, binder = binder)) {
                        if (Ip.parseV4(ip)?.let { it in target } == true) {
                            update(ip, "Router's ARP table")
                            setMac(ip, mac)
                        }
                    }
                }.join()
            }
        }
        // Only switches that somebody has set up to be managed answer this.
        if (aggressive) announcements += launch(io) {
            for (device in devices.values.filter { it.snmp != null }) Snmp.poweredPorts(device.ip, binder = binder).takeIf { it.isNotEmpty() }?.let { ports -> update(device.ip) { it.copy(powered = ports) } }
        }
        probePorts(if (aggressive) 0.25f else 0.45f, 0.9f)

        onProgress(LanProgress("Waiting for slow devices", 0.92f))
        announcements.joinAll()
        readNeighbours()
        // mDNS and SSDP turn up sleeping devices that never answered the sweep.
        identifyNew(identified).joinAll()
        probePorts(0.93f, 0.97f)
        verifyAnnounced()
        askAirPlay()
        synchronized(devices) { devices.replaceAll { _, device -> device.scanned(checkedPorts) } }
        publish(force = true)
        onProgress(LanProgress("Done", 1f))
        everybody()
    }

    private val identified: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val probed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The ports that every device was asked about. */
    val checkedPorts: Set<Int> get() = if (target.isShared) emptySet() else PortCatalog.fingerprint.toSet()

    private suspend fun sweep(hosts: List<Int>) = coroutineScope {
        val passes = if (aggressive) 3 else 2
        for (pass in 1..passes) {
            val missing = hosts.filter { devices[Ip.format(it)]?.rttMs == null }
            // Any datagram makes the kernel resolve the address, which shows devices that ignore every ping.
            if (!target.isShared) launch(io) { nudge(missing) }
            link.sweep(missing, if (aggressive) 1200 else 900) { address, rtt, ttl ->
                update(Ip.format(address), "Ping") { it.copy(rttMs = minOf(rtt, it.rttMs ?: rtt), ttl = ttl ?: it.ttl) }
            }
            readNeighbours()
            onProgress(LanProgress("Looking for devices", 0.02f + 0.2f * pass / passes))
        }
        if (target.isShared) return@coroutineScope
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
        // The kernel needs a moment to hear back about addresses it already knew.
        delay(300)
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

    private suspend fun nameOf(ip: String): String? = reverseName(ip, target, binder)

    private fun kotlinx.coroutines.CoroutineScope.identifyNew(done: MutableSet<String>): List<Job> =
        devices.keys.filter { done.add(it) }.flatMap { ip ->
            buildList {
                add(launch(io) { nameOf(ip)?.let { name -> update(ip) { it.copy(dnsName = name) } } })
                if (target.isShared) return@buildList
                add(launch(io) {
                    NetBios.query(ip, binder = binder)?.let { found ->
                        update(ip, "NetBIOS") { it.copy(netbios = found) }
                        if (devices[ip]?.mac == null) setMac(ip, found.mac)
                    }
                })
                add(launch(io) { Mdns.reverse(ip, binder = binder)?.let { name -> update(ip, "mDNS") { it.copy(mdnsName = name) } } })
                add(launch(io) { Smb.probe(ip, timeoutMs = 1500, binder = binder)?.let { info -> update(ip, "SMB") { it.copy(smb = info) } } })
                if (aggressive) {
                    add(launch(io) { Snmp.system(ip, binder = binder)?.let { info -> update(ip, "SNMP") { it.copy(snmp = info) } } })
                }
            }
        }

    /**
     * Checks the most telling ports of every device. Aggressive scans go on to ports 1 to 10,000 and the well-known
     * ones above, except on smart home devices, which are too small to take it.
     */
    private suspend fun probePorts(from: Float, to: Float) = coroutineScope {
        val hosts = devices.keys.filter { probed.add(it) }.mapNotNull { Ip.parseV4(it) }.map(Ip::toInet)
        if (hosts.isEmpty()) return@coroutineScope
        val answers = ConcurrentHashMap<String, IntArray>()
        fun progress(stage: String, share: Float) = onProgress(LanProgress(stage, from + (to - from) * share.coerceIn(0f, 1f)))

        suspend fun check(addresses: List<InetAddress>, ports: IntArray, stage: String, start: Float, end: Float, retries: Int = 0, timeoutMs: Int = if (aggressive) 1200 else 700, givesUp: Boolean = true) {
            if (addresses.isEmpty() || ports.isEmpty()) return
            val total = addresses.size.toLong() * ports.size
            var finished = 0L
            PortScanner.multi(
                addresses, ports, connections = if (aggressive) 400 else 256, timeoutMs = timeoutMs, retries = retries, binder = binder,
                isDone = { address -> givesUp && answers[address.hostAddress.orEmpty()]?.let { it[1] > 400 && it[1] > it[0] } == true },
            ) { result ->
                val tally = answers.getOrPut(result.host) { IntArray(2) }
                tally[if (result.state == PortState.FILTERED) 1 else 0]++
                if (++finished % 64 == 0L) progress(stage, start + (end - start) * finished / total)
                if (result.state == PortState.OPEN) update(result.host) { device -> if (device.ports.any { it.port == result.port }) device else device.copy(ports = (device.ports + result).sortedBy { it.port }) }
            }
        }

        check(hosts, PortCatalog.fingerprint, "Checking ports on ${count(hosts.size)}", 0f, if (aggressive) 0.15f else 0.5f, retries = if (aggressive) 1 else 0)
        if (aggressive) {
            val known = PortCatalog.fingerprint.toSet()
            fun upTo(port: Int) = ((1..port).toSet() + PortCatalog.common.toSet() - known).sorted().toIntArray()
            val (small, sturdy) = hosts.partition { devices[it.hostAddress.orEmpty()]?.smart != null }
            val (frank, silent) = sturdy.partition { host -> answers[host.hostAddress.orEmpty()]?.let { it[0] >= it[1] } == true }
            check(small, upTo(0), "Checking well-known ports", 0.15f, 0.2f)
            val wide = upTo((120_000 / maxOf(1, frank.size)).coerceIn(1024, 10_000))
            check(frank, wide, "Checking ${"%,d".format(wide.size)} ports on ${count(frank.size)}", 0.2f, 0.5f)
            // A firewall that drops probes makes each port cost the whole timeout, so these share about a minute.
            val hidden = upTo((50_000 / maxOf(1, silent.size)).coerceIn(256, 10_000))
            check(silent, hidden, "Checking ${"%,d".format(hidden.size)} ports behind ${if (silent.size == 1) "a firewall" else "${silent.size} firewalls"}", 0.5f, 0.8f, timeoutMs = 500, givesUp = false)
        }
        detect(hosts.mapNotNull { devices[it.hostAddress.orEmpty()] }) { progress("Identifying services", (if (aggressive) 0.8f else 0.5f) + (if (aggressive) 0.2f else 0.5f) * it) }
        hosts.mapNotNull { devices[it.hostAddress.orEmpty()] }.map { device -> launch(io) { askInfoPage(device) } }.joinAll()
    }

    private fun count(devices: Int) = if (devices == 1) "1 device" else "$devices devices"

    private suspend fun detect(targets: List<LanDevice>, onShare: (Float) -> Unit) = coroutineScope {
        val open = targets.flatMap { device -> device.ports.filter { it.service == null }.map { device.ip to it } }
        val done = AtomicInteger()
        open.map { (ip, result) ->
            launch(io) {
                ServiceDetector.detect(ip, result.port, if (aggressive) 2000 else 1500, binder)?.let { service ->
                    update(ip) { device -> device.copy(ports = device.ports.map { if (it.port == result.port) it.copy(service = service) else it }) }
                }
                onShare(done.incrementAndGet().toFloat() / open.size)
            }
        }.joinAll()
    }

    /** Announced services sit on any port, so those are checked one by one. */
    private suspend fun verifyAnnounced() = coroutineScope {
        val targets = devices.values.mapNotNull { device ->
            val ports = device.services.filter { it.port > 0 && !it.isUdp }.map { it.port }.toSet() - device.ports.map { it.port }.toSet()
            Ip.parseV4(device.ip)?.takeIf { ports.isNotEmpty() }?.let { Ip.toInet(it) to ports.toIntArray() }
        }
        targets.map { (address, ports) ->
            launch(io) {
                val missing = ports.toMutableSet()
                // Small servers take one visitor at a time and may be between two of them.
                repeat(2) { attempt ->
                    if (missing.isEmpty()) return@launch
                    if (attempt > 0) delay(1000)
                    PortScanner.tcp(address, missing.toIntArray(), connections = 16, timeoutMs = 1500, binder = binder) { result ->
                        if (result.state == PortState.OPEN) {
                            missing -= result.port
                            update(result.host) { it.copy(ports = (it.ports + result).sortedBy { port -> port.port }) }
                        }
                    }
                }
            }
        }.joinAll()
        detect(targets.mapNotNull { devices[it.first.hostAddress.orEmpty()] }) {}
    }

    /** Asks whoever takes AirPlay for its name and model. Some only answer their owner, and that is respected. */
    private suspend fun askAirPlay() = coroutineScope {
        devices.values.filter { it.airplay == null }.mapNotNull { device ->
            val port = device.services.firstOrNull { it.typeName == "airplay" && it.port > 0 }?.port ?: device.ports.firstOrNull { it.service?.product.orEmpty().startsWith("AirTunes") }?.port ?: return@mapNotNull null
            launch(io) {
                AirPlay.info(device.ip, port, binder = binder)?.let { info ->
                    update(device.ip) { it.copy(airplay = info) }
                    if (devices[device.ip]?.mac == null) setMac(device.ip, info.mac)
                }
            }
        }.joinAll()
    }

    /** Several product families describe themselves on a local page that needs no login. */
    private fun askInfoPage(device: LanDevice) {
        val open = device.ports.map { it.port }.toSet()
        fun json(port: Int, path: String): JSONObject? = runCatching { JSONObject(HttpProbe.fetch(device.ip, port, false, path, 2000, binder).body) }.getOrNull()
        fun apply(name: String, model: String, mac: String, maker: String = "", os: String = "") {
            if (name.isEmpty() && model.isEmpty() && mac.isEmpty()) return
            update(device.ip) { it.copy(apiName = name.ifEmpty { it.apiName }, apiModel = model.ifEmpty { it.apiModel }, apiMaker = maker.ifEmpty { it.apiMaker }, apiOs = os.ifEmpty { it.apiOs }) }
            if (devices[device.ip]?.mac == null) setMac(device.ip, mac)
        }
        if (8008 in open) {
            json(8008, "/setup/eureka_info?params=name,device_info")?.let { info ->
                val details = info.optJSONObject("device_info")
                apply(info.optString("name"), details?.optString("model_name").orEmpty(), details?.optString("mac_address").orEmpty(), details?.optString("manufacturer").orEmpty())
            }
        }
        if (8001 in open) {
            json(8001, "/api/v2/")?.optJSONObject("device")?.let { apply(it.optString("name"), it.optString("modelName"), it.optString("wifiMac"), "Samsung", it.optString("OS")) }
        }
        if (8060 in open) {
            runCatching { HttpProbe.fetch(device.ip, 8060, false, "/query/device-info", 2000, binder).body }.getOrNull()?.let { xml ->
                fun tag(name: String) = Regex("<$name>(.*?)</$name>").find(xml)?.groupValues?.get(1)?.let(::unescapeXml).orEmpty()
                apply(tag("user-device-name").ifEmpty { tag("friendly-device-name") }, tag("model-name"), tag("wifi-mac"), tag("vendor-name"), "Roku OS ${tag("software-version")}".trim())
            }
        }
        if (80 in open && device.services.any { it.typeName == "wled" }) {
            json(80, "/json/info")?.let { apply(it.optString("name"), "WLED ${it.optString("ver")}".trim(), it.optString("mac")) }
        }
        if (80 in open && (device.vendor.orEmpty().contains("Philips Lighting") || device.vendor.orEmpty().contains("Signify"))) {
            json(80, "/api/config")?.let { apply(it.optString("name"), it.optString("modelid"), it.optString("mac")) }
        }
        if (80 in open && (device.vendor.orEmpty().contains("Espressif") || device.mdnsName.startsWith("shelly", ignoreCase = true))) {
            json(80, "/shelly")?.let { apply(it.optString("name").takeIf { name -> name != "null" }.orEmpty(), "Shelly ${it.optString("model").ifEmpty { it.optString("type") }}".trim(), it.optString("mac")) }
        }
    }
}
