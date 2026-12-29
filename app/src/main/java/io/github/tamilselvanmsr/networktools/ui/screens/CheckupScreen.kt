package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.checkup.Doctor
import io.github.tamilselvanmsr.networktools.core.checkup.Finding
import io.github.tamilselvanmsr.networktools.core.checkup.Health
import io.github.tamilselvanmsr.networktools.core.checkup.Medium
import io.github.tamilselvanmsr.networktools.core.checkup.Readings
import io.github.tamilselvanmsr.networktools.core.checkup.Report
import io.github.tamilselvanmsr.networktools.core.checkup.Stage
import io.github.tamilselvanmsr.networktools.platform.CheckupRun
import io.github.tamilselvanmsr.networktools.platform.CheckupStep
import io.github.tamilselvanmsr.networktools.platform.LinkKind
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.RunButton
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.ago
import io.github.tamilselvanmsr.networktools.ui.components.color
import io.github.tamilselvanmsr.networktools.ui.components.dateTime
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.theme.Tint

class CheckupModel(application: Application) : ToolModel(application) {
    var history by mutableStateOf(services.store.checkups())
        private set

    /** The one on the page: the one that has just ended, or an earlier one that somebody has picked. */
    var report by mutableStateOf<Report?>(null)
        private set
    var step by mutableStateOf<CheckupStep?>(null)
        private set

    /** Filling the line takes a lot of data, so over mobile data it waits for a yes. */
    var isFull by mutableStateOf(services.network.active().let { it.kind != LinkKind.MOBILE && !it.metered })

    fun run() = begin {
        report = null
        step = null
        try {
            val readings = CheckupRun(services.network, isFull) { step = it }.run()
            report = Doctor.examine(readings, history)
            history = (listOf(readings) + history).take(40)
            services.store.setCheckups(history)
        } finally {
            step = null
        }
    }

    fun show(readings: Readings) {
        report = Doctor.examine(readings, history.filter { it.at < readings.at })
    }

    fun clear() {
        history = emptyList()
        services.store.setCheckups(history)
    }
}

private val Health.tone: Tone
    get() = when (this) {
        Health.UNKNOWN -> Tone.NEUTRAL
        Health.GOOD -> Tone.GOOD
        Health.FAIR -> Tone.WARNING
        Health.BAD -> Tone.CRITICAL
    }

private val Health.icon: ImageVector
    get() = when (this) {
        Health.BAD -> Icons.Rounded.Error
        Health.FAIR -> Icons.Rounded.Warning
        else -> Icons.Rounded.CheckCircle
    }

private val Health.tint: Tint
    get() = when (this) {
        Health.UNKNOWN -> Tint.SLATE
        Health.GOOD -> Tint.GREEN
        Health.FAIR -> Tint.ORANGE
        Health.BAD -> Tint.RED
    }

@Composable
fun CheckupScreen(onBack: () -> Unit, open: Open, model: CheckupModel = viewModel()) {
    KeepAwake(model.running)
    val context = LocalContext.current
    val report = model.report
    ToolScreen(
        Tool.CHECKUP.title, onBack,
        actions = { if (report != null) IconButton(onClick = { context.shareText("check-up", report.write(dateTime(report.readings.at))) }) { Icon(Icons.Rounded.Share, contentDescription = "Share the report") } },
    ) {
        item(key = "chain") { ChainPanel(model, report) }
        model.error?.let { item(key = "error") { Notice(it, Tone.WARNING) } }
        if (report != null) {
            itemsIndexed(report.findings, key = { index, finding -> "finding-$index-${finding.title}" }) { index, finding -> FindingPanel(finding, isMain = index == 0, open) }
            item(key = "facts") { FactPanel("What was measured", *report.facts.map { fact(it.first, it.second) }.toTypedArray()) }
        }
        if (!model.running && model.history.isNotEmpty()) {
            item(key = "earlier") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Earlier check-ups", Modifier.weight(1f))
                    TextButton(onClick = model::clear) { Text("Clear") }
                }
            }
            itemsIndexed(model.history, key = { index, readings -> "${readings.at}-$index" }) { index, readings ->
                ListRow(index == 0, index == model.history.lastIndex) { EarlierRow(readings, model.history, readings.at == report?.readings?.at) { model.show(readings) } }
            }
        }
    }
}

