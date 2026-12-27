package io.github.tamilselvanmsr.networktools.ui.screens

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.capture.hexRow
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconPart
import io.github.tamilselvanmsr.networktools.core.wifi.WifiGroup
import io.github.tamilselvanmsr.networktools.core.wifi.WifiNetwork
import io.github.tamilselvanmsr.networktools.core.wifi.WifiSpeed
import io.github.tamilselvanmsr.networktools.platform.Connection
import io.github.tamilselvanmsr.networktools.platform.InterfaceKind
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.AddressFact
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Fact
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.Line
import io.github.tamilselvanmsr.networktools.ui.components.LineChart
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Meter
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.Section
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Segments
import io.github.tamilselvanmsr.networktools.ui.components.SignalBars
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.breakable
import io.github.tamilselvanmsr.networktools.ui.components.channelText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.metersText
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.components.wifiLevel
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme

/** The devices on a connection, as far as the local network is looking at that one. Null if it looks at another. */
fun LanModel.devicesOn(link: Connection): List<LanEntry>? = if (chosen?.let { !it.isCustom && it.interfaceName == link.interfaceName } == true) entries else null

/** Turns the local network to a connection. */
fun LanModel.lookAt(link: Connection) {
    options.firstOrNull { !it.isCustom && it.interfaceName == link.interfaceName && it.kind != InterfaceKind.PROVIDER }?.let(::choose)
}

private fun name(network: WifiNetwork) = network.ssid.ifEmpty { "Hidden network" }

/** Put behind the address of an access point, it opens the page at the devices. */
const val DEVICES_PAGE = "devices"

private enum class PointView(val label: String) { OVERVIEW("Overview"), DEVICES("Devices"), CONTENT("Content") }

/**
 * One access point: how strong it is, who is on it, and every part of what it announces.
 *
 * @param argument its address, with [DEVICES_PAGE] behind it to begin there
 */
