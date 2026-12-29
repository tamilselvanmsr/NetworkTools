package io.github.tamilselvanmsr.networktools.platform

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.lan.LanTarget
import io.github.tamilselvanmsr.networktools.core.lan.ScanBlock
import io.github.tamilselvanmsr.networktools.core.lan.ScanPlan
import io.github.tamilselvanmsr.networktools.core.lan.SelfInfo
import io.github.tamilselvanmsr.networktools.core.lan.WifiPoint
import io.github.tamilselvanmsr.networktools.core.net.AddressRanges
import io.github.tamilselvanmsr.networktools.core.net.AddressScope
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconParser
import io.github.tamilselvanmsr.networktools.core.wifi.WifiChannel
import io.github.tamilselvanmsr.networktools.core.wifi.WifiGroup
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

enum class LinkKind(val label: String) { WIFI("Wi-Fi"), MOBILE("Mobile data"), ETHERNET("Ethernet"), VPN("VPN"), OTHER("Other"), NONE("Not connected") }

/** What an interface is for, going by the names that Android's drivers use. */
enum class InterfaceKind(val label: String, private vararg val prefixes: String) {
    LOOPBACK("This phone itself", "lo"),
    WIFI("Wi-Fi", "wlan"),
    HOTSPOT("Hotspot", "ap", "swlan", "softap"),
    WIFI_DIRECT("Wi-Fi Direct", "p2p"),
    ETHERNET("Ethernet", "eth"),
    USB("USB tethering", "rndis", "usb", "ncm"),
    BLUETOOTH("Bluetooth tethering", "bt-pan", "bnep"),
    MOBILE("Mobile data", "rmnet", "ccmni", "pdp", "ppp", "wwan", "seth", "qmapmux"),
    TRANSLATION("IPv4 over IPv6", "v4-", "clat"),
    VPN("VPN", "tun", "ipsec", "wg", "utun", "tap"),

    /** No interface of this phone, but what comes after the router. */
    PROVIDER("Provider"),
    OTHER("Other"),
    ;

    companion object {
        fun of(name: String): InterfaceKind = entries.firstOrNull { kind -> kind.prefixes.any { name.startsWith(it) } } ?: OTHER
    }
}

data class WifiLink(
    val ssid: String,
    val bssid: String,
    val rssi: Int,
    val frequency: Int,
    val downMbps: Int,
    val upMbps: Int,
    val maxDownMbps: Int,
    val generation: String,
    val security: String,
) {
    val channel: Int get() = WifiChannel.of(frequency)
}

data class Connection(
    val kind: LinkKind = LinkKind.NONE,
    val interfaceName: String = "",
    val ipv4: String = "",
    val prefix: Int = 0,
    val ipv6: List<String> = emptyList(),
    val gateway: String = "",
    val gateway6: String = "",
    val dns: List<String> = emptyList(),
    val searchDomains: String = "",
    val dhcpServer: String = "",
    val mtu: Int = 0,
    val privateDns: String = "",
    val proxy: String = "",
    val metered: Boolean = false,
    val validated: Boolean = false,
    val captivePortal: Boolean = false,
    val vpn: Boolean = false,
    val downKbps: Int = 0,
    val upKbps: Int = 0,
    val wifi: WifiLink? = null,
    val routes: List<String> = emptyList(),
    /** The phone's own address on this link, where Android gives it out. */
    val mac: String? = null,
    /** The mobile operator. */
    val operator: String = "",
    /** Whether apps use it when they do not choose a network themselves. */
    val isActive: Boolean = false,
    /** Android's number for this connection. It stays the same until the phone leaves the network. */
    val handle: Long = 0,
) {
    /** The network's own name: the Wi-Fi network or the operator. */
    val title: String get() = wifi?.ssid?.takeIf { kind == LinkKind.WIFI }.orEmpty().ifEmpty { operator }
    val subnet: Subnet? get() = Ip.parseV4(ipv4)?.let { Subnet(it, prefix) }

    /** Whether other devices can be next to this phone on it. */
    val isLocal: Boolean get() = kind == LinkKind.WIFI || kind == LinkKind.ETHERNET
}

