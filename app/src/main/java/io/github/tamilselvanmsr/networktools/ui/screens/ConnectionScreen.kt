package io.github.tamilselvanmsr.networktools.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.capture.CapturedPacket
import io.github.tamilselvanmsr.networktools.core.capture.Dissector
import io.github.tamilselvanmsr.networktools.core.capture.Firewall
import io.github.tamilselvanmsr.networktools.core.capture.Flow
import io.github.tamilselvanmsr.networktools.core.capture.Layer
import io.github.tamilselvanmsr.networktools.core.capture.PacketSummary
import io.github.tamilselvanmsr.networktools.core.capture.Proto
import io.github.tamilselvanmsr.networktools.core.capture.Rule
import io.github.tamilselvanmsr.networktools.core.capture.RuleKind
import io.github.tamilselvanmsr.networktools.core.capture.Verdict
import io.github.tamilselvanmsr.networktools.core.capture.hexRow
import io.github.tamilselvanmsr.networktools.core.scan.ServiceFamily
import io.github.tamilselvanmsr.networktools.core.scan.ServiceNames
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.AddressFact
import io.github.tamilselvanmsr.networktools.ui.components.AppIcon
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Fact
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PortBadge
import io.github.tamilselvanmsr.networktools.ui.components.Section
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.breakable
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.clock
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.dateTime
import io.github.tamilselvanmsr.networktools.ui.components.duration
import io.github.tamilselvanmsr.networktools.ui.components.scrollsSideways
import io.github.tamilselvanmsr.networktools.ui.components.tint
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Everything that the page of a connection shows, as it is at one moment. */
private data class FlowDetails(val line: FlowLine, val note: String, val verdict: Verdict?, val lastSeen: Long, val sentPackets: Int, val receivedPackets: Int) {
    constructor(flow: Flow) : this(FlowLine(flow), flow.note, flow.verdict, flow.lastSeen, flow.sentPackets, flow.receivedPackets)
}

