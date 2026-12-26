package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.speed.SpeedPhase
import io.github.tamilselvanmsr.networktools.core.speed.SpeedServer
import io.github.tamilselvanmsr.networktools.core.speed.SpeedState
import io.github.tamilselvanmsr.networktools.core.speed.SpeedTest
import io.github.tamilselvanmsr.networktools.platform.SpeedRecord
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.HostField
import io.github.tamilselvanmsr.networktools.ui.components.Line
import io.github.tamilselvanmsr.networktools.ui.components.LineChart
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.RunButton
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Stat
import io.github.tamilselvanmsr.networktools.ui.components.StatRow
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.bitRate
import io.github.tamilselvanmsr.networktools.ui.components.bitRateText
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.dateTime
import io.github.tamilselvanmsr.networktools.ui.components.millis
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme

enum class SpeedLoad(val label: String, val connections: Int) { LIGHT("One", 1), NORMAL("Six", 6), HEAVY("Sixteen", 16) }

class SpeedModel(application: Application) : ToolModel(application) {
    var state by mutableStateOf(SpeedState())
        private set
    var load by mutableStateOf(SpeedLoad.NORMAL)
    var seconds by mutableStateOf(10)
    var custom by mutableStateOf(false)
    var server by mutableStateOf(services.store.recents("speed").firstOrNull().orEmpty())
    var history by mutableStateOf(services.store.speedHistory())
        private set

    fun run() = begin {
        val destination = if (custom) {
            require(server.isNotBlank()) { "Enter the address of a LibreSpeed server." }
            services.store.remember("speed", server)
            SpeedServer.LibreSpeed(server.trim())
        } else {
            SpeedServer.Cloudflare
        }
        state = SpeedState()
        val connection = services.network.active()
        val result = SpeedTest(destination, load.connections, seconds) { state = it }.run()
        services.store.addSpeed(SpeedRecord(System.currentTimeMillis(), result.downloadBps ?: 0.0, result.uploadBps ?: 0.0, result.latencyMs ?: 0.0, connection.wifi?.ssid?.ifEmpty { null } ?: connection.kind.label))
        history = services.store.speedHistory()
    }

    fun clearHistory() {
        services.store.clearSpeed()
        history = emptyList()
    }
}

@Composable
fun SpeedScreen(onBack: () -> Unit, model: SpeedModel = viewModel()) {
    KeepAwake(model.running)
    val state = model.state
    val idle = !model.running
    ToolScreen(Tool.SPEED.title, onBack) {
        item {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    val (number, unit) = when {
                        state.phase == SpeedPhase.DOWNLOAD || state.phase == SpeedPhase.UPLOAD -> bitRate(state.currentBps)
                        state.phase == SpeedPhase.DONE -> bitRate(state.downloadBps ?: 0.0)
                        else -> "–" to "Mbps"
                    }
                    val label = if (state.phase == SpeedPhase.DONE) "Download" else if (model.running) state.phase.label else "Ready"
                    Stat(label, number, unit = unit, style = MaterialTheme.typography.displayMedium)
                    if (model.running) LinearProgressIndicator(progress = { if (state.phase == SpeedPhase.LATENCY) 0f else state.fraction }, modifier = Modifier.fillMaxWidth())
                    val series = if (state.phase == SpeedPhase.UPLOAD) state.uploadSeries else state.downloadSeries
                    if (series.size > 2 && state.phase != SpeedPhase.DONE) {
                        val color = if (state.phase == SpeedPhase.UPLOAD) AppTheme.signals.series2 else AppTheme.signals.series1
                        LineChart(listOf(Line(state.phase.label, series, color)), ::bitRateText, "${state.phase.label}, now ${bitRateText(state.currentBps)}", pointLabel = { "${(it + 1) / 5.0} s" })
                    }
                    if (state.phase != SpeedPhase.IDLE) {
                        StatRow(
                            Triple("Download", state.downloadBps?.let { bitRate(it).first } ?: "–", state.downloadBps?.let { bitRate(it).second }.orEmpty()),
                            Triple("Upload", state.uploadBps?.let { bitRate(it).first } ?: "–", state.uploadBps?.let { bitRate(it).second }.orEmpty()),
                            Triple("Latency", state.latencyMs?.let(::millis) ?: "–", "ms"),
                        )
                    }
                    RunButton(model.running, if (state.phase == SpeedPhase.DONE) "Test again" else "Start test", model::run, model::stop)
                }
            }
        }
        model.error?.let { item { Notice(it, Tone.WARNING) } }
        if (state.phase == SpeedPhase.DONE) {
            item {
                Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        for ((name, series, color, bytes) in listOf(Quad("Download", state.downloadSeries, AppTheme.signals.series1, state.downloadBytes), Quad("Upload", state.uploadSeries, AppTheme.signals.series2, state.uploadBytes))) {
                            Row {
                                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                Text("${bytesText(bytes)} used", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            LineChart(listOf(Line(name, series, color)), ::bitRateText, "$name speed over the test", height = 110.dp, pointLabel = { "${(it + 1) / 5.0} s" })
                        }
                    }
                }
            }
            item {
                Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatRow(Triple("Jitter", state.jitterMs?.let(::millis) ?: "–", "ms"), Triple("While downloading", state.downloadLatencyMs?.let(::millis) ?: "–", "ms"), Triple("While uploading", state.uploadLatencyMs?.let(::millis) ?: "–", "ms"))
                        state.grade?.let { grade ->
                            Text("Under load: $grade", style = MaterialTheme.typography.titleSmall)
                            Text(bufferText(state), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (state.serverPlace.isNotEmpty()) Text("Measured against Cloudflare in ${state.serverPlace}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (idle) {
            item {
                Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Choices(listOf(false, true), model.custom, { model.custom = it }, title = "Server") { if (it) "My LibreSpeed server" else "Cloudflare" }
                        if (model.custom) HostField(model.server, { model.server = it }, "Server address")
                        Choices(SpeedLoad.entries, model.load, { model.load = it }, title = "Connections at once") { it.label }
                        Choices(listOf(5, 10, 20), model.seconds, { model.seconds = it }, title = "Length of each part") { "$it s" }
                        Text("A test uses as much data as your line can carry in that time, which can be hundreds of megabytes on a fast connection.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (model.history.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Earlier tests", Modifier.weight(1f))
                    TextButton(onClick = model::clearHistory, enabled = idle) { Text("Clear") }
                }
            }
            itemsIndexed(model.history, key = { index, record -> "${record.time}-$index" }) { index, record ->
                ListRow(index == 0, index == model.history.lastIndex) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(record.network, style = MaterialTheme.typography.titleSmall)
                            Text(dateTime(record.time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("↓ ${bitRateText(record.downloadBps)}", style = MaterialTheme.typography.bodyMedium)
                            Text("↑ ${bitRateText(record.uploadBps)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

private fun bufferText(state: SpeedState): String {
    val added = state.addedLatencyMs ?: return ""
    val effect = when {
        added < 30 -> "Calls and games stay smooth while the line is busy."
        added < 60 -> "Calls stay usable while the line is busy."
        added < 200 -> "Calls and games may stutter while the line is busy."
        else -> "Expect calls and games to break up while the line is busy. A router with smart queue management (SQM) helps."
    }
    return "${millis(added)} ms of extra delay when the connection is full. $effect"
}
