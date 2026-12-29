package io.github.tamilselvanmsr.networktools.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.ServiceHealth
import io.github.tamilselvanmsr.networktools.core.net.WebService
import io.github.tamilselvanmsr.networktools.platform.LinkKind
import io.github.tamilselvanmsr.networktools.platform.ProblemKind
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.OverviewModel
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolGroup
import io.github.tamilselvanmsr.networktools.ui.components.AddressGrid
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Legend
import io.github.tamilselvanmsr.networktools.ui.components.Line
import io.github.tamilselvanmsr.networktools.ui.components.LineChart
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PathView
import io.github.tamilselvanmsr.networktools.ui.components.Refreshable
import io.github.tamilselvanmsr.networktools.ui.components.Sparkline
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ago
import io.github.tamilselvanmsr.networktools.ui.components.byteRateText
import io.github.tamilselvanmsr.networktools.ui.components.color
import io.github.tamilselvanmsr.networktools.ui.components.millisText
import io.github.tamilselvanmsr.networktools.ui.signalPercent
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

enum class HomeTab(val title: String, val icon: ImageVector) { OVERVIEW("Overview", Icons.Rounded.Hub), SERVERS("Servers", Icons.Rounded.Storage), CONTROL("Control", Icons.Rounded.SettingsRemote), TOOLS("Tools", Icons.Rounded.Apps) }

@Composable
fun HomeScreen(open: Open, overview: OverviewModel, lan: LanModel, tab: HomeTab, onTab: (HomeTab) -> Unit) {
    // Back leads to the first page before it leaves the app.
    BackHandler(enabled = tab != HomeTab.OVERVIEW) { onTab(HomeTab.OVERVIEW) }
    val tabs = HomeTab.entries
    val pager = rememberPagerState(tab.ordinal) { tabs.size }
    val tell by rememberUpdatedState(onTab)
    val scope = rememberCoroutineScope()
    // A touch on the bar moves the pages, and a swipe over the pages moves the bar.
    LaunchedEffect(tab) { if (pager.settledPage != tab.ordinal) pager.animateScrollToPage(tab.ordinal) }
    LaunchedEffect(pager) {
        snapshotFlow { if (pager.isScrollInProgress) -1 else pager.currentPage }.drop(1).collectLatest { page ->
            if (page < 0) return@collectLatest
            // Between two touches in quick succession, the pages stand still for a moment.
            delay(40)
            tell(tabs[page])
        }
    }
    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
                tabs.forEach { item -> NavigationBarItem(selected = pager.targetPage == item.ordinal, onClick = {
                    scope.launch { pager.animateScrollToPage(item.ordinal) }
                    onTab(item)
                }, icon = { Icon(item.icon, contentDescription = null) }, label = { Text(item.title) }) }
            }
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        // The status bar's height stays outside the scrolling part, so nothing slides under the clock.
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        HorizontalPager(pager, Modifier.fillMaxSize().padding(padding).padding(top = insets.calculateTopPadding()), key = { tabs[it] }) { page ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                when (tabs[page]) {
                    HomeTab.OVERVIEW -> OverviewPage(open, overview, lan)
                    HomeTab.SERVERS -> ServersPage(open, lan)
                    HomeTab.CONTROL -> ControlPage(open, lan)
                    HomeTab.TOOLS -> ToolsPage(open)
                }
            }
        }
    }
}

@Composable
private fun OverviewPage(open: Open, overview: OverviewModel, lan: LanModel) {
    val scope = rememberCoroutineScope()
    Refreshable({
        lan.lookAgain()
        scope.launch(Problems.handler) { overview.examine() }
        scope.launch(Problems.handler) { overview.checkServices() }
    }, Modifier.fillMaxSize(), overview.looking) { OverviewList(open, overview, lan) }
}

@Composable
private fun OverviewList(open: Open, overview: OverviewModel, lan: LanModel, problems: ProblemsModel = viewModel()) {
    LaunchedEffect(Unit) { problems.look(isPage = false) }
    LazyColumn(Modifier.fillMaxSize().widthIn(max = 640.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        problems.fresh?.let { problem ->
            item(key = "problem") {
                Notice("${problem.kind.title} ${ago(problem.time)}. A report says what happened, so that it can be fixed.", Tone.WARNING, action = "Look at the report") {
                    problems.dismiss()
                    open(Tool.PROBLEMS, "")
                }
            }
        }
        item {
            val path = internetPath(overview, lan.entries.firstOrNull { it.device.isGateway || it.device.ip == overview.connection.gateway }, open)
            Panel { PathView(path.nodes, path.links) }
        }
        item(key = "check-up") { CheckupCard { open(Tool.CHECKUP, "") } }
        if (overview.connection.kind != LinkKind.NONE) item { ServicesPanel(overview.health) }
        val wifi = overview.connection.wifi
        val subnet = lan.subnet.takeIf { lan.chosen?.isShared != true }
        if (wifi != null || subnet != null) item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (wifi != null) {
                    val rssi = overview.signal.lastOrNull { it != null }?.toInt() ?: wifi.rssi
                    DashCard("Wi-Fi signal", "${signalPercent(rssi)}%", "$rssi dBm · ${signalWord(rssi)}", Modifier.weight(1f), { open(Tool.WIFI, "") }) {
                        Sparkline(overview.signal, -95.0..-35.0, OverviewModel.SAMPLES, "Signal strength over the last minute, now $rssi dBm", Modifier.weight(1f).heightIn(min = 72.dp))
                    }
                }
                if (subnet != null) {
                    val online = lan.online
                    val offline = lan.offline
                    DashCard("Local network", if (online.isEmpty()) "Looking…" else "${online.size} online", if (offline.isEmpty() || online.isEmpty()) "$subnet" else "${offline.size} offline · $subnet", Modifier.weight(1f), { open(Tool.LAN, "") }) {
                        fun addresses(entries: List<LanEntry>) = entries.mapNotNull { Ip.parseV4(it.device.ip) }.toSet()
                        AddressGrid(subnet, addresses(online), addresses(offline), subnet.address)
                    }
                }
            }
        }
        if (overview.connection.kind != LinkKind.NONE) item { TrafficPanel(overview) { open(Tool.USAGE, "") } }
    }
}

