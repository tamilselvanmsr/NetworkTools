package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.net.DnsClient
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.TargetParser
import io.github.tamilselvanmsr.networktools.core.scan.PortCatalog
import io.github.tamilselvanmsr.networktools.core.scan.PortResult
import io.github.tamilselvanmsr.networktools.core.scan.PortScanner
import io.github.tamilselvanmsr.networktools.core.scan.PortState
import io.github.tamilselvanmsr.networktools.core.scan.Protocol
import io.github.tamilselvanmsr.networktools.core.scan.ScanSpeed
import io.github.tamilselvanmsr.networktools.core.scan.ServiceDetector
import io.github.tamilselvanmsr.networktools.platform.AndroidBinder
import io.github.tamilselvanmsr.networktools.platform.AndroidLinkLayer
import io.github.tamilselvanmsr.networktools.ui.Arrive
import io.github.tamilselvanmsr.networktools.ui.Entry
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.HostField
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.RunButton
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Tag
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.millisText
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

enum class ScanProtocol(val label: String, val list: List<Protocol>) { TCP("TCP", listOf(Protocol.TCP)), UDP("UDP", listOf(Protocol.UDP)), BOTH("TCP and UDP", listOf(Protocol.TCP, Protocol.UDP)) }

data class HostScan(
    val target: String,
    val address: String = "",
    val name: String = "",
    val results: List<PortResult> = emptyList(),
    val closed: Int = 0,
    val silent: Int = 0,
    val note: String = "",
    val done: Boolean = false,
) {
    val open: List<PortResult> get() = results.filter { it.state == PortState.OPEN }
}

class PortsModel(application: Application) : ToolModel(application) {
    var target by mutableStateOf("")
    var preset by mutableStateOf(PortCatalog.Preset.COMMON)
    var custom by mutableStateOf("1-1024, 3389, 8000-8100")
    var protocol by mutableStateOf(ScanProtocol.TCP)
    var speed by mutableStateOf(ScanSpeed.NORMAL)
    var skipHostCheck by mutableStateOf(true)
    var skipNames by mutableStateOf(false)
    var shuffle by mutableStateOf(true)
    var identify by mutableStateOf(true)

    var hosts by mutableStateOf<List<HostScan>>(emptyList())
        private set
    var fraction by mutableStateOf(0f)
        private set
    var stage by mutableStateOf("")
        private set
    var seconds by mutableStateOf<Double?>(null)
        private set
    val recents: List<String> get() = services.store.recents("ports")

    override fun accept(argument: String) {
        stop()
        target = argument
        hosts = emptyList()
        seconds = null
    }

    private fun edit(target: String, change: (HostScan) -> HostScan) = synchronized(this) { hosts = hosts.map { if (it.target == target) change(it) else it } }

    fun scan() = begin {
        val targets = TargetParser.parse(target)
        require(targets.isNotEmpty()) { "Enter a host name, an address or a range." }
        val plan = protocol.list.associateWith { preset.ports(it, custom).also { ports -> if (shuffle) ports.shuffle() } }
        services.store.remember("ports", target)
        hosts = targets.map { HostScan(it) }
        fraction = 0f
        seconds = null
        val started = System.nanoTime()
        val total = targets.size.toLong() * plan.values.sumOf { it.size }
        val finished = AtomicLong()
        val lan = services.network.lanTarget()
        val gate = Semaphore(if (targets.size > 1) 6 else 1)
        val connections = if (targets.size > 1) maxOf(8, speed.connections / minOf(6, targets.size)) else speed.connections
        coroutineScope {
            for (name in targets) launch(Dispatchers.IO) {
                gate.withPermit {
                    val address = runCatching { InetAddress.getAllByName(name).let { all -> all.firstOrNull { it.address.size == 4 } ?: all.first() } }.getOrNull()
                    if (address == null) {
                        edit(name) { it.copy(note = "Name not found", done = true) }
                        finished.addAndGet(total / targets.size)
                        return@withPermit
                    }
                    val local = lan?.takeIf { (target, _) -> Ip.fromInet(address)?.let { it in target.subnet } == true }
                    val binder = if (local != null) AndroidBinder(local.second) else NetBinder.Default
                    edit(name) { it.copy(address = address.hostAddress.orEmpty()) }
                    if (!skipHostCheck && !answers(address, local?.second)) {
                        edit(name) { it.copy(note = "Did not answer, so it was skipped", done = true) }
                        finished.addAndGet(total / targets.size)
                        return@withPermit
                    }
                    if (!skipNames && Ip.isLiteral(name)) launch { DnsClient.reverse(services.network.dnsServer(), address)?.let { found -> edit(name) { it.copy(name = found) } } }
                    for ((kind, ports) in plan) scanHost(name, address, kind, ports, connections, binder) {
                        fraction = (finished.addAndGet(it.toLong()).toFloat() / total).coerceAtMost(1f)
                        stage = if (targets.size > 1) "${hosts.count { host -> host.done }} of ${targets.size} hosts done" else "${kind.name} port scan of $name"
                    }
                    if (identify) {
                        stage = "Identifying services"
                        identifyServices(name, address, binder)
                    }
                    edit(name) { it.copy(done = true) }
                }
            }
        }
        seconds = (System.nanoTime() - started) / 1e9
    }