data class InterfaceInfo(val name: String, val addresses: List<String>, val mtu: Int, val mac: String?) {
    val kind: InterfaceKind get() = InterfaceKind.of(name)
}

/** A network that can be scanned: one that this phone is on, one that it leads to, or one that somebody typed in. */
data class LanOption(val block: ScanBlock, val title: String, val interfaceName: String, val kind: InterfaceKind, val isCustom: Boolean = false, val id: String = if (isCustom) "${block.subnet}" else interfaceName) {
    val subnet: Subnet get() = block.subnet

    /** Whether the others on it are strangers. */
    val isShared: Boolean get() = kind == InterfaceKind.MOBILE || kind == InterfaceKind.PROVIDER

    /** Whether the phone is on it by cable or by Wi-Fi, so that it sees the others' MAC addresses. */
    val isNear: Boolean get() = !isCustom && !isShared && kind != InterfaceKind.VPN
    val scope: AddressScope? get() = AddressRanges.scopeOf(subnet) ?: AddressRanges.scopeOf(Ip.format(subnet.address))

    /** "192.168.1.0/24", or just the address when there is only one. */
    val range: String get() = if (subnet.prefix == 32) Ip.format(subnet.address) else "$subnet"
}

/** A network and the way to pin sockets to it. */
class Lan(val target: LanTarget, val network: Network?, val interfaceName: String, val isCustom: Boolean = false, val isNear: Boolean = !isCustom) {
    val link = AndroidLinkLayer(network, interfaceName)
    val binder = AndroidBinder(network)

    operator fun contains(address: String): Boolean = Ip.parseV4(address)?.let { it in target } == true

    /** What the list of this network's devices is kept under. The router's hardware address is the best way to tell one home network from another. */
    val place: String
        get() = when {
            isCustom -> placeOf(target.subnet)
            // Mobile networks hand out another address every time.
            target.isShared -> "$PASSING$interfaceName ${target.subnet} ${target.selfIp}"
            isNear -> target.gateway?.let { gateway -> link.neighbours().firstOrNull { it.ip == gateway }?.mac } ?: "${target.subnet}@${target.gateway.orEmpty()}"
            else -> "${target.subnet}@$interfaceName"
        }

    companion object {
        /** Begins the name of a place that nobody has to remember. */
        const val PASSING = "passing "
        fun placeOf(network: Subnet) = "added $network"
    }
}

