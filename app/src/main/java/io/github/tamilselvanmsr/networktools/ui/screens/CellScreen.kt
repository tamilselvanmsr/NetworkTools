package io.github.tamilselvanmsr.networktools.ui.screens

import android.Manifest
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.cell.CellRole
import io.github.tamilselvanmsr.networktools.core.cell.FactGroup
import io.github.tamilselvanmsr.networktools.core.cell.Radio
import io.github.tamilselvanmsr.networktools.core.cell.Terms
import io.github.tamilselvanmsr.networktools.core.cell.Tower
import io.github.tamilselvanmsr.networktools.core.cell.TowerFacts
import io.github.tamilselvanmsr.networktools.core.cell.TowerLocation
import io.github.tamilselvanmsr.networktools.core.cell.TowerLocator
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.CellSnapshot
import io.github.tamilselvanmsr.networktools.platform.SimStatus
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Fact
import io.github.tamilselvanmsr.networktools.ui.components.Line
import io.github.tamilselvanmsr.networktools.ui.components.LineChart
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PermissionState
import io.github.tamilselvanmsr.networktools.ui.components.ScaleBar
import io.github.tamilselvanmsr.networktools.ui.components.Section
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.SignalBars
import io.github.tamilselvanmsr.networktools.ui.components.Stat
import io.github.tamilselvanmsr.networktools.ui.components.StatRow
import io.github.tamilselvanmsr.networktools.ui.components.Tag
import io.github.tamilselvanmsr.networktools.ui.components.TermPanel
import io.github.tamilselvanmsr.networktools.ui.components.TermSheet
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.clock
import io.github.tamilselvanmsr.networktools.ui.components.color
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.metersText
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The phone moved from one cell to another. */
data class CellChange(val time: Long, val sim: Int, val from: String, val to: String)

class CellModel(application: Application) : ToolModel(application) {
    var snapshot by mutableStateOf<CellSnapshot?>(null)
        private set
    var history by mutableStateOf<Map<Int, List<Double?>>>(emptyMap())
        private set
    var aggressive by mutableStateOf(services.store.flag("cell.aggressive", true))
        private set
    var place by mutableStateOf<TowerLocation?>(null)
        private set
    /** The latest first. */
    var changes by mutableStateOf<List<CellChange>>(emptyList())
        private set
    /** Packets per second over mobile data, received and sent. */
    var rates by mutableStateOf<List<Pair<Double, Double>>>(emptyList())
        private set
    val source get() = services.cells

    fun chooseAggressive(value: Boolean) {
        aggressive = value
        services.store.setFlag("cell.aggressive", value)
    }

    fun update(next: CellSnapshot) {
        val old = snapshot
        if (old?.towers?.filter { it.serving }?.map { it.key } != next.towers.filter { it.serving }.map { it.key }) place = null
        for (sim in next.sims.map { it.slot }) {
            val from = old?.main(sim)
            val to = next.main(sim)
            if (old != null && from?.key != to?.key) changes = (listOf(CellChange(System.currentTimeMillis(), sim, from?.let(TowerFacts::brief) ?: "No cell", to?.let(TowerFacts::brief) ?: "No cell")) + changes).take(100)
        }
        val before = old?.count
        val now = next.count
        if (before != null && now != null && now.at > before.at) {
            val seconds = (now.at - before.at) / 1000.0
            // The counters start over when the modem restarts.
            rates = (rates + ((now.receivedPackets - before.receivedPackets).coerceAtLeast(0) / seconds to (now.sentPackets - before.sentPackets).coerceAtLeast(0) / seconds)).takeLast(90)
        }
        snapshot = next
        history = next.sims.associate { sim ->
            val signal = next.towers.firstOrNull { it.serving && it.sim == sim.slot && it.dbm != null }?.dbm?.toDouble()
            sim.slot to (history[sim.slot].orEmpty() + signal).takeLast(90)
        }
    }

    fun locate() = begin {
        val towers = snapshot?.towers.orEmpty().filter { it.cellId != null }
        place = withContext(Dispatchers.IO) { TowerLocator.locate(towers) }
    }

    private fun CellSnapshot.main(sim: Int): Tower? = towers.filter { it.sim == sim && it.serving }.let { all -> all.firstOrNull { it.role == CellRole.PRIMARY } ?: all.firstOrNull() }

