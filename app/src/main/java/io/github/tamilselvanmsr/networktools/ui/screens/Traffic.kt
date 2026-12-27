package io.github.tamilselvanmsr.networktools.ui.screens

import android.util.LruCache
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.tamilselvanmsr.networktools.core.capture.Dissector
import io.github.tamilselvanmsr.networktools.core.capture.Flow
import io.github.tamilselvanmsr.networktools.core.capture.FlowApp
import io.github.tamilselvanmsr.networktools.core.capture.FlowState
import io.github.tamilselvanmsr.networktools.core.capture.PacketSource
import io.github.tamilselvanmsr.networktools.core.capture.Proto
import io.github.tamilselvanmsr.networktools.core.scan.Protocol
import io.github.tamilselvanmsr.networktools.core.scan.ServiceFamily
import io.github.tamilselvanmsr.networktools.core.scan.ServiceNames
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.ui.components.AppIcon
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.clock
import io.github.tamilselvanmsr.networktools.ui.components.icon
import io.github.tamilselvanmsr.networktools.ui.components.scrollsSideways
import io.github.tamilselvanmsr.networktools.ui.components.tint
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Connections with their packets: those that the monitor sees, or those of a stored capture. */
@Stable
class Traffic(/** The file's name. Empty for the monitor. */ val place: String, val packets: PacketSource?, private val all: () -> List<Flow>, private val one: (Int) -> Flow?) {
    private val lines = LruCache<Int, PacketLine>(4_000)
    val isLive: Boolean get() = place.isEmpty()

    fun flows(): List<Flow> = all()

    fun find(id: Int): Flow? = one(id)

    fun known(number: Int): PacketLine? = lines.get(number)

    suspend fun line(number: Int): PacketLine? = lines.get(number) ?: withContext(Dispatchers.IO) {
        val index = packets?.packets ?: return@withContext null
        val summary = Dissector.summary(packets.read(number) ?: return@withContext null)
        val outgoing = index.isOutgoing(number)
        val peer = one(index.flow(number))?.host.orEmpty().ifEmpty { if (outgoing) summary.target else summary.source }
        PacketLine(number, index.micros(number), outgoing, summary.protocol, summary.info, peer, index.length(number)).also { lines.put(number, it) }
    }
}

/** What a list shows of a packet. */
data class PacketLine(val number: Int, val micros: Long, val outgoing: Boolean, val protocol: String, val info: String, val peer: String, val length: Int)

/** What a list shows of a connection. Two of them are equal as long as nothing that can be seen has changed. */
data class FlowLine(
    val id: Int, val app: FlowApp?, val host: String, val address: String, /** The DNS server that [address] stands for. */ val server: String, val port: Int, val protocol: Int, val service: String, val detail: String, val state: FlowState, val isThreat: Boolean, val attempts: Int,
    val sent: Long, val received: Long, val started: Long,
) {
    constructor(flow: Flow) : this(
        flow.id, flow.app, flow.host, flow.address, flow.server, if (flow.hasPorts) flow.remotePort else 0, flow.protocol, flow.service, flow.detail, flow.state, flow.verdict?.isThreat == true, flow.attempts,
        flow.sentBytes, flow.receivedBytes, flow.started,
    )

    /** "HTTPS", or the bare protocol for what nobody knows. */
    val label: String get() = if (service.isEmpty()) "${Proto.nameOf(protocol)} $port" else if (port == 0) "Ping" else ServiceNames.labelOf(service, port, if (protocol == Proto.UDP) Protocol.UDP else Protocol.TCP)

    /** Where it leads: "example.com", or the address of what has no name. */
    val title: String get() = host.ifEmpty { address }

    /** Who really answers. */
    val peer: String get() = server.ifEmpty { address }
}

/** An address with its port, in the brackets that IPv6 needs. */
fun endpoint(address: String, port: Int): String = if (port == 0) address else if (address.contains(':')) "[$address]:$port" else "$address:$port"

enum class FlowGroup(val label: String) { ALL("All"), ACTIVE("Open"), DNS("DNS"), BLOCKED("Blocked"), HARMFUL("Harmful") }

data class FlowFilter(val text: String = "", /** See [key]. */ val app: String = "", val group: FlowGroup = FlowGroup.ALL) {
    val isEmpty: Boolean get() = this == NONE

    fun matches(flow: Flow): Boolean {
        val fits = when (group) {
            FlowGroup.ALL -> true
            FlowGroup.ACTIVE -> flow.state.isActive
            FlowGroup.DNS -> flow.remotePort == 53 && flow.hasPorts
            FlowGroup.BLOCKED -> flow.state == FlowState.BLOCKED || flow.verdict?.blocks == true
            FlowGroup.HARMFUL -> flow.verdict?.isThreat == true
        }
        if (!fits || app.isNotEmpty() && key(flow.app) != app) return false
        val wanted = text.trim()
        if (wanted.isEmpty()) return true
        fun says(part: String?) = part?.contains(wanted, ignoreCase = true) == true
        return says(flow.host) || says(flow.address) || says(flow.server) || says(flow.service) || says(flow.app?.label) || says(flow.app?.packageName) || says(flow.detail) || flow.remotePort.toString() == wanted || says(Proto.nameOf(flow.protocol))
    }

