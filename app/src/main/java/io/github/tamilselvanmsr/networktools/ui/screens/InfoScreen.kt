package io.github.tamilselvanmsr.networktools.ui.screens

import android.Manifest
import android.net.TrafficStats
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.platform.LinkKind
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.OverviewModel
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.AddressFact
import io.github.tamilselvanmsr.networktools.ui.components.Fact
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.bitRateText
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import kotlinx.coroutines.launch

@Composable
fun InfoScreen(onBack: () -> Unit, open: Open, overview: OverviewModel) {
    val connection = overview.connection
    val scope = rememberCoroutineScope()
    val permissions = rememberPermissions(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    val interfaces = remember(connection) { overview.monitor.interfaces() }
    val subnet = connection.subnet
    ToolScreen(Tool.INFO.title, onBack, actions = { IconButton(onClick = { scope.launch { overview.examine() } }, enabled = !overview.looking) { Icon(Icons.Rounded.Refresh, contentDescription = "Refresh") } }) {
        item {
            val status = when {
                connection.kind == LinkKind.NONE -> "Not connected"
                connection.captivePortal -> "Sign-in needed"
                connection.validated -> "Internet works"
                else -> "Connected, but no internet"
            }
            FactPanel(
                "Connection", fact("Type", connection.kind.label), fact("Status", status), fact("Billing", if (connection.kind == LinkKind.NONE) null else if (connection.metered) "Metered" else "Unmetered"),
                fact("Proxy", connection.proxy, true), fact("System estimate", if (connection.downKbps > 0) "↓ ${bitRateText(connection.downKbps * 1000.0)}  ↑ ${bitRateText(connection.upKbps * 1000.0)}" else null),
            )
        }
        connection.wifi?.let { wifi ->
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FactPanel(
                        "Wi-Fi", fact("Network", wifi.ssid), fact("BSSID", wifi.bssid, true), fact("Signal", "${wifi.rssi} dBm"), fact("Channel", "${wifi.channel} (${wifi.frequency} MHz)"), fact("Standard", wifi.generation), fact("Security", wifi.security),
                        fact("Link speed", "↓ ${wifi.downMbps}  ↑ ${wifi.upMbps} Mbps"), fact("Fastest possible", wifi.maxDownMbps.takeIf { it > 0 }?.let { "$it Mbps" }),
                    )
                    if (!permissions.granted) Notice("Android shows the network's name only to apps with location permission.", action = if (permissions.blocked) "Open settings" else "Allow", onAction = permissions::request)
                }
            }
        }
        if (connection.kind != LinkKind.NONE) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("This phone")
                Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    AddressFact("IPv4", connection.ipv4, subnet)
                    AddressFact("Public IPv4", overview.public?.ipv4)
                    AddressFact("Gateway", connection.gateway, subnet)
                    Fact("Subnet", subnet?.let { "$it\n${Ip.format(it.mask)}" }, mono = true)
                    Fact("Room for", subnet?.takeIf { connection.isLocal }?.let { count(it.hostCount.toInt(), "device") })
                    connection.ipv6.forEachIndexed { index, address -> AddressFact(if (index == 0) "IPv6" else "", address.substringBefore('/')) }
                    AddressFact("IPv6 gateway", connection.gateway6)
                    connection.dns.forEachIndexed { index, address -> AddressFact(if (index == 0) "DNS" else "", address) }
                    Fact("Private DNS", connection.privateDns)
                    Fact("Search domains", connection.searchDomains)
                    AddressFact("DHCP server", connection.dhcpServer, subnet)
                    Fact("MTU", connection.mtu.takeIf { it > 0 }?.toString())
                    Fact("Interface", connection.interfaceName, mono = true)
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val public = overview.public
                if (public != null) {
                    val provider = public.provider
                    SectionTitle("On the internet")
                    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                        AddressFact("Public IPv4", public.ipv4)
                        AddressFact("Public IPv6", public.ipv6)
                        Fact("Reachable", overview.nat.label)
                        Fact("Provider", provider?.isp)
                        Fact("Organisation", provider?.organisation?.takeIf { it != provider.isp })
                        Fact("Network", provider?.asn?.let { "AS$it" })
                        Fact("Location", provider?.place)
                        Fact("Time zone", provider?.timezone)
                    }
                    Notice(overview.nat.summary, if (overview.nat.isShared) Tone.WARNING else Tone.INFO)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton(onClick = { open(Tool.WHOIS, public.any) }, shape = MaterialTheme.shapes.medium) { Text("Whois") } }
                    if (provider != null) Text("Provider and location come from ipwho.is. The location is that of the provider's equipment, not of this phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (overview.looking) {
                    Text("Looking up the public address", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (connection.kind != LinkKind.NONE) {
                    Notice("The public address could not be looked up. Check that the internet works, then refresh.", Tone.WARNING)
                }
            }
        }
        item {
            FactPanel(
                "Traffic since the phone started", fact("Received", bytesText(TrafficStats.getTotalRxBytes())), fact("Sent", bytesText(TrafficStats.getTotalTxBytes())),
                fact("Mobile received", bytesText(TrafficStats.getMobileRxBytes())), fact("Mobile sent", bytesText(TrafficStats.getMobileTxBytes())),
            )
        }
        item { FactPanel("Routes", *connection.routes.map { fact(it.substringBefore(" via "), it.substringAfter(" via ", "Direct"), true) }.toTypedArray()) }
        item { FactPanel("Interfaces", *interfaces.map { fact(it.name, it.addresses.joinToString("\n"), true) }.toTypedArray()) }
        item { FactPanel("Device", fact("Name", overview.monitor.phoneName), fact("Model", if (overview.phoneModel == Build.MODEL) Build.MODEL else "${overview.phoneModel} (${Build.MODEL})"), fact("Manufacturer", Build.MANUFACTURER.replaceFirstChar(Char::uppercase)), fact("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"), fact("Security patch", Build.VERSION.SECURITY_PATCH), fact("Hardware", "${Build.BOARD} (${Build.HARDWARE})")) }
    }
}
