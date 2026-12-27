package io.github.tamilselvanmsr.networktools.ui.screens

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.capture.CaptureFile
import io.github.tamilselvanmsr.networktools.core.capture.CaptureFormat
import io.github.tamilselvanmsr.networktools.core.capture.Flow
import io.github.tamilselvanmsr.networktools.core.capture.FlowApp
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.CaptureOrder
import io.github.tamilselvanmsr.networktools.platform.Captures
import io.github.tamilselvanmsr.networktools.platform.Guard
import io.github.tamilselvanmsr.networktools.platform.InstalledApp
import io.github.tamilselvanmsr.networktools.platform.Recording
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.AppIcon
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Fact
import io.github.tamilselvanmsr.networktools.ui.components.Hairline
import io.github.tamilselvanmsr.networktools.ui.components.HostField
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Meter
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.RunButton
import io.github.tamilselvanmsr.networktools.ui.components.Section
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Segments
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.WideFact
import io.github.tamilselvanmsr.networktools.ui.components.ago
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.dateTime
import io.github.tamilselvanmsr.networktools.ui.components.duration
import io.github.tamilselvanmsr.networktools.ui.components.stopwatch
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

enum class CaptureTab(val title: String) { CONNECTIONS("Connections"), PACKETS("Packets"), STATS("Stats"), FILES("Files") }

/** How much to keep of every packet. */
enum class PacketDepth(val label: String, val bytes: Int) { WHOLE("Whole packets", 65_535), START("First 256 bytes", 256), HEADERS("Headers only", 96) }

enum class CaptureSize(val label: String, val bytes: Long) {
    SMALL("100 MB", 100_000_000), MEDIUM("500 MB", 500_000_000), LARGE("2 GB", 2_000_000_000);

    companion object {
        fun nameOf(bytes: Long): String = entries.firstOrNull { it.bytes == bytes }?.label ?: bytesText(bytes)
    }
}

/** One of the captures that are stored on the phone. */
data class StoredCapture(val name: String, val size: Long, val time: Long, val format: CaptureFormat)

/** What only this process can tell about itself. */
data class Household(val heap: Long = 0, val heapLimit: Long = 1, val memory: Long = 0)

/** The packet capture, together with the pages that show single connections, packets and stored files. */
class CaptureModel(application: Application) : ToolModel(application) {
    val guard: Guard = services.guard
    val unlocker = services.unlocker
    private val store = services.store
    private val captures = services.captures

    var format by mutableStateOf(CaptureFormat.entries.firstOrNull { it.name == store.text("capture.format") && (it == CaptureFormat.PCAP || unlocker.isUnlocked) } ?: CaptureFormat.PCAP)
        private set
    var depth by mutableStateOf(PacketDepth.entries.firstOrNull { it.name == store.text("capture.depth") } ?: PacketDepth.WHOLE)
        private set
    var size by mutableStateOf(CaptureSize.entries.firstOrNull { it.name == store.text("capture.size") } ?: CaptureSize.MEDIUM)
        private set

    /** The only app to look at. Null for all of them. */
    var app by mutableStateOf<InstalledApp?>(null)

    /** What the monitor sees or has seen last. */
    val live: Traffic? by derivedStateOf { guard.session?.let { session -> Traffic("", guard.recording?.writer, session.log::snapshot, session.log::find) } }

    /** The stored capture that was opened last. */
    var opened by mutableStateOf<Traffic?>(null)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var files by mutableStateOf<List<StoredCapture>?>(null)
        private set
    private var file: CaptureFile? = null

    fun chooseFormat(value: CaptureFormat) {
        format = value
        store.setText("capture.format", value.name)
    }

    fun chooseDepth(value: PacketDepth) {
        depth = value
        store.setText("capture.depth", value.name)
    }

    fun chooseSize(value: CaptureSize) {
        size = value
        store.setText("capture.size", value.name)
    }

