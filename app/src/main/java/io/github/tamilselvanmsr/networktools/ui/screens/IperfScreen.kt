package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.iperf.IperfClient
import io.github.tamilselvanmsr.networktools.core.iperf.IperfConfig
import io.github.tamilselvanmsr.networktools.core.iperf.IperfDirection
import io.github.tamilselvanmsr.networktools.core.iperf.IperfInterval
import io.github.tamilselvanmsr.networktools.core.iperf.IperfReport
import io.github.tamilselvanmsr.networktools.core.iperf.IperfServer
import io.github.tamilselvanmsr.networktools.core.iperf.IperfSecond
import io.github.tamilselvanmsr.networktools.core.iperf.IperfSide
import io.github.tamilselvanmsr.networktools.core.iperf.perSecond
import io.github.tamilselvanmsr.networktools.core.net.TargetParser
import io.github.tamilselvanmsr.networktools.core.runClosing
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.HostField
import io.github.tamilselvanmsr.networktools.ui.components.Legend
import io.github.tamilselvanmsr.networktools.ui.components.Line
import io.github.tamilselvanmsr.networktools.ui.components.LineChart
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.RunButton
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.StatRow
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.bitRate
import io.github.tamilselvanmsr.networktools.ui.components.bitRateText
import io.github.tamilselvanmsr.networktools.ui.components.byteRate
import io.github.tamilselvanmsr.networktools.ui.components.byteRateText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.megabytes
import io.github.tamilselvanmsr.networktools.ui.components.millis
import io.github.tamilselvanmsr.networktools.ui.components.percent
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme

class IperfModel(application: Application) : ToolModel(application) {
    var serving by mutableStateOf(false)
    var host by mutableStateOf("")
    var port by mutableStateOf("5201")
    var udp by mutableStateOf(false)
    var direction by mutableStateOf(IperfDirection.DOWNLOAD)
    var streams by mutableStateOf(1)
    var seconds by mutableStateOf(10)
    var megabits by mutableStateOf("")
    var intervals by mutableStateOf<List<IperfInterval>>(emptyList())
        private set
    var report by mutableStateOf<IperfReport?>(null)
        private set
    var status by mutableStateOf("")
        private set
    val recents: List<String> get() = services.store.recents("iperf")
    val address: String get() = services.network.lanTarget()?.target?.selfIp ?: services.network.active().ipv4

    private fun portNumber(): Int = port.toIntOrNull()?.takeIf { it in 1024..65535 } ?: throw IllegalArgumentException("Enter a port between 1024 and 65535.")

    fun run() = begin {
        intervals = emptyList()
        report = null
        status = ""
        val number = portNumber()
        if (serving) {
            val server = IperfServer(number, { status = it }, { intervals = if (it.second < 1) listOf(it) else intervals + it }, { report = it })
            runClosing(server) { server.run() }
        } else {
            val target = TargetParser.hostOf(host)
            require(target.isNotEmpty()) { "Enter the address of an iperf3 server." }
            val rate = megabits.toDoubleOrNull()?.takeIf { it > 0 } ?: 0.0
            services.store.remember("iperf", target)
            val client = IperfClient(IperfConfig(target, number, udp, direction, streams, seconds, (rate * 1e6).toLong())) { intervals = intervals + it }
            report = runClosing(client) { client.run() }
        }
    }
}

