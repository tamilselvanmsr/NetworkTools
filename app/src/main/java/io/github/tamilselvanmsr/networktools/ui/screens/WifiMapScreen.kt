package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.control.Buzz
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.core.wifi.HomeMap
import io.github.tamilselvanmsr.networktools.core.wifi.Reception
import io.github.tamilselvanmsr.networktools.core.wifi.Spot
import io.github.tamilselvanmsr.networktools.platform.LinkKind
import io.github.tamilselvanmsr.networktools.platform.WifiLink
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Legend
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Segments
import io.github.tamilselvanmsr.networktools.ui.components.SignalBars
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.ago
import io.github.tamilselvanmsr.networktools.ui.components.millis
import io.github.tamilselvanmsr.networktools.ui.components.wifiLevel
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.io.IOException
import java.util.UUID
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Measures the Wi-Fi where the phone is, and keeps the results on a map that somebody draws by walking around. */
class WifiMapModel(application: Application) : ToolModel(application) {
    private val store = services.store
    var maps by mutableStateOf(HomeMap.parse(store.text(MAPS, "[]")).ifEmpty { listOf(HomeMap("1", "Home")) })
        private set
    var chosen by mutableStateOf(maps.first().id)
        private set

    /** Where the measurement goes on now, or null. */
    var target by mutableStateOf<Pair<Float, Float>?>(null)
        private set
    var progress by mutableFloatStateOf(0f)
        private set

    /** The network that the phone is on. Null while it is on none. */
    var link by mutableStateOf<WifiLink?>(null)
        private set
    val map: HomeMap get() = maps.firstOrNull { it.id == chosen } ?: maps.first()

    private fun write(next: List<HomeMap>) {
        maps = next
        store.setText(MAPS, HomeMap.write(next))
    }

    fun change(edit: (HomeMap) -> HomeMap) = write(maps.map { if (it.id == chosen) edit(it) else it })

    fun choose(id: String) {
        chosen = id
    }

    fun add(name: String) {
        val map = HomeMap(UUID.randomUUID().toString().take(8), name)
        write(maps + map)
        chosen = map.id
    }

    fun delete() {
        write(maps.filterNot { it.id == chosen }.ifEmpty { listOf(HomeMap("1", "Home")) })
        chosen = maps.first().id
    }

    /** Shows how strong the signal is right now, until it is cancelled. */
    suspend fun watch() {
        while (true) {
            link = withContext(Dispatchers.IO) { attempt { services.network.connections() }?.firstOrNull { it.kind == LinkKind.WIFI }?.wifi }
            delay(1_000)
        }
    }

    /**
     * Measures for some seconds. Android looks at the signal every three seconds only, so what it says at the beginning still belongs to the last
     * room. What counts are the later values.
     */
    fun measure(x: Float, y: Float, room: String) = begin {
        target = x to y
        progress = 0f
        try {
            val signals = ArrayList<Int>()
            var last: WifiLink? = null
            var delays = emptyList<Double>()
            coroutineScope {
                val asking = async(Dispatchers.IO) { attempt { askRouter() }.orEmpty() }
                for (step in 1..STEPS) {
                    delay(LENGTH / STEPS)
                    progress = step / STEPS.toFloat()
                    val now = withContext(Dispatchers.IO) { attempt { services.network.connections() }?.firstOrNull { it.kind == LinkKind.WIFI }?.wifi }
                    if (now != null && now.rssi in -126..-1 && step > STEPS / 2) signals += now.rssi
                    if (now != null) last = now
                }
                delays = asking.await()
            }
            val point = last
            if (point == null || signals.isEmpty()) throw IOException("The phone is on no Wi-Fi here. If the signal does not reach this place at all, that is an answer as well.")
            val spot = Spot(x, y, room.trim(), signals.sorted()[signals.size / 2], maxOf(0, point.downMbps), delays.sorted().getOrNull(delays.size / 2), point.bssid, System.currentTimeMillis())
            change { it.with(spot).copy(ssid = it.ssid.ifEmpty { point.ssid }) }
            services.haptics.play(Buzz.CONNECTED)
        } finally {
            target = null
        }
    }