/** @param argument the connection's number and where it was seen: "12|file name", without a name for the monitor */
@Composable
fun ConnectionScreen(argument: String, onBack: () -> Unit, open: Open, model: CaptureModel = viewModel()) {
    val id = argument.substringBefore('|').toIntOrNull() ?: 0
    val place = argument.substringAfter('|', "")
    LaunchedEffect(place) { model.show(place) }
    val traffic = model.traffic(place)
    val flow = remember(traffic, id) { traffic?.find(id) }
    if (traffic == null || flow == null) return ToolScreen(Tool.CONNECTION.title, onBack) {
        item { if (traffic == null && place.isNotEmpty() && model.error == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else EmptyState(Icons.Rounded.Sensors, "No longer listed", "The monitor keeps the last 5,000 connections, and forgets them when the app is closed.") }
    }
    val now by produceState(FlowDetails(flow), flow) {
        while (traffic.isLive) {
            value = FlowDetails(flow)
            delay(1000)
        }
    }
    val numbers by produceState(IntArray(0), flow, traffic) {
        while (true) {
            val fresh = withContext(Dispatchers.Default) { traffic.packets?.packets?.select { it == id } ?: IntArray(0) }
            if (!fresh.contentEquals(value)) value = fresh
            if (!traffic.isLive) break
            delay(1000)
        }
    }
    var blocking by remember { mutableStateOf(false) }
    ToolScreen(Tool.CONNECTION.title, onBack) {
        item(key = "head") { Head(now, flow, traffic.isLive) }
        now.verdict?.let { verdict ->
            item(key = "verdict") {
                val name = now.line.title
                if (!verdict.isThreat) Notice("${verdict.reason}.", Tone.WARNING)
                else Notice("${verdict.reason}. ${if (verdict.blocks) "It was kept away from this app." else "It was only reported, because blocking is turned off."}", Tone.CRITICAL, action = if (traffic.isLive) "Trust $name" else "", onAction = { model.guard.trust(name) })
            }
        }
        item(key = "actions") {
            Row(Modifier.fillMaxWidth().scrollsSideways(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val target = now.line.title
                if (traffic.isLive) AssistChip(onClick = { if (model.unlocker.isUnlocked) blocking = true else open(Tool.UNLOCK, "") }, label = { Text("Block") }, leadingIcon = { Icon(Icons.Rounded.Block, contentDescription = null, Modifier.size(18.dp)) })
                for (tool in listOf(Tool.WHOIS, Tool.PING, Tool.TRACE, Tool.PORTS)) AssistChip(onClick = { open(tool, if (tool == Tool.WHOIS) now.line.peer else target) }, label = { Text(tool.title) }, leadingIcon = { Icon(tool.icon, contentDescription = null, Modifier.size(18.dp)) })
                if (ServiceFamily.of(now.line.service).let { it == ServiceFamily.SECURE_WEB || it == ServiceFamily.WEB }) AssistChip(onClick = { open(Tool.WEB, target) }, label = { Text(Tool.WEB.title) }, leadingIcon = { Icon(Tool.WEB.icon, contentDescription = null, Modifier.size(18.dp)) })
            }
        }
        item(key = "facts") {
            Section("Connection") {
                Fact("Host", now.line.host.breakable())
                AddressFact("DNS server", now.line.server)
                if (now.line.server.isEmpty()) AddressFact("Address", now.line.address) else Fact("Seen by the app as", now.line.address, mono = true)
                Fact("Port", now.line.port.takeIf { it > 0 }?.let { port -> "$port" + ServiceNames.of(now.line.service).takeIf { now.line.service.isNotEmpty() }?.let { " · $it" }.orEmpty() })
                Fact("Protocol", Proto.nameOf(now.line.protocol))
                Fact("Source", endpoint(flow.local.hostAddress.orEmpty(), flow.localPort).takeIf { flow.hasPorts }, mono = true)
                Fact("State", now.line.state.label)
                Fact("Meaning", now.note.takeIf { it != now.verdict?.reason })
                Fact("Details", now.line.detail.breakable())
                Fact("Started", dateTime(now.line.started))
                Fact("Lasted", duration(now.lastSeen - now.line.started).takeIf { now.lastSeen > now.line.started })
            }
        }
        item(key = "traffic") {
            Section("Traffic") {
                Fact("Download", "${bytesText(now.line.received)} · ${count(now.receivedPackets, "packet")}")
                Fact("Upload", "${bytesText(now.line.sent)} · ${count(now.sentPackets, "packet")}")
            }
        }
        item(key = "count") { SectionTitle("Packets", trailing = if (numbers.isNotEmpty()) "%,d".format(numbers.size) else "") }
        if (numbers.isEmpty()) item(key = "none") { Text("Packets are kept only while a capture is running, and this connection has none in the current one.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        else packetItems(numbers, traffic) { open(Tool.PACKET, "$it|$id|$place") }
    }
    if (blocking) BlockSheet(flow, now.line, model) { blocking = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Head(now: FlowDetails, flow: Flow, isLive: Boolean) {
    val line = now.line
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(line.app?.packageName.orEmpty(), size = 46.dp, fallback = if (line.app == null) Icons.AutoMirrored.Rounded.HelpOutline else Icons.Rounded.Android)
            Column(Modifier.weight(1f)) {
                Text(line.app?.label ?: "Unknown app", style = MaterialTheme.typography.titleMedium)
                val second = line.app?.packageName ?: if (isLive) "" else "This file does not say which app it was"
                if (second.isNotEmpty()) Text(second.breakable(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (flow.hasPorts) PortBadge(line.port, Proto.nameOf(line.protocol), line.service)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(line.title.breakable(), style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Label(line.label, ServiceFamily.of(line.service).tint)
                    StateLabel(line.state, line.isThreat)
                }
            }
        }
    }
}

/** What of a connection should be blocked from now on: the app, the host, or something wider. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlockSheet(flow: Flow, line: FlowLine, model: CaptureModel, onClose: () -> Unit) {
    val guard = model.guard
    val consent = rememberConsent(guard)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Block from now on", style = MaterialTheme.typography.titleLarge)
            fun toggle(rule: Rule) {
                if (guard.ruleFor(rule.kind, rule.value) != null) guard.removeRule(guard.ruleFor(rule.kind, rule.value)!!) else {
                    guard.setRule(rule)
                    if (!guard.firewallOn) consent { guard.turnFirewall(true) }
                }
            }
            line.app?.takeIf { it.packageName.isNotEmpty() }?.let { app -> BlockChoice({ AppIcon(app.packageName) }, app.label, "Everything this app sends", Rule(RuleKind.APP, app.packageName), guard.rules, { toggle(it) }) }
            line.host.takeIf { it.contains('.') }?.let { BlockChoice({ IconTile(Icons.Rounded.Language) }, it, "This host, for all apps", Rule(RuleKind.HOST, it), guard.rules, { toggle(it) }) }
            Firewall.domainOf(line.host).takeIf { it.isNotEmpty() }?.let { BlockChoice({ IconTile(Icons.Rounded.Public) }, it, "This domain and everything below it", Rule(RuleKind.HOST, it), guard.rules, { toggle(it) }) }
            // Without the phone's own DNS server, nothing would work any more.
            val isEssential = line.server.isNotEmpty()
            if (!isEssential) BlockChoice({ IconTile(Icons.Rounded.SettingsEthernet) }, line.address, "This address, for all apps", Rule(RuleKind.ADDRESS, line.address), guard.rules, { toggle(it) })
            if (!isEssential && flow.hasPorts) BlockChoice({ IconTile(Icons.Rounded.Numbers) }, "Port ${line.port}", "Everything on this port, for all apps", Rule(RuleKind.PORT, "${line.port}"), guard.rules, { toggle(it) })
            Text("The firewall page has all rules.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BlockChoice(picture: @Composable () -> Unit, title: String, detail: String, rule: Rule, rules: List<Rule>, onToggle: (Rule) -> Unit) {
    val isOn = rules.any { it.kind == rule.kind && it.value == rule.value }
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).toggleable(isOn, role = Role.Switch) { onToggle(rule) }.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        picture()
        Column(Modifier.weight(1f)) {
            Text(title.breakable(), style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(isOn, onCheckedChange = null)
    }
}

/** A packet with everything that the page about it needs. */
private class OpenPacket(val number: Int, val packet: CapturedPacket) {
    val summary: PacketSummary = Dissector.summary(packet)
    val layers: List<Layer> = Dissector.layers(packet)
}

/** @param argument the packet's number, the connection to stay in (0 for none) and where it was seen: "57|12|file name" */
@Composable
fun PacketScreen(argument: String, onBack: () -> Unit, open: Open, model: CaptureModel = viewModel()) {
    val parts = argument.split('|', limit = 3)
    val only = parts[1].toIntOrNull() ?: 0
    val place = parts[2]
    var number by rememberSaveable { mutableIntStateOf(parts[0].toIntOrNull() ?: 0) }
    LaunchedEffect(place) { model.show(place) }
    val traffic = model.traffic(place)
    val index = traffic?.packets?.packets
    val found by produceState<OpenPacket?>(null, traffic, number) { value = withContext(Dispatchers.IO) { traffic?.packets?.read(number)?.let { OpenPacket(number, it) } } }
    val packet = found
    // The neighbours in the same connection, or in the whole capture.
    val around by produceState(-1 to -1, index, number) {
        value = withContext(Dispatchers.Default) {
            if (index == null) -1 to -1
            else if (only == 0) number - 1 to (number + 1).let { if (it < index.size) it else -1 }
            else index.select { it == only }.let { own -> own.binarySearch(number).let { at -> (own.getOrNull(at - 1) ?: -1) to (own.getOrNull(at + 1) ?: -1) } }
        }
    }
    val context = LocalContext.current
    var layer by remember(number) { mutableIntStateOf(-1) }
    val width = if (LocalConfiguration.current.screenWidthDp >= 600) 16 else 8
    ToolScreen("Packet ${number + 1}", onBack, actions = {
        IconButton(onClick = { number = around.first }, enabled = around.first >= 0) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Packet before") }
        IconButton(onClick = { number = around.second }, enabled = around.second >= 0) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next packet") }
    }) {
        if (packet == null || index == null) {
            item { if (traffic == null && place.isNotEmpty() && model.error == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else EmptyState(Icons.Rounded.Sensors, "Not available", "This packet is no longer there.") }
            return@ToolScreen
        }
        val flow = index.flow(packet.number)
        item(key = "head") { PacketHead(packet, index.isOutgoing(packet.number), index.micros(packet.number), traffic.find(flow)) { if (flow > 0) open(Tool.CONNECTION, "$flow|$place") } }
        packet.layers.forEachIndexed { at, item -> item(key = "layer $at") { LayerPanel(item, isOpen = layer == at || layer == -1 && at == packet.layers.lastIndex) { layer = if (layer == at || layer == -1 && at == packet.layers.lastIndex) -2 else at } } }
        val bytes = packet.packet.bytes
        val marked = packet.layers.getOrNull(if (layer == -1) packet.layers.lastIndex else layer)?.let { it.from until it.to } ?: IntRange.EMPTY
        item(key = "bytes") { SectionTitle("Bytes", trailing = if (bytes.size < packet.packet.length) "The first ${bytes.size} of ${packet.packet.length}" else "${bytes.size}") }
        val rows = (bytes.size + width - 1) / width
        items(rows, key = { "row $it" }, contentType = { "row" }) { row -> ListRow(row == 0, row == rows - 1, isDense = true) { HexLine(bytes, row, width, marked, row == 0, row == rows - 1) } }
        item(key = "copy") {
            OutlinedButton(onClick = { context.copyText("Packet", bytes.joinToString(" ") { "%02x".format(it) }) }, shape = MaterialTheme.shapes.medium) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, Modifier.size(18.dp))
                Text("Copy as hex", Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun PacketHead(open: OpenPacket, outgoing: Boolean, micros: Long, flow: Flow?, onFlow: () -> Unit) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (outgoing) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward, contentDescription = null, tint = if (outgoing) AppTheme.signals.series2 else AppTheme.signals.series1, modifier = Modifier.size(20.dp))
                Text(if (outgoing) "Sent" else "Received", style = MaterialTheme.typography.titleSmall)
                Label(open.summary.protocol, protocolTint(open.summary.protocol))
                Text(clock(micros / 1000, exact = true), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
            Text(open.summary.info.breakable(), style = MaterialTheme.typography.bodyLarge)
            Text("${open.summary.source.breakable()} → ${open.summary.target.breakable()} · ${"%,d".format(open.packet.length)} bytes", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (flow != null) Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Open the connection", onClick = onFlow).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(flow.app?.packageName.orEmpty(), size = 28.dp)
                Column(Modifier.weight(1f)) {
                    Text(flow.host.ifEmpty { flow.address }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                    Text(flow.app?.label ?: "Unknown app", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

/** One protocol of a packet. Opening it marks its bytes below. */
@Composable
private fun LayerPanel(layer: Layer, isOpen: Boolean, onToggle: () -> Unit) {
    Panel(Modifier.clip(MaterialTheme.shapes.large).clickable(onClickLabel = if (isOpen) "Close" else "Open", onClick = onToggle), padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(layer.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text("${layer.to - layer.from} bytes", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (isOpen) for ((label, value) in layer.fields) Fact(label, value.breakable(), pictured = false)
    }
}

@Composable
private fun HexLine(bytes: ByteArray, row: Int, width: Int, marked: IntRange, isFirst: Boolean, isLast: Boolean) {
    val quiet = MaterialTheme.colorScheme.outline
    val highlight = SpanStyle(background = MaterialTheme.colorScheme.primaryContainer, color = MaterialTheme.colorScheme.onPrimaryContainer)
    val text = remember(bytes, row, width, marked, highlight) {
        val (position, hex, characters) = bytes.hexRow(row, width)
        val from = row * width
        buildAnnotatedString {
            withStyle(SpanStyle(color = quiet)) { append("$position  ") }
            for (at in 0 until width) {
                val part = hex.substring(at * 3, minOf(at * 3 + 2, hex.length))
                val isMarked = from + at in marked && part.isNotBlank()
                if (isMarked) withStyle(highlight) { append(part) } else append(part)
                // The gap belongs to the mark as long as the next byte does.
                if (at < width - 1) if (isMarked && from + at + 1 in marked) withStyle(highlight) { append(" ") } else append(" ")
            }
            append("  ")
            characters.forEachIndexed { at, char -> if (from + at in marked) withStyle(highlight) { append(char) } else append(char) }
        }
    }
    Text(text, Modifier.scrollsSideways().padding(start = 12.dp, end = 12.dp, top = if (isFirst) 10.dp else 1.dp, bottom = if (isLast) 10.dp else 1.dp), style = AppTheme.mono.copy(fontSize = 12.sp, lineHeight = 17.sp), softWrap = false)
}
