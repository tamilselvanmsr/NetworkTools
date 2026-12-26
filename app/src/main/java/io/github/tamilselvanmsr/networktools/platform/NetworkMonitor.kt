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
import io.github.tamilselvanmsr.networktools.core.lan.LanTarget
import io.github.tamilselvanmsr.networktools.core.lan.SelfInfo
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.wifi.WifiChannel
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.Socket
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

enum class LinkKind(val label: String) { WIFI("Wi-Fi"), MOBILE("Mobile data"), ETHERNET("Ethernet"), VPN("VPN"), OTHER("Other"), NONE("Not connected") }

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
) {
    val subnet: Subnet? get() = Ip.parseV4(ipv4)?.let { Subnet(it, prefix) }
}

data class InterfaceInfo(val name: String, val addresses: List<String>, val mtu: Int, val up: Boolean, val loopback: Boolean, val pointToPoint: Boolean)

/** A local network and the way to pin sockets to it. */
class Lan(val target: LanTarget, val network: Network?, interfaceName: String) {
    val link = AndroidLinkLayer(network, interfaceName)
    val binder = AndroidBinder(network)

    operator fun contains(address: String): Boolean = Ip.parseV4(address)?.let { it in target.subnet } == true
}

class NetworkMonitor(context: Context) {
    private val resolver = context.contentResolver
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)

    /** Emits whenever the active connection changes. */
    fun changes(): Flow<Connection> = callbackFlow {
        fun push() {
            trySend(active())
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = push()
            override fun onLost(network: Network) = push()
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = push()
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = push()
        }
        push()
        connectivity.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), callback)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.conflate().distinctUntilChanged()

    fun active(): Connection = connectivity.activeNetwork?.let(::describe) ?: Connection()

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

    /** What a LAN scan should cover: the Wi-Fi or Ethernet network, or this phone's own hotspot. */
    fun lanTarget(): Lan? {
        val network = lanNetwork()
        network?.let(::describe)?.let { link ->
            link.subnet?.let { return Lan(LanTarget(it, link.ipv4, link.gateway.ifEmpty { null }, link.dns, self(link.ipv6)), network, link.interfaceName) }
        }
        for (candidate in networkInterfaces()) {
            if (!candidate.isUp || candidate.isLoopback || candidate.isPointToPoint || mobileNames.any { candidate.name.startsWith(it) }) continue
            val address = candidate.interfaceAddresses.firstOrNull { it.address is Inet4Address && it.address.isSiteLocalAddress } ?: continue
            val value = Ip.fromInet(address.address) ?: continue
            val ipv6 = candidate.interfaceAddresses.filter { it.address !is Inet4Address }.map { it.address.hostAddress.orEmpty() }
            return Lan(LanTarget(Subnet(value, address.networkPrefixLength.toInt()), Ip.format(value), null, emptyList(), self(ipv6)), null, candidate.name)
        }
        return null
    }

    private fun self(ipv6: List<String>) = SelfInfo(phoneName, Build.MANUFACTURER.replaceFirstChar(Char::uppercase), Build.MODEL, "Android ${Build.VERSION.RELEASE}", ipv6.map { it.substringBefore('/').substringBefore('%') })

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
        val defaults = link.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway }.filterNot { it.isAnyLocalAddress }
        return Connection(
            kind = kind,
            interfaceName = link.interfaceName.orEmpty(),
            ipv4 = ipv4?.address?.hostAddress.orEmpty(),
            prefix = ipv4?.prefixLength ?: 0,
            ipv6 = link.linkAddresses.filter { it.address !is Inet4Address }.map { "${it.address.hostAddress.orEmpty().substringBefore('%')}/${it.prefixLength}" },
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
            wifi = if (has(NetworkCapabilities.TRANSPORT_WIFI)) wifiLink() else null,
            routes = link.routes.map { route -> route.destination.toString() + (route.gateway?.takeUnless { it.isAnyLocalAddress }?.let { " via ${it.hostAddress}" } ?: "") },
        )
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

    fun interfaces(): List<InterfaceInfo> = networkInterfaces().mapNotNull { item ->
        runCatching {
            InterfaceInfo(
                item.name, item.interfaceAddresses.map { "${it.address.hostAddress.orEmpty().substringBefore('%')}/${it.networkPrefixLength}" }, item.mtu, item.isUp, item.isLoopback, item.isPointToPoint,
            )
        }.getOrNull()
    }.filter { it.up && it.addresses.isNotEmpty() }

    private companion object {
        val mobileNames = listOf("rmnet", "ccmni", "tun", "ppp", "dummy", "v4-", "ipsec", "p2p", "pdp")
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
