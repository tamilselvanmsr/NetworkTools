package io.github.tamilselvanmsr.networktools.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint

/** A stop on the way to the internet. */
class PathNode(
    val icon: ImageVector,
    val title: String,
    val address: String = "",
    val detail: String = "",
    /** The device this page is about, or the phone itself. */
    val highlighted: Boolean = false,
    val subnet: Subnet? = null,
    val tags: List<Pair<String, Tone>> = emptyList(),
    /** Routers that share this stop, shown one by one when it is opened. */
    val hidden: List<PathHop> = emptyList(),
    val onClick: (() -> Unit)? = null,
    val actionLabel: String = "",
    /** For a stop without an address. The others are coloured by the kind of their address. */
    val tint: Tint? = null,
)

data class PathHop(val address: String, val rttMs: Double?, val name: String = "")

/** The connection between two stops. [beat] changes with every measurement and sends a pulse down the line. */
class PathLink(val rttMs: Double?, val state: State, val detail: String = "", val beat: Int = 0, /** Whether it leads out of the local network, where answers take longer. */ val far: Boolean = false) {
    enum class State { UP, DOWN, WAITING }
}

private val nodeSize = 44.dp

/** The way from a device to the internet, top to bottom, with the delay to each stop. [links] sit between [nodes]. */
@Composable
fun PathView(nodes: List<PathNode>, links: List<PathLink>, modifier: Modifier = Modifier) {
    Column(modifier) {
        nodes.forEachIndexed { index, node ->
            NodeRow(node)
            links.getOrNull(index)?.takeIf { index < nodes.lastIndex }?.let { LinkRow(it) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NodeRow(node: PathNode) {
    var open by remember { mutableStateOf(false) }
    val action = node.onClick ?: if (node.hidden.isNotEmpty()) ({ open = !open }) else null
    val label = node.actionLabel.ifEmpty { if (node.hidden.isEmpty()) "Details" else if (open) "Hide routers" else "Show routers" }
    val tint = remember(node.address) { addressTint(node.address) } ?: node.tint ?: node.icon.tint
    Column {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).then(if (action != null) Modifier.clickable(onClickLabel = label, onClick = action) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(nodeSize).background(if (node.highlighted) tint.picture else tint.background, CircleShape), contentAlignment = Alignment.Center) {
                Icon(node.icon, contentDescription = null, tint = if (node.highlighted) tint.onPicture else tint.picture, modifier = Modifier.size(23.dp))
            }
            Column(Modifier.weight(1f).padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(node.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (node.address.isNotEmpty() || node.tags.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        if (node.address.isNotEmpty()) {
                            AddressText(node.address, subnet = node.subnet, maxLines = 1)
                            ScopeTag(node.address, subnet = node.subnet)
                        }
                        node.tags.forEach { Tag(it.first, it.second) }
                    }
                }
                if (node.detail.isNotEmpty()) Text(node.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        AnimatedVisibility(open) { Column { node.hidden.forEach { HopLine(it) } } }
    }
}

@Composable
private fun HopLine(hop: PathHop) {
    val line = MaterialTheme.colorScheme.outlineVariant
    val dot = remember(hop.address) { addressTint(hop.address) }?.picture ?: MaterialTheme.colorScheme.outline
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(nodeSize).height(40.dp)) {
            drawLine(line, Offset(center.x, 0f), Offset(center.x, size.height), 2.dp.toPx())
            drawCircle(dot, 4.dp.toPx(), center)
        }
        Column(Modifier.weight(1f)) {
            Text(hop.address, style = AppTheme.mono)
            if (hop.name.isNotEmpty()) Text(hop.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ScopeTag(hop.address)
        DelayLabel(hop.rttMs, far = true)
    }
}

@Composable
private fun LinkRow(link: PathLink) {
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(link.beat) {
        if (link.state != PathLink.State.UP || link.beat == 0) return@LaunchedEffect
        pulse.snapTo(0f)
        pulse.animateTo(1f, tween(700, easing = LinearEasing))
    }
    val up = AppTheme.signals.series1
    val down = AppTheme.signals.critical
    val waiting = MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(nodeSize).fillMaxHeight()) {
            val gap = 4.dp.toPx()
            val start = Offset(center.x, gap)
            val end = Offset(center.x, size.height - gap)
            when (link.state) {
                PathLink.State.UP -> drawLine(up, start, end, 2.dp.toPx(), StrokeCap.Round)
                PathLink.State.DOWN -> drawLine(down, start, end, 2.dp.toPx(), StrokeCap.Butt, PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                PathLink.State.WAITING -> drawLine(waiting, start, end, 2.dp.toPx(), StrokeCap.Round)
            }
            if (pulse.value < 1f) drawCircle(up, 4.5.dp.toPx(), Offset(center.x, start.y + (end.y - start.y) * pulse.value))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when (link.state) {
                PathLink.State.UP -> DelayLabel(link.rttMs, far = link.far)
                PathLink.State.DOWN -> Label("No reply", Tint.RED)
                PathLink.State.WAITING -> Unit
            }
            if (link.detail.isNotEmpty()) Text(link.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
