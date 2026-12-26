package io.github.tamilselvanmsr.networktools.ui.screens

import android.Manifest
import android.app.Application
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.wifi.ChannelAdvisor
import io.github.tamilselvanmsr.networktools.core.wifi.WifiBand
import io.github.tamilselvanmsr.networktools.core.wifi.WifiNetwork
import io.github.tamilselvanmsr.networktools.platform.WifiSnapshot
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.Line
import io.github.tamilselvanmsr.networktools.ui.components.LineChart
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Meter
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.SignalBars
import io.github.tamilselvanmsr.networktools.ui.components.SpectrumChart
import io.github.tamilselvanmsr.networktools.ui.components.Tag
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.channelText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.metersText
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.components.wifiLevel
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme

class WifiModel(application: Application) : ToolModel(application) {
    var snapshot by mutableStateOf<WifiSnapshot?>(null)
    var aggressive by mutableStateOf(services.store.flag("wifi.aggressive", true))
        private set
    val source get() = services.wifi

    fun chooseAggressive(value: Boolean) {
        aggressive = value
        services.store.setFlag("wifi.aggressive", value)
    }

    fun report(): String = snapshot?.networks.orEmpty().joinToString("\n") { "${it.rssi} dBm  ${it.bssid}  ch ${it.channel}/${it.widthMhz} MHz  ${it.security.label}  ${it.ssid.ifEmpty { "(hidden)" }}  ${it.vendor.orEmpty()}".trimEnd() }
}

private enum class WifiView(val label: String) { NETWORKS("Networks"), CHANNELS("Channels") }

@Composable
fun WifiScreen(onBack: () -> Unit, model: WifiModel = viewModel()) {
    val context = LocalContext.current
    val permissions = rememberPermissions(
        buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33 && context.applicationInfo.targetSdkVersion >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
        },
    )
    val owner = LocalLifecycleOwner.current
    // Counting up starts the scan over.
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(permissions.granted, model.aggressive, round) {
        if (permissions.granted) owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.source.scan(model.aggressive).collect { model.snapshot = it } }
    }
    var view by rememberSaveable { mutableStateOf(WifiView.NETWORKS) }
    var bandName by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val snapshot = model.snapshot
    val networks = snapshot?.networks.orEmpty()
    ToolScreen(
        Tool.WIFI.title, onBack, onRefresh = if (permissions.granted) ({ round++ }) else null,
        actions = { if (networks.isNotEmpty()) IconButton(onClick = { context.shareText("Wi-Fi networks", model.report()) }) { Icon(Icons.Rounded.Share, contentDescription = "Share the list") } },
    ) {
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
            item { SectionTitle(count(shown.size, "access point"), trailing = count(shown.map { it.ssid }.filter { it.isNotEmpty() }.distinct().size, "network name")) }
            itemsIndexed(shown, key = { _, network -> network.bssid }) { index, network -> ListRow(index == 0, index == shown.lastIndex) { NetworkRow(network) { selected = network.bssid } } }
        } else {
            val current = band ?: bands.first()
            item { Choices(bands, current, { bandName = it.name }) { it.label } }
            item {
                Panel {
                    SpectrumChart(networks, current, selected ?: networks.firstOrNull { it.connected }?.bssid)
                    Text("Height is signal strength in dBm. Your own network is highlighted.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val ratings = ChannelAdvisor.rate(networks, current)
            item { SectionTitle("Quietest channels for a 20 MHz network") }
            val best = ratings.take(8)
            itemsIndexed(best, key = { _, rating -> rating.channel }) { index, rating ->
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
    networks.firstOrNull { it.bssid == selected }?.takeIf { view == WifiView.NETWORKS }?.let { NetworkSheet(it) { selected = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NetworkRow(network: WifiNetwork, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        SignalBars(wifiLevel(network.rssi), "Signal ${network.rssi} dBm")
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(network.ssid.ifEmpty { "Hidden network" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(network.bssid, network.vendor.orEmpty()).filter { it.isNotEmpty() }.joinToString("  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (network.connected) Tag("Connected", Tone.INFO)
                Tag(network.security.label, if (network.security.secure) Tone.NEUTRAL else Tone.CRITICAL)
                Tag("Ch ${network.channel}" + if (network.widthMhz > 20) " · ${network.widthMhz} MHz" else "")
                if (network.generation.startsWith("Wi-Fi")) Tag(network.generation)
                network.details.stations?.let { Tag(count(it, "device")) }
            }
        }
        Text("${network.rssi}", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NetworkSheet(network: WifiNetwork, onClose: () -> Unit) {
    val details = network.details
    ModalBottomSheet(onDismissRequest = onClose, containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(network.ssid.ifEmpty { "Hidden network" }, style = MaterialTheme.typography.titleLarge)
            if (network.history.size > 1) {
                Panel {
                    Text("Signal ${network.rssi} dBm", style = MaterialTheme.typography.titleSmall)
                    LineChart(listOf(Line("Signal", network.history.map { it.toDouble() }, AppTheme.signals.series1)), { "%.0f".format(it) }, "Signal strength over the last ${network.history.size} scans", Modifier.padding(top = 8.dp), height = 110.dp, fromZero = false, pointLabel = { "dBm, scan ${it + 1}" })
                }
            }
            details.channelUse?.let { use ->
                Panel {
                    Text("Channel is busy $use% of the time", style = MaterialTheme.typography.titleSmall)
                    Meter(use / 100f, if (use > 70) AppTheme.signals.critical else if (use > 40) AppTheme.signals.warning else AppTheme.signals.series1, Modifier.padding(top = 10.dp))
                }
            }
            FactPanel(
                "Access point", fact("BSSID", network.bssid, true), fact("Maker", network.vendor), fact("Model", listOf(details.wpsManufacturer, details.wpsModel).filter { it.isNotEmpty() }.joinToString(" ")), fact("Name", details.wpsDevice),
                fact("AP name", details.apName), fact("Connected devices", details.stations?.toString()), fact("Chipset hints", details.vendorElements.joinToString()), fact("Country", details.country),
            )
            FactPanel(
                "Radio", fact("Signal", "${network.rssi} dBm"), fact("Distance", "About ${metersText(network.distanceMeters)} in the open"), fact("Channel", channelText(network)), fact("Band", network.band?.label), fact("Frequency", "${network.frequency} MHz"),
                fact("Standard", network.generation), fact("Antenna streams", details.spatialStreams.takeIf { it > 0 }?.toString()), fact("Multi-link", if (details.multiLink) "Yes" else null), fact("Roaming", details.roaming.joinToString()),
            )
            FactPanel(
                "Security", fact("Type", network.security.label), fact("Encryption", details.ciphers.joinToString()), fact("Sign-in", details.keyManagement.joinToString()), fact("Protected management", details.managementFrameProtection),
                fact("WPS", if (details.wpsEnabled) (if (details.wpsLocked) "On, locked" else "On. Turn it off if you do not use it: its PIN can be guessed") else null), fact("Passpoint", if (details.hotspot2) "Yes" else null), fact("Flags", network.capabilities, true),
            )
        }
    }
}
