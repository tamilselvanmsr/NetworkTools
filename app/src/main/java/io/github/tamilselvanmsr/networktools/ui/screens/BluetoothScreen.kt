package io.github.tamilselvanmsr.networktools.ui.screens

import android.content.Intent
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.Beacon
import io.github.tamilselvanmsr.networktools.core.control.Beacons
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Inputs
import io.github.tamilselvanmsr.networktools.core.control.Names
import io.github.tamilselvanmsr.networktools.platform.Bluetooth
import io.github.tamilselvanmsr.networktools.platform.Effort
import io.github.tamilselvanmsr.networktools.platform.openBluetoothDevice
import io.github.tamilselvanmsr.networktools.platform.openBluetoothSettings
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Fact
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.KindTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.Section
import io.github.tamilselvanmsr.networktools.ui.components.SignalBars
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.ago
import io.github.tamilselvanmsr.networktools.ui.components.dateTime
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import io.github.tamilselvanmsr.networktools.ui.components.wifiLevel
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/** Hears who connects and who leaves, for as long as the page is in front. */
@Composable
fun FollowBluetooth(bluetooth: Bluetooth, isAllowed: Boolean) {
    LifecycleStartEffect(bluetooth, isAllowed) {
        val job = if (isAllowed) lifecycleScope.launch(Problems.handler) { bluetooth.follow() } else null
        onStopOrDispose { job?.cancel() }
    }
}