private fun signalWord(rssi: Int): String = when {
    rssi >= -55 -> "excellent"
    rssi >= -67 -> "good"
    rssi >= -77 -> "fair"
    else -> "weak"
}

@Composable
private fun DashCard(title: String, value: String, detail: String, modifier: Modifier, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxHeight().clip(MaterialTheme.shapes.large).clickable(onClick = onClick), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            content()
        }
    }
}

private fun ServiceHealth.State.tone(): Tone = when (this) {
    ServiceHealth.State.CHECKING -> Tone.NEUTRAL
    ServiceHealth.State.UP -> Tone.GOOD
    ServiceHealth.State.SLOW -> Tone.WARNING
    ServiceHealth.State.DOWN -> Tone.CRITICAL
}

@Composable
private fun ServicesPanel(health: Map<WebService, ServiceHealth>) {
    var chosen by remember { mutableStateOf<WebService?>(null) }
    val waiting = ServiceHealth(ServiceHealth.State.CHECKING)
    Panel(padding = PaddingValues(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WebService.entries.forEach { service ->
                val state = health[service] ?: waiting
                Column(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.small).background(if (chosen == service) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClickLabel = "Details") { chosen = service.takeIf { it != chosen } }.semantics { contentDescription = "${service.title}: ${state.state.label}" }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(service.short, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Box(Modifier.size(8.dp).background(state.state.tone().color(), CircleShape))
                }
            }
        }
        val service = chosen
        val text = if (service != null) {
            val state = health[service] ?: waiting
            listOf(service.title, state.note.ifEmpty { state.state.label }, state.millis?.let { "answered in ${millisText(it)}" }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")
        } else {
            val states = WebService.entries.map { (health[it] ?: waiting).state }
            val down = WebService.entries.filter { health[it]?.state == ServiceHealth.State.DOWN }
            when {
                states.any { it == ServiceHealth.State.CHECKING } -> "Checking the big web services"
                down.size == states.size -> "None of the big web services can be reached"
                down.isNotEmpty() -> "Not reachable: ${down.joinToString { it.title }}"
                states.any { it == ServiceHealth.State.SLOW } -> "All reachable, some answer slowly"
                else -> "All ${states.size} web services answer"
            }
        }
        Text(text, Modifier.padding(start = 2.dp, top = 9.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TrafficPanel(overview: OverviewModel, onClick: () -> Unit) {
    val samples = overview.traffic
    // A full minute from the start: the empty part fills up from the right.
    val empty = List(OverviewModel.SAMPLES - samples.size) { null }
    val last = samples.lastOrNull()
    Panel(Modifier.clip(MaterialTheme.shapes.large).clickable(onClickLabel = "Show the traffic of every app", onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Traffic of this phone", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("By app", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Legend(
            listOf("Download ${byteRateText(last?.received ?: 0.0)}" to AppTheme.signals.series1, "Upload ${byteRateText(last?.sent ?: 0.0)}" to AppTheme.signals.series2), Modifier.padding(top = 6.dp, bottom = 10.dp),
        )
        LineChart(
            listOf(Line("Download", empty + samples.map { it.received }, AppTheme.signals.series1), Line("Upload", empty + samples.map { it.sent }, AppTheme.signals.series2)),
            ::byteRateText, "Traffic over the last minute", height = 110.dp, missing = "–", atLeast = 10_000.0, showGaps = false, pointLabel = { "${OverviewModel.SAMPLES - 1 - it} s ago" },
        )
    }
}

/** Two columns on every phone, however narrow, and more where there is room. */
private object ToolColumns : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val columns = maxOf(2, (availableSize + spacing) / (170.dp.roundToPx() + spacing))
        val width = (availableSize - spacing * (columns - 1)) / columns
        return List(columns) { width }
    }
}

@Composable
private fun ToolsPage(open: Open, problems: ProblemsModel = viewModel()) {
    LaunchedEffect(Unit) { problems.look(isPage = false) }
    // Nobody needs to think of crashes as long as there are none.
    val hasCrashed = problems.all.orEmpty().any { (it.kind == ProblemKind.CRASH || it.kind == ProblemKind.FROZEN) && !it.isOld }
    LazyVerticalGrid(
        ToolColumns, Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (group in ToolGroup.entries) {
            item(span = { GridItemSpan(maxLineSpan) }) { Text(group.title, Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(Tool.entries.filter { it.group == group && (it != Tool.PROBLEMS || hasCrashed) }) { tool -> ToolCard(tool) { open(tool, "") } }
        }
    }
}

@Composable
private fun ToolCard(tool: Tool, onClick: () -> Unit) = ActionCard(tool.icon, tool.title, tool.summary, onClick = onClick)

/** Two [ActionCard]s side by side, both as high as the higher one, also with large letters. */
@Composable
fun CardPair(content: @Composable RowScope.(card: Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) { content(Modifier.weight(1f).fillMaxHeight()) }
}

/** @param isOn whether something is going on behind it */
@Composable
fun ActionCard(icon: ImageVector, title: String, summary: String, modifier: Modifier = Modifier, isOn: Boolean = false, onClick: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable(onClick = onClick)) {
        Column(Modifier.heightIn(min = 120.dp).padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            IconTile(icon, active = isOn)
            Column(Modifier.padding(top = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(summary, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
