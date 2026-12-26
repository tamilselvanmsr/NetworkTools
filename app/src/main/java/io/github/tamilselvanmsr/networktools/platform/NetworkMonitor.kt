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
import io.github.tamilselvanmsr.networktools.core.lan.LanTarget
import io.github.tamilselvanmsr.networktools.core.lan.SelfInfo
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.wifi.WifiChannel
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Socket
import kotlinx.coroutines.channels.awaitClose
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

/** A network that can be scanned: one that this phone is on, or one that somebody typed in. */
data class LanOption(val subnet: Subnet, val title: String, val interfaceName: String, val kind: InterfaceKind, val isCustom: Boolean = false) {
    val id: String get() = if (isCustom) "$subnet" else interfaceName
}

/** A local network and the way to pin sockets to it. */
class Lan(val target: LanTarget, val network: Network?, val interfaceName: String, val isCustom: Boolean = false) {
    val link = AndroidLinkLayer(network, interfaceName)
    val binder = AndroidBinder(network)

    operator fun contains(address: String): Boolean = Ip.parseV4(address)?.let { it in target.subnet } == true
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
        fun push() {
            trySend(connections())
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
        connectivity.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), callback)
        connectivity.registerDefaultNetworkCallback(switches)
        awaitClose {
            connectivity.unregisterNetworkCallback(callback)
            connectivity.unregisterNetworkCallback(switches)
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

    /** Every network that a scan could cover, the one chosen by default first. */
    fun lanOptions(): List<LanOption> {
        val found = LinkedHashMap<String, LanOption>()
        fun add(option: LanOption) {
            if (option.subnet.prefix in 1..30) found.putIfAbsent(option.id, option)
        }
        val networks = (listOfNotNull(lanNetwork()) + allNetworks()).distinct().mapNotNull { network -> describe(network).takeIf { it.kind in scannable && it.ipv4 != OWN_TUNNEL } }
        for (link in networks) link.subnet?.let { add(LanOption(it, link.title.ifEmpty { link.kind.label }, link.interfaceName, if (link.kind == LinkKind.VPN) InterfaceKind.VPN else InterfaceKind.of(link.interfaceName))) }
        for ((item, subnet) in ownNetworks()) {
            // A Wi-Fi interface without a network to be on is the phone's own hotspot.
            val kind = InterfaceKind.of(item.name).let { if (it == InterfaceKind.WIFI) InterfaceKind.HOTSPOT else it }
            add(LanOption(subnet, kind.label, item.name, kind))
        }
        return found.values.toList() + store.networks().map { (subnet, name) -> LanOption(subnet, name.ifEmpty { "Added by you" }, "", InterfaceKind.OTHER, isCustom = true) }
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
            if (link.interfaceName == option.interfaceName && link.kind != LinkKind.NONE) return Lan(LanTarget(link.subnet ?: continue, link.ipv4, link.gateway.ifEmpty { null }, link.dns, self(link.ipv6, link.mac)), network, link.interfaceName)
        }
        return ownNetworks().firstOrNull { it.first.name == option.interfaceName }?.let { (item, subnet) -> ownLan(item, subnet) } ?: main
    }

    /** What a LAN scan covers by default: the Wi-Fi or Ethernet network, or this phone's own hotspot. */
    fun lanTarget(): Lan? {
        val network = lanNetwork()
        network?.let(::describe)?.let { link ->
            link.subnet?.let { return Lan(LanTarget(it, link.ipv4, link.gateway.ifEmpty { null }, link.dns, self(link.ipv6, link.mac)), network, link.interfaceName) }
        }
        return ownNetworks().firstOrNull()?.let { (item, subnet) -> ownLan(item, subnet) }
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

    private fun describe(network: Network): Connection {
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
        private val scannable = setOf(LinkKind.WIFI, LinkKind.ETHERNET, LinkKind.VPN)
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
