package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Route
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.net.DnsClient
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.IpInfoClient
import io.github.tamilselvanmsr.networktools.core.net.TargetParser
import io.github.tamilselvanmsr.networktools.core.trace.AsnLookup
import io.github.tamilselvanmsr.networktools.core.trace.Hop
import io.github.tamilselvanmsr.networktools.core.trace.Traceroute
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.TraceMethod
import io.github.tamilselvanmsr.networktools.platform.traceEngine
import io.github.tamilselvanmsr.networktools.ui.Arrive
import io.github.tamilselvanmsr.networktools.ui.Entry
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.DelayLabel
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.HostField
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.RangeBar
import io.github.tamilselvanmsr.networktools.ui.components.RunButton
import io.github.tamilselvanmsr.networktools.ui.components.ScopeTag
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.millisText
import io.github.tamilselvanmsr.networktools.ui.components.percent
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TraceModel(application: Application) : ToolModel(application) {
    var target by mutableStateOf("")
    var method by mutableStateOf(TraceMethod.ICMP)
    var maxHops by mutableStateOf(30)
    var keepGoing by mutableStateOf(false)
    var locate by mutableStateOf(services.store.flag("trace.locate", true))
        private set
    var hops by mutableStateOf<List<Hop>>(emptyList())
        private set
    var address by mutableStateOf("")
        private set
    var rounds by mutableStateOf(0)
        private set
    var reached by mutableStateOf(false)
        private set
    var exact by mutableStateOf(true)
        private set
    val recents: List<String> get() = services.store.recents("host")

    override fun accept(argument: String) {
        stop()
        target = argument
        run()
    }

    fun chooseLocate(value: Boolean) {
        locate = value
        services.store.setFlag("trace.locate", value)
    }

    fun run() = begin {
        val host = TargetParser.hostOf(target)
        require(host.isNotEmpty()) { "Enter a host name or an address." }
        hops = emptyList()
        rounds = 0
        reached = false
        val found = withContext(Dispatchers.IO) { InetAddress.getByName(host) }
        address = found.hostAddress.orEmpty()
        services.store.remember("host", host)
        val engine = traceEngine(method)
        exact = engine.exactTiming
        val trace = Traceroute(found, engine, maxHops, 2000)
        val described = ConcurrentHashMap.newKeySet<String>()
        val server = services.network.dnsServer()
        do {
            trace.round {
                hops = trace.route
                reached = trace.reached
                for (hop in trace.route) hop.address?.takeIf { described.add(it) }?.let { launch(Dispatchers.IO) { describe(trace, it, server) } }
            }
            rounds++
            if (keepGoing || rounds < 3) delay(if (keepGoing) 700 else 200)
        } while (keepGoing || rounds < 3)
    }

    private fun describe(trace: Traceroute, address: String, server: String) {
        DnsClient.reverse(server, InetAddress.getByName(address))?.let { name -> trace.describe(address) { it.copy(name = name) } }
        hops = trace.route
        AsnLookup.find(address, server)?.let { asn -> trace.describe(address) { it.copy(asn = asn) } }
        hops = trace.route
        if (locate && Ip.isPublic(address)) {
            runCatching { IpInfoClient.lookup(address) }.getOrNull()?.let { info -> trace.describe(address) { it.copy(location = info.place) } }
            hops = trace.route
        }
    }

    fun report(): String = "Traceroute to $target ($address)\n" + hops.joinToString("\n") { hop ->
        "${hop.ttl.toString().padStart(2)}  ${(hop.address ?: "*").padEnd(16)}  ${millisText(hop.average).padEnd(9)}  ${percent(hop.lossPercent)} loss  ${listOf(hop.name, hop.asn?.let { "AS${it.number} ${it.owner}" }.orEmpty(), hop.location).filter { it.isNotEmpty() }.joinToString("  ")}".trimEnd()
    }
}

@Composable
fun TraceScreen(entry: Entry, onBack: () -> Unit, open: Open, model: TraceModel = viewModel()) {
    val context = LocalContext.current
    Arrive(model, entry)
    KeepAwake(model.running)
    val idle = !model.running
    ToolScreen(
        Tool.TRACE.title, onBack,
        actions = { if (model.hops.isNotEmpty()) IconButton(onClick = { context.shareText("traceroute", model.report()) }) { Icon(Icons.Rounded.Share, contentDescription = "Share the route") } },
    ) {
        item {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HostField(model.target, { model.target = it }, "Host or address", enabled = idle, recents = model.recents, onGo = model::run)
                    RunButton(model.running, "Trace route", model::run, model::stop, enabled = model.target.isNotBlank())
                }
            }
        }
        model.error?.let { item { Notice(it, Tone.WARNING) } }
        val hops = model.hops
        if (hops.isEmpty() && idle && model.error == null) item { EmptyState(Icons.Rounded.Route, "Follow the path", "Lists every router between this phone and a host, who runs it, and where delay or loss begins.") }
        if (idle) {
            item {
                Panel {
                    Choices(TraceMethod.entries, model.method, { model.method = it }, title = "Probe with") { it.label }
                    Choices(listOf(15, 30, 64), model.maxHops, { model.maxHops = it }, Modifier.padding(top = 8.dp), title = "Longest route") { "$it hops" }
                    Toggle("Keep measuring", "Probe every hop again and again until stopped, like mtr", model.keepGoing) { model.keepGoing = it }
                    Toggle("Show locations", "Sends the routers' public addresses to ipwho.is", model.locate, onChange = model::chooseLocate)
                }
            }
        }
        if (hops.isNotEmpty()) {
            item {
                val state = if (model.reached) "Reached" else if (model.running) "Tracing" else "Did not reach the host"
                SectionTitle("$state · ${count(hops.size, "hop")}", trailing = count(model.rounds, "round"))
            }
            if (!model.exact) item { Notice("Before Android 12, times include starting the ping command, so they read a little high.") }
            val scale = hops.mapNotNull { it.worst }.maxOrNull() ?: 1.0
            itemsIndexed(hops, key = uniqueKeys(hops) { hop -> hop.ttl }) { index, hop ->
                ListRow(index == 0, index == hops.lastIndex) { HopRow(hop, scale) { hop.address?.let { open(Tool.WHOIS, it) } } }
            }
        }
    }
}

@Composable
private fun HopRow(hop: Hop, scale: Double, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = hop.address != null, onClickLabel = "Look up this address", onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(24.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape), contentAlignment = Alignment.Center) { Text("${hop.ttl}", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(hop.address ?: "No reply", Modifier.weight(1f), style = AppTheme.mono.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (hop.address == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                hop.address?.let { address ->
                    ScopeTag(address)
                    DelayLabel(hop.average, far = Ip.isPublic(address))
                }
            }
            if (hop.name.isNotEmpty()) Text(hop.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val owner = listOf(hop.asn?.let { "AS${it.number} ${it.owner}" }.orEmpty(), hop.location).filter { it.isNotEmpty() }.joinToString("  ·  ")
            if (owner.isNotEmpty()) Text(owner, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (hop.address != null) RangeBar(hop.best, hop.average, hop.worst, scale, Modifier.padding(top = 2.dp))
            val notes = listOf(if (hop.lossPercent > 0 && hop.address != null) "${percent(hop.lossPercent)} lost" else "", hop.problem, if (hop.addresses.size > 1) "${hop.addresses.size} routers share this hop" else "").filter { it.isNotEmpty() }
            if (notes.isNotEmpty()) Text(notes.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}
