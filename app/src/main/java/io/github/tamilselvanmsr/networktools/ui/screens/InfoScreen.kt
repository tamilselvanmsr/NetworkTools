package io.github.tamilselvanmsr.networktools.ui.screens

import android.Manifest
import android.app.Application
import android.net.TrafficStats
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.IpInfo
import io.github.tamilselvanmsr.networktools.core.net.IpInfoClient
import io.github.tamilselvanmsr.networktools.platform.Connection
import io.github.tamilselvanmsr.networktools.platform.LinkKind
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.bitRateText
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class InfoModel(application: Application) : ToolModel(application) {
    val monitor get() = services.network
    var public by mutableStateOf<IpInfo?>(null)
        private set
    private var askedFor: Pair<LinkKind, String>? = null

    /** Asks again only when the connection is a different one. */
    fun lookUp(connection: Connection, force: Boolean = false) {
        val key = connection.kind to connection.ipv4
        if (connection.kind == LinkKind.NONE || (!force && key == askedFor)) return
        askedFor = key
        begin {
            public = null
            public = withContext(Dispatchers.IO) { IpInfoClient.lookup() }
        }
    }
}

@Composable
fun InfoScreen(onBack: () -> Unit, open: Open, model: InfoModel = viewModel()) {
    val connection by model.monitor.changes().collectAsStateWithLifecycle(Connection())
    val permissions = rememberPermissions(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    LaunchedEffect(connection.kind, connection.ipv4) { model.lookUp(connection) }
    val interfaces = model.monitor.interfaces()
    ToolScreen(Tool.INFO.title, onBack, actions = { IconButton(onClick = { model.lookUp(connection, force = true) }) { Icon(Icons.Rounded.Refresh, contentDescription = "Refresh") } }) {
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
        item {
            FactPanel(
                "This phone", fact("IPv4", connection.ipv4, true), fact("Subnet", connection.subnet?.let { "$it (${Ip.format(it.mask)})" }, true), fact("Gateway", connection.gateway, true), fact("IPv6", connection.ipv6.joinToString("\n"), true),
                fact("IPv6 gateway", connection.gateway6, true), fact("DNS", connection.dns.joinToString("\n"), true), fact("Private DNS", connection.privateDns), fact("Search domains", connection.searchDomains), fact("DHCP server", connection.dhcpServer, true),
                fact("MTU", connection.mtu.takeIf { it > 0 }?.toString()), fact("Interface", connection.interfaceName, true),
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val public = model.public
                if (public != null) {
                    FactPanel(
                        "Public address", fact("IP address", public.ip, true), fact("Provider", public.isp), fact("Organisation", public.organisation.takeIf { it != public.isp }), fact("Network", public.asn?.let { "AS$it" }), fact("Location", public.place), fact("Time zone", public.timezone),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton(onClick = { open(Tool.WHOIS, public.ip) }) { Text("Whois") } }
                    Text("From ipwho.is. The location is that of the provider's equipment, not of this phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (model.running) {
                    Text("Looking up the public address", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    model.error?.let { Notice("The public address could not be looked up. $it", Tone.WARNING) }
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
        item { FactPanel("Device", fact("Model", "${Build.MANUFACTURER.replaceFirstChar(Char::uppercase)} ${Build.MODEL}"), fact("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")) }
    }
}
