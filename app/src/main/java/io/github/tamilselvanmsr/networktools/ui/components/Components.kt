package io.github.tamilselvanmsr.networktools.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Between the parts of a page. [ListRow] counts on it. */
val itemGap = 12.dp

/**
 * Lets people pull a page down to load it again.
 *
 * @param busy keeps the spinner turning. Leave it off for long work that shows its progress elsewhere.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Refreshable(onRefresh: () -> Unit, modifier: Modifier = Modifier, busy: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(pulled, busy) {
        if (!pulled) return@LaunchedEffect
        delay(700)
        if (!busy) pulled = false
    }
    PullToRefreshBox(pulled, {
        pulled = true
        onRefresh()
    }, modifier, contentAlignment = Alignment.TopCenter, content = content)
}

/** The frame of every tool: a title bar with a way back, over one scrolling column. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolScreen(
    title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, state: LazyListState = rememberLazyListState(), onRefresh: (() -> Unit)? = null, refreshing: Boolean = false,
    footer: @Composable () -> Unit = {}, content: LazyListScope.() -> Unit,
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } },
                actions = actions,
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background, scrolledContainerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = footer,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        val frame = Modifier.fillMaxSize().padding(padding).imePadding()
        val list: @Composable BoxScope.() -> Unit = {
            LazyColumn(
                modifier = Modifier.fillMaxSize().widthIn(max = 720.dp),
                state = state,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(itemGap),
                content = content,
            )
        }
        if (onRefresh != null) Refreshable(onRefresh, frame, refreshing, list) else Box(frame, contentAlignment = Alignment.TopCenter, content = list)
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(16.dp), content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(padding), content = content)
    }
}

/**
 * A collection that the app can fetch from the web. Icon, words and button stand below each other and use the whole width, like the other cards.
 *
 * @param isHere whether it is on this phone already
 * @param news what the last look has brought, or ""
 */
@Composable
fun CollectionPanel(title: String, text: String, isHere: Boolean, news: String, button: String, isBusy: Boolean, onClick: () -> Unit) {
    Panel(padding = PaddingValues(14.dp)) {
        IconTile(if (isHere) Icons.Rounded.DownloadDone else Icons.Rounded.CloudDownload, tint = if (isHere) Tint.GREEN else Tint.BLUE)
        Text(title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
        Text(text, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (news.isNotEmpty()) Text(news, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        BusyButton(button, isBusy, Modifier.padding(top = 14.dp), onClick)
    }
}

/** A button across the whole width that turns a wheel while its work goes on. */
@Composable
fun BusyButton(text: String, isBusy: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick, modifier.fillMaxWidth().height(48.dp), enabled = !isBusy, shape = MaterialTheme.shapes.medium) {
        if (isBusy) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(18.dp), strokeWidth = 2.dp)
        Text(text)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: String = "") {
    Row(modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (trailing.isNotEmpty()) Text(trailing, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

fun Context.copyText(label: String, value: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(this, "$label copied", Toast.LENGTH_SHORT).show()
}

fun Context.shareText(subject: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text)
    // Very long texts do not fit through Android's hands.
    runCatching { startActivity(Intent.createChooser(intent, "Share $subject")) }.onFailure { Toast.makeText(this, "This is too long to share", Toast.LENGTH_SHORT).show() }
}

/** The picture of a fact. Facts without one keep the space, so that a panel's labels line up. */
@Composable
fun FactIcon(label: String) {
    val icon = factIcon(label)
    Box(Modifier.size(20.dp)) { if (icon != null) Icon(icon, contentDescription = null, tint = icon.tint.picture, modifier = Modifier.fillMaxSize()) }
}

/** Press and hold copies [value]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.copies(label: String, value: String, onClick: (() -> Unit)? = null): Modifier {
    val context = LocalContext.current
    return fillMaxWidth().clip(RoundedCornerShape(6.dp)).combinedClickable(onClickLabel = if (onClick == null) null else "What it means", onLongClickLabel = "Copy $label", onLongClick = { context.copyText(label.ifEmpty { "Value" }, value) }, onClick = onClick ?: {})
}

/**
 * One fact. Press and hold copies it. Draws nothing when there is no value, so callers can list everything.
 *
 * @param pictured whether the panel's facts have icons
 * @param onClick explains the fact. A line under its name says that there is something to read
 */
@Composable
fun Fact(label: String, value: String?, mono: Boolean = false, pictured: Boolean = true, onClick: (() -> Unit)? = null, content: (@Composable () -> Unit)? = null) {
    if (value.isNullOrBlank()) return
    val line = MaterialTheme.colorScheme.outline
    Row(Modifier.copies(label, value, onClick).padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (pictured) FactIcon(label)
        Text(
            label, Modifier.widthIn(min = 84.dp, max = 124.dp).then(if (onClick == null) Modifier else Modifier.drawBehind { drawLine(line, Offset(0f, size.height), Offset(size.width.coerceAtMost(34.dp.toPx()), size.height), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))) }),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (content != null) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { content() }
        } else {
            Text(if (mono) value.breakable() else value, Modifier.weight(1f), style = if (mono) AppTheme.mono else MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), textAlign = TextAlign.End)
        }
    }
}

/** A titled panel with a list of facts in it. */
@Composable
fun FactPanel(title: String, vararg facts: Triple<String, String?, Boolean>) {
    val known = facts.filter { !it.second.isNullOrBlank() }
    if (known.isEmpty()) return
    val pictured = known.any { factIcon(it.first) != null }
    Section(title) { known.forEach { Fact(it.first, it.second, it.third, pictured) } }
}

@Composable
fun Section(title: String, trailing: String = "", content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(title, trailing = trailing)
        Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), content = content)
    }
}

