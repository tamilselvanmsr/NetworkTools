package io.github.tamilselvanmsr.networktools.ui.components

import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tamilselvanmsr.networktools.core.control.Buzz
import io.github.tamilselvanmsr.networktools.core.control.Paint
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A short bump under the finger, as if there were a button. */
fun View.tick(buzz: Buzz = Buzz.KEY) {
    (context.applicationContext as? NetworkToolsApp)?.services?.haptics?.play(buzz)
}

/** [action] with a bump, for the buttons, chips and switches that Android draws. */
@Composable
fun felt(buzz: Buzz = Buzz.KEY, action: () -> Unit): () -> Unit {
    val view = LocalView.current
    return {
        view.tick(buzz)
        action()
    }
}

/**
 * A button that knows how long the finger stays. A finger that begins to scroll does not count. The touch belongs to the button alone, so whatever it
 * lies on, such as a row that opens a page, does not react as well.
 *
 * @param onDown comes right away, [onUp] follows in any case
 */
@Composable
fun Modifier.holdable(label: String, enabled: Boolean = true, onPressed: (Boolean) -> Unit = {}, buzz: Buzz = Buzz.KEY, onDown: () -> Unit, onUp: () -> Unit): Modifier {
    val view = LocalView.current
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    val pressed by rememberUpdatedState(onPressed)
    return pointerInput(enabled, buzz) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            awaitFirstDown().consume()
            pressed(true)
            var isGone = false
            val quick = try {
                withTimeout(45) { waitForUpOrCancellation().also { isGone = it == null } }
            } catch (_: PointerEventTimeoutCancellationException) {
                null
            }
            if (isGone) {
                pressed(false)
                return@awaitEachGesture
            }
            view.tick(buzz)
            down()
            if (quick == null) waitForUpOrCancellation()
            up()
            pressed(false)
        }
    }.semantics {
        role = Role.Button
        if (label.isNotEmpty()) contentDescription = label
        if (!enabled) disabled()
        onClick {
            down()
            up()
            true
        }
    }
}

/** The colours of a button on a remote control. */
@Composable
fun keyColors(isPressed: Boolean, tint: Color? = null): Pair<Color, Color> {
    val rest = tint?.copy(alpha = 0.16f) ?: MaterialTheme.colorScheme.surfaceContainerHigh
    val back by animateColorAsState(if (isPressed) tint?.copy(alpha = 0.45f) ?: MaterialTheme.colorScheme.primaryContainer else rest, label = "key")
    return back to (if (isPressed && tint == null) MaterialTheme.colorScheme.onPrimaryContainer else tint ?: MaterialTheme.colorScheme.onSurface)
}

