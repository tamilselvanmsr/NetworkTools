package io.github.tamilselvanmsr.networktools.ui.screens

import android.Manifest
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.cell.Radio
import io.github.tamilselvanmsr.networktools.core.cell.Tower
import io.github.tamilselvanmsr.networktools.core.cell.TowerLocation
import io.github.tamilselvanmsr.networktools.core.cell.TowerLocator
import io.github.tamilselvanmsr.networktools.platform.CellSnapshot
import io.github.tamilselvanmsr.networktools.platform.SimStatus
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Fact
import io.github.tamilselvanmsr.networktools.ui.components.Line
import io.github.tamilselvanmsr.networktools.ui.components.LineChart
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.SignalBars
import io.github.tamilselvanmsr.networktools.ui.components.StatRow
import io.github.tamilselvanmsr.networktools.ui.components.Tag
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.metersText
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CellModel(application: Application) : ToolModel(application) {
    var snapshot by mutableStateOf<CellSnapshot?>(null)
        private set
    var history by mutableStateOf<Map<Int, List<Double?>>>(emptyMap())
        private set
    var aggressive by mutableStateOf(services.store.flag("cell.aggressive", true))
        private set
    var place by mutableStateOf<TowerLocation?>(null)
        private set
    val source get() = services.cells

    fun chooseAggressive(value: Boolean) {
        aggressive = value
        services.store.setFlag("cell.aggressive", value)
    }

    fun update(next: CellSnapshot) {
        if (snapshot?.towers?.filter { it.serving }?.map { it.key } != next.towers.filter { it.serving }.map { it.key }) place = null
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

    fun report(): String = snapshot?.towers.orEmpty().joinToString("\n\n") { tower ->
        buildString {
            appendLine("${if (tower.serving) "Serving" else "Neighbour"} ${tower.radio.label} ${tower.operator}".trim())
            facts(tower).forEach { (label, value) -> if (!value.isNullOrBlank()) appendLine("  $label: $value") }
            append("  Signal: ${tower.dbm ?: "?"} dBm")
        }
    }
}

private fun facts(tower: Tower): List<Pair<String, String?>> = listOf(
    "Network code" to listOf(tower.mcc, tower.mnc).filter { it.isNotEmpty() }.joinToString("-"),
    tower.nodeName to tower.nodeId?.toString(),
    "Sector" to tower.sector?.toString(),
    "Cell ID" to tower.cellId?.toString(),
    (if (tower.radio == Radio.LTE || tower.radio == Radio.NR) "Tracking area" else "Location area") to tower.areaCode?.toString(),
    (when (tower.radio) {
        Radio.LTE, Radio.NR -> "Physical cell ID"
        Radio.GSM -> "BSIC"
        else -> "Scrambling code"
    }) to tower.physicalId?.toString(),
    "Band" to tower.bandName,
    "Frequency" to tower.frequencyMhz?.let { String.format(Locale.US, "%.1f MHz down", it) },
    "Channel number" to tower.arfcn?.toString(),
    "Bandwidth" to tower.bandwidthKhz?.let { "${it / 1000.0} MHz" },
    "Distance to mast" to tower.distanceMeters?.let { if (it == 0) "Under 80 m" else "About ${metersText(it.toDouble())}" },
)

private fun level(tower: Tower): Int = when (tower.signalLabel) {
    "Strong" -> 4
    "Good" -> 3
    "Fair" -> 2
    "Weak" -> 1
    else -> 0
}

@Composable
fun CellScreen(onBack: () -> Unit, model: CellModel = viewModel()) {
    val context = LocalContext.current
    val permissions = rememberPermissions(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.READ_PHONE_STATE))
    val owner = LocalLifecycleOwner.current
    // Counting up starts over.
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(permissions.granted, model.aggressive, round) {
        if (permissions.granted) owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.source.watch(model.aggressive).collect(model::update) }
    }
    val snapshot = model.snapshot
    val towers = snapshot?.towers.orEmpty()
    ToolScreen(
        Tool.CELLS.title, onBack, onRefresh = if (permissions.granted) ({ round++ }) else null,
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
        for (sim in snapshot.sims) item { SimPanel(sim, model.history[sim.slot].orEmpty(), snapshot.sims.size > 1) }
        if (towers.isEmpty()) {
            item { Notice("The modem reports no cells. Check that location is on and airplane mode is off.", Tone.WARNING, action = "Location settings") { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } }
            return@ToolScreen
        }
        val serving = towers.filter { it.serving }
        item { SectionTitle(if (serving.size > 1) "Towers you are using" else "Tower you are using") }
        for (tower in serving) item(key = "serving-${tower.sim}-${tower.key}") { ServingPanel(tower) }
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
        itemsIndexed(others, key = { _, tower -> "other-${tower.sim}-${tower.key}" }) { index, tower -> ListRow(index == 0, index == others.lastIndex) { NeighbourRow(tower) } }
    }
}

@Composable
private fun SimPanel(sim: SimStatus, history: List<Double?>, several: Boolean) {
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
            }
            if (sim.bandwidths.size > 1) Fact("Combined carriers", sim.bandwidths.joinToString(" + ") { "${it / 1000}" } + " MHz")
        }
    }
}

@Composable
private fun ServingPanel(tower: Tower) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SignalBars(level(tower), "Signal ${tower.signalLabel}")
                Text("${tower.radio.generation} ${tower.radio.label}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text("${tower.dbm ?: "–"} dBm", style = MaterialTheme.typography.titleMedium)
            }
            val quality = listOfNotNull(tower.rsrp?.let { Triple("RSRP", "$it", "dBm") }, tower.rsrq?.let { Triple("RSRQ", "$it", "dB") }, tower.sinr?.let { Triple("SINR", "$it", "dB") })
            if (quality.isNotEmpty()) StatRow(*quality.toTypedArray())
            Column { facts(tower).forEach { (label, value) -> Fact(label, value, mono = value?.firstOrNull()?.isDigit() == true) } }
        }
    }
}

@Composable
private fun NeighbourRow(tower: Tower) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        SignalBars(level(tower), "Signal ${tower.signalLabel}")
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(listOf(tower.radio.label, tower.bandName, tower.operator).filter { it.isNotEmpty() }.joinToString("  "), style = MaterialTheme.typography.titleSmall)
            val identity = listOfNotNull(tower.nodeId?.let { "${tower.nodeName} $it" }, tower.physicalId?.let { "PCI $it" }, tower.frequencyMhz?.let { String.format(Locale.US, "%.1f MHz", it) })
            Text(identity.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("${tower.dbm ?: "–"}", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
    }
}
