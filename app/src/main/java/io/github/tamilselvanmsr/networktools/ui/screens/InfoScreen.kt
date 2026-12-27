package io.github.tamilselvanmsr.networktools.ui.screens

import android.Manifest
import android.net.TrafficStats
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.platform.Connection
import io.github.tamilselvanmsr.networktools.platform.InterfaceInfo
import io.github.tamilselvanmsr.networktools.platform.LinkKind
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.OverviewModel
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.AddressFact
import io.github.tamilselvanmsr.networktools.ui.components.AddressText
import io.github.tamilselvanmsr.networktools.ui.components.Fact
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.Hairline
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.MacFact
import io.github.tamilselvanmsr.networktools.ui.components.MacText
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.OwnMacFact
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.ScopeTag
import io.github.tamilselvanmsr.networktools.ui.components.Section
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.SubnetFact
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.bitRateText
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.copies
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.icon
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import io.github.tamilselvanmsr.networktools.ui.components.unbroken
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlinx.coroutines.launch

@Composable
fun InfoScreen(onBack: () -> Unit, open: Open, overview: OverviewModel) {
    var chosen by rememberSaveable { mutableStateOf("") }
    val connections = overview.connections
    val connection = connections.firstOrNull { it.interfaceName == chosen } ?: overview.connection
    val scope = rememberCoroutineScope()
    val permissions = rememberPermissions(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    val interfaces = remember(connections) { overview.monitor.interfaces() }
    val subnet = connection.subnet
    val refresh: () -> Unit = { scope.launch(Problems.handler) { overview.examine() } }
    ToolScreen(
        Tool.INFO.title, onBack, onRefresh = refresh, refreshing = overview.looking,
        actions = { IconButton(onClick = refresh, enabled = !overview.looking) { Icon(Icons.Rounded.Refresh, contentDescription = "Refresh") } },
    ) {
        item(key = "connections") { ConnectionsPanel(connections, connection) { chosen = it.interfaceName } }
        if (connection.kind != LinkKind.NONE) {
            item(key = "phone") {
                Section("This phone") {
                    AddressFact("IPv4", connection.ipv4, subnet)
                    OwnMacFact(connection.mac, overview.monitor.hidesMac && connection.isLocal) { overview.monitor.rememberMac(connection.interfaceName, it) }
                    connection.ipv6.forEachIndexed { index, address -> AddressFact(if (index == 0) "IPv6" else "", address.substringBefore('/')) }
                    if (connection.isActive) AddressFact("Public IPv4", overview.public?.ipv4)
                }
            }
            item(key = "network") {
                Section("Network") {
                    AddressFact("Gateway", connection.gateway, subnet)
                    SubnetFact(subnet)
                    AddressFact("IPv6 gateway", connection.gateway6)
                    connection.dns.forEachIndexed { index, address -> AddressFact(if (index == 0) "DNS" else "", address, subnet) }
                    Fact("Private DNS", connection.privateDns)
                    Fact("Search domains", connection.searchDomains)
                    AddressFact("DHCP server", connection.dhcpServer, subnet)
                    Fact("Interface", connection.interfaceName, mono = true)
                    Fact("MTU", connection.mtu.takeIf { it > 0 }?.let { "$it bytes" })
                    Fact("Billing", if (connection.metered) "Metered" else "Unmetered")
                    Fact("Proxy", connection.proxy, mono = true)
                    Fact("System estimate", if (connection.downKbps > 0) "↓ ${bitRateText(connection.downKbps * 1000.0)}".unbroken() + "  " + "↑ ${bitRateText(connection.upKbps * 1000.0)}".unbroken() else null)
                }
            }
        }
        connection.wifi?.let { wifi ->
            item(key = "wifi") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Section("Wi-Fi") {
                        Fact("Name", wifi.ssid)
                        MacFact(wifi.bssid.ifEmpty { null }, "", random = false, label = "BSSID")
                        Fact("Signal", "${wifi.rssi} dBm")
                        Fact("Channel", "${wifi.channel} (${wifi.frequency} MHz)")
                        Fact("Standard", wifi.generation)
                        Fact("Security", wifi.security)
                        Fact("Link speed", "↓ ${wifi.downMbps}  ↑ ${wifi.upMbps} Mbps")
                        Fact("Fastest possible", wifi.maxDownMbps.takeIf { it > 0 }?.let { "$it Mbps" })
                    }
                    if (!permissions.granted) Notice("Android shows the network's name only to apps with location permission.", action = if (permissions.blocked) "Open settings" else "Allow", onAction = permissions::request)
                }
            }
        }
        if (connection.isActive) item(key = "internet") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val public = overview.public
                if (public != null) {
                    val provider = public.provider
                    Section("On the internet") {
                        AddressFact("Public IPv4", public.ipv4)
                        AddressFact("Public IPv6", public.ipv6)
                        Fact("Reachable", overview.nat.label)
                        Fact("Provider", provider?.isp)
                        Fact("Organisation", provider?.organisation?.takeIf { it != provider.isp })
                        Fact("Network", provider?.asn?.let { "AS$it" }, mono = true)
                        Fact("Location", provider?.place)
                        Fact("Time zone", provider?.timezone)
                    }
                    Notice(overview.nat.summary, if (overview.nat.isShared) Tone.WARNING else Tone.INFO)
                    OutlinedButton(onClick = { open(Tool.WHOIS, public.any) }, shape = MaterialTheme.shapes.medium) { Text("Whois") }
                    if (provider != null) Text("Provider and location come from ipwho.is. The location is that of the provider's equipment, not of this phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (overview.looking) {
                    Text("Looking up the public address", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Notice("The public address could not be looked up. Check that the internet works, then refresh.", Tone.WARNING)
                }
            }
        }
        item(key = "traffic") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FactPanel(
                    "Traffic since the phone started", fact("Received", bytesText(TrafficStats.getTotalRxBytes())), fact("Sent", bytesText(TrafficStats.getTotalTxBytes())),
                    fact("Mobile received", bytesText(TrafficStats.getMobileRxBytes())), fact("Mobile sent", bytesText(TrafficStats.getMobileTxBytes())),
                )
                OutlinedButton(onClick = { open(Tool.USAGE, "") }, shape = MaterialTheme.shapes.medium) { Text("Traffic by app") }
            }
        }
        if (connection.routes.isNotEmpty()) item(key = "routes") { Section("Routes") { connection.routes.forEach { RouteLine(it) } } }
        if (interfaces.isNotEmpty()) item(key = "interfaces") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Interfaces")
                Panel(padding = PaddingValues(vertical = 6.dp)) {
                    interfaces.forEachIndexed { index, item ->
                        InterfaceRow(item, connections.firstOrNull { it.interfaceName == item.name })
                        if (index < interfaces.lastIndex) Column(Modifier.padding(start = 64.dp)) { Hairline() }
                    }
                }
            }
        }
        item(key = "device") {
            FactPanel(
                "Device", fact("Name", overview.monitor.phoneName), fact("Model", if (overview.phoneModel == Build.MODEL) Build.MODEL else "${overview.phoneModel} (${Build.MODEL})"), fact("Manufacturer", Build.MANUFACTURER.replaceFirstChar(Char::uppercase)),
                fact("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"), fact("Security patch", Build.VERSION.SECURITY_PATCH), fact("Hardware", "${Build.BOARD} (${Build.HARDWARE})"),
            )
        }
    }
}