/** A button of a remote control: a picture or a word on a disc. */
@Composable
fun RemoteKey(
    label: String, onDown: () -> Unit, onUp: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, text: String = "", tint: Color? = null, enabled: Boolean = true, size: Dp = 60.dp, shape: Shape = CircleShape, caption: Boolean = false, buzz: Buzz = Buzz.KEY, /** Has no code yet, but can be touched. */ isFaint: Boolean = false,
) {
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isPressed) 0.92f else 1f, label = "scale")
    val (back, front) = keyColors(isPressed, tint)
    Column(modifier.alpha(if (enabled && !isFaint) 1f else 0.38f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.scale(scale).then(if (shape == CircleShape) Modifier.size(size) else Modifier.fillMaxWidth().height(size)).clip(shape).background(back).holdable(label, enabled, { isPressed = it }, buzz, onDown, onUp), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, contentDescription = null, tint = front, modifier = Modifier.size(size * 0.42f))
            else Text(text.ifEmpty { label }, Modifier.padding(horizontal = 6.dp), style = if (text.length in 1..2) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge, color = front, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (caption) Text(label, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A button with its picture and its name on one tile, for those that few people know by the picture alone. */
@Composable
fun LabelKey(label: String, onDown: () -> Unit, onUp: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, tint: Color? = null) {
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isPressed) 0.94f else 1f, label = "scale")
    val (back, front) = keyColors(isPressed, tint)
    Column(
        modifier.scale(scale).height(64.dp).clip(RoundedCornerShape(16.dp)).background(back).holdable(label, true, { isPressed = it }, onDown = onDown, onUp = onUp).padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = front, modifier = Modifier.size(24.dp))
        Text(label, style = if (icon != null) MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp) else MaterialTheme.typography.labelLarge, color = front, textAlign = TextAlign.Center, maxLines = if (icon != null) 1 else 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The four directions of a ring. */
enum class Way4(val label: String) { UP("Up"), RIGHT("Right"), DOWN("Down"), LEFT("Left") }

/** The ring with an OK in its middle that nearly every remote control has. It is one surface, so that a thumb finds its way without a look. */
@Composable
fun DirectionRing(onDown: (Way4?) -> Unit, onUp: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, /** Those without a code. Null stands for the OK. */ faint: Set<Way4?> = emptySet()) {
    val view = LocalView.current
    var isPressed by remember { mutableStateOf(false) }
    var part by remember { mutableStateOf<Way4?>(null) }
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    val ring = MaterialTheme.colorScheme.surfaceContainerHigh
    val lit = MaterialTheme.colorScheme.primaryContainer
    val gap = MaterialTheme.colorScheme.surfaceContainer
    val icons = listOf(Icons.Rounded.KeyboardArrowUp, Icons.AutoMirrored.Rounded.KeyboardArrowRight, Icons.Rounded.KeyboardArrowDown, Icons.AutoMirrored.Rounded.KeyboardArrowLeft)
    val middle by animateColorAsState(if (isPressed && part == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer, label = "ok")
    Box(
        modifier.aspectRatio(1f).alpha(if (enabled) 1f else 0.38f).pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val touch = awaitFirstDown()
                val (x, y) = touch.position.x - size.width / 2f to touch.position.y - size.height / 2f
                val far = hypot(x, y) / (min(size.width, size.height) / 2f)
                if (far > 1.05f) return@awaitEachGesture
                part = if (far < INNER) null else if (abs(x) > abs(y)) (if (x > 0) Way4.RIGHT else Way4.LEFT) else if (y > 0) Way4.DOWN else Way4.UP
                touch.consume()
                isPressed = true
                view.tick()
                down(part)
                do {
                    val event = awaitPointerEvent()
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
                up()
                isPressed = false
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(ring)
            if (isPressed) part?.let { drawArc(lit, it.ordinal * 90f - 135f, 90f, useCenter = true) }
            // Fine lines set the four parts apart.
            val radius = size.minDimension / 2
            for (corner in 0..3) (PI / 4 + corner * PI / 2).let { angle -> drawLine(gap, center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * (radius * INNER), center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius, 3.dp.toPx()) }
            drawCircle(gap, radius * (INNER + 0.035f))
            drawCircle(middle, radius * INNER)
        }
        icons.forEachIndexed { index, icon ->
            val way = Way4.entries[index]
            val spot = when (way) {
                Way4.UP -> Alignment.TopCenter
                Way4.RIGHT -> Alignment.CenterEnd
                Way4.DOWN -> Alignment.BottomCenter
                Way4.LEFT -> Alignment.CenterStart
            }
            Box(Modifier.align(spot).padding(8.dp).size(48.dp).semantics {
                role = Role.Button
                contentDescription = way.label
                onClick {
                    down(way)
                    up()
                    true
                }
            }, contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, tint = if (isPressed && part == way) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface.copy(alpha = if (way in faint) 0.3f else 1f), modifier = Modifier.size(34.dp)) }
        }
        Text(
            "OK", Modifier.semantics {
                role = Role.Button
                onClick {
                    down(null)
                    up()
                    true
                }
            },
            style = MaterialTheme.typography.titleLarge, color = if (isPressed && part == null) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = if (null in faint) 0.3f else 1f),
        )
    }
}

private const val INNER = 0.42f

/** Two buttons on one long key, for more and less of something. */
@Composable
fun Rocker(label: String, more: ImageVector, less: ImageVector, moreLabel: String, lessLabel: String, onDown: (isMore: Boolean) -> Unit, onUp: () -> Unit, modifier: Modifier = Modifier, value: String = "", enabled: Boolean = true, /** The height comes from the [modifier], if it is to differ. */ width: Dp = 76.dp, isMoreFaint: Boolean = false, isLessFaint: Boolean = false) {
    val isUsual = width == 76.dp
    Column(modifier.width(width).clip(RoundedCornerShape(width / 2)).background(MaterialTheme.colorScheme.surfaceContainerHigh).alpha(if (enabled) 1f else 0.38f), horizontalAlignment = Alignment.CenterHorizontally) {
        @Composable
        fun Half(isMore: Boolean, share: Modifier) {
            var isPressed by remember { mutableStateOf(false) }
            val (back, front) = keyColors(isPressed)
            Box(Modifier.fillMaxWidth().then(share).background(if (isPressed) back else Color.Transparent).holdable(if (isMore) moreLabel else lessLabel, enabled, { isPressed = it }, onDown = { onDown(isMore) }, onUp = onUp), contentAlignment = Alignment.Center) {
                Icon(if (isMore) more else less, contentDescription = null, tint = front.copy(alpha = if (if (isMore) isMoreFaint else isLessFaint) 0.3f else 1f), modifier = Modifier.size(26.dp))
            }
        }
        val share = if (isUsual) Modifier.height(62.dp) else Modifier.weight(1f)
        Half(true, share)
        Text(value.ifEmpty { label }, style = if (value.isEmpty() || value.length > 3) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Half(false, share)
    }
}

/**
 * A slider as broad as a thumb, with its name and value on it.
 *
 * @param value from 0 to 1
 * @param track what lies under the handle, such as a run of colours. Null fills the part up to the value
 */
@Composable
fun BroadSlider(label: String, value: Float, text: String, onChange: (Float) -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, track: List<Color>? = null, fill: Color = MaterialTheme.colorScheme.primary, steps: Int = 100, enabled: Boolean = true) {
    val view = LocalView.current
    var own by remember { mutableStateOf<Float?>(null) }
    val shown = (own ?: value).coerceIn(0f, 1f)
    val change by rememberUpdatedState(onChange)
    val back = MaterialTheme.colorScheme.surfaceContainerHigh
    val onFill = if (fill.luminance() > 0.45f) Color(0xFF14181F) else Color.White
    Box(
        modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(20.dp)).alpha(if (enabled) 1f else 0.38f).pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                var last = -1f
                var isMine = false
                fun follow(x: Float) {
                    val next = ((x / size.width).coerceIn(0f, 1f) * steps).roundToInt() / steps.toFloat()
                    own = next
                    if (next == last) return
                    if (last >= 0) Buzz.between(last, next)?.let(view::tick)
                    last = next
                    change(next)
                }
                // A movement up or down belongs to the page.
                val start = down.position
                while (true) {
                    val event = awaitPointerEvent()
                    val touch = event.changes.firstOrNull { it.id == down.id } ?: break
                    val moved = touch.position - start
                    if (!isMine && touch.isConsumed) break
                    if (!isMine && abs(moved.x) > viewConfiguration.touchSlop && abs(moved.x) > abs(moved.y)) {
                        isMine = true
                        view.tick()
                    }
                    if (isMine) {
                        touch.consume()
                        follow(touch.position.x)
                    }
                    if (!touch.pressed) {
                        if (!isMine && hypot(moved.x, moved.y) < viewConfiguration.touchSlop) {
                            view.tick()
                            follow(touch.position.x)
                        }
                        break
                    }
                }
                own = null
            }
        }.semantics {
            contentDescription = label
            stateDescription = text
            progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f, steps - 1)
            setProgress { target ->
                change(target.coerceIn(0f, 1f))
                true
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (track == null) {
                drawRect(back)
                drawRect(fill, size = Size(size.width * shown, size.height))
            } else {
                drawRect(Brush.horizontalGradient(track))
                val x = (size.width - 14.dp.toPx()) * shown + 7.dp.toPx()
                drawRoundRect(Color.White, Offset(x - 5.dp.toPx(), 7.dp.toPx()), Size(10.dp.toPx(), size.height - 14.dp.toPx()), CornerRadius(5.dp.toPx()))
                drawRoundRect(Color(0x55000000), Offset(x - 5.dp.toPx(), 7.dp.toPx()), Size(10.dp.toPx(), size.height - 14.dp.toPx()), CornerRadius(5.dp.toPx()), Stroke(1.dp.toPx()))
            }
        }
        @Composable
        fun Words(color: Color) = Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = color)
            Text(text, style = MaterialTheme.typography.titleMedium, color = color)
        }
        if (track != null) Words(Color(0xFF14181F)) else {
            Words(MaterialTheme.colorScheme.onSurface)
            // The same words again in the colour that fits the filled part, and only as far as that goes.
            Box(Modifier.fillMaxSize().clip(LeftPart(shown))) { Words(onFill) }
        }
    }
}

