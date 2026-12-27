package io.github.tamilselvanmsr.networktools.ui.screens

import android.Manifest
import android.app.Application
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.net.OuiDatabase
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconContent
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconPart
import io.github.tamilselvanmsr.networktools.core.wifi.ChannelAdvisor
import io.github.tamilselvanmsr.networktools.core.wifi.WifiBand
import io.github.tamilselvanmsr.networktools.core.wifi.WifiGroup
import io.github.tamilselvanmsr.networktools.core.wifi.WifiNetwork
import io.github.tamilselvanmsr.networktools.platform.Connection
import io.github.tamilselvanmsr.networktools.platform.InterfaceKind
import io.github.tamilselvanmsr.networktools.platform.LinkKind
import io.github.tamilselvanmsr.networktools.platform.WifiSnapshot
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.AddressText
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Hairline
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.SignalBars
import io.github.tamilselvanmsr.networktools.ui.components.SpectrumChart
import io.github.tamilselvanmsr.networktools.ui.components.Tag
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.components.wifiLevel
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class WifiModel(application: Application) : ToolModel(application) {
    var snapshot by mutableStateOf<WifiSnapshot?>(null)
        private set
    /** The Wi-Fi networks that this phone is on. */
    var connections by mutableStateOf<List<Connection>>(emptyList())
        private set
    var aggressive by mutableStateOf(services.store.flag("wifi.aggressive", true))
        private set
    val source get() = services.wifi

    /** Everything heard so far, so that a page about an access point stays when it falls silent. */
    private val heard = HashMap<String, WifiNetwork>()
    private var makers: OuiDatabase? = null

    fun chooseAggressive(value: Boolean) {
        aggressive = value
        services.store.setFlag("wifi.aggressive", value)
    }

    suspend fun scan() {
        makers = services.vendors()
        source.scan(aggressive).collect { found ->
            found.networks.associateByTo(heard) { it.bssid }
            snapshot = found
            // Signal and speed change all the time, without Android saying so.
            readConnections()
        }
    }

    suspend fun watchConnections() = services.network.changes().collect { readConnections() }

    private suspend fun readConnections() {
        connections = withContext(Dispatchers.IO) { services.network.connections().filter { it.kind == LinkKind.WIFI } }
    }

    fun find(bssid: String): WifiNetwork? = snapshot?.networks?.firstOrNull { it.bssid == bssid } ?: heard[bssid]

    fun contentOf(network: WifiNetwork): List<BeaconPart> = BeaconContent.read(network.elements) { makers?.lookup(it) }

    fun report(): String = snapshot?.networks.orEmpty().joinToString("\n") { "${it.rssi} dBm  ${it.bssid}  ch ${it.channel}/${it.widthMhz} MHz  ${it.security.label}  ${it.ssid.ifEmpty { "(hidden)" }}  ${it.vendor.orEmpty()}".trimEnd() }

    /** Everything about one access point, with the bytes. */
    fun report(network: WifiNetwork): String = buildString {
        appendLine("${network.ssid.ifEmpty { "(hidden)" }}  ${network.bssid}  ${network.vendor.orEmpty()}".trimEnd())
        appendLine("${network.rssi} dBm, channel ${network.channel}, ${network.frequency} MHz, ${network.widthMhz} MHz wide, ${network.generation} ${network.security.label}".replace("  ", " "))
        appendLine(network.capabilities)
        for (part in contentOf(network)) {
            appendLine()
            appendLine("${part.title} (element ${part.element.id}${if (part.element.id == 255) "/${part.element.extension}" else ""})")
            for ((label, value) in part.facts) appendLine("  $label: $value")
            appendLine("  " + part.element.bytes.joinToString("") { "%02x".format(it) })
        }
    }
}

/** Scans, and follows this phone's own Wi-Fi, for as long as a page that needs it is on screen. */
@Composable
fun WifiWatch(model: WifiModel, isAllowed: Boolean = true, round: Int = 0) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(model) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watchConnections() } }
    LaunchedEffect(model, isAllowed, model.aggressive, round) { if (isAllowed) owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.scan() } }
}

