package io.github.tamilselvanmsr.networktools.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.tamilselvanmsr.networktools.platform.Connection
import io.github.tamilselvanmsr.networktools.platform.LinkKind
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolGroup
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.SignalBars
import io.github.tamilselvanmsr.networktools.ui.components.wifiLevel
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme

@Composable
fun HomeScreen(open: Open) {
    val network = (LocalContext.current.applicationContext as NetworkToolsApp).services.network
    val connection by network.changes().collectAsStateWithLifecycle(Connection())
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    LazyVerticalGrid(
        // Outside the scrolling part, so nothing slides under the clock.
        modifier = Modifier.padding(top = insets.calculateTopPadding()),
        columns = GridCells.Adaptive(160.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = insets.calculateBottomPadding() + 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { ConnectionCard(connection) { open(Tool.INFO, "") } }
        for (group in ToolGroup.entries) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(group.title, Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(Tool.entries.filter { it.group == group }) { tool -> ToolCard(tool) { open(tool, "") } }
        }
    }
}

@Composable
private fun ConnectionCard(connection: Connection, onClick: () -> Unit) {
    val name = when {
        connection.kind == LinkKind.WIFI -> connection.wifi?.ssid?.ifEmpty { null } ?: "Wi-Fi"
        else -> connection.kind.label
    }
    val icon = when (connection.kind) {
        LinkKind.WIFI -> Icons.Rounded.Wifi
        LinkKind.MOBILE -> Icons.Rounded.CellTower
        LinkKind.VPN -> Icons.Rounded.VpnKey
        LinkKind.NONE -> Icons.Rounded.CloudOff
        else -> Icons.Rounded.Lan
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable(onClickLabel = "Connection details", onClick = onClick)) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile(icon, active = connection.kind != LinkKind.NONE)
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val state = when {
                        connection.kind == LinkKind.NONE -> "Join a network to begin"
                        connection.captivePortal -> "Sign-in needed"
                        connection.validated -> "Online"
                        else -> "No internet"
                    }
                    Text(listOf(state, connection.wifi?.generation.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                connection.wifi?.let { SignalBars(wifiLevel(it.rssi), "Signal ${it.rssi} dBm") }
            }
            if (connection.ipv4.isNotEmpty() || connection.ipv6.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(connection.ipv4.ifEmpty { connection.ipv6.first().substringBefore('/') }, style = AppTheme.mono.copy(fontSize = 24.sp, lineHeight = 30.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val details = listOf(if (connection.gateway.isEmpty()) "" else "Gateway ${connection.gateway}", connection.subnet?.takeIf { connection.kind != LinkKind.MOBILE }?.let { "/${it.prefix}" }.orEmpty())
                Text(details.filter { it.isNotEmpty() }.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ToolCard(tool: Tool, onClick: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable(onClick = onClick)) {
        Column(Modifier.heightIn(min = 124.dp).padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            IconTile(tool.icon)
            Column(Modifier.padding(top = 12.dp)) {
                Text(tool.title, style = MaterialTheme.typography.titleSmall)
                Text(tool.summary, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
