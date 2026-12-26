package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeviceUnknown
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.lan.DeviceKind
import io.github.tamilselvanmsr.networktools.core.lan.LanDevice
import io.github.tamilselvanmsr.networktools.core.lan.LanProgress
import io.github.tamilselvanmsr.networktools.core.lan.LanScanner
import io.github.tamilselvanmsr.networktools.platform.AndroidBinder
import io.github.tamilselvanmsr.networktools.platform.AndroidLinkLayer
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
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
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.millisText
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme

class LanModel(application: Application) : ToolModel(application) {
    var aggressive by mutableStateOf(services.store.flag("lan.aggressive", true))
        private set
    var devices by mutableStateOf<List<LanDevice>>(emptyList())
        private set
    var progress by mutableStateOf<LanProgress?>(null)
        private set
    var range by mutableStateOf("")
        private set
    var finished by mutableStateOf(false)
        private set
    var newcomers by mutableStateOf<Set<String>>(emptySet())
        private set
    var narrowed by mutableStateOf(false)
        private set

    fun refreshRange() {
        if (!running) range = services.network.lanTarget()?.first?.subnet?.toString().orEmpty()
    }

    fun chooseAggressive(value: Boolean) {
        aggressive = value
        services.store.setFlag("lan.aggressive", value)
    }

    fun scan() = begin {
        val (found, network) = services.network.lanTarget() ?: throw java.io.IOException("Connect to Wi-Fi or Ethernet, or turn on your hotspot, then scan again.")
        val limited = found.copy(subnet = found.subnet.limitedTo(4096))
        narrowed = limited.subnet.prefix != found.subnet.prefix
        range = limited.subnet.toString()
        devices = emptyList()
        newcomers = emptySet()
        finished = false
        val vendors = services.vendors()
        val result = services.withMulticast {
            LanScanner(limited, AndroidLinkLayer(network), vendors, aggressive, AndroidBinder(network), { progress = it }, { devices = it }).run()
        }
        devices = result
        finished = true
        val place = "lan." + (result.firstOrNull { it.isGateway }?.mac ?: range)
        val known = services.store.known(place)
        newcomers = if (known.isEmpty()) emptySet() else result.filter { it.identity !in known }.map { it.ip }.toSet()
        services.store.setKnown(place, known + result.map { it.identity })
    }

    fun find(ip: String): LanDevice? = devices.firstOrNull { it.ip == ip }

    fun report(): String = buildString {
        appendLine("Devices on $range")
        for (device in devices) {
            appendLine()
            appendLine("${device.ip}  ${device.name}")
            for (line in listOf(device.kind.label, listOfNotNull(device.mac, device.vendor).joinToString("  "), device.model, device.os)) if (line.isNotEmpty()) appendLine("  $line")
            if (device.ports.isNotEmpty()) appendLine("  Open ports: " + device.ports.joinToString { "${it.port} ${it.serviceName}".trim() })
        }
    }
}

private val LanDevice.identity: String get() = mac ?: ip

fun DeviceKind.icon(): ImageVector = when (this) {
    DeviceKind.ROUTER -> Icons.Rounded.Router
    DeviceKind.ACCESS_POINT -> Icons.Rounded.WifiTethering
    DeviceKind.PHONE -> Icons.Rounded.Smartphone
    DeviceKind.COMPUTER -> Icons.Rounded.Computer
    DeviceKind.SERVER -> Icons.Rounded.Dns
    DeviceKind.STORAGE -> Icons.Rounded.Storage
    DeviceKind.PRINTER -> Icons.Rounded.Print
    DeviceKind.TV -> Icons.Rounded.Tv
    DeviceKind.STREAMER -> Icons.Rounded.Cast
    DeviceKind.SPEAKER -> Icons.Rounded.Speaker
    DeviceKind.CAMERA -> Icons.Rounded.Videocam
    DeviceKind.CONSOLE -> Icons.Rounded.SportsEsports
    DeviceKind.SMART_HOME -> Icons.Rounded.LightMode
    DeviceKind.PHONE_VOIP -> Icons.Rounded.Phone
    DeviceKind.UNKNOWN -> Icons.Rounded.DeviceUnknown
}

