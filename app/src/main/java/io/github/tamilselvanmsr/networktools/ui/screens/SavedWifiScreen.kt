package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiPassword
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.code.QrCode
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.core.wifi.SavedWifi
import io.github.tamilselvanmsr.networktools.core.wifi.WifiBand
import io.github.tamilselvanmsr.networktools.core.wifi.WifiChannel
import io.github.tamilselvanmsr.networktools.core.wifi.WifiCode
import io.github.tamilselvanmsr.networktools.core.wifi.WifiLock
import io.github.tamilselvanmsr.networktools.platform.WifiMemory
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PlainField
import io.github.tamilselvanmsr.networktools.ui.components.SecretField
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.SignalBars
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.ago
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.dateTime
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import io.github.tamilselvanmsr.networktools.ui.components.shortly
import io.github.tamilselvanmsr.networktools.ui.components.wifiLevel
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class SavedWifiModel(application: Application) : ToolModel(application) {
    val memory = services.networks

    /** A network that a QR code has told about. It is saved once the person says so. */
    var offered by mutableStateOf<WifiCode?>(null)
    var note by mutableStateOf("")

    /** Whether somebody is writing down a new one. */
    var isAdding by mutableStateOf(false)
    var isReading by mutableStateOf(false)
        private set
    private var unlockedAt = Long.MIN_VALUE / 2

    /** Nobody wants to confirm the screen lock for every single network. */
    val isUnlocked: Boolean get() = SystemClock.elapsedRealtime() - unlockedAt < 120_000

    init {
        viewModelScope.launch(Problems.handler) { memory.load() }
    }

    fun unlocked() {
        unlockedAt = SystemClock.elapsedRealtime()
    }

    private fun work(act: suspend () -> Unit) {
        if (isReading) return
        isReading = true
        note = ""
        viewModelScope.launch(Problems.handler) {
            try {
                act()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                note = failure.friendly()
            } finally {
                isReading = false
            }
        }
    }

    fun read(picture: Uri) = work {
        val text = memory.readPicture(picture)
        val code = text?.let(WifiCode::parse)
        if (code != null) offered = code else note = if (text == null) "No QR code was found in this picture. A screenshot works best, with the whole code on it." else "This QR code is not about a Wi-Fi network."
    }

    fun readAndroidsList() = work { note = "${count(memory.readAndroidsList(), "network")} read from Android's own list." }
    fun save(code: WifiCode, origin: SavedWifi.Origin) = work { memory.add(code, origin) }
    fun change(act: suspend () -> Unit) {
        viewModelScope.launch(Problems.handler) { act() }
    }
}

/** Asks for the screen lock before a password is shown. A phone without one has nothing to ask for. */
@Composable
private fun rememberUnlock(model: SavedWifiModel): (then: () -> Unit) -> Unit {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    val question = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        if (answer.resultCode == Activity.RESULT_OK) {
            model.unlocked()
            waiting?.invoke()
        }
        waiting = null
    }
    return { then ->
        @Suppress("DEPRECATION")
        val intent = if (model.isUnlocked) null else context.getSystemService(KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent("Wi-Fi password", "Confirm that this is your phone")
        if (intent == null) then() else {
            waiting = then
            runCatching { question.launch(intent) }.onFailure { then() }
        }
    }
}

/** Android's list of saved networks, or at least the page above it: not every maker has kept the direct way. */
private fun Context.openSavedNetworks() {
    for (action in listOf("android.settings.WIFI_SAVED_NETWORK_SETTINGS", Settings.ACTION_WIFI_SETTINGS)) if (runCatching { startActivity(Intent(action)) }.isSuccess) return
    Toast.makeText(this, "Android did not open its Wi-Fi settings", Toast.LENGTH_SHORT).show()
}

private const val NETWORK = "network "
private const val PICTURE = "picture "

/** The list itself is a part of the Wi-Fi scanner. This is for a single network, and for pictures from other apps. @param argument "" for the list, the name of a network, or a picture with a QR code */
@Composable
fun SavedWifiScreen(argument: String, onBack: () -> Unit, open: Open, model: SavedWifiModel = viewModel()) {
    var isDone by rememberSaveable { mutableStateOf(false) }
    if (argument.startsWith(PICTURE)) LaunchedEffect(argument) {
        if (!isDone) model.read(argument.removePrefix(PICTURE).toUri())
        isDone = true
    }
    if (argument.startsWith(NETWORK)) return SavedWifiDetails(argument.removePrefix(NETWORK), onBack, model)
    ToolScreen(Tool.SAVED_WIFI.title, onBack, actions = { AddNetwork(model) }, content = rememberSavedNetworks(open, model))
}