    fun start() = guard.capture(CaptureOrder(format, app?.packageName.orEmpty(), depth.bytes, size.bytes))

    fun traffic(place: String): Traffic? = if (place.isEmpty()) live else opened?.takeIf { it.place == place }

    /** Reads a stored capture, unless it is the one that is open. */
    fun show(place: String) {
        if (place.isEmpty() || opened?.place == place) return
        begin {
            opened = null
            file?.close()
            file = null
            progress = 0f
            val scope = this
            val capture = withContext(Dispatchers.IO) { CaptureFile.open(captures.find(place) ?: throw IOException("This capture is no longer on the phone."), { scope.isActive }) { progress = it } }
            file = capture
            // The numbers of a file's connections count up from one.
            opened = Traffic(place, capture, { capture.flows }, { id -> capture.flows.getOrNull(id - 1) })
        }
    }

    suspend fun list() {
        files = withContext(Dispatchers.IO) { captures.list().map { StoredCapture(it.name, it.length(), it.lastModified(), CaptureFormat.of(it)) } }
    }

    fun find(name: String): File? = captures.find(name)

    fun isBeingWritten(name: String): Boolean = guard.isCapturing && guard.recording?.writer?.file?.name == name

    suspend fun delete(name: String) {
        withContext(Dispatchers.IO) { captures.find(name)?.let(captures::delete) }
        if (opened?.place == name) opened = null
        list()
    }

    fun share(name: String): Intent? = captures.find(name)?.let(captures::share)

    fun save(name: String, target: Uri, onDone: () -> Unit) = begin {
        withContext(Dispatchers.IO) { captures.save(captures.find(name) ?: throw IOException("This capture is no longer on the phone."), target) }
        onDone()
    }

    fun bring(source: Uri, onDone: (String) -> Unit) = begin {
        val file = withContext(Dispatchers.IO) { captures.bring(source) }
        list()
        onDone(file.name)
    }

    suspend fun apps(): List<InstalledApp> = withContext(Dispatchers.IO) { services.apps.installed() }
}

/** Android asks once whether an app may see the traffic. What needs that goes through here. */
@Composable
fun rememberConsent(guard: Guard): (then: () -> Unit) -> Unit {
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    var refused by remember { mutableStateOf(false) }
    val question = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        if (answer.resultCode == Activity.RESULT_OK) waiting?.invoke() else refused = true
        waiting = null
    }

    fun ask(then: () -> Unit) {
        val intent = guard.consent() ?: return then()
        waiting = then
        runCatching { question.launch(intent) }.onFailure { refused = true }
    }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { waiting?.let(::ask) }
    if (refused) AlertDialog(
        onDismissRequest = { refused = false }, title = { Text("Not started") },
        text = { Text("Without root, Android's VPN interface is the only way to see the traffic of other apps, and it needs your permission. If another app is set to \"Always-on VPN\", turn that off in Android's settings first.") },
        confirmButton = { TextButton(onClick = { refused = false }) { Text("OK") } },
    )
    return { then ->
        if (Build.VERSION.SDK_INT >= 33 && guard.shouldAskForNotifications()) {
            waiting = then
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            ask(then)
        }
    }
}