    private suspend fun answers(address: InetAddress, network: android.net.Network?): Boolean {
        var alive = false
        Ip.fromInet(address)?.let { AndroidLinkLayer(network).sweep(listOf(it), 1500) { _, _, _ -> alive = true } }
        if (!alive) PortScanner.multi(listOf(address), PortCatalog.discovery, 16, 1500, isDone = { alive }) { if (it.state == PortState.OPEN || it.state == PortState.CLOSED) alive = true }
        return alive
    }

    private suspend fun scanHost(name: String, address: InetAddress, kind: Protocol, ports: IntArray, connections: Int, binder: NetBinder, onProgress: (Int) -> Unit) {
        val found = mutableListOf<PortResult>()
        var closed = 0
        var silent = 0
        var pending = 0
        val before = hosts.first { it.target == name }
        val record: (PortResult) -> Unit = { result ->
            synchronized(found) {
                pending++
                when (result.state) {
                    PortState.OPEN, PortState.OPEN_OR_FILTERED -> found += result
                    PortState.CLOSED -> closed++
                    PortState.FILTERED -> silent++
                }
                // Redrawing for each of 65,535 ports would take longer than scanning them.
                if (result.state == PortState.OPEN || pending >= 64) {
                    onProgress(pending)
                    pending = 0
                    edit(name) { it.copy(results = (before.results + found).sortedWith(order), closed = before.closed + closed, silent = before.silent + silent) }
                }
            }
        }
        if (kind == Protocol.TCP) {
            PortScanner.tcp(address, ports, connections, speed.timeoutMs, speed.retries, speed.pauseMs, binder, record)
        } else {
            PortScanner.udp(address, ports, connections, speed.timeoutMs, speed.retries, speed.pauseMs, binder, record)
        }
        onProgress(pending)
        edit(name) { it.copy(results = (before.results + found).sortedWith(order), closed = before.closed + closed, silent = before.silent + silent) }
    }

    private suspend fun identifyServices(name: String, address: InetAddress, binder: NetBinder) = coroutineScope {
        val gate = Semaphore(12)
        for (result in hosts.first { it.target == name }.open.filter { it.protocol == Protocol.TCP }) launchLimited(gate) {
            val service = withContext(Dispatchers.IO) { ServiceDetector.detect(address.hostAddress.orEmpty(), result.port, 3000, binder, hostHeader = name) } ?: return@launchLimited
            edit(name) { host -> host.copy(results = host.results.map { if (it === result) it.copy(service = service) else it }) }
        }
    }

    private fun CoroutineScope.launchLimited(gate: Semaphore, block: suspend () -> Unit) = launch { gate.withPermit { block() } }

    fun report(): String = buildString {
        for (host in hosts.filter { it.open.isNotEmpty() || hosts.size == 1 }) {
            appendLine("${host.target} ${if (host.address != host.target) "(${host.address})" else host.name}".trim())
            for (result in host.open) {
                appendLine("  ${result.port}/${result.protocol.name.lowercase()}  ${result.serviceName}  ${listOfNotNull(result.service?.product, result.service?.detail).filter { it.isNotEmpty() }.joinToString(" · ")}".trimEnd())
            }
            appendLine("  ${host.closed} closed, ${host.silent} gave no reply")
        }
    }

    private companion object {
        val order: Comparator<PortResult> = compareBy({ it.state }, { it.protocol }, { it.port })
    }
}

