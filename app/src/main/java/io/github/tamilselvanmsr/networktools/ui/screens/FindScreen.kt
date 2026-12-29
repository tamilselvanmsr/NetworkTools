package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.control.Beacon
import io.github.tamilselvanmsr.networktools.core.control.Beacons
import io.github.tamilselvanmsr.networktools.core.control.Buzz
import io.github.tamilselvanmsr.networktools.core.control.Homing
import io.github.tamilselvanmsr.networktools.core.control.SeenDevice
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.Bluetooth
import io.github.tamilselvanmsr.networktools.platform.BluetoothState
import io.github.tamilselvanmsr.networktools.platform.Effort
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.BusyButton
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.KindTile
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PermissionState
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.SignalBars
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Leads to one device by the strength of its signal. */
class FindModel(application: Application) : ToolModel(application) {
    val bluetooth = services.controls.bluetooth
    private val haptics = services.haptics
    val vibrates = haptics.isOn
    val canVibrate = haptics.isThere
    var lead by mutableStateOf(Homing().lead(0))
        private set
    var isPlaying by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch(Problems.handler) { bluetooth.readBook() }
    }

    fun turnVibration(on: Boolean) = haptics.turn(on)

    /** Listens for one device and lets the phone beat like a heart until it is cancelled. @param isFelt whether somebody wants the beat right now */
    suspend fun follow(address: String, isFelt: () -> Boolean) = coroutineScope {
        val homing = Homing()
        lead = homing.lead(0)
        fun names() = bluetooth.beacons.value.firstOrNull { it.address == address || it.twin == address }.let { setOfNotNull(address, it?.address, it?.twin?.ifEmpty { null }) }
        launch { bluetooth.signals.collect { if (it.address in names()) homing.hear(it.signal, it.time) } }
        launch {
            while (true) {
                attempt { bluetooth.scan(8_000, Effort.HUNT) }
                // While Bluetooth is off, this comes back at once.
                delay(300)
            }
        }
        launch {
            // One that lets nobody measure it will not change its mind.
            var tries = 0
            while (tries < 3) {
                // Whoever is connected falls silent for everybody else, but the phone still knows how well it hears it.
                val beacon = bluetooth.beacons.value.firstOrNull { it.address == address || it.twin == address }
                if (beacon?.isConnected == true && homing.lead(SystemClock.elapsedRealtime()).closeness == null) {
                    tries++
                    attempt { bluetooth.measure(beacon.address) }
                }
                delay(4_000)
            }
        }
        launch {
            while (true) {
                lead = homing.lead(SystemClock.elapsedRealtime())
                delay(250)
            }
        }
        while (true) {
            val closeness = lead.closeness
            if (closeness == null || !isFelt()) {
                delay(200)
                continue
            }
            haptics.play(if (closeness > 0.6f) Buzz.STRONG else Buzz.KEY)
            // Somebody may come closer during a long rest, which then gets shorter.
            var rested = 0L
            while (rested < Homing.rest(lead.closeness ?: 0f)) {
                delay(50)
                rested += 50
            }
        }
    }

    /** Plays a tone through whatever the phone's music goes to, which is the connected device. */
    fun play() {
        if (isPlaying) return
        isPlaying = true
        viewModelScope.launch(Dispatchers.Default + Problems.handler) {
            try {
                val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 90)
                try {
                    repeat(6) {
                        tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
                        delay(700)
                    }
                } finally {
                    tone.release()
                }
            } catch (_: RuntimeException) {
                // Android has only so many of these, and may have none left.
            } finally {
                isPlaying = false
            }
        }
    }
}