@Composable
fun CaptureScreen(onBack: () -> Unit, open: Open, model: CaptureModel = viewModel()) {
    var tab by rememberSaveable { mutableStateOf(CaptureTab.CONNECTIONS) }
    var filter by remember { mutableStateOf(FlowFilter.NONE) }
    var newestFirst by rememberSaveable { mutableStateOf(true) }
    val guard = model.guard
    val traffic = model.live
    val page by rememberPage(traffic, filter, newestFirst, withPackets = tab == CaptureTab.PACKETS)
    val consent = rememberConsent(guard)
    LaunchedEffect(tab, guard.isCapturing) { if (tab == CaptureTab.FILES) model.list() }
    ToolScreen(Tool.CAPTURE.title, onBack) {
        item(key = "control") { ControlPanel(model, { consent(model::start) }, open) }
        guard.problem?.let { item(key = "problem") { Notice(it, Tone.CRITICAL) } }
        if (!guard.isCapturing && traffic == null) item(key = "about") {
            Notice("Shows which app talks to whom, and keeps the packets if you like. It works through Android's VPN interface, without root and without a VPN server: nothing is sent anywhere else. What apps encrypt stays encrypted.")
        }
        item(key = "tabs") { Segments(CaptureTab.entries, tab, { tab = it }) { it.title } }
        when (tab) {
            CaptureTab.CONNECTIONS -> connections(traffic, page, filter, newestFirst, { filter = it }, { newestFirst = !newestFirst }, guard.isRunning, open)
            CaptureTab.PACKETS -> packets(traffic, page, filter, newestFirst, { filter = it }, { newestFirst = !newestFirst }, open, "Start a capture to see packets here.")
            CaptureTab.STATS -> stats(model, traffic) { app ->
                filter = FlowFilter(app = app)
                tab = CaptureTab.CONNECTIONS
            }
            CaptureTab.FILES -> files(model, open)
        }
    }
}

/** The connections that pass the filter, with the filter on top. */
internal fun LazyListScope.connections(traffic: Traffic?, page: TrafficPage?, filter: FlowFilter, newestFirst: Boolean, onFilter: (FlowFilter) -> Unit, onOrder: () -> Unit, isRunning: Boolean, open: Open) {
    if (traffic == null || page == null) {
        if (traffic == null) item { EmptyState(Icons.Rounded.Sensors, "No connections yet", "Start a capture, then use your apps. Everything they contact shows up here.") }
        return
    }
    item(key = "filter") { FilterBar(filter, onFilter, page.apps, newestFirst, onOrder) }
    if (page.flows.isEmpty()) {
        item {
            if (filter.isEmpty) EmptyState(Icons.Rounded.Sensors, if (isRunning) "Listening" else "No connections", if (isRunning) "Connections show up as soon as an app makes one. Those that were open before are not seen." else "Nothing was contacted.")
            else EmptyState(Icons.Rounded.Sensors, "Nothing fits", "No connection matches this search.")
        }
        return
    }
    item(key = "count") { SectionTitle(count(page.flows.size, "connection"), trailing = bytesText(page.flows.sumOf { it.sent + it.received })) }
    flowItems(page.flows, traffic.isLive) { open(Tool.CONNECTION, "${it.id}|${traffic.place}") }
}

internal fun LazyListScope.packets(traffic: Traffic?, page: TrafficPage?, filter: FlowFilter, newestFirst: Boolean, onFilter: (FlowFilter) -> Unit, onOrder: () -> Unit, open: Open, emptyText: String) {
    val index = traffic?.packets?.packets
    if (traffic == null || index == null) return item { EmptyState(Icons.Rounded.Sensors, "No packets kept", emptyText) }
    if (page == null) return
    item(key = "filter") { FilterBar(filter, onFilter, page.apps, newestFirst, onOrder) }
    if (page.packets.isEmpty()) return item { EmptyState(Icons.Rounded.Sensors, if (filter.isEmpty) "No packets yet" else "Nothing fits", if (filter.isEmpty) emptyText else "No packet belongs to a connection that matches this search.") }
    item(key = "count") { SectionTitle("%,d %s".format(page.packets.size, if (page.packets.size == 1) "packet" else "packets"), trailing = if (index.unlisted > 0) "%,d more in the file".format(index.unlisted) else "") }
    packetItems(page.packets, traffic) { open(Tool.PACKET, "$it|0|${traffic.place}") }
}

@Composable
private fun ControlPanel(model: CaptureModel, onStart: () -> Unit, open: Open) {
    val guard = model.guard
    val recording = guard.recording
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (guard.isCapturing && recording != null) Progress(model, recording) else Options(model, open)
            RunButton(guard.isCapturing, "Start capture", onStart, guard::endCapture)
        }
    }
}

