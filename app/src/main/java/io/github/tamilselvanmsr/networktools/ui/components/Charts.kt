package io.github.tamilselvanmsr.networktools.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.wifi.WifiBand
import io.github.tamilselvanmsr.networktools.core.wifi.WifiChannel
import io.github.tamilselvanmsr.networktools.core.wifi.WifiNetwork
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

class Line(val name: String, val values: List<Double?>, val color: Color)

/** A step of 1, 2 or 5 times a power of ten that splits [span] into at most [parts]. */
private fun niceStep(span: Double, parts: Int): Double {
    if (span <= 0) return 1.0
    val raw = span / parts
    val power = 10.0.pow(floor(log10(raw)))
    return listOf(1.0, 2.0, 5.0, 10.0).first { it * power >= raw * 0.999 } * power
}

/**
 * Values over time. Missing values break the line and leave a mark on the baseline. Dragging sideways shows
 * the reading under the finger.
 */
@Composable
fun LineChart(
    lines: List<Line>,
    format: (Double) -> String,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 150.dp,
    fromZero: Boolean = true,
    missing: String = "No reply",
    /** The top of the scale never drops below this, so that idle noise does not fill the chart. */
    atLeast: Double = 0.0,
    /** Marks missing values on the baseline, for when each one is a lost packet. */
    showGaps: Boolean = true,
    pointLabel: (Int) -> String = { "${it + 1}" },
) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant, fontFeatureSettings = "tnum")
    val strong = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface, fontFeatureSettings = "tnum")
    val grid = AppTheme.signals.hairline
    val gap = AppTheme.signals.critical
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val bubble = MaterialTheme.colorScheme.surfaceContainerHighest
    val cursor = MaterialTheme.colorScheme.outline
    var touch by remember { mutableStateOf<Float?>(null) }
    Canvas(
        modifier.fillMaxWidth().height(height).semantics { contentDescription = description }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                // Only take over once the finger moves sideways, so the page still scrolls.
                val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                if (drag != null) {
                    touch = drag.position.x
                    horizontalDrag(drag.id) {
                        touch = it.position.x
                        it.consume()
                    }
                }
                touch = null
            }
        },
    ) {
        val known = lines.flatMap { it.values }.filterNotNull()
        val count = lines.maxOfOrNull { it.values.size } ?: 0
        val top = maxOf(known.maxOrNull() ?: 1.0, atLeast)
        val low = if (fromZero) 0.0 else known.minOrNull() ?: 0.0
        val step = niceStep((top - low).coerceAtLeast(if (fromZero) top * 0.1 else 10.0).coerceAtLeast(1e-6), 3)
        val minimum = floor(low / step) * step
        val maximum = maxOf(ceil(top / step) * step, minimum + step)
        val ticks = generateSequence(minimum) { it + step }.takeWhile { it <= maximum + step / 2 }.toList()
        val labels = ticks.map { measurer.measure(format(it).withoutTrailingZeros(), style) }
        val left = (labels.maxOfOrNull { it.size.width } ?: 0) + 8.dp.toPx()
        val textHeight = labels.firstOrNull()?.size?.height ?: 0
        val plotTop = textHeight / 2f + 2.dp.toPx()
        val plotBottom = size.height - textHeight / 2f - 2.dp.toPx()
        val width = size.width - left - 6.dp.toPx()
        fun y(value: Double) = plotBottom - ((value - minimum) / (maximum - minimum)).toFloat() * (plotBottom - plotTop)
        fun x(index: Int) = left + if (count <= 1) width else width * index / (count - 1)

        for ((tick, label) in ticks.zip(labels)) {
            drawLine(grid, Offset(left, y(tick)), Offset(size.width, y(tick)), 1.dp.toPx())
            drawText(label, topLeft = Offset(left - 8.dp.toPx() - label.size.width, y(tick) - label.size.height / 2f))
        }
        for (line in lines) {
            drawSeries(line, ::x, ::y, plotBottom, area = lines.size == 1)
            if (showGaps && line === lines.first()) {
                line.values.forEachIndexed { index, value -> if (value == null) drawLine(gap, Offset(x(index), plotBottom), Offset(x(index), plotBottom - 8.dp.toPx()), 2.dp.toPx(), StrokeCap.Round) }
            }
            val last = line.values.indexOfLast { it != null }
            if (last >= 0 && touch == null) {
                val end = Offset(x(last), y(line.values[last]!!))
                drawCircle(surface, 6.dp.toPx(), end)
                drawCircle(line.color, 4.dp.toPx(), end)
            }
        }
        val at = touch
        if (at != null && count > 0) {
            val index = if (count <= 1) 0 else ((at - left) / width * (count - 1)).roundToInt().coerceIn(0, count - 1)
            drawLine(cursor, Offset(x(index), plotTop), Offset(x(index), plotBottom), 1.dp.toPx())
            for (line in lines) line.values.getOrNull(index)?.let {
                drawCircle(surface, 6.dp.toPx(), Offset(x(index), y(it)))
                drawCircle(line.color, 4.dp.toPx(), Offset(x(index), y(it)))
            }
            val text = lines.joinToString("  ") { line -> (if (lines.size > 1) "${line.name} " else "") + (line.values.getOrNull(index)?.let(format) ?: missing) } + "  ·  " + pointLabel(index)
            drawBubble(measurer, text, strong, x(index), plotTop, left, bubble)
        }
    }
}