    companion object {
        val NONE = FlowFilter()

        /** What tells apps apart. Captures from elsewhere know no user ids, and parts of Android have no package. */
        fun key(app: FlowApp?): String = app?.let { it.packageName.ifEmpty { it.label } } ?: "?"
    }
}

/** What passes a filter at the moment. */
data class TrafficPage(val flows: List<FlowLine>, val packets: IntArray, val apps: List<FlowApp>) {
    override fun equals(other: Any?): Boolean = other is TrafficPage && other.flows == flows && other.packets.contentEquals(packets) && other.apps == apps

    override fun hashCode(): Int = flows.hashCode()
}

/** Looks again every second as long as more can come. */
@Composable
fun rememberPage(traffic: Traffic?, filter: FlowFilter, newestFirst: Boolean, withPackets: Boolean): State<TrafficPage?> {
    val owner = LocalLifecycleOwner.current
    return produceState<TrafficPage?>(null, traffic, filter, newestFirst, withPackets) {
        if (traffic == null) {
            value = null
            return@produceState
        }
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = withContext(Dispatchers.Default) { pageOf(traffic, filter, newestFirst, withPackets) }
                if (!traffic.isLive) break
                delay(1000)
            }
        }
    }
}

private fun pageOf(traffic: Traffic, filter: FlowFilter, newestFirst: Boolean, withPackets: Boolean): TrafficPage {
    val all = traffic.flows()
    val fitting = if (filter.isEmpty) all else all.filter(filter::matches)
    val numbers = if (!withPackets) IntArray(0) else traffic.packets?.packets?.let { index ->
        if (filter.isEmpty) index.select() else fitting.mapTo(HashSet()) { it.id }.let { wanted -> index.select { it in wanted } }
    } ?: IntArray(0)
    if (newestFirst) numbers.reverse()
    val apps = all.mapNotNull { it.app }.distinctBy(FlowFilter::key).sortedBy { it.label.lowercase() }
    return TrafficPage((if (newestFirst) fitting.asReversed() else fitting).map(::FlowLine), numbers, apps)
}

/** Search, kind and app. */
@Composable
fun FilterBar(filter: FlowFilter, onChange: (FlowFilter) -> Unit, apps: List<FlowApp>, newestFirst: Boolean, onOrder: () -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        OutlinedTextField(
            filter.text, { onChange(filter.copy(text = it)) }, placeholder = { Text("Host, address, port or app") }, singleLine = true, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(),
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = if (filter.text.isNotEmpty()) ({ IconButton(onClick = { onChange(filter.copy(text = "")) }) { Icon(Icons.Rounded.Close, contentDescription = "Clear", Modifier.size(18.dp)) } }) else null,
        )
        Row(Modifier.fillMaxWidth().scrollsSideways(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                val app = apps.firstOrNull { FlowFilter.key(it) == filter.app }
                FilterChip(
                    selected = filter.app.isNotEmpty(), onClick = { if (filter.app.isEmpty()) choosing = true else onChange(filter.copy(app = "")) }, label = { Text(app?.label ?: if (filter.app.isEmpty()) "App" else filter.app, maxLines = 1) },
                    leadingIcon = { if (app != null) AppIcon(app.packageName, size = 18.dp) else Icon(Icons.Rounded.Apps, contentDescription = null, Modifier.size(18.dp)) },
                    trailingIcon = if (filter.app.isNotEmpty()) ({ Icon(Icons.Rounded.Close, contentDescription = "All apps", Modifier.size(16.dp)) }) else null,
                )
                DropdownMenu(choosing, { choosing = false }, shape = MaterialTheme.shapes.medium, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    if (apps.isEmpty()) DropdownMenuItem({ Text("No apps yet") }, { choosing = false })
                    for (item in apps) DropdownMenuItem({ Text(item.label) }, {
                        choosing = false
                        onChange(filter.copy(app = FlowFilter.key(item)))
                    }, leadingIcon = { AppIcon(item.packageName, size = 24.dp) })
                }
            }
            FlowGroup.entries.forEach { group -> FilterChip(selected = filter.group == group, onClick = { onChange(filter.copy(group = group)) }, label = { Text(group.label) }) }
            FilterChip(selected = false, onClick = onOrder, label = { Text(if (newestFirst) "Newest first" else "Oldest first") }, leadingIcon = { Icon(Icons.Rounded.SwapVert, contentDescription = null, Modifier.size(18.dp)) })
        }
    }
}

fun LazyListScope.flowItems(lines: List<FlowLine>, isLive: Boolean, onOpen: (FlowLine) -> Unit) =
    itemsIndexed(lines, key = uniqueKeys(lines) { line -> "connection ${line.id}" }, contentType = { _, _ -> "connection" }) { index, line -> ListRow(index == 0, index == lines.lastIndex) { FlowItem(line, isLive) { onOpen(line) } } }