    fun report(): String {
        val snapshot = snapshot ?: return ""
        val sims = snapshot.sims.map { sim -> text("SIM ${sim.slot}: ${sim.network.ifEmpty { sim.carrier }} ${sim.technology}".trim(), sim.details) }
        return (sims + snapshot.towers.map(::report)).joinToString("\n\n")
    }

    fun report(tower: Tower): String = text("${if (tower.serving) "In use" else "In range"}: ${TowerFacts.brief(tower)}", TowerFacts.of(tower))

    private fun text(title: String, groups: List<FactGroup>): String = (listOf(title) + groups.flatMap { group -> listOf("  ${group.title}") + group.facts.map { (label, value) -> "    $label: ${value.replace("\n", ", ")}" } }).joinToString("\n")
}

private val Tower.address: String get() = "$sim|$key"

private fun facts(tower: Tower): List<Pair<String, String?>> = listOf(
    "Network code" to listOf(tower.mcc, tower.mnc).filter { it.isNotEmpty() }.joinToString("-"),
    (if (tower.radio == Radio.NR) "5G cell ID" else "Cell ID") to tower.cellId?.toString(),
    tower.nodeName to tower.nodeId?.let { "$it" + (tower.sector?.let { sector -> ", sector $sector" }.orEmpty()) },
    (if (tower.radio == Radio.LTE || tower.radio == Radio.NR) "Tracking area" else "Location area") to tower.areaCode?.toString(),
    (when (tower.radio) {
        Radio.LTE, Radio.NR -> "Physical cell ID"
        Radio.GSM -> "BSIC"
        else -> "Scrambling code"
    }) to tower.physicalId?.toString(),
    "Good at" to tower.frequencyMhz?.let(Terms::goodAt),
    "Band" to listOfNotNull(tower.bandName.ifEmpty { null }, tower.band?.name?.takeIf { it != tower.bandName }, tower.band?.duplex?.name).joinToString("  ·  "),
    "Frequency" to tower.frequencyMhz?.let { down -> String.format(Locale.US, "%.1f MHz", down) + (tower.uplinkMhz?.takeIf { it != down }?.let { String.format(Locale.US, " down, %.1f MHz up", it) }.orEmpty()) },
    "Channel number" to tower.arfcn?.toString(),
    "Bandwidth" to tower.bandwidthKhz?.let { "${it / 1000.0} MHz".replace(".0 ", " ") + if (tower.radio == Radio.LTE) " of at most 20 MHz" else "" },
    "Fastest this cell can do" to Terms.fastest(tower)?.let { "About ${(it / 5).roundToInt() * 5} Mbps" },
    "Likely with this signal" to Terms.likely(tower)?.let { "About ${it.roundToInt()} Mbps" },
    "Distance to mast" to tower.distanceMeters?.let { if (it == 0) "Under 80 m" else "About ${metersText(it.toDouble())}" },
)

private fun level(tower: Tower): Int = tower.dbm?.let { Terms.strengthOf(tower.radio).gradeOf(it.toDouble()).ordinal + 1 } ?: 0

/** What somebody has touched to learn about it, as name and value. */
private class Asked {
    var fact by mutableStateOf<Pair<String, String>?>(null)
    val ask: (String, String) -> Unit = { label, value -> fact = label to value }
}

@Composable
private fun rememberAsked(): Asked {
    val asked = remember { Asked() }
    asked.fact?.let { (label, value) -> TermSheet(label, value) { asked.fact = null } }
    return asked
}

/** Keeps the readings coming while a page that shows them is open. Returns what is allowed, and a way to start over. */
@Composable
private fun watchCells(model: CellModel): Pair<PermissionState, () -> Unit> {
    val permissions = rememberPermissions(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.READ_PHONE_STATE))
    val owner = LocalLifecycleOwner.current
    // Counting up starts over.
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(permissions.granted, model.aggressive, round) {
        if (permissions.granted) owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.source.watch(model.aggressive).collect(model::update) }
    }
    return permissions to { round++ }
}