/** The shape of recent values without an axis, for beside a large number that says how much it is. */
@Composable
fun Sparkline(values: List<Double?>, range: ClosedFloatingPointRange<Double>, capacity: Int, description: String, modifier: Modifier = Modifier) {
    val color = AppTheme.signals.series1
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val base = AppTheme.signals.hairline
    Canvas(modifier.fillMaxWidth().semantics { contentDescription = description }) {
        val inset = 6.dp.toPx()
        val bottom = size.height - 1.dp.toPx()
        // New values enter on the right, so a short history does not stretch across the whole width.
        fun x(index: Int) = size.width - inset - (values.size - 1 - index) * (size.width - inset) / (capacity - 1)
        fun y(value: Double) = bottom - ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0.0, 1.0).toFloat() * (bottom - inset)
        drawLine(base, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
        drawSeries(Line("", values, color), ::x, ::y, bottom, area = true)
        val last = values.indexOfLast { it != null }
        if (last >= 0) {
            val end = Offset(x(last), y(values[last]!!))
            drawCircle(surface, 6.dp.toPx(), end)
            drawCircle(color, 4.dp.toPx(), end)
        }
    }
}

/** Every address of a network as a small square: filled when a device answers there, outlined when one used to. */
@Composable
fun AddressGrid(subnet: Subnet, online: Set<Int>, offline: Set<Int>, self: Int, modifier: Modifier = Modifier, columns: Int = 16) {
    val present = AppTheme.signals.series1
    val own = MaterialTheme.colorScheme.onSurface
    val absent = MaterialTheme.colorScheme.outline
    val free = MaterialTheme.colorScheme.surfaceContainerHighest
    // Large networks show the 256 addresses around this phone.
    val shown = subnet.limitedTo(256)
    val cells = shown.size.toInt()
    val rows = ceil(cells / columns.toDouble()).toInt()
    Canvas(modifier.fillMaxWidth().aspectRatio(columns / maxOf(1, rows).toFloat()).semantics { contentDescription = "${count(online.size, "device")} online among the addresses of $shown" }) {
        val gap = 2.dp.toPx()
        val side = (size.width - gap * (columns - 1)) / columns
        val radius = CornerRadius(minOf(2.dp.toPx(), side / 3))
        for (cell in 0 until cells) {
            val address = shown.network + cell
            val corner = Offset(cell % columns * (side + gap), cell / columns * (side + gap))
            when (address) {
                self -> drawRoundRect(own, corner, Size(side, side), radius)
                in online -> drawRoundRect(present, corner, Size(side, side), radius)
                in offline -> {
                    val line = 1.dp.toPx()
                    drawRoundRect(absent, corner + Offset(line / 2, line / 2), Size(side - line, side - line), radius, style = Stroke(line))
                }
                else -> drawRoundRect(free, corner, Size(side, side), radius)
            }
        }
    }
}