    /** How long the router takes to answer, a few times in a row. */
    private suspend fun askRouter(): List<Double> {
        val lan = services.network.lanTarget() ?: return emptyList()
        val router = lan.target.gateway?.let(Ip::parseV4) ?: return emptyList()
        val times = ArrayList<Double>()
        repeat(5) {
            lan.link.sweep(listOf(router), 800) { _, rtt, _ -> synchronized(times) { times += rtt } }
            delay(150)
        }
        return times
    }

    private companion object {
        const val MAPS = "wifi.maps"
        const val STEPS = 24
        const val LENGTH = 6_000L
    }
}

private enum class Hand(val label: String) { MEASURE("Measure"), ROUTER("Mark the router") }

@Composable
fun WifiMapScreen(onBack: () -> Unit, model: WifiMapModel = viewModel()) {
    val map = model.map
    var hand by rememberSaveable { mutableStateOf(Hand.MEASURE) }
    var asked by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var touched by remember { mutableStateOf<Spot?>(null) }
    var isAdding by rememberSaveable { mutableStateOf(false) }
    var isLeaving by rememberSaveable { mutableStateOf(false) }
    LifecycleStartEffect(model) {
        val job = lifecycleScope.launch(Problems.handler) { model.watch() }
        onStopOrDispose { job.cancel() }
    }
    KeepAwake(model.running)
    ToolScreen(Tool.WIFI_MAP.title, onBack, actions = { if (map.spots.isNotEmpty() || model.maps.size > 1) IconButton(onClick = { isLeaving = true }) { Icon(Icons.Rounded.Delete, contentDescription = "Delete this map") } }) {
        item(key = "floors") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Choices(model.maps, map, { model.choose(it.id) }, Modifier.weight(1f)) { it.name }
                TextButton(onClick = { isAdding = true }) { Text("Add a floor") }
            }
        }
        val link = model.link
        item(key = "now") {
            Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Icons.Rounded.Wifi, dimmed = link == null)
                    Column(Modifier.weight(1f)) {
                        Text(if (link == null) "Not on Wi-Fi" else link.ssid.ifEmpty { "Your Wi-Fi" }, style = MaterialTheme.typography.titleSmall)
                        Text(if (link == null) "Join your home Wi-Fi to measure it" else "Here: ${Reception.of(link.rssi).label.lowercase()}, ${link.rssi} dBm", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (link != null) SignalBars(wifiLevel(link.rssi), "Signal ${link.rssi} dBm")
                }
            }
        }
        if (link != null && map.ssid.isNotEmpty() && link.ssid.isNotEmpty() && link.ssid != map.ssid) item(key = "other") { Notice("This map is of “${map.ssid}”, but the phone is on “${link.ssid}” now.", Tone.WARNING) }
        item(key = "hand") { Segments(Hand.entries, hand, { hand = it }) { it.label } }
        item(key = "map") {
            MapView(map, model.target, model.progress, Modifier.fillMaxWidth()) { x, y, spot ->
                when {
                    model.running -> Unit
                    hand == Hand.ROUTER -> {
                        model.change { it.copy(router = x to y) }
                        hand = Hand.MEASURE
                    }
                    spot != null -> touched = spot
                    else -> asked = x to y
                }
            }
        }
        item(key = "legend") { Legend(Reception.entries.map { it.label to it.color() }, Modifier.padding(horizontal = 4.dp)) }
        if (model.running) item(key = "still") { Notice("Stand still for a few seconds…") }
        model.error?.let { item(key = "error") { Notice(it, Tone.WARNING) } }
        item(key = "advice") {
            val advice = remember(map) { map.advice() }
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconTile(Icons.Rounded.Lightbulb)
                    Column(Modifier.weight(1f)) {
                        Text(advice.title, style = MaterialTheme.typography.titleSmall)
                        Text(advice.text, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (advice.target != null) Text("The dashed ring on the map shows the place.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        val rooms = map.rooms()
        if (rooms.isNotEmpty()) {
            item(key = "rooms") { SectionTitle("Rooms, the weakest first") }
            itemsIndexed(rooms, key = uniqueKeys(rooms) { it.first }) { index, (room, signal) ->
                ListRow(index == 0, index == rooms.lastIndex) {
                    val reception = Reception.of(signal)
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).background(reception.color(), CircleShape))
                        Column(Modifier.weight(1f)) {
                            Text(room, style = MaterialTheme.typography.titleSmall)
                            Text("${reception.label}. ${reception.meaning}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("$signal dBm", style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        item(key = "how") {
            Text("Think of the square as your home seen from above. Go to a room, touch the place on the square where you stand, and wait a few seconds. Two or three places in each large room make a good map. Between them, the colours are a guess. The numbers are dBm below zero, so a smaller one is better.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    asked?.let { (x, y) ->
        RoomDialog("Where are you?", "Measure here", map.spots.map { it.room }.filter { it.isNotBlank() }.distinct(), "Room", { asked = null }) { room ->
            asked = null
            model.measure(x, y, room)
        }
    }
    if (isAdding) RoomDialog("Add a floor", "Add", emptyList(), "Name", { isAdding = false }) { name ->
        isAdding = false
        model.add(name.ifBlank { "Floor ${model.maps.size + 1}" })
    }
    touched?.let { spot ->
        AlertDialog(
            onDismissRequest = { touched = null }, title = { Text(spot.room.ifBlank { "Unnamed place" }) },
            text = { Text(listOfNotNull("${Reception.of(spot.signal).label}, ${spot.signal} dBm", if (spot.speed > 0) "Link speed ${spot.speed} Mbit/s" else null, spot.delay?.let { "The router answers in ${millis(it)} ms" }, if (spot.time > 0) "Measured ${ago(spot.time)}" else null).joinToString("\n")) },
            confirmButton = {
                TextButton(onClick = {
                    touched = null
                    model.measure(spot.x, spot.y, spot.room)
                }) { Text("Measure again") }
            },
            dismissButton = {
                TextButton(onClick = {
                    touched = null
                    model.change { it.without(spot) }
                }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
        )
    }
    if (isLeaving) AlertDialog(
        onDismissRequest = { isLeaving = false }, title = { Text("Delete “${map.name}”?") }, text = { Text("All measurements of this map are gone then.") },
        confirmButton = {
            TextButton(onClick = {
                isLeaving = false
                model.delete()
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { isLeaving = false }) { Text("Cancel") } },
    )
}

@Composable
private fun RoomDialog(title: String, action: String, known: List<String>, label: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    var room by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(room, { room = it.replace('\n', ' ').take(30) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true)
                if (known.isNotEmpty()) Choices(known, room, { room = it }) { it }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(room) }) { Text(action) } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
fun Reception.color(): Color = when (this) {
    Reception.STRONG -> AppTheme.signals.good
    Reception.GOOD -> AppTheme.signals.series1
    Reception.WEAK -> AppTheme.signals.warning
    Reception.POOR -> AppTheme.signals.critical
}

/**
 * The home from above, with a colour for how good the Wi-Fi is. The numbers on the measured places say the same as the colours.
 *
 * @param target where a measurement is going on, or null
 * @param onTouch where somebody has touched it, and the measurement that is right there, if any
 */
@Composable
fun MapView(map: HomeMap, target: Pair<Float, Float>?, progress: Float, modifier: Modifier = Modifier, onTouch: (Float, Float, Spot?) -> Unit) {
    val colors = Reception.entries.associateWith { it.color() }
    val paper = MaterialTheme.colorScheme.surfaceContainer
    val line = MaterialTheme.colorScheme.outlineVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall
    val router = rememberVectorPainter(Icons.Rounded.Router)
    val advice = remember(map) { map.advice().target }
    // What each field shows only changes with the map, and not with every frame.
    val fields = remember(map) {
        List(CELLS * CELLS) { index ->
            val x = (index % CELLS + 0.5f) / CELLS
            val y = (index / CELLS + 0.5f) / CELLS
            map.signalAt(x, y)?.let { Reception.of(it) to (1f - map.doubt(x, y) / FADES).coerceIn(0.12f, 1f) }
        }
    }
    val touch by rememberUpdatedState(onTouch)
    val spots by rememberUpdatedState(map.spots)
    Canvas(
        modifier.aspectRatio(1f).clip(MaterialTheme.shapes.large).background(paper).semantics { contentDescription = "Map of ${map.name} with ${map.spots.size} measured places. " + map.rooms().joinToString { "${it.first} ${it.second} dBm" } }
            .pointerInput(Unit) {
                detectTapGestures { at ->
                    val reach = 22.dp.toPx()
                    val near = spots.minByOrNull { (Offset(it.x * size.width, it.y * size.height) - at).getDistance() }?.takeIf { (Offset(it.x * size.width, it.y * size.height) - at).getDistance() < reach }
                    touch((at.x / size.width).coerceIn(0f, 1f), (at.y / size.height).coerceIn(0f, 1f), near)
                }
            },
    ) {
        val cell = size.width / CELLS
        // On whole pixels, so that no seams show between the fields.
        fun edge(step: Int) = floor(step * cell)
        fields.forEachIndexed { index, field ->
            if (field == null) return@forEachIndexed
            val column = index % CELLS
            val row = index / CELLS
            drawRect(colors.getValue(field.first).copy(alpha = 0.5f * field.second), Offset(edge(column), edge(row)), Size(edge(column + 1) - edge(column), edge(row + 1) - edge(row)))
        }
        for (step in 1..<5) {
            drawLine(line.copy(alpha = 0.5f), Offset(size.width * step / 5, 0f), Offset(size.width * step / 5, size.height), 1.dp.toPx())
            drawLine(line.copy(alpha = 0.5f), Offset(0f, size.height * step / 5), Offset(size.width, size.height * step / 5), 1.dp.toPx())
        }
        fun place(at: Pair<Float, Float>) = Offset(at.first * size.width, at.second * size.height)
        fun write(text: String, center: Offset, color: Color, below: Float) {
            val words = measurer.measure(text, style, maxLines = 1, softWrap = false)
            drawText(words, color, Offset((center.x - words.size.width / 2).coerceIn(2f, maxOf(2f, size.width - words.size.width - 2)), (center.y + below).coerceAtMost(size.height - words.size.height)))
        }
        advice?.let { drawCircle(accent, 20.dp.toPx(), place(it), style = Stroke(2.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))) }
        for (spot in map.spots) {
            val center = place(spot.x to spot.y)
            drawCircle(paper, 15.dp.toPx(), center)
            drawCircle(colors.getValue(Reception.of(spot.signal)), 15.dp.toPx(), center, style = Stroke(3.dp.toPx()))
            val number = measurer.measure("${-spot.signal}", style, maxLines = 1)
            drawText(number, ink, center - Offset(number.size.width / 2f, number.size.height / 2f))
            if (spot.room.isNotBlank()) write(spot.room, center, ink, 17.dp.toPx())
        }
        map.router?.let { at ->
            val center = place(at)
            val side = 22.dp.toPx()
            drawCircle(accent, 17.dp.toPx(), center)
            translate(center.x - side / 2, center.y - side / 2) { with(router) { draw(Size(side, side), colorFilter = ColorFilter.tint(paper)) } }
        }
        if (target != null) {
            val center = place(target)
            drawCircle(paper, 18.dp.toPx(), center)
            drawArc(accent, -90f, 360f * progress, false, center - Offset(18.dp.toPx(), 18.dp.toPx()), Size(36.dp.toPx(), 36.dp.toPx()), style = Stroke(4.dp.toPx()))
        }
        if (map.spots.isEmpty() && target == null) write("Touch where you stand", Offset(size.width / 2, size.height / 2), ink.copy(alpha = 0.7f), 0f)
    }
}

private const val CELLS = 36

/** So far from a measurement, as a part of the width, the colour has faded. */
private const val FADES = 0.55f