private enum class WifiView(val label: String) { NETWORKS("Networks"), CHANNELS("Channels") }

@Composable
fun WifiScreen(onBack: () -> Unit, open: Open, lan: LanModel, model: WifiModel = viewModel()) {
    val context = LocalContext.current
    val permissions = rememberPermissions(
        buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33 && context.applicationInfo.targetSdkVersion >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
        },
    )
    // Counting up starts the scan over.
    var round by remember { mutableIntStateOf(0) }
    WifiWatch(model, permissions.granted, round)
    var view by rememberSaveable { mutableStateOf(WifiView.NETWORKS) }
    var bandName by rememberSaveable { mutableStateOf("") }
    var opened by rememberSaveable(stateSaver = listSaver({ it.toList() }, { it.toSet() })) { mutableStateOf(emptySet<String>()) }
    val snapshot = model.snapshot
    val networks = snapshot?.networks.orEmpty()
    ToolScreen(
        Tool.WIFI.title, onBack, onRefresh = if (permissions.granted) ({ round++ }) else null,
        actions = { if (networks.isNotEmpty()) IconButton(onClick = { context.shareText("Wi-Fi networks", model.report()) }) { Icon(Icons.Rounded.Share, contentDescription = "Share the list") } },
    ) {
        connections(model.connections, networks, lan, open)
        item(key = "saved") {
            ListRow(first = true, last = true) {
                Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open") { open(Tool.SAVED_WIFI, "") }.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Tool.SAVED_WIFI.icon)
                    Column(Modifier.weight(1f)) {
                        Text(Tool.SAVED_WIFI.title, style = MaterialTheme.typography.titleSmall)
                        Text("Networks you have used, their passwords, and when you were last on them", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
            }
        }
        if (!permissions.granted) {
            item {
                Notice(
                    if (permissions.blocked) "Location access is off for this app. Android needs it before any app may list Wi-Fi networks." else "Android treats the list of nearby Wi-Fi networks as location data, so it needs your permission. The list stays on this phone.",
                    action = if (permissions.blocked) "Open settings" else "Allow", onAction = permissions::request,
                )
            }
            return@ToolScreen
        }
        if (!model.source.locationOn) {
            item { Notice("Location is switched off, and Android returns no Wi-Fi networks without it.", Tone.WARNING, action = "Location settings") { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } }
        }
        if (!model.source.enabled) {
            item { Notice("Wi-Fi is switched off.", Tone.WARNING, action = "Wi-Fi settings") { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) } }
        }
        item {
            Panel {
                Choices(WifiView.entries, view, { view = it }) { it.label }
                Toggle("Aggressive", "Scans as often as Android allows and keeps weak networks in the list", model.aggressive, onChange = model::chooseAggressive)
                if (model.aggressive && snapshot?.throttled == true) {
                    Text("Android limits apps to four scans every two minutes. To lift that, turn off \"Wi-Fi scan throttling\" in Developer options.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (snapshot == null) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            return@ToolScreen
        }
        if (networks.isEmpty()) {
            item { EmptyState(Icons.Rounded.Wifi, "No networks yet", "New results can take up to half a minute to arrive.") }
            return@ToolScreen
        }
        val bands = WifiBand.entries.filter { band -> networks.any { it.band == band } }
        val band = bands.firstOrNull { it.name == bandName }
        if (view == WifiView.NETWORKS) {
            if (bands.size > 1) item { Choices(listOf<WifiBand?>(null) + bands, band, { bandName = it?.name.orEmpty() }) { it?.label ?: "All bands" } }
            val shown = if (band == null) networks else networks.filter { it.band == band }
            val groups = WifiGroup.of(shown)
            item { SectionTitle(count(groups.count { it.ssid.isNotEmpty() }, "network"), trailing = count(shown.size, "access point")) }
            groups.forEachIndexed { index, group -> group(group, index == 0, index == groups.lastIndex, group.ssid in opened, open) { opened = if (group.ssid in opened) opened - group.ssid else opened + group.ssid } }
        } else {
            val current = band ?: bands.first()
            item { Choices(bands, current, { bandName = it.name }) { it.label } }
            item {
                Panel {
                    SpectrumChart(networks, current, networks.firstOrNull { it.connected }?.bssid)
                    Text("Height is signal strength in dBm. Your own network is highlighted.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val ratings = ChannelAdvisor.rate(networks, current)
            item { SectionTitle("Quietest channels for a 20 MHz network") }
            val best = ratings.take(8)
            itemsIndexed(best, key = uniqueKeys(best) { rating -> rating.channel }) { index, rating ->
                ListRow(index == 0, index == best.lastIndex) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Channel ${rating.channel}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        if (rating.radar) Tag("Radar band")
                        Text(if (rating.networks == 0) "Free" else "${count(rating.networks, "network")}, up to ${rating.strongest} dBm", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** The Wi-Fi networks this phone is on, and the one it makes itself. */
private fun LazyListScope.connections(links: List<Connection>, networks: List<WifiNetwork>, lan: LanModel, open: Open) {
    val hotspots = lan.options.filter { it.kind == InterfaceKind.HOTSPOT }
    if (links.isEmpty() && hotspots.isEmpty()) return
    item(key = "connections") { SectionTitle(if (links.size + hotspots.size > 1) "Your Wi-Fi connections" else "Your Wi-Fi connection") }
    itemsIndexed(links, key = uniqueKeys(links) { link -> "link ${link.interfaceName}" }) { _, link ->
        val bssid = link.wifi?.bssid.orEmpty()
        // Without location permission, Android does not say which access point it is.
        ConnectionPanel(
            link, networks.firstOrNull { it.bssid == bssid }, lan.devicesOn(link),
            onDevices = {
                if (bssid.isEmpty()) {
                    lan.lookAt(link)
                    open(Tool.LAN, "")
                } else {
                    open(Tool.ACCESS_POINT, "$bssid $DEVICES_PAGE")
                }
            },
        ) { if (bssid.isEmpty()) open(Tool.INFO, "") else open(Tool.ACCESS_POINT, bssid) }
    }
    itemsIndexed(hotspots, key = uniqueKeys(hotspots) { option -> "hotspot ${option.id}" }) { _, option ->
        ListRow(first = true, last = true) {
            LinkRow("Hotspot of this phone", "${option.range} · See who is on it", Icons.Rounded.WifiTethering) {
                lan.choose(option)
                open(Tool.LAN, "")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionPanel(link: Connection, network: WifiNetwork?, devices: List<LanEntry>?, onDevices: () -> Unit, onClick: () -> Unit) = Panel(padding = PaddingValues(0.dp)) {
    val wifi = link.wifi
    Column(Modifier.clickable(onClickLabel = "Show everything about it", onClick = onClick).padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.Wifi, active = true, tint = Tint.GREEN)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(link.title.ifEmpty { network?.ssid.orEmpty() }.ifEmpty { "Wi-Fi" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                AddressText(link.ipv4, subnet = link.subnet)
            }
            if (wifi != null) {
                SignalBars(wifiLevel(wifi.rssi), "Signal ${wifi.rssi} dBm")
                Text("${wifi.rssi}", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
            }
        }
        FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (wifi != null) {
                if (wifi.downMbps > 0) Label("↓ ${wifi.downMbps}  ↑ ${wifi.upMbps} Mbps", Tint.GREEN)
                Tag("Ch ${wifi.channel}" + (network?.takeIf { it.widthMhz > 20 }?.let { " · ${it.widthMhz} MHz" } ?: ""))
                if (wifi.generation.startsWith("Wi-Fi")) Tag(wifi.generation)
                wifi.security.ifEmpty { network?.security?.label.orEmpty() }.takeIf { it.isNotEmpty() }?.let { Tag(it, if (network?.security?.secure ?: (it != "Open" && it != "WEP")) Tone.NEUTRAL else Tone.CRITICAL) }
            }
            if (link.captivePortal) Tag("Sign-in needed", Tone.WARNING) else if (!link.validated) Tag("No internet", Tone.WARNING)
        }
    }
    Box(Modifier.padding(horizontal = 16.dp)) { Hairline() }
    val online = devices?.filter { it.online }.orEmpty()
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Show the devices", onClick = onDevices).padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        online.map { it.device.kind }.distinct().take(5).forEach { IconTile(it.icon(), size = 28.dp) }
        Text(if (devices == null) "Show the devices on it" else if (online.isEmpty()) "Looking for devices…" else "${count(online.size, "device")} on it", Modifier.weight(1f).padding(start = if (online.isEmpty()) 0.dp else 4.dp), style = MaterialTheme.typography.bodyMedium)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
    }
}

/** A line that leads somewhere else. */
@Composable
internal fun LinkRow(title: String, text: String, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) IconTile(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
    }
}

/** A network by name. With one access point it leads straight there, with several it opens to show them. */
private fun LazyListScope.group(group: WifiGroup, isFirst: Boolean, isLast: Boolean, isOpen: Boolean, open: Open, onToggle: () -> Unit) {
    val only = group.networks.singleOrNull()
    if (only != null) {
        item(key = only.bssid) { ListRow(isFirst, isLast) { NetworkRow(only) { open(Tool.ACCESS_POINT, only.bssid) } } }
        return
    }
    item(key = "name ${group.ssid}") { ListRow(isFirst, isLast && !isOpen) { GroupRow(group, isOpen, onToggle) } }
    if (isOpen) itemsIndexed(group.networks, key = uniqueKeys(group.networks) { network -> network.bssid }) { index, network ->
        ListRow(first = false, last = isLast && index == group.networks.lastIndex) { NetworkRow(network, isPart = true) { open(Tool.ACCESS_POINT, network.bssid) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupRow(group: WifiGroup, isOpen: Boolean, onToggle: () -> Unit) {
    val best = group.networks.maxOf { it.rssi }
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (isOpen) "Close" else "Show its access points", onClick = onToggle).padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        SignalBars(wifiLevel(best), "Signal $best dBm")
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(group.ssid.ifEmpty { "Hidden networks" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (group.isConnected) Tag("Connected", Tone.INFO)
                Label(count(group.networks.size, "access point"), Tint.BLUE)
                if (group.ssid.isNotEmpty()) group.main.security.let { Tag(it.label, if (it.secure) Tone.NEUTRAL else Tone.CRITICAL) }
                Tag(group.bands.joinToString(" + ") { it.label.removeSuffix(" GHz") } + " GHz")
                group.stations?.let { Tag(count(it, "device")) }
                if (group.hasOpenTwin) Tag("One without a password", Tone.WARNING)
            }
        }
        Text("$best", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
        Icon(if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** @param isPart whether it stands below its name, and is told apart by its band and address */
@Composable
internal fun NetworkRow(network: WifiNetwork, isPart: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = if (isPart) 32.dp else 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        SignalBars(wifiLevel(network.rssi), "Signal ${network.rssi} dBm")
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(if (isPart) listOfNotNull(network.band?.label, network.details.apName.ifEmpty { null }).joinToString(" · ") else network.ssid.ifEmpty { "Hidden network" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(network.bssid, network.vendor.orEmpty()).filter { it.isNotEmpty() }.joinToString("  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            NetworkTags(network)
        }
        Text("${network.rssi}", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NetworkTags(network: WifiNetwork, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (network.connected) Tag("Connected", Tone.INFO)
        Tag(network.security.label, if (network.security.secure) Tone.NEUTRAL else Tone.CRITICAL)
        Tag("Ch ${network.channel}" + if (network.widthMhz > 20) " · ${network.widthMhz} MHz" else "")
        if (network.generation.startsWith("Wi-Fi")) Tag(network.generation)
        network.details.stations?.let { Tag(count(it, "device")) }
    }
}