@Composable
fun AccessPointScreen(argument: String, onBack: () -> Unit, open: Open, lan: LanModel, model: WifiModel = viewModel()) {
    val context = LocalContext.current
    WifiWatch(model)
    val bssid = argument.substringBefore(' ')
    var view by rememberSaveable { mutableStateOf(if (argument.endsWith(DEVICES_PAGE)) PointView.DEVICES else PointView.OVERVIEW) }
    val network = model.find(bssid)
    if (network == null) {
        ToolScreen(bssid, onBack) { item { EmptyState(Icons.Rounded.Wifi, "Not in reach", "This access point has not been heard since the app started. It comes back as soon as the scanner hears it.") } }
        return
    }
    val details = network.details
    val parts = remember(network.elements) { model.contentOf(network) }
    var opened by rememberSaveable(stateSaver = listSaver({ it.toList() }, { it.toSet() })) { mutableStateOf(emptySet<Int>()) }
    val link = model.connections.firstOrNull { it.wifi?.bssid == bssid }
    val all = model.snapshot?.networks.orEmpty()
    ToolScreen(name(network), onBack, actions = { IconButton(onClick = { context.shareText("Wi-Fi network", model.report(network)) }) { Icon(Icons.Rounded.Share, contentDescription = "Share everything about it") } }) {
        // Who is on a network can only be seen from inside.
        val views = PointView.entries.filter { it != PointView.DEVICES || link != null }
        val shown = view.takeIf { it in views } ?: PointView.OVERVIEW
        item(key = "top") { TopPanel(network, hasChart = shown == PointView.OVERVIEW) }
        item(key = "views") { Segments(views, shown, { view = it }) { it.label } }
        if (shown == PointView.DEVICES && link != null) devices(link, lan, open)
        if (shown == PointView.CONTENT) content(parts, opened) { index -> opened = if (index in opened) opened - index else opened + index }
        if (shown != PointView.OVERVIEW) return@ToolScreen
        if (link != null) item(key = "link") { LinkSection(link, open) }
        details.channelUse?.let { use ->
            item(key = "use") {
                Panel {
                    Text("Channel is busy $use% of the time", style = MaterialTheme.typography.titleSmall)
                    Meter(use / 100f, if (use > 70) AppTheme.signals.critical else if (use > 40) AppTheme.signals.warning else AppTheme.signals.series1, Modifier.padding(top = 10.dp))
                }
            }
        }
        item(key = "point") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FactPanel(
                    "Access point", fact("BSSID", network.bssid, true), fact("Maker", network.vendor), fact("Model", listOf(details.wpsManufacturer, details.wpsModel).filter { it.isNotEmpty() }.joinToString(" ")), fact("Name", details.wpsDevice),
                    fact("AP name", details.apName), fact("Connected devices", details.stations?.toString()), fact("Chipset hints", details.vendorElements.joinToString()), fact("Country", details.country),
                )
                if (link == null && details.stations != null) Text("Which devices those are can only be seen by somebody who is on this network, too.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(key = "radio") {
            FactPanel(
                "Radio", fact("Signal", "${network.rssi} dBm"), fact("Distance", "About ${metersText(network.distanceMeters)} in the open"), fact("Channel", channelText(network)), fact("Band", network.band?.label), fact("Frequency", "${network.frequency} MHz"),
                fact("Standard", network.generation), fact("Fastest possible", WifiSpeed.fastest(network.generation, network.widthMhz, details.spatialStreams)?.let { "%,d Mbps".format(it) }), fact("Antenna streams", details.spatialStreams.takeIf { it > 0 }?.toString()),
                fact("Multi-link", if (details.multiLink) "Yes" else null), fact("Roaming", details.roaming.joinToString()),
            )
        }
        item(key = "security") {
            FactPanel(
                "Security", fact("Type", network.security.label), fact("Encryption", details.ciphers.joinToString()), fact("Sign-in", details.keyManagement.joinToString()), fact("Protected management", details.managementFrameProtection),
                fact("WPS", if (details.wpsEnabled) (if (details.wpsLocked) "On, locked" else "On. Turn it off if you do not use it: its PIN can be guessed") else null), fact("Passpoint", if (details.hotspot2) "Yes" else null), fact("Flags", network.capabilities, true),
            )
        }
        others("sibling", "On the same router", all.filter { WifiGroup.isSameRouter(it.bssid, bssid) }, open)
        others("twin", "More with this name", all.filter { it.bssid != bssid && it.ssid.isNotEmpty() && it.ssid == network.ssid && !WifiGroup.isSameRouter(it.bssid, bssid) }, open)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopPanel(network: WifiNetwork, hasChart: Boolean) = Panel {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        SignalBars(wifiLevel(network.rssi), "Signal ${network.rssi} dBm")
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name(network), style = MaterialTheme.typography.titleLarge)
            network.vendor?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text("${network.rssi} dBm", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
    }
    NetworkTags(network, Modifier.padding(top = 10.dp))
    if (hasChart && network.history.size > 1) {
        LineChart(
            listOf(Line("Signal", network.history.map { it.toDouble() }, AppTheme.signals.series1)), { "%.0f".format(it) }, "Signal strength over the last ${network.history.size} scans", Modifier.padding(top = 12.dp), height = 110.dp, fromZero = false,
            pointLabel = { "dBm, scan ${it + 1}" },
        )
    }
}

/** What this phone has agreed with the access point. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LinkSection(link: Connection, open: Open) = Section("Your connection") {
    Fact("Link speed", link.wifi?.let { "↓ ${it.downMbps}  ↑ ${it.upMbps} Mbps" })
    AddressFact("IPv4", link.ipv4, link.subnet)
    link.ipv6.firstOrNull()?.let { AddressFact("IPv6", it.substringBefore('/')) }
    AddressFact("Gateway", link.gateway, link.subnet)
    link.dns.take(3).forEachIndexed { index, address -> AddressFact(if (index == 0) "DNS" else "", address, link.subnet) }
    FlowRow(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { open(Tool.INFO, "") }, shape = MaterialTheme.shapes.medium) { Text("Connection info") }
        OutlinedButton(onClick = { open(Tool.SPEED, "") }, shape = MaterialTheme.shapes.medium) { Text("Speed test") }
    }
}

private fun LazyListScope.devices(link: Connection, lan: LanModel, open: Open) {
    val devices = lan.devicesOn(link)
    if (devices == null) {
        item(key = "devices") { Notice("The devices on it are hidden, because the local network is looking at another network at the moment.", action = "Show the devices") { lan.lookAt(link) } }
        return
    }
    val online = devices.filter { it.online }
    item(key = "devices") { SectionTitle(if (online.isEmpty()) "Looking for devices…" else "${count(online.size, "device")} on it", trailing = (devices.size - online.size).let { if (it > 0) "$it offline" else "" }) }
    itemsIndexed(online, key = uniqueKeys(online) { entry -> "device ${entry.key}" }) { index, entry -> ListRow(index == 0, false) { DeviceRow(entry, link.subnet, null) { open(Tool.DEVICE, entry.device.ip) } } }
    if (online.isNotEmpty()) item(key = "all devices") {
        ListRow(first = false, last = true) { LinkRow("Open the local network", "Scan for services, and see who was here before") { open(Tool.LAN, "") } }
    }
}

private fun LazyListScope.others(kind: String, title: String, networks: List<WifiNetwork>, open: Open) {
    if (networks.isEmpty()) return
    item(key = kind) { SectionTitle(title) }
    itemsIndexed(networks, key = uniqueKeys(networks) { other -> "$kind ${other.bssid}" }) { index, other -> ListRow(index == 0, index == networks.lastIndex) { NetworkRow(other) { open(Tool.ACCESS_POINT, other.bssid) } } }
}

private fun LazyListScope.content(parts: List<BeaconPart>, opened: Set<Int>, onToggle: (Int) -> Unit) {
    if (parts.isEmpty()) {
        item(key = "content") { Notice(if (Build.VERSION.SDK_INT < 30) "What an access point announces in full can be read from Android 11 on." else "Android passes on nothing more about this access point.") }
        return
    }
    item(key = "content") { SectionTitle("Everything it announces", trailing = "${count(parts.size, "part")}, ${count(parts.sumOf { it.element.bytes.size }, "byte")}") }
    itemsIndexed(parts, key = { index, _ -> "part $index" }) { index, part -> ListRow(index == 0, index == parts.lastIndex) { PartRow(part, index in opened) { onToggle(index) } } }
}

/** One part of a beacon. Opening it shows every value, and the bytes they were read from. */
@Composable
private fun PartRow(part: BeaconPart, isOpen: Boolean, onToggle: () -> Unit) {
    val bytes = part.element.bytes
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (isOpen) "Close" else "Open", onClick = onToggle).padding(horizontal = 16.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(part.title, style = MaterialTheme.typography.titleSmall)
                if (!isOpen && part.summary.isNotEmpty()) Text(part.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(count(bytes.size, "byte"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (isOpen) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            for ((label, value) in part.facts) Fact(label, value.breakable(), pictured = false)
            Fact("Element", part.element.run { if (id == 255) "$id, extension $extension" else "$id" }, pictured = false)
            if (bytes.isNotEmpty()) SelectionContainer(Modifier.padding(top = 6.dp)) {
                Text((0..(bytes.size - 1) / 8).joinToString("\n") { row -> bytes.hexRow(row, 8).let { (position, hex, text) -> "$position  $hex  $text" } }, style = AppTheme.mono.copy(fontSize = 11.sp, lineHeight = 16.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