@Composable
fun LanScreen(onBack: () -> Unit, open: Open, model: LanModel = viewModel()) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { model.refreshRange() }
    KeepAwake(model.running)
    ToolScreen(
        Tool.LAN.title, onBack,
        actions = { if (model.devices.isNotEmpty()) IconButton(onClick = { context.shareText("device list", model.report()) }) { Icon(Icons.Rounded.Share, contentDescription = "Share the list") } },
    ) {
        item {
            Panel {
                Toggle("Aggressive", "Also checks ports, services, names and models. Takes about a minute", model.aggressive, enabled = !model.running, onChange = model::chooseAggressive)
                RunButton(model.running, if (model.range.isEmpty()) "Scan network" else "Scan ${model.range}", model::scan, model::stop, Modifier.padding(top = 8.dp))
                val progress = model.progress
                if (model.running && progress != null) {
                    LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
                    Text(progress.stage, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        model.error?.let { item { Notice(it, Tone.WARNING) } }
        if (model.narrowed) item { Notice("This network is very large, so only the 4,096 addresses around this phone are scanned.") }
        if (model.finished && model.devices.size == 1) item { Notice("Only this phone was found. Guest networks and some access points keep devices from seeing each other.") }
        if (model.finished && model.devices.count { it.mac == null && !it.isSelf } > model.devices.size / 2 && model.devices.size > 2) {
            item { Notice("Android is hiding most hardware addresses from this build. The \"full\" build of the app can read them.") }
        }
        if (model.devices.isEmpty()) {
            if (!model.running && model.error == null) item { EmptyState(Icons.Rounded.Lan, "See what is on your network", "Finds phones, computers, TVs, cameras and anything else connected to the same network.") }
        } else {
            item { SectionTitle(count(model.devices.size, "device"), trailing = if (model.newcomers.isEmpty()) "" else "${model.newcomers.size} new since last time") }
            itemsIndexed(model.devices, key = { _, device -> device.ip }) { index, device ->
                ListRow(index == 0, index == model.devices.lastIndex) { DeviceRow(device, device.ip in model.newcomers) { open(Tool.DEVICE, device.ip) } }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceRow(device: LanDevice, isNew: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(device.kind.icon(), active = device.isSelf || device.isGateway)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(device.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(device.ip, style = AppTheme.mono)
            val maker = when {
                device.hasPrivateMac -> "Private address"
                else -> device.vendor.orEmpty()
            }
            val line = listOf(device.mac.orEmpty(), maker).filter { it.isNotEmpty() }.joinToString("  ")
            if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val tags = buildList {
                if (device.isSelf) add("This phone" to Tone.INFO)
                if (device.isGateway) add("Gateway" to Tone.INFO)
                if (isNew) add("New" to Tone.WARNING)
                if (device.ports.isNotEmpty()) add(count(device.ports.size, "open port") to Tone.NEUTRAL)
            }
            if (tags.isNotEmpty()) FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { tags.forEach { Tag(it.first, it.second) } }
        }
        device.rttMs?.takeIf { !device.isSelf }?.let { Text(millisText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceScreen(ip: String, onBack: () -> Unit, open: Open, model: LanModel = viewModel()) {
    val device = model.find(ip)
    ToolScreen(device?.name ?: ip, onBack) {
        if (device == null) {
            item { EmptyState(Icons.Rounded.DeviceUnknown, "No details for $ip", "Scan the network again to find it.") }
            return@ToolScreen
        }
        item {
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(device.kind.icon(), active = true)
                    Column {
                        Text(device.name, style = MaterialTheme.typography.titleLarge)
                        Text(device.kind.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { open(Tool.PORTS, device.ip) }) { Text("Scan ports") }
                    OutlinedButton(onClick = { open(Tool.PING, device.ip) }) { Text("Ping") }
                    if (device.ports.any { it.serviceName.startsWith("http") }) {
                        val web = device.ports.first { it.serviceName.startsWith("http") }
                        OutlinedButton(onClick = { open(Tool.WEB, "${if (web.serviceName.startsWith("https")) "https" else "http"}://${device.ip}:${web.port}") }) { Text("Web page") }
                    }
                    if (device.mac != null) OutlinedButton(onClick = { open(Tool.WAKE, device.mac) }) { Text("Wake") }
                }
            }
        }
        item {
            FactPanel(
                "Identity",
                fact("IP address", device.ip, true), fact("MAC address", device.mac, true),
                fact("Maker", if (device.hasPrivateMac) "Hidden: this device uses a private address" else device.vendor),
                fact("Model", device.model), fact("System", device.os), fact("DNS name", device.dnsName, true), fact("Local name", device.mdnsName.takeIf { it.isNotEmpty() }?.let { "$it.local" }, true),
                fact("Response time", device.rttMs?.let(::millisText)), fact("Hop limit", device.ttl?.toString()), fact("Found by", device.foundBy.joinToString()),
            )
        }
        if (device.ports.isNotEmpty()) {
            item { SectionTitle(count(device.ports.size, "open port")) }
            itemsIndexed(device.ports, key = { _, result -> result.port }) { index, result -> ListRow(index == 0, index == device.ports.lastIndex) { PortRow(result) } }
        }
        item {
            FactPanel(
                "Windows file sharing",
                fact("Computer", device.smb?.computer ?: device.netbios?.name), fact("Workgroup", device.smb?.domain?.ifEmpty { null } ?: device.netbios?.workgroup), fact("Version", device.smb?.dialect),
                fact("Signing", device.smb?.let { if (it.signingRequired) "Required" else "Optional, which allows relay attacks" }),
            )
        }
        item {
            FactPanel(
                "SNMP", fact("Description", device.snmp?.description), fact("Location", device.snmp?.location), fact("Contact", device.snmp?.contact),
                fact("Up for", device.snmp?.uptimeSeconds?.let { "${it / 86_400} days ${it / 3600 % 24} h" }),
            )
        }
        for (upnp in device.upnp.filter { it.friendlyName.isNotEmpty() || it.model.isNotEmpty() }.distinctBy { it.friendlyName + it.model + it.deviceType }) {
            item {
                FactPanel(
                    "UPnP", fact("Name", upnp.friendlyName), fact("Maker", upnp.manufacturer), fact("Model", upnp.model), fact("About", upnp.modelDescription), fact("Serial", upnp.serial, true),
                    fact("Type", upnp.deviceType), fact("Services", upnp.services.joinToString()), fact("Software", upnp.server), fact("Description", upnp.location, true),
                )
            }
        }
        for (service in device.services.sortedBy { it.type }.distinctBy { it.instance }) {
            item {
                FactPanel(
                    service.type.removeSuffix(".local").removeSuffix("._tcp").removeSuffix("._udp").removePrefix("_"),
                    *(listOf(fact("Name", service.label), fact("Port", service.port.takeIf { it > 0 }?.toString(), true)) + service.txt.filter { it.value.length in 1..120 }.map { fact(it.key, it.value, true) }).toTypedArray(),
                )
            }
        }
    }
}