/** What became of a connection. Nothing for one that ended as it should. */
@Composable
fun StateLabel(state: FlowState, isThreat: Boolean) {
    if (isThreat) Label("Harmful", Tint.RED, icon = Icons.Rounded.GppMaybe)
    when (state) {
        FlowState.WAITING, FlowState.CONNECTING -> Label("Connecting", Tint.YELLOW)
        FlowState.OPEN -> Label("Open", Tint.GREEN)
        FlowState.CLOSED -> Unit
        FlowState.RESET -> Label(state.label, Tint.ORANGE)
        FlowState.FAILED -> Label(state.label, Tint.RED)
        FlowState.BLOCKED -> Label(state.label, Tint.RED, icon = Icons.Rounded.Block)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowItem(line: FlowLine, isLive: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Details", onClick = onClick).padding(start = 12.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppIcon(line.app?.packageName.orEmpty(), Modifier.padding(top = 2.dp), size = 34.dp, fallback = if (line.app != null) Icons.Rounded.Android else if (isLive) Icons.AutoMirrored.Rounded.HelpOutline else ServiceFamily.of(line.service).icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // The end of a name says whose it is.
                Text(line.title, Modifier.weight(1f), style = if (line.host.isEmpty()) AppTheme.mono else MaterialTheme.typography.titleSmall, maxLines = 1, overflow = if (line.host.isEmpty()) TextOverflow.Ellipsis else TextOverflow.StartEllipsis)
                Text(clock(line.started), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val quiet = MaterialTheme.typography.bodySmall
            // Many files do not say which app it was.
            if (line.app != null || isLive) Text(line.app?.label ?: "Unknown app", style = quiet, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (line.host.isNotEmpty()) Text(
                if (line.port == 53) line.detail.substringAfter(" → ", "Asks ${line.peer}") else endpoint(line.address, line.port),
                style = quiet.copy(fontFamily = AppTheme.mono.fontFamily, letterSpacing = AppTheme.mono.letterSpacing), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Label(line.label, ServiceFamily.of(line.service).tint)
                    StateLabel(line.state, line.isThreat)
                    if (line.attempts > 1) Label("${line.attempts} attempts", Tint.SLATE)
                }
                BothWays(line.received, line.sent)
            }
        }
    }
}

/** Bytes in both directions, side by side. */
@Composable
fun BothWays(received: Long, sent: Long) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DirectionAmount(received, Icons.Rounded.ArrowDownward, AppTheme.signals.series1, "Download ${bytesText(received)}")
        DirectionAmount(sent, Icons.Rounded.ArrowUpward, AppTheme.signals.series2, "Upload ${bytesText(sent)}")
    }
}

fun LazyListScope.packetItems(numbers: IntArray, traffic: Traffic, onOpen: (Int) -> Unit) =
    items(numbers.size, key = { "packet ${numbers[it]}" }, contentType = { "packet" }) { index -> ListRow(index == 0, index == numbers.lastIndex) { PacketItem(numbers[index], traffic) { onOpen(numbers[index]) } } }

fun protocolTint(protocol: String): Tint = when (protocol) {
    "TLS" -> Tint.GREEN
    "HTTP" -> Tint.BLUE
    "QUIC" -> Tint.LIME
    "DNS", "mDNS", "LLMNR" -> Tint.TEAL
    "SSH" -> Tint.VIOLET
    "ICMP", "ICMPv6" -> Tint.YELLOW
    "NTP", "DHCP", "SSDP", "ARP" -> Tint.INDIGO
    else -> Tint.SLATE
}

@Composable
private fun PacketItem(number: Int, traffic: Traffic, onClick: () -> Unit) {
    val found by produceState(traffic.known(number), number, traffic) { if (value?.number != number) value = traffic.line(number) }
    val line = found?.takeIf { it.number == number }
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Details", onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val outgoing = line?.outgoing != false
        Icon(
            if (outgoing) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward, contentDescription = if (outgoing) "Sent" else "Received", modifier = Modifier.padding(top = 2.dp).size(18.dp),
            tint = if (line == null) MaterialTheme.colorScheme.outlineVariant else if (outgoing) AppTheme.signals.series2 else AppTheme.signals.series1,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                if (line != null) Label(line.protocol, protocolTint(line.protocol))
                Text(line?.info ?: " ", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val quiet = MaterialTheme.typography.bodySmall
                Text("#${number + 1}", style = quiet, color = MaterialTheme.colorScheme.outline)
                Text(line?.peer.orEmpty(), Modifier.weight(1f), style = quiet, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                Text(line?.let { clock(it.micros / 1000, exact = true) }.orEmpty(), style = quiet, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(line?.let { bytesText(it.length.toLong()) }.orEmpty(), Modifier.semantics { contentDescription = "Size" }, style = quiet, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