@Composable
fun IperfScreen(onBack: () -> Unit, model: IperfModel = viewModel()) {
    KeepAwake(model.running)
    val idle = !model.running
    val list = rememberLazyListState()
    // The form fills most phones, so the results, or what went wrong, would appear unseen below it.
    val stage = if (model.report != null) 2 else if (model.intervals.isNotEmpty() || model.error != null) 1 else 0
    var followed by remember { mutableStateOf(stage) }
    LaunchedEffect(stage) {
        if (stage > followed) list.animateScrollToItem(1)
        followed = stage
    }
    ToolScreen(Tool.IPERF.title, onBack, state = list) {
        item {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Choices(listOf(false, true), model.serving, { model.serving = it }, enabled = idle) { if (it) "Be the server" else "Connect to a server" }
                    if (!model.serving) {
                        HostField(model.host, { model.host = it }, "iperf3 server", enabled = idle, recents = model.recents, onGo = model::run)
                        Choices(IperfDirection.entries, model.direction, { model.direction = it }, enabled = idle, title = "Direction") { it.label }
                        Choices(listOf(false, true), model.udp, { model.udp = it }, enabled = idle, title = "Protocol") { if (it) "UDP" else "TCP" }
                        Choices(listOf(1, 2, 4, 8, 16), model.streams, { model.streams = it }, enabled = idle, title = "Parallel streams") { "$it" }
                        Choices(listOf(5, 10, 30, 60), model.seconds, { model.seconds = it }, enabled = idle, title = "Length") { "$it s" }
                        HostField(model.megabits, { model.megabits = it }, if (model.udp) "Rate in Mbps (10 if empty)" else "Limit in Mbps (none if empty)", enabled = idle, keyboard = KeyboardType.Decimal)
                    }
                    HostField(model.port, { model.port = it }, "Port", enabled = idle, keyboard = KeyboardType.Number)
                    RunButton(model.running, if (model.serving) "Start server" else "Run test", model::run, model::stop, enabled = model.serving || model.host.isNotBlank())
                }
            }
        }
        model.error?.let { item { Notice(it, Tone.WARNING) } }
        if (model.serving && model.running) item { Notice("${model.status}. On the other device run:\niperf3 -c ${model.address} -p ${model.port}", Tone.GOOD) }
        if (model.serving && idle) item { Notice("Run this on a second phone or computer to measure the speed between the two, without the internet in the way.") }
        val intervals = model.intervals
        if (intervals.isNotEmpty()) {
            item {
                val sends = intervals.any { it.sentBps > 0 }
                val receives = intervals.any { it.receivedBps > 0 }
                val lines = buildList {
                    if (receives) add(Line("Receiving", intervals.map { it.receivedBps }, AppTheme.signals.series1))
                    if (sends) add(Line("Sending", intervals.map { it.sentBps }, AppTheme.signals.series2))
                }
                Panel {
                    if (lines.isNotEmpty()) {
                        Legend(lines.map { line -> "${line.name} ${bitRateText(line.values.last() ?: 0.0)} · ${byteRateText((line.values.last() ?: 0.0) / 8)}" to line.color }, Modifier.padding(bottom = 10.dp))
                        LineChart(lines, ::bitRateText, "Throughput during the test", pointLabel = { "%.1f s".format(intervals[it].second) })
                    }
                }
            }
        }
        model.report?.let { report ->
            report.download?.let { item { SideResult("Received by this phone", it, report) } }
            report.upload?.let { item { SideResult("Sent by this phone", it, report) } }
        }
        if (intervals.isNotEmpty()) {
            item { SectionTitle("Second by second", trailing = "Transfer and speed") }
            val seconds = intervals.perSecond()
            itemsIndexed(seconds) { index, second -> ListRow(index == 0, index == seconds.lastIndex) { SecondRow(second) } }
        }
    }
}

/** How much went through in one second, and how fast. */
@Composable
private fun SecondRow(second: IperfSecond) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${second.second - 1}–${second.second} s", Modifier.widthIn(min = 56.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            for ((label, bytes, bps) in listOf(Triple("Received", second.receivedBytes, second.receivedBps), Triple("Sent", second.sentBytes, second.sentBps))) if (bytes > 0) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (second.receivedBytes > 0 && second.sentBytes > 0) Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${megabytes(bytes)} MB", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
                    Text(bitRateText(bps), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
                }
            }
            if (second.receivedBytes <= 0 && second.sentBytes <= 0) Text("Nothing", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SideResult(title: String, side: IperfSide, report: IperfReport) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            val (number, unit) = bitRate(side.bitsPerSecond)
            val (bytes, byteUnit) = byteRate(side.bitsPerSecond / 8)
            StatRow(Triple("Speed", number, unit), Triple("Same in bytes", bytes, byteUnit))
            StatRow(Triple("Transferred", megabytes((if (side.bytesReceived > 0) side.bytesReceived else side.bytesSent).toDouble()), "MB"), Triple("Time", "%.1f".format(side.seconds), "s"))
            if (report.udp) StatRow(Triple("Jitter", millis(side.jitterMs), "ms"), Triple("Lost", percent(side.lossPercent), ""), Triple("Packets", "${side.packets}", ""))
            Text("${report.peer} · ${if (report.udp) "UDP" else "TCP"} · ${count(report.streams, "stream")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
