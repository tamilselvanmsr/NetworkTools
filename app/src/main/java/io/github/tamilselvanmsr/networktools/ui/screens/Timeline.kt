package io.github.tamilselvanmsr.networktools.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tamilselvanmsr.networktools.core.lan.DayLine
import io.github.tamilselvanmsr.networktools.ui.components.howLong
import io.github.tamilselvanmsr.networktools.ui.components.timeOfDay
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.time.Instant
import java.time.ZoneId

/** One line of a [Timeline]: a device on a day. @param onOpen what a touch on its name does, or null */
class TimeRow(val title: String, val line: DayLine, val onOpen: (() -> Unit)? = null)

/**
 * Days of devices below each other, all with the same hours from midnight to midnight, so that a look tells who was at home when. A touch on a bar
 * tells the exact times.
 */
@Composable
fun Timeline(rows: List<TimeRow>, now: Long, modifier: Modifier = Modifier) {
    var picked by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hours(rows.firstOrNull()?.line ?: return@Column)
        rows.forEachIndexed { index, row ->
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth().then(row.onOpen?.let { Modifier.clickable(onClickLabel = "Show the history", onClick = it) } ?: Modifier), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(row.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(row.line.summary(), style = MaterialTheme.typography.bodySmall, color = if (row.line.total > 0) AppTheme.signals.good else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Bar(row, now, picked?.takeIf { it.first == index }?.second) { time -> picked = if (time == null) null else index to time }
                val time = picked?.takeIf { it.first == index }?.second
                if (time != null) Text(row.line.tell(time, now), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        Legend()
        Text("Touch a bar for the exact times.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** How long somebody was at home that day. Without a watch nobody knows, which is something else than "not at all". */
private fun DayLine.summary(): String = if (total >= 60_000) howLong(total) else if (isBlank) "Not watched" else "Not at home"

/** What was at a time, with its beginning and its end. */
private fun DayLine.tell(time: Long, now: Long): String {
    if (time > now) return "That is still to come."
    val (part, isHere) = here.firstOrNull { time in it }?.let { it to true } ?: unknown.firstOrNull { time in it }?.let { it to null } ?: away(time, now).let { it to false }
    val times = "${if (part.first <= from) "midnight" else timeOfDay(part.first)} – ${if (part.last >= now - 60_000) "now" else if (part.last >= until) "midnight" else timeOfDay(part.last)}"
    val length = howLong(part.last - part.first)
    return when (isHere) {
        true -> "At home $times, for $length"
        false -> "Away $times, for $length"
        null -> "Nobody watched $times, since this phone was not at home or the watch was off"
    }
}

/** The hours that everybody knows, and no odd ones: midnight, six, noon, six and midnight. */
@Composable
private fun Hours(line: DayLine) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    val style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp)
    for (time in line.quarters()) Text(hour(time), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
}

/** "6 am" or "06:00", as the phone writes the time everywhere else. */
private fun hour(time: Long): String = timeOfDay(time).replace(":00 ", " ").replace(":00\u202F", " ")

private fun DayLine.quarters(): List<Long> {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
    return listOf(0, 6, 12, 18).map { day.atTime(it, 0).atZone(zone).toInstant().toEpochMilli() } + until
}

@Composable
private fun Bar(row: TimeRow, now: Long, picked: Long?, onPick: (Long?) -> Unit) {
    val line = row.line
    val on = AppTheme.signals.good
    val colors = MaterialTheme.colorScheme
    val track = colors.surfaceContainerHighest
    val paper = colors.surfaceContainer
    val quarters = line.quarters()
    val words = "${row.title}: " + line.here.joinToString { "at home from ${timeOfDay(it.first)} to ${timeOfDay(it.last)}" }.ifEmpty { line.summary() }
    Canvas(
        Modifier.fillMaxWidth().height(22.dp).semantics { contentDescription = words }.pointerInput(line) {
            detectTapGestures { spot -> onPick(line.from + ((line.until - line.from) * (spot.x / size.width).coerceIn(0f, 1f)).toLong()) }
        },
    ) {
        fun x(time: Long) = ((time - line.from) / (line.until - line.from).toFloat()).coerceIn(0f, 1f) * size.width
        val round = CornerRadius(6.dp.toPx())
        val whole = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), round)) }
        clipPath(whole) {
            // What is still to come stays pale.
            drawRect(track.copy(alpha = 0.4f))
            drawRect(track, size = Size(x(now), size.height))
            for (part in line.unknown) hatch(x(part.first), x(part.last), paper, colors.outline.copy(alpha = 0.55f))
            // Below the green, where a line would look like somebody had left for a moment.
            for (time in quarters.drop(1).dropLast(1)) drawLine(paper.copy(alpha = 0.7f), Offset(x(time), 0f), Offset(x(time), size.height), 1.5.dp.toPx())
            for (part in line.here) {
                val left = x(part.first)
                drawRect(on, Offset(left, 0f), Size((x(part.last) - left).coerceAtLeast(2.dp.toPx()), size.height))
            }
        }
        if (now in line.from..line.until) drawLine(colors.onSurface, Offset(x(now), -3.dp.toPx()), Offset(x(now), size.height + 3.dp.toPx()), 2.dp.toPx())
        if (picked != null) drawCircle(colors.primary, 5.dp.toPx(), Offset(x(picked), size.height / 2))
    }
}

/** Slanted lines, as maps have them where nobody has been. */
private fun DrawScope.hatch(left: Float, right: Float, paper: Color, ink: Color) = clipRect(left, 0f, right, size.height) {
    drawRect(paper, Offset(left, 0f), Size(right - left, size.height))
    val step = 6.dp.toPx()
    // They go on evenly from one part to the next.
    var x = (left / step).toInt() * step - size.height
    while (x < right) {
        drawLine(ink, Offset(x, size.height), Offset(x + size.height, 0f), 1.2.dp.toPx())
        x += step
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend() = FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val colors = MaterialTheme.colorScheme
    val on = AppTheme.signals.good
    val away = colors.surfaceContainerHighest
    val paper = colors.surfaceContainer
    @Composable
    fun Entry(text: String, draw: DrawScope.() -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(width = 18.dp, height = 12.dp)) { clipPath(Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(3.dp.toPx()))) }) { draw() } }
        Text(text, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
    Entry("At home") { drawRect(on) }
    Entry("Away") { drawRect(away) }
    Entry("Not watched") { hatch(0f, size.width, paper, colors.outline.copy(alpha = 0.55f)) }
}