/** Names the lines of a chart, with their latest readings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Legend(entries: List<Pair<String, Color>>, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        entries.forEach { (text, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 14.dp, height = 3.dp).background(color, RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(6.dp))
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun DrawScope.drawBubble(measurer: TextMeasurer, text: String, style: TextStyle, x: Float, y: Float, minimum: Float, color: Color) {
    val label = measurer.measure(text, style, maxLines = 1)
    val pad = 8.dp.toPx()
    val width = label.size.width + pad * 2
    val start = (x - width / 2).coerceIn(minimum, maxOf(minimum, size.width - width))
    drawRoundRect(color, Offset(start, y), Size(width, label.size.height + pad), CornerRadius(6.dp.toPx()))
    drawText(label, topLeft = Offset(start + pad, y + pad / 2))
}

private fun DrawScope.drawSeries(line: Line, x: (Int) -> Float, y: (Double) -> Float, bottom: Float, area: Boolean) {
    val stroke = Path()
    val fill = Path()
    var start: Float? = null
    var previous = 0f
    fun closeArea() {
        start?.let {
            fill.lineTo(previous, bottom)
            fill.lineTo(it, bottom)
            fill.close()
        }
        start = null
    }
    line.values.forEachIndexed { index, value ->
        if (value == null) {
            closeArea()
        } else {
            val point = Offset(x(index), y(value))
            if (start == null) {
                start = point.x
                stroke.moveTo(point.x, point.y)
                fill.moveTo(point.x, point.y)
                if (line.values.getOrNull(index + 1) == null) drawCircle(line.color, 1.5.dp.toPx(), point)
            } else {
                stroke.lineTo(point.x, point.y)
                fill.lineTo(point.x, point.y)
            }
            previous = point.x
        }
    }
    closeArea()
    if (area) drawPath(fill, line.color.copy(alpha = 0.10f))
    drawPath(stroke, line.color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/**
 * Who occupies which part of a band. Dozens of networks cannot each have a readable colour, so the one that
 * matters is highlighted and the rest stay grey.
 */