/** Renewed every second. */
@Composable
private fun <T> ticking(vararg keys: Any?, read: () -> T): T {
    val value by produceState(read(), *keys) {
        while (true) {
            delay(1000)
            value = read()
        }
    }
    return value
}

private data class Tally(val received: Long, val sent: Long, val kept: Long, val packets: Int, val isFull: Boolean, val failure: String?, val lasted: Long)

@Composable
private fun Progress(model: CaptureModel, recording: Recording) {
    val log = model.guard.session?.log ?: return
    val now = ticking(recording) { recording.writer.let { Tally(log.receivedBytes, log.sentBytes, it.size, it.packets.size, it.isFull, it.failure, System.currentTimeMillis() - recording.started) } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(Icons.Rounded.Sensors, size = 44.dp)
        Column(Modifier.weight(1f)) {
            Text("Capturing for ${stopwatch(now.lasted)}", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
            Text("%,d %s".format(now.packets, if (now.packets == 1) "packet" else "packets"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Label(recording.order.format.label, if (recording.order.format == CaptureFormat.PCAPNG) Tint.VIOLET else Tint.BLUE)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Meter((now.kept.toDouble() / recording.order.limit).toFloat(), if (now.isFull) AppTheme.signals.warning else AppTheme.signals.series1)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${bytesText(now.kept)} of ${CaptureSize.nameOf(recording.order.limit)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BothWays(now.received, now.sent)
        }
    }
    if (now.failure != null) Text("The file cannot be written: ${now.failure}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    else if (now.isFull) Text("The file has reached its ${CaptureSize.nameOf(recording.order.limit)}. Connections are still listed, but new packets are not kept.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Options(model: CaptureModel, open: Open) {
    var choosing by remember { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    val app = model.app
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Choose an app") { choosing = true }) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (app == null) IconTile(Icons.Rounded.Apps, size = 36.dp) else AppIcon(app.packageName, size = 36.dp)
            Column(Modifier.weight(1f)) {
                Text(app?.label ?: "All apps", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(app?.packageName ?: "Tap to capture a single app", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CaptureFormat.entries.forEach { format ->
                val isLocked = format == CaptureFormat.PCAPNG && !model.unlocker.isUnlocked
                FilterChip(selected = model.format == format, onClick = { if (isLocked) open(Tool.UNLOCK, "") else model.chooseFormat(format) }, label = { Text(format.label) }, leadingIcon = if (isLocked) ({ Icon(Icons.Rounded.Lock, contentDescription = "Locked", Modifier.size(16.dp)) }) else null)
            }
            Box(Modifier.weight(1f))
            TextButton(onClick = { more = !more }) { Text(if (more) "Less" else "More") }
        }
        Text(model.format.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (more) {
        Choices(PacketDepth.entries, model.depth, model::chooseDepth, title = "Keep of each packet") { it.label }
        Choices(CaptureSize.entries, model.size, model::chooseSize, title = "Stop keeping packets at") { it.label }
    }
    if (choosing) AppSheet(model, { choosing = false }) {
        model.app = it
        choosing = false
    }
}

/** Picks one app, or all of them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppSheet(model: CaptureModel, onClose: () -> Unit, onChoose: (InstalledApp?) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val apps by produceState<List<InstalledApp>?>(null) { value = model.apps() }
    val fitting = apps?.filter { it.label.contains(search.trim(), ignoreCase = true) || it.packageName.contains(search.trim(), ignoreCase = true) }?.sortedBy { it.isSystem }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HostField(search, { search = it }, "Search apps")
            if (fitting == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            androidx.compose.foundation.lazy.LazyColumn(contentPadding = PaddingValues(bottom = 28.dp)) {
                if (search.isBlank()) item { AppChoice(null) { onChoose(null) } }
                items(fitting.orEmpty().size, key = { fitting.orEmpty()[it].packageName }) { index -> fitting.orEmpty()[index].let { app -> AppChoice(app) { onChoose(app) } } }
            }
        }
    }
}

@Composable
private fun AppChoice(app: InstalledApp?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(vertical = 9.dp, horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (app == null) IconTile(Icons.Rounded.Apps) else AppIcon(app.packageName)
        Column(Modifier.weight(1f)) {
            Text(app?.label ?: "All apps", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(app?.packageName ?: "Everything on this phone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (app?.isSystem == true) Label("System", Tint.SLATE)
    }
}

private data class Numbers(
    val received: Long = 0, val sent: Long = 0, val receivedPackets: Long = 0, val sentPackets: Long = 0, val active: Int = 0, val total: Int = 0, val blocked: Int = 0, val threats: Int = 0, val dropped: Int = 0,
    val dnsQueries: Int = 0, val sockets: Int = 0, val lasted: Long = 0,
)

/** What one app has moved in a session. */
data class AppShare(val app: FlowApp?, val received: Long, val sent: Long, val connections: Int) {
    val total: Long get() = received + sent
}

internal fun sharesOf(flows: List<Flow>): List<AppShare> =
    flows.groupBy { FlowFilter.key(it.app) }.values.map { own -> AppShare(own.first().app, own.sumOf { it.receivedBytes }, own.sumOf { it.sentBytes }, own.size) }.filter { it.total > 0 }.sortedByDescending { it.total }

private fun LazyListScope.stats(model: CaptureModel, traffic: Traffic?, onApp: (String) -> Unit) {
    val guard = model.guard
    val session = guard.session
    if (session == null || traffic == null) return item { EmptyState(Icons.Rounded.Sensors, "Nothing to count yet", "The numbers appear once a capture has started.") }
    item(key = "numbers") {
        val now = ticking(session) {
            session.log.run { Numbers(receivedBytes, sentBytes, receivedPackets, sentPackets, snapshot().count { it.state.isActive }, total, blocked, threats, dropped, dnsQueries, sockets, (session.ended.takeIf { it > 0 } ?: System.currentTimeMillis()) - session.started) }
        }
        val house by produceState(Household()) {
            while (true) {
                value = withContext(Dispatchers.IO) { Runtime.getRuntime().let { Household(it.totalMemory() - it.freeMemory(), it.maxMemory(), Debug.getPss() * 1024) } }
                delay(2000)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberTile("Bytes received", bytesText(now.received), "%,d packets".format(now.receivedPackets), AppTheme.signals.series1, true, Modifier.weight(1f))
                NumberTile("Bytes sent", bytesText(now.sent), "%,d packets".format(now.sentPackets), AppTheme.signals.series2, false, Modifier.weight(1f))
            }
            Section("Connections") {
                Fact("Active connections", "%,d".format(now.active))
                Fact("Total connections", "%,d".format(now.total))
                Fact("Blocked", "%,d".format(now.blocked))
                Fact("Harmful", "%,d".format(now.threats))
                Fact("Dropped packets", "%,d".format(now.dropped))
                Fact("Lasted", duration(now.lasted))
            }
            Section("DNS") {
                Fact("DNS server", guard.dnsServers.joinToString("\n"), mono = true)
                Fact("Private DNS", guard.privateDns)
                Fact("DNS queries", "%,d".format(now.dnsQueries))
            }
            Section("Network Tools itself") {
                Fact("Heap usage", "${bytesText(house.heap)} of ${bytesText(house.heapLimit)}")
                Fact("Memory usage", bytesText(house.memory))
                Fact("Open sockets", "%,d".format(now.sockets))
                guard.recording?.writer?.let { WideFact("Capture file", it.file.name, trailing = { Label(bytesText(it.size), Tint.SLATE) }) { Text(it.file.name, style = MaterialTheme.typography.bodyMedium) } }
            }
        }
    }
    item(key = "by app") {
        val shares = ticking(session) { sharesOf(traffic.flows()) }
        if (shares.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Traffic by app", trailing = "Tap one for its connections")
            Panel(padding = PaddingValues(vertical = 4.dp)) {
                val largest = shares.first().total.coerceAtLeast(1)
                shares.take(30).forEachIndexed { index, share ->
                    if (index > 0) Box(Modifier.padding(start = 60.dp)) { Hairline() }
                    ShareRow(share, largest) { onApp(FlowFilter.key(share.app)) }
                }
            }
        }
    }
}

@Composable
private fun NumberTile(title: String, value: String, detail: String, color: Color, isDown: Boolean, modifier: Modifier) {
    Panel(modifier, PaddingValues(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).background(color.copy(alpha = 0.16f), androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) { Icon(if (isDown) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward, contentDescription = null, tint = color, modifier = Modifier.size(16.dp)) }
            Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 1)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ShareRow(share: AppShare, largest: Long, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Connections", onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(share.app?.packageName.orEmpty(), size = 34.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(share.app?.label ?: "Unknown app", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BothWays(share.received, share.sent)
            }
            Meter(share.total.toFloat() / largest, AppTheme.signals.series1)
            Text(count(share.connections, "connection"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun LazyListScope.files(model: CaptureModel, open: Open) {
    val files = model.files
    item(key = "bring") {
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source -> if (source != null) model.bring(source) { open(Tool.STORED, it) } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Captures stay in the app until you delete them.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, shape = MaterialTheme.shapes.medium) { Text("Open a file") }
        }
    }
    model.error?.let { item(key = "error") { Notice(it, Tone.CRITICAL) } }
    if (files == null) return
    if (files.isEmpty()) return item { EmptyState(Icons.Rounded.Description, "No stored captures", "Every capture is kept here, to look at again, share or save.") }
    itemsIndexed(files, key = uniqueKeys(files) { file -> file.name }) { index, file -> ListRow(index == 0, index == files.lastIndex) { FileRow(file, model, open) } }
}

@Composable
private fun FileRow(file: StoredCapture, model: CaptureModel, open: Open) {
    val isBusy = model.isBeingWritten(file.name)
    Row(Modifier.fillMaxWidth().clickable(enabled = !isBusy, onClickLabel = "Open") { open(Tool.STORED, file.name) }.padding(start = 14.dp, end = 4.dp, top = 9.dp, bottom = 9.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(Icons.Rounded.Description, active = isBusy)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(file.name.substringBeforeLast('.'), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(file.format.label, if (file.format == CaptureFormat.PCAPNG) Tint.VIOLET else Tint.BLUE)
                Text(if (isBusy) "Being written" else "${bytesText(file.size)} · ${ago(file.time)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!isBusy) FileMenu(file.name, model) {}
    }
}

/** Share, save and delete. */
@Composable
fun FileMenu(name: String, model: CaptureModel, onDeleted: () -> Unit) {
    val context = LocalContext.current
    var isOpen by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var doomed by remember { mutableStateOf(false) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Captures.TYPE)) { target -> if (target != null) model.save(name, target) { Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show() } }
    LaunchedEffect(doomed) {
        if (!doomed) return@LaunchedEffect
        model.delete(name)
        onDeleted()
    }
    Box {
        IconButton(onClick = { isOpen = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "What to do with this capture") }
        DropdownMenu(isOpen, { isOpen = false }, shape = MaterialTheme.shapes.medium, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            DropdownMenuItem({ Text("Share") }, {
                isOpen = false
                model.share(name)?.let(context::startActivity)
            }, leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) })
            DropdownMenuItem({ Text("Save to phone") }, {
                isOpen = false
                runCatching { saver.launch(name) }
            }, leadingIcon = { Icon(Icons.Rounded.Save, contentDescription = null) })
            DropdownMenuItem({ Text("Delete") }, {
                isOpen = false
                deleting = true
            }, leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) })
        }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false }, title = { Text("Delete this capture?") }, text = { Text("$name will be gone for good.") },
        confirmButton = {
            TextButton(onClick = {
                deleting = false
                doomed = true
            }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Keep") } },
    )
}

/** A stored capture: the same view as during the capture, but at rest. */
@Composable
fun StoredScreen(name: String, onBack: () -> Unit, open: Open, model: CaptureModel = viewModel()) {
    var tab by rememberSaveable { mutableStateOf(CaptureTab.CONNECTIONS) }
    var filter by remember { mutableStateOf(FlowFilter.NONE) }
    var newestFirst by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(name) { model.show(name) }
    val traffic = model.traffic(name)
    val page by rememberPage(traffic, filter, newestFirst, withPackets = tab == CaptureTab.PACKETS)
    ToolScreen(name.substringBeforeLast('.'), onBack, actions = { FileMenu(name, model, onBack) }) {
        if (traffic == null) {
            val problem = model.error
            if (problem != null) item { Notice(problem, Tone.CRITICAL) } else item {
                Column(Modifier.padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator({ model.progress }, Modifier.fillMaxWidth())
                    Text("Working out the connections", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            return@ToolScreen
        }
        // Such as a place that a copy could not be saved to.
        model.error?.let { item(key = "error") { Notice(it, Tone.CRITICAL) } }
        item(key = "tabs") { Segments(listOf(CaptureTab.CONNECTIONS, CaptureTab.PACKETS, CaptureTab.STATS), tab, { tab = it }) { it.title } }
        when (tab) {
            CaptureTab.CONNECTIONS -> connections(traffic, page, filter, newestFirst, { filter = it }, { newestFirst = !newestFirst }, false, open)
            CaptureTab.PACKETS -> packets(traffic, page, filter, newestFirst, { filter = it }, { newestFirst = !newestFirst }, open, "This file holds none.")
            else -> storedStats(name, model, traffic) { app ->
                filter = FlowFilter(app = app)
                tab = CaptureTab.CONNECTIONS
            }
        }
    }
}

private fun LazyListScope.storedStats(name: String, model: CaptureModel, traffic: Traffic, onApp: (String) -> Unit) {
    val flows = traffic.flows()
    item(key = "numbers") {
        val index = traffic.packets?.packets ?: return@item
        val first = if (index.size > 0) index.micros(0) / 1000 else 0
        val last = if (index.size > 0) index.micros(index.size - 1) / 1000 else 0
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberTile("Bytes received", bytesText(flows.sumOf { it.receivedBytes }), "%,d packets".format(flows.sumOf { it.receivedPackets.toLong() }), AppTheme.signals.series1, true, Modifier.weight(1f))
                NumberTile("Bytes sent", bytesText(flows.sumOf { it.sentBytes }), "%,d packets".format(flows.sumOf { it.sentPackets.toLong() }), AppTheme.signals.series2, false, Modifier.weight(1f))
            }
            Section("Capture") {
                val size = produceState(0L, name) { value = withContext(Dispatchers.IO) { model.find(name)?.length() ?: 0 } }.value
                Fact("File", name)
                Fact("Size", bytesText(size))
                Fact("Started", if (first > 0) dateTime(first) else null)
                Fact("Lasted", if (first > 0) duration(last - first) else null)
                Fact("Packets", "%,d".format(index.size + index.unlisted))
                Fact("Total connections", "%,d".format(flows.size))
                Fact("DNS queries", "%,d".format(flows.count { it.remotePort == 53 && it.hasPorts }))
            }
        }
    }
    val shares = sharesOf(flows)
    if (shares.any { it.app != null }) item(key = "by app") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Traffic by app", trailing = "Tap one for its connections")
            Panel(padding = PaddingValues(vertical = 4.dp)) { shares.take(30).forEach { share -> ShareRow(share, shares.first().total) { onApp(FlowFilter.key(share.app)) } } }
        }
    }
}