fun fact(label: String, value: String?, mono: Boolean = false) = Triple(label, value, mono)

@Composable
fun HostField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    recents: List<String> = emptyList(),
    keyboard: KeyboardType = KeyboardType.Uri,
    singleLine: Boolean = true,
    onGo: (() -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    Column(modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            enabled = enabled,
            singleLine = singleLine,
            textStyle = AppTheme.mono.merge(MaterialTheme.typography.bodyLarge.copy(fontFamily = AppTheme.mono.fontFamily)),
            trailingIcon = if (value.isNotEmpty() && enabled) ({ IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, contentDescription = "Clear", Modifier.size(18.dp)) } }) else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = keyboard, imeAction = if (onGo != null) ImeAction.Go else ImeAction.Done),
            keyboardActions = KeyboardActions(onGo = {
                focus.clearFocus()
                onGo?.invoke()
            }),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        )
        val others = recents.filter { it != value }
        if (others.isNotEmpty() && enabled) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                others.take(6).forEach { recent -> AssistChip(onClick = { onChange(recent) }, label = { Text(recent.take(32), style = MaterialTheme.typography.bodySmall) }) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Choices(options: List<T>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, title: String = "", /** Shows all at once, in as many rows as it takes. */ wraps: Boolean = false, label: (T) -> String) {
    if (wraps) {
        Column(modifier) {
            if (title.isNotEmpty()) Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (option in options) FilterChip(selected = option == selected, onClick = { onSelect(option) }, enabled = enabled, label = { Text(label(option)) }) }
        }
        return
    }
    val scroll = rememberScrollState()
    var chosen by remember { mutableStateOf(IntRange.EMPTY) }
    // The current choice may lie beyond the edge.
    LaunchedEffect(chosen, scroll.viewportSize) {
        val shown = scroll.value..scroll.value + scroll.viewportSize
        if (scroll.viewportSize > 0 && !chosen.isEmpty() && (chosen.first !in shown || chosen.last !in shown)) scroll.scrollTo((chosen.first + chosen.last - scroll.viewportSize) / 2)
    }
    Column(modifier) {
        if (title.isNotEmpty()) Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                val spot = if (option == selected) Modifier.onPlaced { chip -> chip.positionInParent().x.roundToInt().let { chosen = it..it + chip.size.width } } else Modifier
                FilterChip(selected = option == selected, onClick = { onSelect(option) }, modifier = spot, enabled = enabled, label = { Text(label(option)) })
            }
        }
    }
}

/** Lets a row go beyond the edge of the screen. */
@Composable
fun Modifier.scrollsSideways(): Modifier = horizontalScroll(rememberScrollState())