@Composable
fun FindScreen(address: String, onBack: () -> Unit, open: Open, model: FindModel = viewModel()) {
    val access = rememberPermissions(Bluetooth.permissions)
    FollowBluetooth(model.bluetooth, access.granted)
    val beacons by model.bluetooth.beacons.collectAsState()
    val book by model.bluetooth.book.collectAsState()
    val beacon = beacons.firstOrNull { it.address == address || it.twin == address } ?: book?.find(address)?.toBeacon()
    if (address.isEmpty()) return FindList(beacons, book?.devices.orEmpty(), access, model, onBack, open)
    val vibrates by model.vibrates.collectAsState()
    var isOff by remember { mutableStateOf(false) }
    val wantsBeat by rememberUpdatedState(vibrates)
    LifecycleStartEffect(address, access.granted) {
        val job = if (access.granted) lifecycleScope.launch(Problems.handler) { model.follow(address) { wantsBeat } } else null
        onStopOrDispose { job?.cancel() }
    }
    LifecycleResumeEffect(access.granted) {
        isOff = model.bluetooth.state == BluetoothState.OFF
        onPauseOrDispose { }
    }
    KeepAwake(true)
    ToolScreen(beacon?.title ?: "Find my device", onBack) {
        if (!access.granted) item(key = "access") { Notice("To hear the device, the app needs your permission to use Bluetooth.", action = if (access.blocked) "Open the settings" else "Allow") { access.request() } }
        if (isOff) item(key = "off") { Notice("Bluetooth is off. Turn it on to look for the device.", Tone.WARNING) }
        item(key = "heart") { Heart(model.lead) }
        if (model.canVibrate) item(key = "beat") { Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) { Toggle("Vibrate", "Faster, the closer you get", vibrates, icon = Icons.Rounded.Vibration, onChange = model::turnVibration) } }
        if (beacon != null && beacon.kind.isSound && beacon.isConnected) item(key = "sound") {
            Panel {
                Text("It is connected to this phone", style = MaterialTheme.typography.titleSmall)
                Text("Let it play a tone and listen for it. Not while somebody has it in the ears: the tone is as loud as your music is set.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                BusyButton(if (model.isPlaying) "Playing" else "Play a tone", model.isPlaying, Modifier.padding(top = 12.dp), model::play)
            }
        }
        item(key = "last") {
            val seen = book?.find(beacon?.address ?: address)
            if (seen != null && model.lead.closeness == null) FactPanel("Last time", fact("Heard", dateTime(seen.last)), fact("How strong", seen.signal?.let { "$it dBm, ${Beacons.distance(it)}" }))
        }
        item(key = "how") {
            Text(
                "Walk slowly and stop now and then: the signal needs a second or two to follow you. Turn around as well, since your own body is in its way. It only works while the device is on. Earbuds in a closed case and devices with an empty battery are silent.",
                Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A circle that grows and warms up on the way to the device. */
@Composable
fun Heart(lead: Homing.Lead) {
    val closeness by animateFloatAsState(lead.closeness ?: 0f, tween(400), label = "closeness")
    val isHeard = lead.closeness != null
    val tint = if (closeness > 0.75f) Tint.RED else if (closeness > 0.5f) Tint.ORANGE else if (closeness > 0.25f) Tint.VIOLET else Tint.BLUE
    val color by animateColorAsState(if (isHeard) tint.picture else MaterialTheme.colorScheme.outlineVariant, tween(400), label = "warmth")
    val rings = MaterialTheme.colorScheme.outlineVariant
    Panel {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.padding(vertical = 8.dp).size(240.dp).semantics { contentDescription = if (isHeard) "${(closeness * 100).toInt()} percent close" else lead.trend.label }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val most = size.minDimension / 2
                    for (ring in 1..4) drawCircle(rings.copy(alpha = 0.6f), most * ring / 4 - 1.dp.toPx(), style = Stroke(1.dp.toPx()))
                    val radius = most * (0.22f + 0.78f * closeness)
                    drawCircle(color.copy(alpha = 0.22f), radius)
                    drawCircle(color, radius * 0.72f)
                }
                Text(if (isHeard) "${(closeness * 100).toInt()}" else "–", style = MaterialTheme.typography.headlineMedium, color = if (isHeard) tint.onPicture else MaterialTheme.colorScheme.onSurface)
            }
            Text(lead.trend.label, style = MaterialTheme.typography.titleLarge, color = when (lead.trend) {
                Homing.Trend.WARMER -> AppTheme.signals.good
                Homing.Trend.COLDER, Homing.Trend.LOST -> AppTheme.signals.warning
                else -> MaterialTheme.colorScheme.onSurface
            })
            Text(Homing.hint(lead.closeness), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            lead.signal?.let { signal -> Text("$signal dBm" + (lead.best?.let { ", best so far $it dBm" } ?: ""), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** Everybody who could be looked for: those with a name first, and those that are here before those that are not. */
@Composable
private fun FindList(beacons: List<Beacon>, book: List<SeenDevice>, access: PermissionState, model: FindModel, onBack: () -> Unit, open: Open) {
    LaunchedEffect(access.granted) {
        while (access.granted) {
            attempt { model.bluetooth.scan(8_000, Effort.STEADY) }
            delay(6_000)
        }
    }
    val known = beacons.flatMapTo(HashSet()) { listOf(it.address, it.twin) }
    val named = beacons.filter { it.isPaired || it.isConnected || it.name.isNotEmpty() }.sortedWith(compareByDescending<Beacon> { it.isPaired || it.isConnected }.thenByDescending { it.isHere }.thenByDescending { it.signal ?: -200 })
    // Whoever changes the address is never heard under the old one again.
    val earlier = book.filter { it.address !in known }.map { it.toBeacon() to it.last }.filter { (beacon, _) -> beacon.name.isNotEmpty() && !Beacons.changesAddress(beacon.address, beacon.isClassic) }.take(20)
    val others = beacons.filter { it !in named && it.isHere }.take(20)
    ToolScreen(Tool.FIND.title, onBack) {
        if (!access.granted) item(key = "access") { Notice("To hear your devices, the app needs your permission to use Bluetooth.", action = if (access.blocked) "Open the settings" else "Allow") { access.request() } }
        item(key = "intro") { Text("Choose what you are looking for. The phone then vibrates faster, the closer you get.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        fun section(title: String, all: List<Pair<Beacon, Long>>) {
            if (all.isEmpty()) return
            item(key = title) { SectionTitle(title, trailing = "${all.size}") }
            itemsIndexed(all, key = uniqueKeys(all) { "$title ${it.first.address}" }) { index, (beacon, last) ->
                ListRow(index == 0, index == all.lastIndex) {
                    Row(Modifier.fillMaxWidth().clickable { open(Tool.FIND, beacon.address) }.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        KindTile(beacon.kind, dimmed = !beacon.isHere)
                        Column(Modifier.weight(1f)) {
                            Text(beacon.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (beacon.isConnected) "Connected" else beacon.signal?.let { "Heard now, ${Beacons.distance(it)}" } ?: if (last > 0) "Last heard ${ago(last)}" else "Silent right now", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        beacon.signal?.let { SignalBars(wifiLevel(it + 5), "Signal $it dBm") }
                    }
                }
            }
        }
        section("Your devices and those with a name", named.map { it to (book.firstOrNull { seen -> seen.address == it.address }?.last ?: 0) })
        section("Heard earlier", earlier)
        section("Without a name", others.map { it to 0L })
        if (access.granted && named.isEmpty() && others.isEmpty()) item(key = "none") { EmptyState(Icons.AutoMirrored.Rounded.BluetoothSearching, "Listening…", "Devices turn up here within a few seconds, if they are on.") }
    }
}