private class LeftPart(private val share: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) = androidx.compose.ui.graphics.Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, size.width * share, size.height))
}

/** All hues around, pale in the middle. */
@Composable
fun ColorWheel(rgb: Int?, onChange: (Int) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val view = LocalView.current
    val change by rememberUpdatedState(onChange)
    var own by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    val shown = own ?: rgb?.let { Paint.hsv(it).let { (hue, saturation) -> hue to saturation } }
    Canvas(
        modifier.aspectRatio(1f).alpha(if (enabled) 1f else 0.38f).pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                val radius = min(size.width, size.height) / 2f
                fun follow(at: Offset) {
                    val (x, y) = at.x - size.width / 2f to at.y - size.height / 2f
                    val before = own
                    val next = ((atan2(y, x) * 180 / PI.toFloat() + 360) % 360) to (hypot(x, y) / (radius * 0.94f)).coerceIn(0f, 1f)
                    own = next
                    // The hues have twelve notches, as the hours of a clock.
                    if (before != null && (before.first / 30).toInt() != (next.first / 30).toInt()) view.tick(Buzz.NOTCH)
                    change(Paint.rgb(next.first, next.second))
                }
                if (hypot(down.position.x - size.width / 2f, down.position.y - size.height / 2f) > radius) return@awaitEachGesture
                down.consume()
                view.tick()
                follow(down.position)
                while (true) {
                    val touch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    touch.consume()
                    if (!touch.pressed) break
                    follow(touch.position)
                }
                own = null
            }
        }.semantics {
            contentDescription = "Colour wheel"
            stateDescription = shown?.let { "Hue ${it.first.roundToInt()} degrees, ${(it.second * 100).roundToInt()} percent strong" } ?: "White"
        },
    ) {
        val radius = size.minDimension / 2
        drawCircle(Brush.sweepGradient((0..12).map { Color(0xFF000000.toInt() or Paint.rgb(it * 30f % 360, 1f)) }), radius)
        drawCircle(Brush.radialGradient(0f to Color.White, 0.12f to Color.White, 1f to Color.Transparent, center = center, radius = radius), radius)
        shown?.let { (hue, saturation) ->
            val angle = hue * PI.toFloat() / 180
            val at = center + Offset(cos(angle), sin(angle)) * (radius * 0.94f * saturation)
            handle(at, Color(0xFF000000.toInt() or Paint.rgb(hue, saturation)), if (own != null) 21.dp.toPx() else 16.dp.toPx())
        }
    }
}

