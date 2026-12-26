package io.github.tamilselvanmsr.networktools.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.VpnKey
import io.github.tamilselvanmsr.networktools.core.net.NatKind
import io.github.tamilselvanmsr.networktools.platform.Connection
import io.github.tamilselvanmsr.networktools.platform.LinkKind
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.OverviewModel
import io.github.tamilselvanmsr.networktools.ui.Pulse
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.PathLink
import io.github.tamilselvanmsr.networktools.ui.components.PathNode
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.count

class InternetPath(val nodes: List<PathNode>, val links: List<PathLink>)

private fun Pulse.toLink(detail: String = ""): PathLink = PathLink(rttMs, if (isDown) PathLink.State.DOWN else if (rttMs == null) PathLink.State.WAITING else PathLink.State.UP, detail, beat)

val NatKind.isShared: Boolean get() = this == NatKind.CGNAT || this == NatKind.MOBILE || this == NatKind.DOUBLE

/** Whether local devices leave through the same connection as this phone does. */
val Connection.isLocal: Boolean get() = kind == LinkKind.WIFI || kind == LinkKind.ETHERNET

/**
 * From this phone, or from [device] on the same network, to the public internet.
 */
fun internetPath(overview: OverviewModel, router: LanEntry?, open: Open, device: LanEntry? = null): InternetPath {
    val connection = overview.connection
    val nodes = mutableListOf<PathNode>()
    val links = mutableListOf<PathLink>()
    val wifi = connection.wifi
    val own = device == null || device.device.isSelf
    if (own) {
        val name = overview.monitor.phoneName
        nodes += PathNode(
            Icons.Rounded.Smartphone, overview.phoneModel, connection.ipv4.ifEmpty { connection.ipv6.firstOrNull()?.substringBefore('/').orEmpty() }, name.takeUnless { it.equals(overview.phoneModel, ignoreCase = true) }.orEmpty(),
            highlighted = true, subnet = connection.subnet.takeIf { connection.isLocal }, onClick = { open(Tool.INFO, "") }.takeIf { device == null }, actionLabel = "Connection details",
        )
        if (connection.kind == LinkKind.NONE) {
            nodes += PathNode(Icons.Rounded.CloudOff, "Not connected", detail = "Join a Wi-Fi network or turn on mobile data")
            links += PathLink(null, PathLink.State.DOWN)
            return InternetPath(nodes, links)
        }
    } else if (!device.device.isGateway) {
        nodes += PathNode(device.device.kind.icon(), device.device.name, device.device.ip, device.device.aliases.firstOrNull().orEmpty(), highlighted = true, subnet = connection.subnet)
        links += PathLink(device.device.rttMs, if (device.online) PathLink.State.UP else PathLink.State.DOWN, if (device.online) "from this phone" else "")
    }

    val radio = wifi?.let { link -> listOf(link.generation, if (link.frequency > 0) (if (link.frequency >= 5925) "6 GHz" else if (link.frequency >= 4900) "5 GHz" else "2.4 GHz") else "", if (link.downMbps > 0) "${link.downMbps} Mbps" else "").filter { it.isNotEmpty() }.joinToString(" · ") }.orEmpty()
    when (connection.kind) {
        LinkKind.WIFI, LinkKind.ETHERNET -> if (connection.gateway.isNotEmpty()) {
            val maker = router?.device?.takeIf { it.vendor != null || it.model.isNotEmpty() || it.names.isNotEmpty() }?.name.orEmpty()
            val title = wifi?.ssid?.takeIf { it.isNotEmpty() } ?: maker.ifEmpty { "Router" }
            nodes += PathNode(
                Icons.Rounded.Router, title, connection.gateway, maker.takeIf { it != title }.orEmpty(), highlighted = device?.device?.isGateway == true, subnet = connection.subnet,
                onClick = { open(Tool.DEVICE, connection.gateway) }.takeIf { router != null && device?.device?.isGateway != true }, actionLabel = "Router details",
            )
            if (own) links += overview.gateway.toLink(radio)
        }
        LinkKind.VPN -> {
            nodes += PathNode(Icons.Rounded.VpnKey, "VPN", detail = "Everything goes through the VPN first")
            if (own) links += PathLink(null, PathLink.State.WAITING)
        }
        LinkKind.MOBILE -> Unit
        else -> Unit
    }

    val hops = overview.hops
    if (hops.isNotEmpty()) {
        val first = hops.first()
        nodes += PathNode(
            if (connection.kind == LinkKind.MOBILE) Icons.Rounded.CellTower else Icons.Rounded.Hub, if (connection.kind == LinkKind.MOBILE) "Mobile network" else "Provider's network", first.address,
            if (hops.size == 1) "1 router" else "${count(hops.size, "router")} on the way. Tap to list them", hidden = hops,
        )
        links += PathLink(first.rttMs, if (first.rttMs == null) PathLink.State.WAITING else PathLink.State.UP)
    }

    val public = overview.public
    nodes += PathNode(
        Icons.Rounded.Public, public?.provider?.isp?.ifEmpty { null } ?: "Internet", public?.any.orEmpty(),
        when {
            public != null -> public.provider?.place.orEmpty()
            overview.looking -> "Finding the public address"
            overview.internet.isDown -> "No connection to the internet"
            else -> "The public address could not be found"
        },
        tags = if (overview.nat.isShared) listOf(overview.nat.label to Tone.WARNING) else emptyList(),
        onClick = public?.any?.takeIf { it.isNotEmpty() }?.let { address -> { open(Tool.WHOIS, address) } }, actionLabel = "Who owns this address",
    )
    links += overview.internet.toLink()
    return InternetPath(nodes, links)
}