/**
 * One device that speaks Bluetooth: what it is, how far away it is, and what can be done with it.
 *
 * @param argument its address, and " pair" behind it to pair with it right away
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BluetoothScreen(argument: String, onBack: () -> Unit, open: Open, model: ControlModel = viewModel()) {
    val address = argument.substringBefore(' ')
    val bluetooth = model.hub.bluetooth
    val access = rememberPermissions(Bluetooth.permissions)
    FollowBluetooth(bluetooth, access.granted)
    val beacons by bluetooth.beacons.collectAsState()
    val book by bluetooth.book.collectAsState()
    var looks by remember { mutableStateOf(0) }
    LaunchedEffect(access.granted) {
        attempt { bluetooth.readBook() }
        if (!access.granted) return@LaunchedEffect
        // The signal shows whether one gets nearer, so it has to be fresh.
        while (true) {
            attempt { bluetooth.scan(8_000, if (looks > 0) Effort.STEADY else Effort.FULL) }
            looks++
            delay(8_000)
        }
    }
    val live = beacons.firstOrNull { it.address == address || it.twin == address }
    val seen = book?.find(live?.address ?: address)
    val beacon = live ?: seen?.toBeacon()
    var wantsPairing by rememberSaveable { mutableStateOf(argument.endsWith(" pair")) }
    LaunchedEffect(live != null, wantsPairing) {
        if (live == null || !wantsPairing) return@LaunchedEffect
        wantsPairing = false
        if (!live.isPaired) model.pair(live.address)
    }
    val context = LocalContext.current
    ToolScreen(beacon?.title ?: Tool.BLUETOOTH.title, onBack) {
        if (beacon == null) {
            item { if (looks == 0) EmptyState(Icons.AutoMirrored.Rounded.BluetoothSearching, "Looking for it…", address) else EmptyState(Icons.AutoMirrored.Rounded.BluetoothSearching, "It is not around", "Nothing with the address $address has been heard. Many devices give themselves a new address every few minutes.") }
            return@ToolScreen
        }
        item(key = "head") {
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    KindTile(beacon.kind, size = 52.dp, dimmed = !beacon.isHere)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(beacon.title, style = MaterialTheme.typography.titleLarge)
                        Text(beacon.summary.ifEmpty { "Bluetooth device" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (beacon.isConnected) Label("Connected", Tint.GREEN) else if (beacon.isHere) Label("In range", Tint.TEAL) else Label("Not here now", Tint.SLATE)
                            if (beacon.isPaired) Label("Paired", Tint.INDIGO)
                        }
                    }
                }
                beacon.signal?.let { signal ->
                    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        SignalBars(wifiLevel(signal + 5), "Signal $signal dBm")
                        Text("$signal dBm", style = MaterialTheme.typography.titleSmall)
                        Text(Beacons.distance(signal).replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                beacon.battery?.let { Battery(it, Modifier.padding(top = 14.dp)) }
                FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (beacon.obeys) Button(onClick = {
                        val appliance = Appliance.of(listOf(beacon.toGadget())).first()
                        model.hub.book.keepForNow(appliance)
                        open(Tool.GADGET, appliance.id)
                    }, shape = MaterialTheme.shapes.medium) { Text("Control") }
                    if (beacon.kind.isSound && beacon.isConnected) Button(onClick = { open(Tool.GADGET, model.soundPage(beacon)) }, shape = MaterialTheme.shapes.medium) { Text("Volume and playback") }
                    if (beacon.isPaired || beacon.isConnected) ConnectButton(beacon, model)
                    OutlinedButton(onClick = { open(Tool.FIND, beacon.address) }, shape = MaterialTheme.shapes.medium) { Text("Find it") }
                    if (!beacon.isPaired && beacon.isHere) OutlinedButton(onClick = { model.pair(beacon.address) }, enabled = model.busyWith == null, shape = MaterialTheme.shapes.medium) { Text("Pair") }
                    if (beacon.canConnect && !beacon.obeys && beacon.isHere) OutlinedButton(onClick = {
                        val appliance = Appliance.of(listOf(beacon.toGadget())).first()
                        model.hub.book.keepForNow(appliance)
                        open(Tool.GADGET, appliance.id)
                    }, shape = MaterialTheme.shapes.medium) { Text("Look inside") }
                    OutlinedButton(onClick = { if (beacon.isPaired) context.openBluetoothDevice(beacon.address) else context.openBluetoothSettings() }, shape = MaterialTheme.shapes.medium) { Text("Android's settings") }
                    if (seen != null && !beacon.isHere && !beacon.isPaired) OutlinedButton(onClick = {
                        model.change { bluetooth.forget(seen.address) }
                        onBack()
                    }, shape = MaterialTheme.shapes.medium) { Text("Forget") }
                }
                if (beacon.isConnected && beacon.kind.isInput) Text("Android keeps disconnecting to itself for keyboards, mice and gamepads. The button opens its page for this one, where one more touch does it.", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (model.outcome.isNotEmpty()) item(key = "outcome") { Notice(model.outcome, Tone.WARNING, action = "Open Android's settings") { if (beacon.isPaired) context.openBluetoothDevice(beacon.address) else context.openBluetoothSettings() } }
        if (beacon.inputs.isNotEmpty()) item(key = "inputs") { InputPanel(beacon) }
        if (beacon.hint.isNotEmpty()) item(key = "hint") { Notice(beacon.hint) }
        if (beacon.readings.isNotEmpty()) item(key = "readings") { FactPanel("It tells everybody", *beacon.readings.map { fact(it.first, it.second) }.toTypedArray()) }
        item(key = "facts") {
            val changes = Beacons.changesAddress(beacon.address, beacon.isClassic)
            FactPanel(
                "About it", fact("Name", beacon.name), fact("Maker", beacon.maker), fact("Kind", beacon.kind.label.takeIf { beacon.kind != GadgetKind.OTHER }), fact("Address", beacon.address, true), fact("Kind of address", if (changes) "A passing one, which it changes every few minutes" else "Its own, which stays"),
                fact("Second address", beacon.twin, true), fact("Speaks", if (beacon.isClassic && (beacon.twin.isNotEmpty() || beacon.canConnect)) "Classic Bluetooth and Low Energy" else if (beacon.isClassic) "Classic Bluetooth" else "Bluetooth Low Energy"),
                fact("Connected for", beacon.links.joinToString(", ").ifEmpty { null }), fact("Services", beacon.offers.joinToString(", ").ifEmpty { null }), fact("Takes connections", if (live == null || beacon.isClassic) null else if (beacon.canConnect) "Yes" else "No, it only sends"),
            )
        }
        if (seen != null) item(key = "times") { FactPanel("Seen by this phone", fact("First seen", dateTime(seen.first)), fact("Last seen", if (beacon.isHere) "Now" else ago(seen.last)), fact("Signal then", seen.signal?.takeIf { beacon.signal == null }?.let { "$it dBm, ${Beacons.distance(it)}" })) }
        item(key = "journal") { JournalPanel(open, setOf(beacon.address, beacon.twin).filter { it.isNotEmpty() }.toSet()) }
    }
}

/** What a keyboard, mouse or gamepad is good for on this phone, and a place to try it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InputPanel(beacon: Beacon) {
    val context = LocalContext.current
    val part = beacon.inputs.firstOrNull { it.vendor != 0 }
    val model by produceState("", part) { value = if (part == null) "" else withContext(Dispatchers.IO) { Names.model(part.vendor, part.product) } }
    Section("On this phone") {
        Fact("Model", model.ifEmpty { null })
        Fact("Can do", beacon.inputs.flatMap { it.abilities }.distinct().joinToString(", ").ifEmpty { null })
        Fact("Maker and model number", part?.let(Inputs::number)?.ifEmpty { null }, mono = true)
        if (beacon.inputs.any { it.isCharging }) Fact("Battery", "Charging")
        TryOut()
        if (beacon.inputs.any { it.types }) OutlinedButton(onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_HARD_KEYBOARD_SETTINGS)) }.onFailure { Toast.makeText(context, "Android has no page for that here", Toast.LENGTH_SHORT).show() } }, Modifier.padding(top = 10.dp), shape = MaterialTheme.shapes.medium) { Text("Keyboard settings") }
    }
}

/** Shows what arrives from a mouse, a keyboard or a gamepad. Nothing of it is kept. */
@Composable
private fun TryOut() {
    var said by remember { mutableStateOf("") }
    var hasFocus by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    Box(
        Modifier.padding(top = 12.dp).fillMaxWidth().height(112.dp).clip(MaterialTheme.shapes.medium).background(if (hasFocus) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
            .onFocusChanged { hasFocus = it.isFocused }.focusRequester(focus)
            .onKeyEvent { event ->
                val native = event.nativeKeyEvent
                // Back and the volume keys keep their meaning.
                if (native.isSystem) return@onKeyEvent false
                if (event.type == KeyEventType.KeyDown) said = "Key: " + KeyEvent.keyCodeToString(native.keyCode).removePrefix("KEYCODE_").lowercase().replace('_', ' ')
                true
            }.focusable()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: continue
                        said = when (event.type) {
                            PointerEventType.Press -> {
                                runCatching { focus.requestFocus() }
                                if (event.buttons.isSecondaryPressed) "Right button" else if (event.buttons.isTertiaryPressed) "Middle button" else if (change.type == PointerType.Mouse) "Left button" else "Touch"
                            }
                            PointerEventType.Scroll -> if (change.scrollDelta.y < 0) "Scrolls up" else if (change.scrollDelta.y > 0) "Scrolls down" else "Scrolls sideways"
                            PointerEventType.Move, PointerEventType.Enter -> "At ${change.position.x.toInt()}, ${change.position.y.toInt()}"
                            PointerEventType.Exit -> ""
                            else -> continue
                        }
                        if (event.type == PointerEventType.Scroll) change.consume()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { Text(said.ifEmpty { if (hasFocus) "Now press a key" else "Try it here: move, click or scroll. For keys, touch this field first." }, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
}

/** How full it is, in green, yellow or red. */
@Composable
fun Battery(level: Int, modifier: Modifier = Modifier) {
    val color = if (level <= 15) AppTheme.signals.critical else if (level <= 30) AppTheme.signals.warning else AppTheme.signals.good
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.BatteryFull, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Box(Modifier.width(96.dp).height(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) { Box(Modifier.fillMaxWidth(level / 100f).height(8.dp).clip(CircleShape).background(color)) }
        Text("$level %", style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun ConnectButton(beacon: Beacon, model: ControlModel) {
    val context = LocalContext.current
    val isConnected = beacon.isConnected
    val isBusy = model.busyWith == beacon.address
    OutlinedButton(onClick = { model.link(beacon, context) }, enabled = model.busyWith == null, shape = MaterialTheme.shapes.medium) {
        if (isBusy) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
        Text(if (isConnected) (if (isBusy) "Disconnecting" else "Disconnect") else if (isBusy) "Connecting" else "Connect")
    }
}

/** What belongs to headphones and speakers beside the volume: the connection, the battery, and where the sound goes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundPanel(address: String, model: ControlModel, open: Open) {
    val bluetooth = model.hub.bluetooth
    val access = rememberPermissions(Bluetooth.permissions)
    FollowBluetooth(bluetooth, access.granted)
    val beacons by bluetooth.beacons.collectAsState()
    val beacon = beacons.firstOrNull { it.address == address }
    val context = LocalContext.current
    Panel {
        val purpose = beacon?.links.orEmpty().filter { it != "Data" }.joinToString(" and ") { it.lowercase() }
        Text(
            if (beacon?.isConnected == true) "Connected" + (if (purpose.isEmpty()) "" else " for $purpose") else if (beacon?.isPaired == true) "Paired, but not connected" else "Not paired with this phone",
            style = MaterialTheme.typography.titleSmall,
        )
        if (beacon?.isConnected == true && "Music" !in beacon.links && "LE Audio" !in beacon.links && beacon.links.isNotEmpty()) Text("Another phone or computer may have its music right now. Pause it there, and it comes over.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (beacon?.isConnected == false) Text("Turn it on and bring it near. If it is connected to a computer or another phone, it may have to be disconnected there first.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        beacon?.battery?.let { Battery(it, Modifier.padding(top = 12.dp)) }
        FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (beacon?.isPaired == true) ConnectButton(beacon, model)
            if (beacon?.isConnected == true && Build.VERSION.SDK_INT >= 34) OutlinedButton(onClick = { if (runCatching { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }.getOrDefault(false) != true) context.openBluetoothSettings() }, shape = MaterialTheme.shapes.medium) { Text("Where sound plays") }
            OutlinedButton(onClick = { open(Tool.BLUETOOTH, address) }, shape = MaterialTheme.shapes.medium) { Text("Details") }
            OutlinedButton(onClick = { context.openBluetoothDevice(address) }, shape = MaterialTheme.shapes.medium) { Text("Android's settings") }
        }
        if (model.outcome.isNotEmpty()) Text(model.outcome, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
