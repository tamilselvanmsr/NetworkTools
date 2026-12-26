package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.TargetParser
import io.github.tamilselvanmsr.networktools.core.ping.PingReply
import io.github.tamilselvanmsr.networktools.core.ping.PingStats
import io.github.tamilselvanmsr.networktools.platform.PingCommand
import io.github.tamilselvanmsr.networktools.ui.Arrive
import io.github.tamilselvanmsr.networktools.ui.Entry
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.DelayLabel
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.HostField
import io.github.tamilselvanmsr.networktools.ui.components.Line
import io.github.tamilselvanmsr.networktools.ui.components.LineChart
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.RunButton
import io.github.tamilselvanmsr.networktools.ui.components.ScopeTag
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.StatRow
import io.github.tamilselvanmsr.networktools.ui.components.Tag
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.addressStyle
import io.github.tamilselvanmsr.networktools.ui.components.breakable
import io.github.tamilselvanmsr.networktools.ui.components.millis
import io.github.tamilselvanmsr.networktools.ui.components.millisText
import io.github.tamilselvanmsr.networktools.ui.components.percent
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class PingMethod(val label: String) { ICMP("ICMP"), TCP("TCP port") }

class PingModel(application: Application) : ToolModel(application) {
    var target by mutableStateOf("")
    var method by mutableStateOf(PingMethod.ICMP)
    var port by mutableStateOf("443")
    var times by mutableStateOf(0)
    var interval by mutableStateOf(1000)
    var size by mutableStateOf(56)
    var hops by mutableStateOf(64)
    var replies by mutableStateOf<List<PingReply>>(emptyList())
        private set
    var address by mutableStateOf("")
        private set
    val recents: List<String> get() = services.store.recents("host")

    override fun accept(argument: String) {
        stop()
        target = argument
        run()
    }

    fun run() = begin {
        val host = TargetParser.hostOf(target)
        require(host.isNotEmpty()) { "Enter a host name or an address." }
        val number = port.toIntOrNull()?.takeIf { it in 1..65535 }
        require(method == PingMethod.ICMP || number != null) { "Enter a port between 1 and 65535." }
        replies = emptyList()
        address = ""
        val found = withContext(Dispatchers.IO) { InetAddress.getByName(host) }
        address = found.hostAddress.orEmpty()
        services.store.remember("host", host)
        val record: (PingReply) -> Unit = { reply -> replies = (replies + reply).takeLast(2000) }
        if (method == PingMethod.ICMP) PingCommand.icmp(found, times, interval, size, hops, 2000, record) else PingCommand.tcp(found, number!!, times, interval, 2000, record)
    }

    fun report(): String {
        val stats = PingStats.of(replies)
        return "Ping $target ($address)\n${stats.sent} sent, ${stats.received} received, ${percent(stats.lossPercent)} loss\n" +
            "min ${millis(stats.min)} / avg ${millis(stats.avg)} / max ${millis(stats.max)} ms, jitter ${millis(stats.jitter)} ms\n\n" +
            replies.joinToString("\n") { "#${it.sequence}  ${if (it.received) millisText(it.rttMs) else it.problem}" }
    }
}

@Composable
fun PingScreen(entry: Entry, onBack: () -> Unit, model: PingModel = viewModel()) {
    val context = LocalContext.current
    Arrive(model, entry)
    KeepAwake(model.running)
    val idle = !model.running
    val replies = model.replies
    ToolScreen(
        Tool.PING.title, onBack,
        actions = { if (replies.isNotEmpty()) IconButton(onClick = { context.shareText("ping result", model.report()) }) { Icon(Icons.Rounded.Share, contentDescription = "Share the result") } },
    ) {
        item {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HostField(model.target, { model.target = it }, "Host or address", enabled = idle, recents = model.recents, onGo = model::run)
                    RunButton(model.running, "Ping", model::run, model::stop, enabled = model.target.isNotBlank())
                }
            }
        }
        model.error?.let { item { Notice(it, Tone.WARNING) } }
        if (replies.isNotEmpty()) {
            item {
                val stats = PingStats.of(replies)
                Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.SettingsEthernet, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Text(model.address.breakable(), Modifier.weight(1f, fill = false), style = addressStyle)
                            ScopeTag(model.address)
                        }
                        StatRow(Triple("Average", if (stats.received > 0) millis(stats.avg) else "–", "ms"), Triple("Jitter", if (stats.received > 1) millis(stats.jitter) else "–", "ms"), Triple("Loss", percent(stats.lossPercent), ""))
                        val window = replies.takeLast(120)
                        LineChart(
                            listOf(Line("Latency", window.map { it.rttMs }, AppTheme.signals.series1)), { "${millis(it)} ms" },
                            "Latency of the last ${window.size} pings, average ${millis(stats.avg)} milliseconds, ${percent(stats.lossPercent)} lost", pointLabel = { "#${window[it].sequence}" },
                        )
                        StatRow(Triple("Best", if (stats.received > 0) millis(stats.min) else "–", "ms"), Triple("Worst", if (stats.received > 0) millis(stats.max) else "–", "ms"), Triple("95% below", if (stats.received > 0) millis(stats.p95) else "–", "ms"))
                    }
                }
            }
        } else if (idle && model.error == null) {
            item { EmptyState(Icons.Rounded.NetworkPing, "Time the round trip", "See how long a host takes to answer, how steady that is, and how many packets go missing.") }
        }
        if (idle) {
            item {
                Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Choices(PingMethod.entries, model.method, { model.method = it }, title = "Method") { it.label }
                        if (model.method == PingMethod.TCP) HostField(model.port, { model.port = it }, "Port", keyboard = KeyboardType.Number)
                        Choices(listOf(0, 5, 10, 50, 100), model.times, { model.times = it }, title = "How many") { if (it == 0) "Until stopped" else "$it" }
                        Choices(listOf(200, 500, 1000, 5000), model.interval, { model.interval = it }, title = "Every") { if (it < 1000) "$it ms" else "${it / 1000} s" }
                        if (model.method == PingMethod.ICMP) {
                            Choices(listOf(16, 56, 512, 1472, 8000), model.size, { model.size = it }, title = "Packet size") { "$it bytes" }
                            Choices(listOf(5, 16, 64, 128, 255), model.hops, { model.hops = it }, title = "Hop limit (TTL)") { "$it" }
                        }
                    }
                }
            }
        }
        if (replies.isNotEmpty()) {
            val recent = replies.asReversed().take(200)
            val local = !Ip.isPublic(model.address)
            item { SectionTitle("Replies", trailing = "${replies.count { it.received }} of ${replies.size}") }
            itemsIndexed(recent, key = { index, reply -> "${reply.sequence}-${recent.size - index}" }) { index, reply ->
                ListRow(index == 0, index == recent.lastIndex) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${reply.sequence}", Modifier.widthIn(min = 36.dp), style = AppTheme.mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(reply.from.ifEmpty { "–" }, Modifier.weight(1f), style = AppTheme.mono, maxLines = 1)
                        if (reply.received) {
                            reply.ttl?.let { Text("TTL $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            DelayLabel(reply.rttMs, far = !local)
                        } else {
                            Tag(reply.problem.ifEmpty { "Timed out" }, Tone.CRITICAL)
                        }
                    }
                }
            }
        }
    }
}