/** The way from the phone to the internet with the state of each link, the verdict, and the button. */
@Composable
private fun ChainPanel(model: CheckupModel, report: Report?) {
    val step = model.step
    Panel(padding = PaddingValues(horizontal = 14.dp, vertical = 18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Chain(report, step?.stage, report?.readings?.medium)
            if (model.running) {
                val share by animateFloatAsState(step?.fraction ?: 0f, label = "share")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(step?.text ?: "Getting ready", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(progress = { share }, modifier = Modifier.fillMaxWidth())
                }
            } else if (report != null) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(report.headline, style = MaterialTheme.typography.headlineSmall)
                if (report.main == null) Text(report.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${dateTime(report.readings.at)}${report.readings.network.let { if (it.isEmpty()) "" else " · $it" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Is the internet slow?", style = MaterialTheme.typography.headlineSmall)
                Text("The app checks every step from this phone to the internet and tells you where the trouble is, and what helps.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RunButton(model.running, if (report == null) "Find out" else "Check again", model::run, model::stop)
            if (!model.running) Toggle("Fill the line as well", "Shows how fast it is and what chokes when it is busy. Takes 10 seconds, and on a fast line hundreds of megabytes", model.isFull) { model.isFull = it }
        }
    }
}

/** Five stops in a row. Each takes the colour of its health, and the one that is being looked at breathes. */
@Composable
private fun Chain(report: Report?, now: Stage?, medium: Medium?) {
    val isOnAir = medium == null || medium == Medium.WIFI
    val stages = Stage.entries.filter { it != Stage.WIFI || isOnAir }
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(1f, 0.35f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "alpha")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        stages.forEachIndexed { index, stage ->
            val health = report?.healthOf(stage) ?: Health.UNKNOWN
            val isNow = stage == now
            val color by animateColorAsState(if (isNow) MaterialTheme.colorScheme.primary else if (report == null) MaterialTheme.colorScheme.outline else health.tone.color(), label = "stage")
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "${stage.label}: ${if (isNow) "being checked" else health.label}" }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Wire(index > 0)
                    Box(Modifier.size(42.dp).alpha(if (isNow) breath else 1f).background(color.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) { Icon(stage.icon(medium), contentDescription = null, tint = color, modifier = Modifier.size(22.dp)) }
                    Wire(index < stages.lastIndex)
                }
                Text(stage.label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.size(8.dp).background(if (report == null) Color.Transparent else health.tone.color(), CircleShape))
            }
        }
    }
}

/** Half of the line between two stops. */
@Composable
private fun RowScope.Wire(isThere: Boolean) = Box(Modifier.weight(1f).height(2.dp).background(if (isThere) MaterialTheme.colorScheme.outlineVariant else Color.Transparent))

private fun Stage.icon(medium: Medium?): ImageVector = when (this) {
    Stage.PHONE -> Icons.Rounded.Smartphone
    Stage.WIFI -> Icons.Rounded.Wifi
    Stage.ROUTER -> if (medium == Medium.MOBILE) Icons.Rounded.SignalCellularAlt else Icons.Rounded.Router
    Stage.PROVIDER -> Icons.Rounded.Business
    Stage.INTERNET -> Icons.Rounded.Public
}

/** One matter: what it is, what it means, and what helps. */
@Composable
private fun FindingPanel(finding: Finding, isMain: Boolean, open: Open) {
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(finding.health.icon, active = isMain, tint = finding.health.tint)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Column {
                    Text("${finding.stage.label} · ${finding.health.label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(finding.title, style = MaterialTheme.typography.titleMedium)
                }
                Text(finding.text, style = MaterialTheme.typography.bodyMedium)
                if (finding.advice.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(top = 4.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium).padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("What helps", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Text(finding.advice, style = MaterialTheme.typography.bodyMedium)
                }
                if ("Wi-Fi scanner" in finding.advice) TextButton(onClick = { open(Tool.WIFI, "") }) { Text("Open the Wi-Fi scanner") }
            }
        }
    }
}

@Composable
private fun EarlierRow(readings: Readings, history: List<Readings>, isShown: Boolean, onClick: () -> Unit) {
    val report = remember(readings, history) { Doctor.examine(readings, history.filter { it.at < readings.at }) }
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Show", onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(report.health.tone.color(), CircleShape))
        Column(Modifier.weight(1f)) {
            Text(report.headline, style = MaterialTheme.typography.titleSmall, color = if (isShown) MaterialTheme.colorScheme.primary else Color.Unspecified, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(readings.network, ago(readings.at)).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        readings.downBps?.let { Text("↓ ${Report.speed(it)}", style = MaterialTheme.typography.bodyMedium) }
    }
}

/** The way to the check-up from the first page. */
@Composable
fun CheckupCard(onClick: () -> Unit) {
    Panel(Modifier.clip(MaterialTheme.shapes.large).clickable(onClick = onClick), padding = PaddingValues(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.MonitorHeart)
            Column(Modifier.weight(1f)) {
                Text("Is the internet slow?", style = MaterialTheme.typography.titleSmall)
                Text("Find out where the trouble is, and what helps", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}