@Composable
fun CellScreen(onBack: () -> Unit, open: Open, model: CellModel = viewModel()) {
    val context = LocalContext.current
    val (permissions, restart) = watchCells(model)
    val snapshot = model.snapshot
    val towers = snapshot?.towers.orEmpty()
    val asked = rememberAsked()
    ToolScreen(
        Tool.CELLS.title, onBack, onRefresh = if (permissions.granted) restart else null,
        actions = { if (towers.isNotEmpty()) IconButton(onClick = { context.shareText("cell towers", model.report()) }) { Icon(Icons.Rounded.Share, contentDescription = "Share the towers") } },
    ) {
        if (!permissions.granted) {
            item {
                Notice(
                    if (permissions.blocked) "Location access is off for this app. Android needs it before any app may read cell towers." else "Nearby towers reveal roughly where you are, so Android asks for location and phone permission. Nothing is sent anywhere unless you tap \"Find on map\".",
                    action = if (permissions.blocked) "Open settings" else "Allow", onAction = permissions::request,
                )
            }
            return@ToolScreen
        }
        if (snapshot == null) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            return@ToolScreen
        }
        if (!snapshot.hasTelephony) {
            item { EmptyState(Icons.Rounded.CellTower, "No mobile radio", "This device cannot connect to a mobile network, so it cannot hear any towers.") }
            return@ToolScreen
        }
        item { Panel { Toggle("Aggressive", "Reads the modem every two seconds and keeps neighbours that come and go", model.aggressive, onChange = model::chooseAggressive) } }
        for (sim in snapshot.sims) item(key = "sim-${sim.slot}") { SimPanel(sim, model.history[sim.slot].orEmpty(), snapshot.sims.size > 1) { open(Tool.SIM, "${sim.slot}") } }
        if (towers.isEmpty()) {
            item { Notice("The modem reports no cells. Check that location is on and airplane mode is off.", Tone.WARNING, action = "Location settings") { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } }
            return@ToolScreen
        }
        val serving = towers.filter { it.serving }
        item { SectionTitle(if (serving.size > 1) "Towers you are using" else "Tower you are using", trailing = "Tap a value to learn about it") }
        for (tower in serving) item(key = "serving-${tower.sim}-${tower.key}") { ServingPanel(tower, asked.ask) { open(Tool.TOWER, tower.address) } }
        item {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val place = model.place
                    if (place != null) {
                        Text(String.format(Locale.US, "%.5f, %.5f", place.latitude, place.longitude), style = AppTheme.mono)
                        Text("Estimated from the cells in range, to within ${metersText(place.accuracyMeters)}. Data from BeaconDB.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${place.latitude},${place.longitude}?q=${place.latitude},${place.longitude}(Cell+towers)"))) } }) { Text("Open map") }
                    } else {
                        Text("Where are these towers? Looking them up sends their identifiers to BeaconDB, an open tower database.", style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(onClick = model::locate, enabled = !model.running) { Text(if (model.running) "Looking up" else "Find on map") }
                    }
                    model.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        val others = towers.filter { !it.serving }
        item { SectionTitle("Others in range", trailing = count(others.size, "cell")) }
        if (others.isEmpty()) item { Notice("The modem is not reporting any neighbouring cells right now. Many phones only list them while the signal is changing.") }
        itemsIndexed(others, key = uniqueKeys(others) { tower -> "other-${tower.sim}-${tower.key}" }) { index, tower -> ListRow(index == 0, index == others.lastIndex) { NeighbourRow(tower) { open(Tool.TOWER, tower.address) } } }
        val changes = model.changes
        if (changes.isNotEmpty()) item { SectionTitle("Changes of cell", trailing = count(changes.size, "change")) }
        itemsIndexed(changes) { index, change -> ListRow(index == 0, index == changes.lastIndex) { ChangeRow(change, snapshot.sims.size > 1) } }
    }
}