@Composable
fun SpectrumChart(networks: List<WifiNetwork>, band: WifiBand, highlighted: String?, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant, fontFeatureSettings = "tnum")
    val strong = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface)
    val grid = AppTheme.signals.hairline
    val accent = AppTheme.signals.series1
    val muted = AppTheme.signals.muted
    val shown = networks.filter { it.band == band }.sortedBy { it.rssi }
    Canvas(modifier.fillMaxWidth().height(210.dp).semantics { contentDescription = "${count(shown.size, "network")} on ${band.label}, by channel and signal strength" }) {
        val range = when (band) {
            WifiBand.GHZ_2 -> 2400f to 2490f
            WifiBand.GHZ_5 -> 5150f to 5850f
            WifiBand.GHZ_6 -> 5925f to 7125f
        }
        val left = measurer.measure("−100", style).size.width + 8.dp.toPx()
        val labelHeight = measurer.measure("0", style).size.height
        val top = labelHeight + 4.dp.toPx()
        val bottom = size.height - labelHeight - 6.dp.toPx()
        fun x(frequency: Float) = left + (frequency - range.first) / (range.second - range.first) * (size.width - left)
        fun y(dbm: Float) = bottom - ((dbm + 100) / 75f).coerceIn(0f, 1f) * (bottom - top)
        for (dbm in listOf(-100, -75, -50, -25)) {
            drawLine(grid, Offset(left, y(dbm.toFloat())), Offset(size.width, y(dbm.toFloat())), 1.dp.toPx())
            val label = measurer.measure("−${-dbm}", style)
            drawText(label, topLeft = Offset(left - 8.dp.toPx() - label.size.width, y(dbm.toFloat()) - label.size.height / 2f))
        }
        val channels = when (band) {
            WifiBand.GHZ_2 -> (1..13).toList()
            WifiBand.GHZ_5 -> listOf(36, 52, 64, 100, 116, 132, 149, 165)
            WifiBand.GHZ_6 -> listOf(1, 33, 65, 97, 129, 161, 193, 225)
        }
        for (channel in channels) {
            val frequency = when (band) {
                WifiBand.GHZ_2 -> 2407f + channel * 5
                WifiBand.GHZ_5 -> 5000f + channel * 5
                WifiBand.GHZ_6 -> 5950f + channel * 5
            }
            val label = measurer.measure("$channel", style)
            drawText(label, topLeft = Offset(x(frequency) - label.size.width / 2f, bottom + 4.dp.toPx()))
        }
        val taken = mutableListOf<ClosedFloatingPointRange<Float>>()
        for (network in shown.sortedBy { it.bssid == highlighted }) {
            val chosen = network.bssid == highlighted
            val color = if (chosen) accent else muted
            val from = x(network.centerFrequency - network.widthMhz / 2f)
            val to = x(network.centerFrequency + network.widthMhz / 2f)
            val peak = y(network.rssi.toFloat())
            val shoulder = (to - from) * 0.12f
            val shape = Path().apply {
                moveTo(from, bottom)
                cubicTo(from + shoulder * 0.4f, bottom, from + shoulder * 0.6f, peak, from + shoulder, peak)
                lineTo(to - shoulder, peak)
                cubicTo(to - shoulder * 0.6f, peak, to - shoulder * 0.4f, bottom, to, bottom)
            }
            drawPath(shape, color.copy(alpha = if (chosen) 0.18f else 0.08f))
            drawPath(shape, color, style = Stroke((if (chosen) 2 else 1).dp.toPx(), join = StrokeJoin.Round))
        }
        // Name the strongest networks, as far as there is room.
        for (network in shown.sortedWith(compareByDescending<WifiNetwork> { it.bssid == highlighted }.thenByDescending { it.rssi })) {
            val label = measurer.measure(network.ssid.ifEmpty { "Hidden" }.take(14), if (network.bssid == highlighted) strong else style, maxLines = 1)
            val start = (x(network.centerFrequency.toFloat()) - label.size.width / 2f).coerceIn(left, size.width - label.size.width)
            val span = start - 4.dp.toPx()..start + label.size.width + 4.dp.toPx()
            if (taken.any { it.start < span.endInclusive && span.start < it.endInclusive }) continue
            taken += span
            drawText(label, topLeft = Offset(start, maxOf(0f, y(network.rssi.toFloat()) - label.size.height - 2.dp.toPx())))
        }
    }
}

/** Where a hop's times fall on a scale shared by the whole route: a bar from best to worst, a dot at the average. */
@Composable
fun RangeBar(best: Double?, average: Double?, worst: Double?, scale: Double, modifier: Modifier = Modifier) {
    val color = AppTheme.signals.series1
    val track = AppTheme.signals.hairline
    val surface = MaterialTheme.colorScheme.surfaceContainer
    Canvas(modifier.fillMaxWidth().height(12.dp)) {
        val middle = size.height / 2
        drawLine(track, Offset(0f, middle), Offset(size.width, middle), 1.dp.toPx())
        if (average == null || best == null || worst == null || scale <= 0) return@Canvas
        val inset = 6.dp.toPx()
        fun x(value: Double) = inset + (value / scale).toFloat().coerceIn(0f, 1f) * (size.width - inset * 2)
        drawLine(color.copy(alpha = 0.45f), Offset(x(best), middle), Offset(x(worst), middle), 4.dp.toPx(), StrokeCap.Round)
        drawCircle(surface, 6.dp.toPx(), Offset(x(average), middle))
        drawCircle(color, 4.dp.toPx(), Offset(x(average), middle))
    }
}

fun channelText(network: WifiNetwork): String = "Channel ${WifiChannel.of(network.frequency)}" + if (network.widthMhz > 20) " · ${network.widthMhz} MHz" else ""