@Composable
fun PortsScreen(entry: Entry, onBack: () -> Unit, model: PortsModel = viewModel()) {
    val context = LocalContext.current
    Arrive(model, entry)
    KeepAwake(model.running)
    val idle = !model.running
    ToolScreen(
        Tool.PORTS.title, onBack,
        actions = { if (model.hosts.isNotEmpty()) IconButton(onClick = { context.shareText("port scan", model.report()) }) { Icon(Icons.Rounded.Share, contentDescription = "Share the results") } },
    ) {
        item {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HostField(model.target, { model.target = it }, "Host, address or range", enabled = idle, recents = model.recents, onGo = model::scan)
                    Choices(PortCatalog.Preset.entries, model.preset, { model.preset = it }, enabled = idle, title = "Ports: ${model.preset.summary}") { it.label }
                    if (model.preset == PortCatalog.Preset.CUSTOM) HostField(model.custom, { model.custom = it }, "Ports, such as 22, 80, 8000-8100", enabled = idle, keyboard = KeyboardType.Text)
                    Choices(ScanProtocol.entries, model.protocol, { model.protocol = it }, enabled = idle, title = "Protocol") { it.label }
                    Choices(ScanSpeed.entries, model.speed, { model.speed = it }, enabled = idle, title = speedText(model.speed)) { it.label }
                    RunButton(model.running, "Scan ports", model::scan, model::stop, enabled = model.target.isNotBlank())
                    if (model.running) {
                        LinearProgressIndicator(progress = { model.fraction }, modifier = Modifier.fillMaxWidth())
                        Text(model.stage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (idle) {
            item {
                Panel {
                    Toggle("Skip host check", "Scan even when the host does not answer, as many hide from ping", model.skipHostCheck) { model.skipHostCheck = it }
                    Toggle("Skip name lookup", "Do not ask DNS for the names of addresses", model.skipNames) { model.skipNames = it }
                    Toggle("Random order", "Mix up the ports instead of counting upwards", model.shuffle) { model.shuffle = it }
                    Toggle("Identify services", "Read banners, web titles, certificates and versions", model.identify) { model.identify = it }
                }
            }
        }
        model.error?.let { item { Notice(it, Tone.WARNING) } }
        if (model.hosts.isEmpty()) {
            item { EmptyState(Icons.Rounded.Radar, "Find open ports", "Works with names, addresses, ranges such as 192.168.1.1-50 and blocks such as 192.168.1.0/24. Scan only what you own or may test.") }
        }
        // With many targets, the ones with something to show come first and the silent ones are only counted.
        val shown = if (model.hosts.size == 1) model.hosts else model.hosts.filter { it.open.isNotEmpty() }
        if (model.hosts.size > 1) item { SectionTitle("${count(shown.size, "host")} with open ports", trailing = "of ${model.hosts.size}") }
        for (host in shown) {
            item(key = "head-${host.target}") { HostHeader(host, model.seconds) }
            val results = host.open + host.results.filter { it.state == PortState.OPEN_OR_FILTERED }.take(40)
            itemsIndexed(results, key = { _, result -> "${host.target}-${result.protocol}-${result.port}" }) { index, result -> ListRow(index == 0, index == results.lastIndex) { PortRow(result) } }
        }
    }
}

private fun speedText(speed: ScanSpeed): String = "Speed: ${speed.connections} at a time, ${speed.timeoutMs / 1000.0} s wait" + if (speed.retries > 0) ", ${count(speed.retries, "retry", "retries")}" else ""

@Composable
private fun HostHeader(host: HostScan, seconds: Double?) {
    Column(Modifier.padding(start = 4.dp, top = 8.dp)) {
        Text(host.target, style = MaterialTheme.typography.titleMedium)
        val address = listOf(host.address.takeIf { it != host.target }.orEmpty(), host.name).filter { it.isNotEmpty() }.joinToString("  ")
        if (address.isNotEmpty()) Text(address, style = AppTheme.mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val summary = host.note.ifEmpty { listOf("${host.open.size} open", "${host.closed} closed", "${host.silent} no reply").joinToString("  ·  ") + (seconds?.let { "  ·  %.1f s".format(it) } ?: "") }
        Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun PortRow(result: PortResult) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.widthIn(min = 52.dp)) {
            Text("${result.port}", style = AppTheme.mono.copy(fontWeight = FontWeight.SemiBold))
            Text(result.protocol.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(result.serviceName.ifEmpty { "Unknown service" }, style = MaterialTheme.typography.titleSmall)
                if (result.state == PortState.OPEN_OR_FILTERED) Tag("Open or filtered")
                risk(result)?.let { Tag(it, Tone.WARNING) }
            }
            val service = result.service
            for (line in listOfNotNull(service?.product, service?.detail, service?.tls?.let { "${it.protocol} · ${it.commonName}" }, service?.banner?.takeIf { service.product.isEmpty() && service.detail.isEmpty() }).filter { it.isNotBlank() }.distinct()) {
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        result.rttMs?.let { Text(millisText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Services that send passwords in the clear or let anyone in. */
private fun risk(result: PortResult): String? = when {
    result.state != PortState.OPEN -> null
    result.serviceName == "telnet" || result.serviceName == "ftp" -> "Not encrypted"
    result.serviceName == "adb" && result.service?.detail?.startsWith("Open") == true -> "Open to anyone"
    result.serviceName == "redis" && result.service?.detail == "No password set" -> "No password"
    result.serviceName == "mqtt" && result.service?.detail?.startsWith("Accepts") == true -> "No password"
    else -> null
}