/** What this phone is connected to. With more than one connection, tapping one shows its details below. */
@Composable
private fun ConnectionsPanel(connections: List<Connection>, shown: Connection, onShow: (Connection) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(if (connections.size > 1) "Connections" else "Active connection", trailing = if (connections.size > 1) "Tap one for its details" else "")
        Panel(padding = PaddingValues(6.dp)) {
            if (connections.isEmpty()) {
                Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Icons.Rounded.CloudOff)
                    Column {
                        Text("Not connected", style = MaterialTheme.typography.titleMedium)
                        Text("Join a Wi-Fi network or turn on mobile data", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            connections.forEach { item -> ConnectionRow(item, connections.size > 1, item.interfaceName == shown.interfaceName) { onShow(item) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionRow(item: Connection, isChoice: Boolean, isShown: Boolean, onClick: () -> Unit) {
    val back = if (isChoice && isShown) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(back).then(if (isChoice) Modifier.semantics { selected = isShown }.clickable(onClickLabel = "Show details", onClick = onClick) else Modifier).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(item.kind.icon, active = item.isActive, size = 44.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(item.title.ifEmpty { item.kind.label }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.isActive) Label("Active", Tint.GREEN) else Label("Standby", Tint.SLATE)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (item.title.isNotEmpty()) Text(item.kind.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (item.interfaceName.isNotEmpty()) Label(item.interfaceName, Tint.VIOLET, style = MaterialTheme.typography.labelMedium.copy(fontFamily = AppTheme.mono.fontFamily, letterSpacing = AppTheme.mono.letterSpacing))
                when {
                    item.captivePortal -> Label("Sign-in needed", Tint.YELLOW)
                    item.validated -> Label("Internet works", Tint.BLUE)
                    item.isActive -> Label("No internet", Tint.RED)
                }
            }
            val address = item.ipv4.takeIf { it.isNotEmpty() }?.let { "$it/${item.prefix}" } ?: item.ipv6.firstOrNull().orEmpty()
            if (address.isNotEmpty()) AddressText(address, subnet = item.subnet)
        }
    }
}

/** "0.0.0.0/0 via 192.168.1.1" in words. */
@Composable
private fun RouteLine(route: String) {
    val target = route.substringBefore(" via ")
    val gateway = route.substringAfter(" via ", "")
    Row(Modifier.copies("Route", route).padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.AltRoute, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            AddressText(target)
            Text(if (gateway.isEmpty()) "Directly" else "Through $gateway", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (target == "0.0.0.0/0" || target == "::/0") Label("Everything else", Tint.BLUE)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InterfaceRow(item: InterfaceInfo, connection: Connection?) {
    Row(Modifier.copies("Interface", "${item.name}\n${item.addresses.joinToString("\n")}").padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconTile(item.kind.icon, active = connection?.isActive == true, size = 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(item.name, style = AppTheme.mono.copy(fontWeight = FontWeight.Bold))
                Label(connection?.kind?.label ?: item.kind.label, Tint.VIOLET)
                if (connection?.isActive == true) Label("Active", Tint.GREEN)
                Text("MTU ${item.mtu}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item.addresses.forEach { address ->
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    AddressText(address, subnet = connection?.subnet)
                    ScopeTag(address)
                }
            }
            if (item.mac != null) MacText(item.mac, "", Mac.isRandomized(item.mac))
        }
    }
}