/** Asks which picture has the QR code. */
@Composable
private fun rememberPicker(model: SavedWifiModel): () -> Unit {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(model::read) }
    return { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** Compares the list with the network that the phone is on, whenever somebody comes back to it. */
@Composable
private fun KeepCurrent(model: SavedWifiModel) = LifecycleResumeEffect(model) {
    model.change { model.memory.look() }
    onPauseOrDispose { }
}

/** For the bar at the top of a page with the list. */
@Composable
internal fun AddNetwork(model: SavedWifiModel = viewModel()) {
    IconButton(onClick = { model.isAdding = true }) { Icon(Icons.Rounded.Add, contentDescription = "Add a network") }
}

/** The list for a page of any kind, with all that belongs to it. */
@Composable
internal fun rememberSavedNetworks(open: Open, model: SavedWifiModel = viewModel()): LazyListScope.() -> Unit {
    val book by model.memory.book.collectAsState()
    val current by model.memory.current.collectAsState()
    val context = LocalContext.current
    val pick = rememberPicker(model)
    KeepCurrent(model)
    if (model.isAdding) NetworkDialog(null, { model.isAdding = false }) { model.save(it, SavedWifi.Origin.WRITTEN) }
    model.offered?.let { code -> OfferDialog(code, { model.offered = null }) { model.save(code, SavedWifi.Origin.CODE) } }
    val all = book?.all.orEmpty()
    return {
        fun part(name: String, title: String, networks: List<SavedWifi>) = networks(name, title, networks, current) { open(Tool.SAVED_WIFI, NETWORK + it.ssid) }
        if (model.note.isNotEmpty()) item(key = "note") { Notice(model.note, Tone.INFO) }
        part("now", "Connected now", all.filter { it.ssid == current })
        part("used", "Used on this phone", all.filter { it.ssid != current && it.times > 0 })
        part("other", "Not used since the app is here", all.filter { it.ssid != current && it.times == 0 })
        if (book != null && all.isEmpty()) item(key = "empty") { EmptyState(Icons.Rounded.WifiPassword, "No networks yet", "Every Wi-Fi network that the phone is on while the app is open gets written down here, with its details and the times. The app needs the location permission of the Wi-Fi scanner to see its name.") }
        item(key = "about") { About(model, { context.openSavedNetworks() }, pick) }
    }
}

private fun LazyListScope.networks(name: String, title: String, networks: List<SavedWifi>, current: String, onOpen: (SavedWifi) -> Unit) {
    if (networks.isEmpty()) return
    item(key = name) { SectionTitle(title, trailing = if (networks.size > 1) "${networks.size}" else "") }
    itemsIndexed(networks, key = uniqueKeys(networks) { "$name-${it.ssid}" }) { index, network ->
        ListRow(index == 0, index == networks.lastIndex) {
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Details") { onOpen(network) }.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (network.ssid == current) IconTile(Icons.Rounded.Wifi, active = true, tint = Tint.GREEN) else IconTile(Icons.Rounded.Wifi, dimmed = network.times == 0)
                Column(Modifier.weight(1f)) {
                    Text(network.ssid, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val time = if (network.ssid == current) "connected since ${shortly(network.began)}" else if (network.last > 0) "last connected ${ago(network.last)}" else network.origin.label.lowercase()
                    Text(listOf(network.lock.label.takeIf { network.lock != WifiLock.UNKNOWN }.orEmpty(), time).filter { it.isNotEmpty() }.joinToString(" · ").replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (network.secret.isNotEmpty()) Icon(Icons.Rounded.Key, contentDescription = "Password known", tint = Tint.YELLOW.picture, modifier = Modifier.size(18.dp))
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** What this list is, what Android keeps to itself, and how to get a password out of it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun About(model: SavedWifiModel, onSettings: () -> Unit, onPick: () -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Panel {
        Text("Android shows its list of saved networks and their passwords to no other app. This list is the app's own: every network that the phone is on while the app runs, and the passwords that you give it.", style = MaterialTheme.typography.bodyMedium)
        FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPick, enabled = !model.isReading, shape = MaterialTheme.shapes.medium) {
                if (model.isReading) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
                Text("Read a QR code")
            }
            OutlinedButton(onClick = onSettings, shape = MaterialTheme.shapes.medium) { Text("Android's saved networks") }
            if (model.memory.hasRoot) OutlinedButton(onClick = model::readAndroidsList, enabled = !model.isReading, shape = MaterialTheme.shapes.medium) { Text("Read all with root") }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).clip(MaterialTheme.shapes.small).clickable { isOpen = !isOpen }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("How to get a saved password in here", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(if (isOpen) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = if (isOpen) "Hide" else "Show")
        }
        AnimatedVisibility(isOpen) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((index, step) in listOf(
                    "Open Android's saved networks, touch a network, then “Share”. Android asks for your screen lock and shows a QR code.",
                    "Take a screenshot of it, and share the screenshot with this app, or choose it with “Read a QR code”.",
                    "Many phones also write the password below the code. Then you can just type it in here.",
                ).withIndex()) Text("${index + 1}. $step", style = MaterialTheme.typography.bodyMedium)
                Text("Passwords are encrypted with a key in this phone's security hardware, and never leave it. The app reads the code on the phone itself, without the internet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedWifiDetails(ssid: String, onBack: () -> Unit, model: SavedWifiModel) {
    val book by model.memory.book.collectAsState()
    val current by model.memory.current.collectAsState()
    val network = book?.find(ssid)
    val onPick = rememberPicker(model)
    KeepCurrent(model)
    val context = LocalContext.current
    val unlock = rememberUnlock(model)
    if (network == null) return ToolScreen(ssid, onBack) { if (book != null) item { EmptyState(Icons.Rounded.WifiPassword, "This network is not in the list any more", "") } }
    val password by produceState("", network.secret) { value = model.memory.password(network) }
    var isShown by remember { mutableStateOf(false) }
    var isEditing by remember { mutableStateOf(false) }
    var isCode by remember { mutableStateOf(false) }
    var isLeaving by remember { mutableStateOf(false) }
    val code = WifiCode(network.ssid, password, network.lock, network.isHidden)
    val isHere = ssid == current
    val latest = network.latest
    ToolScreen(ssid, onBack) {
        item(key = "head") {
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (isHere) IconTile(Icons.Rounded.Wifi, active = true, size = 52.dp, tint = Tint.GREEN) else IconTile(Icons.Rounded.Wifi, size = 52.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(ssid, style = MaterialTheme.typography.titleLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (isHere) Label("Connected", Tint.GREEN) else if (network.last > 0) Label("Last connected ${ago(network.last)}", Tint.SLATE)
                            Label(network.lock.label, if (network.lock == WifiLock.OPEN || network.lock == WifiLock.WEP) Tint.RED else if (network.lock == WifiLock.UNKNOWN) Tint.SLATE else Tint.INDIGO)
                            if (network.isHidden) Label("Hidden name", Tint.SLATE)
                            for (band in network.bands) Label(band.label, Tint.TEAL)
                        }
                    }
                }
            }
        }
        item(key = "password") {
            Panel {
                Text("Password", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (password.isNotEmpty()) SelectionContainer { Text(if (isShown) password else "•".repeat(12), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.titleMedium.copy(fontFamily = AppTheme.mono.fontFamily)) }
                else Text(if (!network.lock.needsPassword) "None. Anybody can join this network." else if (network.lock == WifiLock.ENTERPRISE) "Everybody has a name and a password of their own here." else "The app does not know it.", Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium)
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (password.isNotEmpty()) {
                        Button(onClick = { if (isShown) isShown = false else unlock { isShown = true } }, shape = MaterialTheme.shapes.medium) { Text(if (isShown) "Hide" else "Show") }
                        OutlinedButton(onClick = { unlock { context.copyText("Password", password) } }, shape = MaterialTheme.shapes.medium) { Text("Copy") }
                    }
                    if (password.isNotEmpty() || !network.lock.needsPassword) OutlinedButton(onClick = { if (password.isEmpty()) isCode = true else unlock { isCode = true } }, shape = MaterialTheme.shapes.medium) { Text("Show as QR code") }
                    if (network.lock.needsPassword && network.lock != WifiLock.ENTERPRISE) {
                        if (password.isEmpty()) Button(onClick = { isEditing = true }, shape = MaterialTheme.shapes.medium) { Text("Enter it") } else OutlinedButton(onClick = { unlock { isEditing = true } }, shape = MaterialTheme.shapes.medium) { Text("Change") }
                        if (password.isEmpty()) OutlinedButton(onClick = onPick, enabled = !model.isReading, shape = MaterialTheme.shapes.medium) { Text("Read a QR code") }
                    }
                }
            }
        }
        if (model.note.isNotEmpty()) item(key = "note") { Notice(model.note, Tone.INFO) }
        item(key = "use") {
            FactPanel(
                "Connections", fact("Connected since", if (isHere) dateTime(network.began) else null), fact("Last connected", if (isHere || network.last == 0L) null else dateTime(network.last)), fact("That connection began", if (isHere || network.began == 0L) null else dateTime(network.began)),
                fact("First connected", if (network.first == 0L) null else dateTime(network.first)), fact("Times connected", if (network.times == 0) null else "${network.times}"), fact("Time on it", if (network.used < 60_000) null else span(network.used)), fact("Known from", network.origin.label),
            )
        }
        if (latest != null) {
            item(key = "radio") {
                FactPanel(
                    if (isHere) "Radio" else "Radio, last time", fact("Standard", network.generation), fact("Band", WifiBand.of(latest.frequency)?.let { "${it.label}, channel ${WifiChannel.of(latest.frequency)}" }), fact("Signal", "${latest.rssi} dBm"), fact("BSSID", latest.bssid, true),
                    fact("Link speed", if (latest.downMbps + latest.upMbps == 0) null else "${latest.downMbps} Mbps down, ${latest.upMbps} Mbps up"), fact("Best so far", if (network.downMbps == 0) null else "${network.downMbps} Mbps down, ${network.upMbps} Mbps up"), fact("Fastest possible", if (network.mostMbps <= 0) null else "${network.mostMbps} Mbps"),
                )
            }
            item(key = "ip") {
                FactPanel(
                    if (isHere) "Addresses" else "Addresses, last time", fact("IPv4", latest.ipv4, true), fact("Subnet", Ip.parseV4(latest.ipv4)?.let { "${Subnet(it, latest.prefix)}" }, true), fact("Gateway", latest.gateway, true), fact("DNS", latest.dns.joinToString("\n"), true), fact("DHCP server", latest.dhcp, true), fact("Search domains", latest.domains),
                    fact("IPv6", latest.ipv6.joinToString("\n") { it.substringBefore('/') }, true), fact("MAC of this phone", latest.mac, true), fact("Internet", if (latest.hasInternet) "Yes" else "No, or not checked yet"),
                )
            }
        }
        if (network.points.size > 1) {
            item(key = "points") { SectionTitle("Access points used", trailing = "${network.points.size}") }
            itemsIndexed(network.points, key = uniqueKeys(network.points) { it.bssid }) { index, point ->
                ListRow(index == 0, index == network.points.lastIndex) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(point.bssid, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = AppTheme.mono.fontFamily))
                            Text(listOfNotNull(WifiBand.of(point.frequency)?.label, "channel ${WifiChannel.of(point.frequency)}", ago(point.last)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        SignalBars(wifiLevel(point.rssi), "Signal ${point.rssi} dBm")
                        Text("${point.rssi} dBm", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item(key = "actions") {
            Panel {
                Text("In Android", style = MaterialTheme.typography.titleSmall)
                Text("Whether the phone joins this network by itself, and forgetting it for good, is up to Android's own settings.", Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (android.os.Build.VERSION.SDK_INT >= 30 && WifiMemory.canSave(code)) OutlinedButton(onClick = { runCatching { context.startActivity(WifiMemory.saveIntent(code)) }.onFailure { Toast.makeText(context, "Android did not take this network", Toast.LENGTH_SHORT).show() } }, shape = MaterialTheme.shapes.medium) { Text("Save it in Android") }
                    OutlinedButton(onClick = { context.openSavedNetworks() }, shape = MaterialTheme.shapes.medium) { Text("Android's saved networks") }
                    OutlinedButton(onClick = { isLeaving = true }, shape = MaterialTheme.shapes.medium) { Text("Remove from this list") }
                }
            }
        }
    }
    if (isEditing) NetworkDialog(code, { isEditing = false }) { model.save(it, SavedWifi.Origin.WRITTEN) }
    if (isCode) CodeDialog(code) { isCode = false }
    if (isLeaving) AlertDialog(
        onDismissRequest = { isLeaving = false }, title = { Text("Remove $ssid?") }, text = { Text("The app forgets this network, its password and when it was used. Android keeps it, and the phone still joins it.") },
        confirmButton = {
            TextButton(onClick = {
                isLeaving = false
                onBack()
                model.change { model.memory.forget(ssid) }
            }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { isLeaving = false }) { Text("Cancel") } },
    )
    model.offered?.let { offer -> OfferDialog(offer, { model.offered = null }) { model.save(offer, SavedWifi.Origin.CODE) } }
}

/** "3 h 20 min", "2 days 4 h". */
private fun span(ms: Long): String {
    val minutes = ms / 60_000
    return if (minutes < 60) "$minutes min" else if (minutes < 24 * 60) "${minutes / 60} h ${minutes % 60} min" else "${count((minutes / (24 * 60)).toInt(), "day")} ${minutes / 60 % 24} h"
}

/** @param before what is known already. Its name stays as it is */
@Composable
private fun NetworkDialog(before: WifiCode?, onClose: () -> Unit, onSave: (WifiCode) -> Unit) {
    var ssid by rememberSaveable { mutableStateOf(before?.ssid.orEmpty()) }
    var password by remember { mutableStateOf(before?.password.orEmpty()) }
    var lock by rememberSaveable { mutableStateOf(before?.lock?.takeIf { it != WifiLock.UNKNOWN } ?: WifiLock.WPA) }
    var isHidden by rememberSaveable { mutableStateOf(before?.isHidden == true) }
    val isShort = lock.needsPassword && lock != WifiLock.WEP && password.isNotEmpty() && password.length < 8
    val isReady = ssid.isNotBlank() && (!lock.needsPassword || password.isNotEmpty() || before == null) && !isShort
    AlertDialog(
        onDismissRequest = onClose, title = { Text(if (before == null) "Add a network" else before.ssid) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (before == null) PlainField(ssid, { ssid = it }, "Name of the network")
                Choices(listOf(WifiLock.WPA, WifiLock.SAE, WifiLock.WEP, WifiLock.OPEN), lock, { lock = it }) { it.label }
                if (lock.needsPassword) SecretField(password, { password = it }, "Password", note = if (isShort) "At least 8 characters" else "")
                Toggle("Hidden name", "It does not show in the list of networks", isHidden) { isHidden = it }
            }
        },
        confirmButton = {
            TextButton(enabled = isReady, onClick = {
                val code = WifiCode(if (before == null) ssid.trim() else before.ssid, if (lock.needsPassword) password else "", lock, isHidden)
                onClose()
                onSave(code)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
private fun OfferDialog(code: WifiCode, onClose: () -> Unit, onSave: () -> Unit) = AlertDialog(
    onDismissRequest = onClose, title = { Text(code.ssid) },
    text = { Text(if (code.password.isEmpty()) "This QR code is for the network “${code.ssid}”, which has no password." else "This QR code holds the password of the network “${code.ssid}” (${code.lock.label}). Save it in this list?") },
    confirmButton = {
        TextButton(onClick = {
            onSave()
            onClose()
        }) { Text("Save") }
    },
    dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
)

/** For another phone's camera: it joins the network without anybody typing. */
@Composable
private fun CodeDialog(code: WifiCode, onClose: () -> Unit) {
    val matrix = remember(code) { runCatching { QrCode.write(code.write()) }.getOrNull() }
    AlertDialog(
        onDismissRequest = onClose, title = { Text(code.ssid) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (matrix == null) Text("This password is too long for a QR code.") else {
                    // Black on white in both themes: cameras want it that way.
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White, RoundedCornerShape(12.dp)).padding(18.dp)) {
                        Canvas(Modifier.fillMaxWidth().aspectRatio(1f).semantics { contentDescription = "QR code for ${code.ssid}" }) {
                            val module = size.width / matrix.size
                            for (y in 0..<matrix.size) for (x in 0..<matrix.size) if (matrix[x, y]) drawRect(Color.Black, Offset(x * module, y * module), Size(module + 0.5f, module + 0.5f))
                        }
                    }
                    Text("Another phone joins the network when it scans this with its camera.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}