private fun DrawScope.handle(at: Offset, color: Color, radius: Float) {
    drawCircle(Color(0x40000000), radius + 2.dp.toPx(), at + Offset(0f, 1.dp.toPx()))
    drawCircle(Color.White, radius, at)
    drawCircle(color, radius - 4.dp.toPx(), at)
}

/**
 * A dial to turn, open at the bottom, as on a stove or a thermostat.
 *
 * @param colors run along the dial
 * @param content stands in its middle
 */
@Composable
fun ArcDial(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit, modifier: Modifier = Modifier, colors: List<Color> = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary), text: String = "$value", enabled: Boolean = true, hasTicks: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val view = LocalView.current
    val change by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(value)
    var own by remember { mutableStateOf<Int?>(null) }
    val target = (((own ?: value) - range.first).toFloat() / (range.last - range.first).coerceAtLeast(1)).coerceIn(0f, 1f)
    val share by animateFloatAsState(target, label = "dial")
    val back = MaterialTheme.colorScheme.surfaceContainerHighest
    val tickColor = MaterialTheme.colorScheme.outlineVariant
    Box(
        modifier.aspectRatio(1f).alpha(if (enabled) 1f else 0.38f).pointerInput(enabled, range) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                val radius = min(size.width, size.height) / 2f
                fun far(at: Offset) = hypot(at.x - size.width / 2f, at.y - size.height / 2f) / radius
                // The middle belongs to the content, and the corners to nobody.
                if (far(down.position) !in 0.62f..1.12f) return@awaitEachGesture
                fun follow(at: Offset) {
                    val degrees = (atan2(at.y - size.height / 2f, at.x - size.width / 2f) * 180 / PI.toFloat() - START + 720) % 360
                    val part = if (degrees <= SWEEP) degrees / SWEEP else if (degrees < SWEEP + (360 - SWEEP) / 2) 1f else 0f
                    val before = own ?: current
                    val next = range.first + (part * (range.last - range.first)).roundToInt()
                    // Nobody jumps from one end to the other across the gap.
                    if (own != null && abs(next - before) > (range.last - range.first) / 2) return
                    if (next == before && own != null) return
                    own = next
                    view.tick(if (next == range.first || next == range.last) Buzz.STRONG else Buzz.NOTCH)
                    change(next)
                }
                down.consume()
                follow(down.position)
                while (true) {
                    val touch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    touch.consume()
                    if (!touch.pressed) break
                    follow(touch.position)
                }
                own = null
            }
        }.semantics {
            contentDescription = label
            stateDescription = text
            progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat().coerceAtLeast(range.first + 1f), (range.last - range.first - 1).coerceAtLeast(0))
            setProgress {
                change(it.roundToInt().coerceIn(range))
                true
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val width = 22.dp.toPx()
            val inset = width / 2 + 5.dp.toPx()
            val box = Size(size.width - inset * 2, size.height - inset * 2)
            val stroke = Stroke(width, cap = StrokeCap.Round)
            drawArc(back, START, SWEEP, false, Offset(inset, inset), box, style = stroke)
            // The run of colours begins at the lower left, where the dial does.
            val turned = List(colors.size + 1) { index -> if (index < colors.size) index * (SWEEP / 360f) / (colors.size - 1) to colors[index] else 1f to colors.first() }
            if (share > 0.001f) rotated(START - 4) { drawArc(Brush.sweepGradient(*turned.toTypedArray(), center = center), 4f, SWEEP * share, false, Offset(inset, inset), box, style = stroke) }
            val radius = box.width / 2
            if (hasTicks) for (step in 0..range.last - range.first) {
                val angle = (START + SWEEP * step / (range.last - range.first)) * PI.toFloat() / 180
                val from = radius - width / 2 - 7.dp.toPx()
                drawLine(tickColor, center + Offset(cos(angle), sin(angle)) * from, center + Offset(cos(angle), sin(angle)) * (from - 6.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
            }
            val angle = (START + SWEEP * share) * PI.toFloat() / 180
            val at = center + Offset(cos(angle), sin(angle)) * radius
            drawCircle(Color(0x33000000), width / 2 + 4.dp.toPx(), at + Offset(0f, 1.dp.toPx()))
            drawCircle(Color.White, width / 2 + 3.dp.toPx(), at)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}

private const val START = 135f
private const val SWEEP = 270f

private inline fun DrawScope.rotated(degrees: Float, draw: DrawScope.() -> Unit) {
    drawContext.canvas.save()
    drawContext.canvas.translate(center.x, center.y)
    drawContext.canvas.rotate(degrees)
    drawContext.canvas.translate(-center.x, -center.y)
    draw()
    drawContext.canvas.restore()
}

/** Moves the pointer on the other screen. A tap clicks, two fingers scroll. */
@Composable
fun Touchpad(onMove: (Int, Int) -> Unit, onClick: () -> Unit, onScroll: (Int) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable BoxScope.() -> Unit = {}) {
    val view = LocalView.current
    val move by rememberUpdatedState(onMove)
    val click by rememberUpdatedState(onClick)
    val scroll by rememberUpdatedState(onScroll)
    var at by remember { mutableStateOf<Offset?>(null) }
    val glow = MaterialTheme.colorScheme.primary
    val dots = MaterialTheme.colorScheme.outlineVariant
    Box(
        modifier.clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).alpha(if (enabled) 1f else 0.38f).pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                at = down.position
                var way = 0f
                var fingers = 1
                var rest = Offset.Zero
                val start = down.uptimeMillis
                var end = start
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    event.changes.forEach { it.consume() }
                    end = event.changes.first().uptimeMillis
                    if (pressed.isEmpty()) break
                    fingers = maxOf(fingers, pressed.size)
                    val delta = pressed.map { it.position - it.previousPosition }.fold(Offset.Zero, Offset::plus) / pressed.size.toFloat()
                    way += delta.getDistance()
                    at = pressed.first().position
                    // Fast movements go further, as with a mouse.
                    rest += delta * (if (fingers > 1) 0.06f else (0.55f + delta.getDistance() * 0.045f).coerceAtMost(2.6f))
                    val (x, y) = rest.x.toInt() to rest.y.toInt()
                    if (x != 0 || y != 0) {
                        rest -= Offset(x.toFloat(), y.toFloat())
                        if (fingers > 1) { if (y != 0) scroll(-y) } else move(x, y)
                    }
                }
                at = null
                if (way < viewConfiguration.touchSlop && end - start < 350 && fingers == 1) {
                    view.tick()
                    click()
                }
            }
        }.semantics {
            contentDescription = "Touchpad"
            onClick {
                click()
                true
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val step = 26.dp.toPx()
            var y = step / 2
            while (y < size.height) {
                var x = step / 2
                while (x < size.width) {
                    drawCircle(dots.copy(alpha = 0.55f), 1.1.dp.toPx(), Offset(x, y))
                    x += step
                }
                y += step
            }
            at?.let { drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.35f), Color.Transparent), it, 70.dp.toPx()), 70.dp.toPx(), it) }
        }
        content()
    }
}