@Composable
private fun ChangeRow(change: CellChange, several: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(change.to, style = MaterialTheme.typography.titleSmall)
        Text("${clock(change.time)}${if (several) "  ·  SIM ${change.sim}" else ""}  ·  before: ${change.from}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The reading in Android's own words, for those who know what to look for. */
@Composable
private fun RawPanel(title: String, text: String) {
    val context = LocalContext.current
    Section(title) {
        Text(text, Modifier.padding(vertical = 6.dp), style = AppTheme.mono.copy(fontSize = 12.sp, lineHeight = 17.sp))
        TextButton(onClick = { context.copyText(title, text) }) { Text("Copy") }
    }
}

private const val NO_SIGNALLING = "The messages that the phone and the tower exchange to set up calls and data stay inside the modem. Android hands them to no app; reading them takes a rooted phone or a computer with diagnostic access."

/** Everything about one cell. */
@Composable
fun TowerScreen(address: String, onBack: () -> Unit, model: CellModel = viewModel()) {
    val context = LocalContext.current
    watchCells(model)
    val live = model.snapshot?.towers?.firstOrNull { it.address == address }
    var known by remember { mutableStateOf(live) }
    var readings by remember { mutableStateOf<List<Double?>>(emptyList()) }
    LaunchedEffect(model.snapshot) {
        if (live != null) known = live
        readings = (readings + live?.dbm?.toDouble()).takeLast(90)
    }
    val tower = live ?: known
    val asked = rememberAsked()
    ToolScreen(
        tower?.let { "${it.radio.generation} cell ${it.bandName}".trim() } ?: "Cell", onBack,
        actions = { if (tower != null) IconButton(onClick = { context.shareText("cell", model.report(tower)) }) { Icon(Icons.Rounded.Share, contentDescription = "Share this cell") } },
    ) {
        if (tower == null) {
            item { EmptyState(Icons.Rounded.CellTower, "Out of range", "The modem no longer reports this cell.") }
            return@ToolScreen
        }
        item {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TowerHead(tower, asked.ask)
                    if (live == null) Tag("Out of range now, last reading shown", Tone.WARNING)
                    if (readings.count { it != null } > 1) LineChart(listOf(Line("Signal", readings, AppTheme.signals.series1)), { "%.0f".format(it) }, "Signal strength in dBm over the last ${readings.size} readings", height = 110.dp, fromZero = false, missing = "No signal", pointLabel = { "dBm" })
                    Extremes(readings)
                    Text("Tap a value to learn what it means, and press and hold to copy it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (tower.cellId == null) item { Notice("Towers only give their full identity to phones that use them. For the others, the modem hears the physical cell ID, the channel and the signal.") }
        items(TowerFacts.of(tower)) { TermPanel(it, asked.ask) }
        if (tower.raw.isNotEmpty()) item { RawPanel("Everything the modem says", tower.raw) }
        item { Notice(NO_SIGNALLING) }
    }
}

/** Everything about the connection of one SIM. */
@Composable
fun SimScreen(slot: Int, onBack: () -> Unit, open: Open, model: CellModel = viewModel()) {
    watchCells(model)
    val sim = model.snapshot?.sims?.firstOrNull { it.slot == slot }
    val asked = rememberAsked()
    ToolScreen(sim?.let { it.network.ifEmpty { it.carrier } }?.ifEmpty { null } ?: "SIM $slot", onBack) {
        if (sim == null) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            return@ToolScreen
        }
        model.snapshot?.count?.let { count ->
            item {
                Section("Packets over mobile data") {
                    val rates = model.rates
                    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatRow(Triple("Received", "%.0f".format(rates.lastOrNull()?.first ?: 0.0), "packets/s"), Triple("Sent", "%.0f".format(rates.lastOrNull()?.second ?: 0.0), "packets/s"))
                        if (rates.size > 1) LineChart(listOf(Line("Received", rates.map { it.first }, AppTheme.signals.series1), Line("Sent", rates.map { it.second }, AppTheme.signals.series2)), { "%.0f".format(it) }, "Packets per second over the last ${rates.size} readings", height = 110.dp, atLeast = 10.0)
                        Text("Since the phone was started: ${"%,d".format(count.receivedPackets)} packets with ${bytesText(count.receivedBytes)} received, ${"%,d".format(count.sentPackets)} with ${bytesText(count.sentBytes)} sent, over all SIMs.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        items(sim.details) { TermPanel(it, asked.ask) }
        items(sim.raw) { (title, text) -> RawPanel(title, text) }
        item { Notice("$NO_SIGNALLING What your apps send and receive over mobile data can be read, packet by packet.", action = "Capture packets") { open(Tool.CAPTURE, "") } }
    }
}

@Composable
private fun SimPanel(sim: SimStatus, history: List<Double?>, several: Boolean, onOpen: () -> Unit) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(sim.network.ifEmpty { sim.carrier.ifEmpty { "No service" } }, style = MaterialTheme.typography.titleLarge)
                    Text(listOf(if (several) "SIM ${sim.slot}" else "", sim.technology, sim.country).filter { it.isNotEmpty() }.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (sim.roaming) Tag("Roaming", Tone.WARNING)
            }
            if (history.count { it != null } > 1) {
                LineChart(listOf(Line("Signal", history, AppTheme.signals.series1)), { "%.0f".format(it) }, "Signal strength in dBm over the last ${history.size} readings", height = 110.dp, fromZero = false, missing = "No signal", pointLabel = { "dBm" })
                Extremes(history)
            }
            if (sim.bandwidths.size > 1) Fact("Combined carriers", sim.bandwidths.joinToString(" + ") { "${it / 1000}" } + " MHz")
            if (sim.details.isNotEmpty()) MoreButton("Connection, SIM and packets", onOpen)
        }
    }
}

@Composable
private fun MoreButton(text: String, onClick: () -> Unit) = FilledTonalButton(onClick = onClick, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) { Text(text) }

@Composable
private fun TowerHead(tower: Tower, onExplain: (String, String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SignalBars(level(tower), "Signal ${tower.signalLabel}")
        Text("${tower.radio.generation} ${tower.radio.label}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (tower.role == CellRole.SECONDARY) Tag("Additional", Tone.INFO)
        Text("${tower.dbm ?: "–"} dBm", style = MaterialTheme.typography.titleMedium)
    }
    tower.dbm?.let { strength ->
        val scale = Terms.strengthOf(tower.radio)
        Column(Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "What it means") { onExplain("Strength", Terms.graded("Strength", strength, scale).orEmpty()) }, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            ScaleBar(scale, strength.toDouble())
            Text("${tower.signalLabel} signal, ${Terms.percent(tower)}%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val quality = listOfNotNull(tower.rsrp?.let { Triple("RSRP", it, "dBm") }, tower.rsrq?.let { Triple("RSRQ", it, "dB") }, tower.sinr?.let { Triple("SINR", it, "dB") })
    if (quality.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, value, unit) in quality) {
            val grade = Terms.of(label)?.scale?.gradeOf(value.toDouble())
            Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClickLabel = "What it means") { onExplain(label, Terms.graded(label, value).orEmpty()) }.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Stat(label, "$value", unit = unit, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
                if (grade != null) Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(grade.color, CircleShape))
                    Text(grade.label, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
        }
    }
}

/** The weakest, the usual and the strongest reading so far. */
@Composable
private fun Extremes(readings: List<Double?>) {
    val known = readings.filterNotNull()
    if (known.size < 3) return
    StatRow(Triple("Lowest", "%.0f".format(known.min()), "dBm"), Triple("Average", "%.0f".format(known.average()), "dBm"), Triple("Highest", "%.0f".format(known.max()), "dBm"))
}

@Composable
private fun ServingPanel(tower: Tower, onExplain: (String, String) -> Unit, onOpen: () -> Unit) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TowerHead(tower, onExplain)
            Column { facts(tower).forEach { (label, value) -> Fact(label, value, mono = value != null && value.all { it.isDigit() || it == '-' }, onClick = if (value == null || Terms.of(label) == null) null else ({ onExplain(label, value) })) } }
            MoreButton("All details", onOpen)
        }
    }
}

@Composable
private fun NeighbourRow(tower: Tower, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        SignalBars(level(tower), "Signal ${tower.signalLabel}")
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(listOf(tower.radio.label, tower.bandName, tower.operator).filter { it.isNotEmpty() }.joinToString("  "), style = MaterialTheme.typography.titleSmall)
            val identity = listOfNotNull(tower.nodeId?.let { "${tower.nodeName} $it" }, tower.physicalId?.let { "PCI $it" }, tower.frequencyMhz?.let { String.format(Locale.US, "%.1f MHz", it) })
            if (tower.dbm != null) Text("${tower.signalLabel} signal, ${Terms.percent(tower)}%", style = MaterialTheme.typography.bodySmall)
            Text(identity.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("${tower.dbm ?: "–"}", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
            Text("dBm", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
    }
}