/** The parts of a page, of which one is shown at a time. */
@Composable
fun <T> Segments(options: List<T>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, label: (T) -> String) {
    BoxWithConstraints(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        val width = maxWidth
        // A few share the width evenly. More than that take what they need, and may go beyond the edge.
        val isEven = options.size <= 3
        Row((if (isEven) Modifier.fillMaxWidth() else Modifier.scrollsSideways().widthIn(min = width)).padding(4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            options.forEach { option ->
                val active = option == selected
                Box(
                    (if (isEven) Modifier.weight(1f) else Modifier).clip(MaterialTheme.shapes.small).background(if (active) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent).selectable(active, role = Role.Tab) { onSelect(option) }.padding(horizontal = if (isEven) 4.dp else 10.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label(option), style = MaterialTheme.typography.labelLarge, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
            }
        }
    }
}

@Composable
fun Toggle(title: String, summary: String, checked: Boolean, enabled: Boolean = true, /** Stands in front, and is filled while it is on. */ icon: ImageVector? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (icon == null) 16.dp else 12.dp),
    ) {
        if (icon != null) IconTile(icon, active = checked)
        Column(Modifier.weight(1f)) {
            Text(title, style = if (icon == null) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleSmall)
            if (summary.isNotEmpty()) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun RunButton(running: Boolean, start: String, onStart: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val focus = LocalFocusManager.current
    Button(
        onClick = {
            focus.clearFocus()
            if (running) onStop() else onStart()
        },
        enabled = running || enabled,
        modifier = modifier.fillMaxWidth().height(50.dp),
        shape = MaterialTheme.shapes.medium,
        colors = if (running) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface) else ButtonDefaults.buttonColors(),
    ) {
        Icon(if (running) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, contentDescription = null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (running) "Stop" else start)
    }
}

@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, unit: String = "", style: TextStyle = MaterialTheme.typography.headlineSmall) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Row {
            Text(value, Modifier.alignByBaseline(), style = style, maxLines = 1)
            if (unit.isNotEmpty()) Text(" $unit", Modifier.alignByBaseline(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
fun StatRow(vararg stats: Triple<String, String, String>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        stats.forEach { Stat(it.first, it.second, Modifier.weight(1f), it.third, MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")) }
    }
}

enum class Tone { NEUTRAL, INFO, GOOD, WARNING, CRITICAL }

@Composable
fun Tone.color(): Color = when (this) {
    Tone.NEUTRAL -> AppTheme.signals.muted
    Tone.INFO -> AppTheme.signals.series1
    Tone.GOOD -> AppTheme.signals.good
    Tone.WARNING -> AppTheme.signals.warning
    Tone.CRITICAL -> AppTheme.signals.critical
}

/** A small label with a coloured dot. The words carry the meaning; the colour only helps to find it. */
@Composable
fun Tag(text: String, tone: Tone = Tone.NEUTRAL, modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (tone != Tone.NEUTRAL) {
            Box(Modifier.size(7.dp).background(tone.color(), CircleShape))
            Spacer(Modifier.width(5.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
fun Notice(text: String, tone: Tone = Tone.INFO, modifier: Modifier = Modifier, action: String = "", onAction: () -> Unit = {}) {
    val icon = when (tone) {
        Tone.GOOD -> Icons.Rounded.CheckCircle
        Tone.WARNING -> Icons.Rounded.Warning
        Tone.CRITICAL -> Icons.Rounded.Error
        else -> Icons.Rounded.Info
    }
    Panel(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, contentDescription = null, tint = tone.color(), modifier = Modifier.size(20.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
                if (action.isNotEmpty()) Button(onClick = onAction, shape = MaterialTheme.shapes.medium) { Text(action) }
            }
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IconTile(icon, Modifier.padding(bottom = 4.dp), size = 56.dp)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/**
 * A picture on a tile of its own colour.
 *
 * @param active fills the tile, for the one that is in use or marked
 * @param dimmed takes the colour away, for what is not there at the moment
 */
@Composable
fun IconTile(icon: ImageVector, modifier: Modifier = Modifier, active: Boolean = false, size: Dp = 40.dp, dimmed: Boolean = false, tint: Tint = icon.tint) {
    val paper = if (dimmed) MaterialTheme.colorScheme.surfaceContainerHigh else if (active) tint.picture else tint.background
    val ink = if (dimmed) MaterialTheme.colorScheme.outline else if (active) tint.onPicture else tint.picture
    Box(modifier.size(size).background(paper, RoundedCornerShape(size * 0.27f)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(size * 0.55f))
    }
}

/** Four bars, like the status bar's. [level] is 0 to 4. */
@Composable
fun SignalBars(level: Int, description: String, modifier: Modifier = Modifier) {
    val on = if (level <= 1) AppTheme.signals.critical else if (level == 2) AppTheme.signals.warning else AppTheme.signals.good
    val off = MaterialTheme.colorScheme.outlineVariant
    Row(modifier.semantics { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        for (bar in 1..4) Box(Modifier.width(4.dp).height((4 + bar * 3).dp).background(if (bar <= level) on else off, RoundedCornerShape(1.5.dp)))
    }
}

fun wifiLevel(rssi: Int): Int = when {
    rssi >= -55 -> 4
    rssi >= -67 -> 3
    rssi >= -77 -> 2
    rssi >= -88 -> 1
    else -> 0
}

/** Share of a whole as a slim bar. */
@Composable
fun Meter(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(color.copy(alpha = 0.18f))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(color))
    }
}

@Composable
fun Hairline() = HorizontalDivider(thickness = 1.dp, color = AppTheme.signals.hairline)

/** A row reports itself shorter by the gap that [ToolScreen] adds below it, so the next row touches it. */
private fun Modifier.joinedToNext() = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    // Something that has just appeared may still be flat.
    layout(placeable.width, (placeable.height - itemGap.roundToPx()).coerceAtLeast(0)) { placeable.place(0, 0) }
}

/**
 * Rows of a list, joined into one panel, so long lists stay lazy. Only for direct items of a [ToolScreen] or of another column with [itemGap] between its items.
 *
 * @param isDense leaves out the lines between the rows and the room for a finger
 */
@Composable
fun ListRow(first: Boolean, last: Boolean, modifier: Modifier = Modifier, isDense: Boolean = false, content: @Composable () -> Unit) {
    val radius = 16.dp
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = if (first) radius else 0.dp, topEnd = if (first) radius else 0.dp, bottomStart = if (last) radius else 0.dp, bottomEnd = if (last) radius else 0.dp),
        modifier = (if (last) modifier else modifier.joinedToNext()).fillMaxWidth().heightIn(min = if (isDense) 0.dp else 44.dp),
    ) {
        Column {
            content()
            if (!last && !isDense) Box(Modifier.padding(start = 16.dp)) { Hairline() }
        }
    }
}