class NetworkMonitor(context: Context, private val store: Store) {
    private val resolver = context.contentResolver
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)

    /** Goes up when somebody types in a MAC address, so that [changes] tells of it. */
    private val typed = MutableStateFlow(0)

    /** Every connection of this phone, the active one first. Emits whenever one of them changes. */
    fun changes(): Flow<List<Connection>> = callbackFlow {
        // A network may be gone again by the time Android tells of it.
        fun push() {
            attempt { connections() }?.let(::trySend)
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = push()
            override fun onLost(network: Network) = push()
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = push()
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = push()
        }
        // Says when Android moves on to another of the networks it has.
        val switches = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = push()
            override fun onLost(network: Network) = push()
        }
        launch { typed.collect { push() } }
        // Some versions of Android turn this down for no good reason. Looking every few seconds then has to do.
        val isTold = attempt {
            connectivity.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), callback)
            connectivity.registerDefaultNetworkCallback(switches)
        } != null
        if (!isTold) launch {
            while (true) {
                push()
                delay(4_000)
            }
        }
        awaitClose {
            runCatching { connectivity.unregisterNetworkCallback(callback) }
            runCatching { connectivity.unregisterNetworkCallback(switches) }
        }
    }.conflate().distinctUntilChanged()

    fun active(): Connection = connectivity.activeNetwork?.let(::describe) ?: Connection()

    fun connections(): List<Connection> {
        val active = connectivity.activeNetwork
        return (listOfNotNull(active) + allNetworks().filter { it != active }).mapNotNull { network ->
            // Phones keep further mobile connections for calls and messages, which no app can use.
            val capabilities = connectivity.getNetworkCapabilities(network)?.takeIf { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } ?: return@mapNotNull null
            describe(network).takeIf { it.kind != LinkKind.NONE && !(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && it.ipv4 == OWN_TUNNEL) }?.copy(isActive = network == active)
        }
    }

    @Suppress("DEPRECATION")
    private fun allNetworks(): List<Network> = connectivity.allNetworks.toList()

    /** The Wi-Fi or Ethernet network, even while mobile data or a VPN is the default. */
    fun lanNetwork(): Network? = allNetworks().firstOrNull { network ->
        connectivity.getNetworkCapabilities(network)?.let { capabilities ->
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        } == true
    }

    /** The network that apps use when they do not choose one. */
    fun defaultNetwork(): Network? = connectivity.activeNetwork

    /** The Wi-Fi or Ethernet connection, whichever connection the internet goes through. */
    fun lanConnection(): Connection? = lanNetwork()?.let(::describe)?.takeIf { it.subnet != null }

    /** The first routers behind each connection. */
    private val hops = ConcurrentHashMap<String, List<String>>()
    private fun pathKey(link: Connection) = "${link.interfaceName} ${link.ipv4} ${link.gateway}"
    private fun hopsOf(link: Connection) = hops[pathKey(link)].orEmpty()

    /** Follows every connection a little way towards the internet, so that [lanOptions] knows the provider's routers. */
    suspend fun findRouters() = coroutineScope {
        if (hops.size > 40) hops.clear()
        for (network in allNetworks()) launch(Dispatchers.IO) {
            val link = describe(network)
            if (link.kind == LinkKind.NONE || link.kind == LinkKind.VPN || link.ipv4.isEmpty() || hops.containsKey(pathKey(link))) return@launch
            val engine = if (Build.VERSION.SDK_INT >= 31) SocketTraceEngine(TraceMethod.ICMP, network) else if (network == connectivity.activeNetwork) traceEngine(TraceMethod.ICMP) else return@launch
            val found = attempt { firstRouters(engine) }.orEmpty().mapNotNull { it.address }
            // A network that has only just come up may have answered nothing yet.
            if (found.isNotEmpty()) hops[pathKey(link)] = found
        }
    }

    /**
     * Keeps mobile data up next to Wi-Fi for as long as this runs, if it is turned on. Otherwise Android puts it to sleep, and there would be
     * nothing to look at.
     */
    suspend fun withMobile(block: suspend () -> Unit) {
        val callback = object : ConnectivityManager.NetworkCallback() {}
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        val isAsked = runCatching { connectivity.requestNetwork(request, callback) }.isSuccess
        try {
            block()
        } finally {
            if (isAsked) runCatching { connectivity.unregisterNetworkCallback(callback) }
        }
    }

    /** Every network that a scan could cover, the one chosen by default first: those at hand, what a VPN leads to, mobile data, and what the provider has behind the router. */
    fun lanOptions(): List<LanOption> {
        val found = LinkedHashMap<String, LanOption>()
        fun add(option: LanOption) {
            if (option.subnet.prefix > 0) found.putIfAbsent(option.id, option)
        }
        val links = (listOfNotNull(lanNetwork()) + allNetworks()).distinct().mapNotNull { network ->
            // Phones keep further mobile connections for calls and messages, which no app can use.
            val isOpen = connectivity.getNetworkCapabilities(network)?.let { !it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) || it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } == true
            describe(network).takeIf { isOpen && it.kind != LinkKind.NONE && it.ipv4 != OWN_TUNNEL && it.subnet != null }
        }
        for (link in links) if (link.isLocal) add(LanOption(ScanBlock(link.subnet!!), link.title.ifEmpty { link.kind.label }, link.interfaceName, InterfaceKind.of(link.interfaceName)))
        for ((item, subnet) in ownNetworks()) {
            // A Wi-Fi interface without a network to be on is the phone's own hotspot.
            val kind = InterfaceKind.of(item.name).let { if (it == InterfaceKind.WIFI) InterfaceKind.HOTSPOT else it }
            add(LanOption(ScanBlock(subnet), kind.label, item.name, kind))
        }
        for (link in links) if (link.kind == LinkKind.VPN) ScanPlan.vpn(link.subnet!!, link.gateway, link.dns, link.routes).forEachIndexed { index, block ->
            add(if (index == 0) LanOption(block, "VPN", link.interfaceName, InterfaceKind.VPN) else LanOption(block, ScanPlan.BEHIND_VPN, link.interfaceName, InterfaceKind.VPN, id = "${link.interfaceName} ${block.subnet}"))
        }
        for (link in links) if (link.kind == LinkKind.MOBILE) add(LanOption(ScanPlan.mobile(link.subnet!!, link.gateway, link.dns, hopsOf(link)), listOf("Mobile data", link.operator).filter { it.isNotEmpty() }.joinToString(" · "), link.interfaceName, InterfaceKind.MOBILE))
        for (link in links) if (link.isLocal) ScanPlan.beyond(link.gateway, hopsOf(link))?.let { block ->
            val isCgnat = block.more.keys.any { AddressRanges.scopeOf(it) == AddressScope.CGNAT }
            add(LanOption(block, if (isCgnat) "Provider's network" else "Beyond the router", "", InterfaceKind.PROVIDER, id = "beyond ${link.interfaceName}"))
        }
        return found.values.toList() + store.networks().map { (subnet, name) -> LanOption(ScanBlock(subnet), name.ifEmpty { "Added by you" }, "", InterfaceKind.OTHER, isCustom = true) }
    }

    /** @param choice the id of a [LanOption]. Without one, or when it is gone, this is the network the phone is on. */
    fun lanTarget(choice: String?): Lan? {
        val option = choice?.let { wanted -> lanOptions().firstOrNull { it.id == wanted } } ?: return lanTarget()
        val main = lanTarget()
        if (option.isCustom) {
            // A block inside the phone's own network is a part of it, with neighbours and all.
            if (main != null && option.subnet.network in main.target.subnet && option.subnet.prefix >= main.target.subnet.prefix) return Lan(main.target.copy(subnet = option.subnet), main.network, main.interfaceName, isCustom = true)
            // A VPN usually is the way to a network that is not here. Without one, the router may know the way.
            val vpn = connectivity.activeNetwork?.takeIf { connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
            val link = vpn?.let(::describe) ?: main?.let { Connection(ipv4 = it.target.selfIp, dns = it.target.dnsServers) } ?: active()
            return Lan(LanTarget(option.subnet, link.ipv4, null, link.dns, main?.target?.self ?: SelfInfo()), vpn ?: main?.network, "", isCustom = true)
        }
        for (network in allNetworks()) {
            val link = describe(network)
            if (link.interfaceName != option.interfaceName.ifEmpty { option.id.substringAfter(' ') } || link.kind == LinkKind.NONE) continue
            return Lan(LanTarget(option.subnet, link.ipv4, link.gateway.ifEmpty { null }, link.dns, self(link.ipv6, link.mac), option.block.more, option.isShared, if (option.isNear) wifiPoint(link) else null), network, link.interfaceName, isNear = option.isNear)
        }
        return ownNetworks().firstOrNull { it.first.name == option.interfaceName }?.let { (item, subnet) -> ownLan(item, subnet) } ?: main
    }

    /** What a LAN scan covers by default: the Wi-Fi or Ethernet network, or this phone's own hotspot. */
    fun lanTarget(): Lan? {
        val network = lanNetwork()
        network?.let(::describe)?.let { link ->
            link.subnet?.let { return Lan(LanTarget(it, link.ipv4, link.gateway.ifEmpty { null }, link.dns, self(link.ipv6, link.mac), wifi = wifiPoint(link)), network, link.interfaceName) }
        }
        return ownNetworks().firstOrNull()?.let { (item, subnet) -> ownLan(item, subnet) }
    }

    /** The access point that a connection goes through, with what its last beacon says about the box. Android only tells of it where the app may know the place. */
    @SuppressLint("MissingPermission")
    private fun wifiPoint(link: Connection): WifiPoint? {
        val point = link.wifi?.takeIf { it.ssid.isNotEmpty() || it.bssid.isNotEmpty() } ?: return null
        val beacon = runCatching { wifi.scanResults.orEmpty().firstOrNull { it.BSSID.equals(point.bssid, ignoreCase = true) }?.let { BeaconParser.parse(elementsOf(it)) } }.getOrNull()
        return WifiPoint(point.ssid, point.bssid, name = beacon?.wpsDevice.orEmpty(), maker = beacon?.wpsManufacturer.orEmpty(), model = beacon?.wpsModel.orEmpty())
    }

    /** What else is on the air: strong networks of others on the same channel, and whether the own one can be heard on a faster band. Null where Android does not tell. */
    @SuppressLint("MissingPermission")
    fun rivals(link: WifiLink): Pair<Int, Boolean>? {
        val heard = runCatching { wifi.scanResults }.getOrNull().orEmpty().filter { it.frequency > 0 }
        if (heard.isEmpty() || link.frequency <= 0) return null
        fun isOwn(ssid: String?, bssid: String?) = link.ssid.isNotEmpty() && ssid == link.ssid || bssid.orEmpty().let { it.equals(link.bssid, ignoreCase = true) || WifiGroup.isSameRouter(it, link.bssid) }
        // Below 3 GHz, channels are 5 MHz apart but 20 wide, so the next ones disturb as well.
        val reach = if (link.frequency < 3000) 15 else 5
        @Suppress("DEPRECATION")
        val others = heard.count { !isOwn(it.SSID, it.BSSID) && it.level > -72 && kotlin.math.abs(it.frequency - link.frequency) <= reach }
        @Suppress("DEPRECATION")
        return others to heard.any { link.ssid.isNotEmpty() && it.SSID == link.ssid && it.frequency >= 4900 && it.level > -70 }
    }

    /** Networks that this phone makes for others: its hotspot and its tethering. */
    private fun ownNetworks(): List<Pair<NetworkInterface, Subnet>> {
        val joined = allNetworks().mapNotNull { connectivity.getLinkProperties(it)?.interfaceName }.toSet()
        return networkInterfaces().filter { runCatching { it.isUp && !it.isLoopback && !it.isPointToPoint }.getOrDefault(false) && it.name !in joined && InterfaceKind.of(it.name) !in elsewhere && !it.name.startsWith("dummy") }.mapNotNull { item ->
            val address = item.interfaceAddresses.firstOrNull { it.address is Inet4Address && it.address.isSiteLocalAddress } ?: return@mapNotNull null
            Ip.fromInet(address.address)?.let { item to Subnet(it, address.networkPrefixLength.toInt()) }
        }
    }

    private fun ownLan(item: NetworkInterface, subnet: Subnet): Lan {
        val ipv6 = item.interfaceAddresses.filter { it.address !is Inet4Address }.map { it.address.hostAddress.orEmpty() }
        return Lan(LanTarget(subnet, Ip.format(subnet.address), null, emptyList(), self(ipv6, macOf(item, ipv6))), null, item.name)
    }

    private fun self(ipv6: List<String>, mac: String?) = SelfInfo(phoneName, Build.MANUFACTURER.replaceFirstChar(Char::uppercase), Build.MODEL, "Android ${Build.VERSION.RELEASE}", ipv6.map { it.substringBefore('/').substringBefore('%') }, mac)

    /** The phone's own MAC address on an interface, as far as Android tells. When it does not, there is a small chance that an IPv6 address contains it. */
    private fun macOf(item: NetworkInterface?, ipv6: List<String>): String? =
        (runCatching { item?.hardwareAddress }.getOrNull()?.takeIf { it.size == 6 }?.let { Mac.format(it) } ?: ipv6.firstNotNullOfOrNull { text -> runCatching { InetAddress.getByName(text.substringBefore('/').substringBefore('%')).address }.getOrNull()?.let(Mac::fromEui64) })?.takeIf(Mac::isUsable)

    /** Since version 11, Android tells no app the phone's own MAC address. Its settings show it, and from there it can be typed in. */
    val hidesMac: Boolean = Build.VERSION.SDK_INT >= 30

    /** Phones make up another MAC address for every Wi-Fi network, so each network has a place of its own. */
    private fun macPlace(link: Connection) = "mac.${link.title.ifEmpty { "${link.interfaceName} ${link.subnet} ${link.gateway}" }}"

    /** Keeps the phone's own MAC address on the network behind an interface, as somebody has typed it in. */
    fun rememberMac(interfaceName: String, mac: String) {
        val network = allNetworks().firstOrNull { connectivity.getLinkProperties(it)?.interfaceName == interfaceName } ?: return
        store.setText(macPlace(describe(network)), mac)
        typed.value++
    }

    /** The name its owner gave this phone, as other devices see it over Bluetooth and Wi-Fi Direct. */
    val phoneName: String by lazy { runCatching { Settings.Global.getString(resolver, Settings.Global.DEVICE_NAME) }.getOrNull().orEmpty() }

    fun dnsServer(): String = active().dns.firstOrNull { Ip.parseV4(it) != null } ?: active().dns.firstOrNull() ?: "1.1.1.1"

    /** Nothing at all for a network that has gone away in the meantime. */
    private fun describe(network: Network): Connection = attempt { look(network) } ?: Connection()

    private fun look(network: Network): Connection {
        val link = connectivity.getLinkProperties(network) ?: return Connection()
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return Connection()
        fun has(transport: Int) = capabilities.hasTransport(transport)
        val kind = when {
            has(NetworkCapabilities.TRANSPORT_VPN) -> LinkKind.VPN
            has(NetworkCapabilities.TRANSPORT_WIFI) -> LinkKind.WIFI
            has(NetworkCapabilities.TRANSPORT_ETHERNET) -> LinkKind.ETHERNET
            has(NetworkCapabilities.TRANSPORT_CELLULAR) -> LinkKind.MOBILE
            else -> LinkKind.OTHER
        }
        val ipv4 = link.linkAddresses.firstOrNull { it.address is Inet4Address }
        val ipv6 = link.linkAddresses.filter { it.address !is Inet4Address }.map { "${it.address.hostAddress.orEmpty().substringBefore('%')}/${it.prefixLength}" }
        val defaults = link.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway }.filterNot { it.isAnyLocalAddress }
        // Phones on networks that only carry IPv6 get their IPv4 address on a second interface on top.
        val stacked = if (ipv4 == null) runCatching { NetworkInterface.getByName("v4-${link.interfaceName}") }.getOrNull()?.interfaceAddresses?.firstOrNull { it.address is Inet4Address } else null
        return Connection(
            kind = kind,
            interfaceName = link.interfaceName.orEmpty(),
            ipv4 = (ipv4?.address ?: stacked?.address)?.hostAddress.orEmpty(),
            prefix = ipv4?.prefixLength ?: stacked?.networkPrefixLength?.toInt() ?: 0,
            ipv6 = ipv6,
            gateway = defaults.firstOrNull { it is Inet4Address }?.hostAddress.orEmpty(),
            gateway6 = defaults.firstOrNull { it !is Inet4Address }?.hostAddress.orEmpty().substringBefore('%'),
            dns = link.dnsServers.mapNotNull { it.hostAddress },
            searchDomains = link.domains.orEmpty(),
            dhcpServer = if (Build.VERSION.SDK_INT >= 30) link.dhcpServerAddress?.hostAddress.orEmpty() else "",
            mtu = if (Build.VERSION.SDK_INT >= 29) link.mtu else 0,
            privateDns = if (Build.VERSION.SDK_INT >= 28 && link.isPrivateDnsActive) link.privateDnsServerName ?: "On (automatic)" else "",
            proxy = link.httpProxy?.let { "${it.host}:${it.port}" }.orEmpty(),
            metered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            captivePortal = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
            vpn = kind == LinkKind.VPN,
            downKbps = capabilities.linkDownstreamBandwidthKbps,
            upKbps = capabilities.linkUpstreamBandwidthKbps,
            wifi = if (kind == LinkKind.WIFI) wifiLink() else null,
            routes = link.routes.map { route -> route.destination.toString() + (route.gateway?.takeUnless { it.isAnyLocalAddress }?.let { " via ${it.hostAddress}" } ?: "") },
            mac = if (kind == LinkKind.WIFI || kind == LinkKind.ETHERNET) macOf(runCatching { NetworkInterface.getByName(link.interfaceName) }.getOrNull(), ipv6) else null,
            operator = if (kind == LinkKind.MOBILE) runCatching { telephony?.networkOperatorName }.getOrNull().orEmpty() else "",
            isActive = network == connectivity.activeNetwork,
            handle = network.networkHandle,
        ).let { if (it.isLocal && it.mac == null && hidesMac) it.copy(mac = store.text(macPlace(it)).ifEmpty { null }) else it }
    }

    /** The newer way of reading this needs a callback per network and says nothing more. */
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun wifiLink(): WifiLink? {
        val info: WifiInfo = runCatching { wifi.connectionInfo }.getOrNull() ?: return null
        if (info.rssi <= -127) return null
        return WifiLink(
            ssid = info.ssid.orEmpty().removeSurrounding("\"").takeUnless { it == WifiManager.UNKNOWN_SSID }.orEmpty(),
            bssid = info.bssid.orEmpty().takeUnless { it == "02:00:00:00:00:00" }.orEmpty().uppercase(),
            rssi = info.rssi,
            frequency = info.frequency,
            downMbps = if (Build.VERSION.SDK_INT >= 29) info.rxLinkSpeedMbps else info.linkSpeed,
            upMbps = if (Build.VERSION.SDK_INT >= 29) info.txLinkSpeedMbps else info.linkSpeed,
            maxDownMbps = if (Build.VERSION.SDK_INT >= 30) info.maxSupportedRxLinkSpeedMbps else 0,
            generation = if (Build.VERSION.SDK_INT >= 30) wifiGeneration(info.wifiStandard) else "",
            security = if (Build.VERSION.SDK_INT >= 31) securityName(info.currentSecurityType) else "",
        )
    }

    private fun securityName(type: Int): String = when (type) {
        WifiInfo.SECURITY_TYPE_OPEN -> "Open"
        WifiInfo.SECURITY_TYPE_WEP -> "WEP"
        WifiInfo.SECURITY_TYPE_PSK -> "WPA2 Personal"
        WifiInfo.SECURITY_TYPE_SAE -> "WPA3 Personal"
        WifiInfo.SECURITY_TYPE_OWE -> "Enhanced Open"
        WifiInfo.SECURITY_TYPE_EAP, WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE, WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE_192_BIT -> "Enterprise"
        else -> ""
    }

    private fun networkInterfaces(): List<NetworkInterface> = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull().orEmpty()

    /** The interfaces that are up and have an address, the ones to other machines first. */
    fun interfaces(): List<InterfaceInfo> = networkInterfaces().mapNotNull { item ->
        runCatching {
            val addresses = item.interfaceAddresses.map { "${it.address.hostAddress.orEmpty().substringBefore('%')}/${it.networkPrefixLength}" }
            if (item.isUp && addresses.isNotEmpty()) InterfaceInfo(item.name, addresses.sortedBy { it.contains(':') }, item.mtu, macOf(item, emptyList())) else null
        }.getOrNull()
    }.sortedWith(compareBy({ it.kind == InterfaceKind.LOOPBACK }, { it.name.startsWith("dummy") }))

    companion object {
        /** The address of the phone's end of the tunnel that the packet capture sets up. It leads nowhere else. */
        const val OWN_TUNNEL = "10.111.222.1"
        private val elsewhere = setOf(InterfaceKind.LOOPBACK, InterfaceKind.MOBILE, InterfaceKind.TRANSLATION, InterfaceKind.VPN, InterfaceKind.WIFI_DIRECT)
    }
}

fun wifiGeneration(standard: Int): String = when (standard) {
    1 -> "802.11a/b/g"
    4 -> "Wi-Fi 4"
    5 -> "Wi-Fi 5"
    6 -> "Wi-Fi 6"
    7 -> "WiGig"
    8 -> "Wi-Fi 7"
    else -> ""
}

/** Pins sockets to one Android network. */
class AndroidBinder(private val network: Network?) : NetBinder {
    override fun bind(socket: Socket) {
        runCatching { network?.bindSocket(socket) }
    }

    override fun bind(socket: DatagramSocket) {
        runCatching { network?.bindSocket(socket) }
    }
}
