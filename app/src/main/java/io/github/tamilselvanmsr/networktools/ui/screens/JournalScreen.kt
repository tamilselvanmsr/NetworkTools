package io.github.tamilselvanmsr.networktools.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.control.Journal
import io.github.tamilselvanmsr.networktools.core.control.JournalLine
import io.github.tamilselvanmsr.networktools.core.control.Note
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Hairline
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.clock
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Note.tint: Tint
    get() = when (this) {
        Note.ORDER -> Tint.VIOLET
        Note.SENT -> Tint.BLUE
        Note.HEARD -> Tint.GREEN
        Note.STEP -> Tint.SLATE
        Note.FAILED -> Tint.RED
    }

/** The whole journal, the oldest first. It may grow by hundreds of lines a second, which nobody could read anyway, so it is looked at a few times a second. */
@Composable
private fun rememberLines(): List<JournalLine>? {
    val owner = LocalLifecycleOwner.current
    val lines by produceState<List<JournalLine>?>(null, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            Journal.version.collect {
                value = Journal.all()
                delay(300)
            }
        }
    }
    return lines
}

/** One line: when, whom it is about, what it went over, and exactly what it was. */
@Composable
private fun LogRow(line: JournalLine, isOpen: Boolean, showsDevice: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val mono = AppTheme.mono.copy(fontSize = 11.sp, lineHeight = 15.sp)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = if (isOpen) "Close" else "Show everything", onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(line.kind.sign, Modifier.width(12.dp).semantics { contentDescription = line.kind.label }, style = mono.copy(fontSize = 13.sp), color = line.kind.tint.picture)
            Text(clock(line.time, exact = true), style = mono, color = quiet)
            Text(listOf(if (showsDevice) line.device.ifEmpty { line.place } else "", line.path).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.weight(1f), style = mono, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(line.title, Modifier.padding(start = 20.dp), style = MaterialTheme.typography.bodyMedium, color = if (line.kind == Note.FAILED) MaterialTheme.colorScheme.error else Color.Unspecified, maxLines = if (isOpen) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
        if (isOpen) {
            SelectionContainer(Modifier.padding(start = 20.dp)) { Text(listOf(if (line.place.isEmpty()) "" else "Address ${line.place}", line.detail).filter { it.isNotEmpty() }.joinToString("\n"), style = mono) }
            TextButton(onClick = { context.copyText("log line", line.write(clock(line.time, exact = true))) }, Modifier.padding(start = 8.dp), contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Copy") }
        } else if (line.detail.isNotEmpty()) Text(line.detail, Modifier.padding(start = 20.dp), style = mono, color = quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The latest of what the app and the devices have said to each other, for the bottom of a page. It can be paused and sifted right here.
 * Regular questions are left out.
 *
 * @param places the addresses of one device, or null for all
 */
@Composable
fun JournalPanel(open: Open, places: Set<String>? = null) {
    val all = rememberLines().orEmpty()
    val isOn by Journal.writing.collectAsState()
    var sieve by rememberSaveable { mutableStateOf(Sieve.ALL) }
    var opened by rememberSaveable { mutableStateOf(0L) }
    val lines = remember(all, places) { all.asReversed().filter { !it.isRoutine && (places == null || it.place in places) } }
    val tally = remember(lines) { panelSieves.associateWith { which -> lines.count { it.kind in which.kinds } } }
    val latest = remember(lines, sieve) { lines.asSequence().filter { it.kind in sieve.kinds }.take(if (places == null) 6 else 10).toList() }
    Panel(padding = PaddingValues(top = 12.dp)) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.Terminal, active = isOn && lines.isNotEmpty())
            Column(Modifier.weight(1f)) {
                Text(Tool.LOG.title, style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(if (isOn) AppTheme.signals.good else MaterialTheme.colorScheme.outline, CircleShape))
                    Text(if (!isOn) "Paused" else if (places == null) "Live, every signal both ways" else "Live, every signal to and from it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = { Journal.isOn = !isOn }) { Icon(if (isOn) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (isOn) "Pause the log" else "Go on with the log", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (lines.isEmpty()) Text(if (isOn) "Nothing yet. Scan, connect or press a button, and it appears here." else "Nothing is written down until you go on.", Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            Choices(panelSieves, sieve, { sieve = it }, Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) { "${if (it == Sieve.ALL) "All" else it.label} · ${tally[it]}" }
            if (latest.isEmpty()) Text(if (sieve == Sieve.FAILED) "Nothing has failed." else "Nothing of this kind yet.", Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (line in latest) {
                Hairline()
                LogRow(line, opened == line.number, places == null) { opened = if (opened == line.number) 0 else line.number }
            }
        }
        Hairline()
        Row(Modifier.fillMaxWidth().clickable { open(Tool.LOG, places?.firstOrNull().orEmpty()) }.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Search and share the whole log", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
    }
}

/** Which lines somebody wants to see. */
private enum class Sieve(val label: String, val kinds: Set<Note>) {
    ALL("Everything", Note.entries.toSet()), ORDERS("Orders", setOf(Note.ORDER)), SENT("Sent", setOf(Note.SENT)), HEARD("Received", setOf(Note.HEARD)), STEPS("Connecting and pairing", setOf(Note.STEP, Note.FAILED)), FAILED("Failures", setOf(Note.FAILED))
}

/** Those that fit into [JournalPanel]. Failures come early, so that the edge never hides them. */
private val panelSieves = listOf(Sieve.ALL, Sieve.FAILED, Sieve.SENT, Sieve.HEARD)

/** Everything that has gone back and forth, to search and to pass on. @param argument the address of the device to start with, or "" */
@Composable
fun JournalScreen(argument: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val all = rememberLines()
    var place by rememberSaveable { mutableStateOf(argument) }
    var sieve by rememberSaveable { mutableStateOf(Sieve.ALL) }
    var wanted by rememberSaveable { mutableStateOf("") }
    var showsRoutine by rememberSaveable { mutableStateOf(false) }
    val isOn by Journal.writing.collectAsState()
    var opened by rememberSaveable { mutableStateOf(0L) }
    val devices = remember(all, place) { listOf("") + (all.orEmpty().asReversed().map { it.place }.filter { it.isNotEmpty() } + place).filter { it.isNotEmpty() }.distinct().take(20) }
    val names = remember(all) { all.orEmpty().associate { it.place to it.device.ifEmpty { it.place } } }
    val shown = remember(all, place, sieve, wanted, showsRoutine) {
        val word = wanted.trim()
        all.orEmpty().asReversed().filter { line ->
            line.kind in sieve.kinds && (showsRoutine || !line.isRoutine) && (place.isEmpty() || line.place == place) &&
                (word.isEmpty() || line.title.contains(word, ignoreCase = true) || line.detail.contains(word, ignoreCase = true) || line.path.contains(word, ignoreCase = true) || line.who.contains(word, ignoreCase = true))
        }
    }
    ToolScreen(Tool.LOG.title, onBack, actions = {
        IconButton(onClick = { Journal.isOn = !isOn }) { Icon(if (isOn) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (isOn) "Pause the log" else "Go on with the log") }
        IconButton(onClick = {
            scope.launch(Problems.handler) {
                val storage = (context.applicationContext as NetworkToolsApp).services.remotes.storage
                runCatching {
                    val name = "developer-log.txt"
                    val file = withContext(Dispatchers.IO) { storage.temporary(name).apply { writeText(shown.asReversed().joinToString("\n") { it.write(clock(it.time, exact = true)) } + "\n") } }
                    context.startActivity(storage.share(storage.shareable(file), name))
                }.onFailure { Toast.makeText(context, it.friendly(), Toast.LENGTH_SHORT).show() }
            }
        }, enabled = shown.isNotEmpty()) { Icon(Icons.Rounded.Share, contentDescription = "Share as a file") }
        IconButton(onClick = Journal::clear, enabled = !all.isNullOrEmpty()) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear the log") }
    }) {
        item(key = "search") {
            OutlinedTextField(
                wanted, { wanted = it }, Modifier.fillMaxWidth(), placeholder = { Text("Code, port, address or word") }, leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) }, singleLine = true, shape = MaterialTheme.shapes.medium,
                trailingIcon = if (wanted.isEmpty()) null else ({ IconButton(onClick = { wanted = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear the search") } }),
            )
        }
        if (devices.size > 2 || place.isNotEmpty()) item(key = "devices") { Choices(devices, place, { place = it }) { if (it.isEmpty()) "All devices" else names[it] ?: it } }
        item(key = "sieve") { Choices(Sieve.entries, sieve, { sieve = it }) { it.label } }
        item(key = "routine") {
            Panel(Modifier.clip(MaterialTheme.shapes.large), PaddingValues(horizontal = 16.dp, vertical = 4.dp)) { Toggle("Signs of life too", "Regular questions and pointer movements, of which there are many", showsRoutine) { showsRoutine = it } }
        }
        if (!isOn) item(key = "paused") { Notice("The log is paused. Nothing new is written down.", action = "Go on") { Journal.isOn = true } }
        if (all != null && shown.isEmpty()) item(key = "empty") { EmptyState(Icons.Rounded.Terminal, if (all.isEmpty()) "Nothing yet" else "Nothing like that", if (all.isEmpty()) "Scan, connect to a device or press one of its buttons. Everything that goes over the line appears here." else "Another device, another kind or another word may show more.") }
        else if (shown.isNotEmpty()) item(key = "count") { Text("${count(shown.size, "line")}, the newest first. → was sent, ← was received, ● is what was asked for, · is a step. Touch a line for all of it.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        itemsIndexed(shown, key = { _, line -> line.number }) { index, line -> ListRow(index == 0, index == shown.lastIndex, isDense = true) {
                if (index > 0) Hairline()
                LogRow(line, opened == line.number, place.isEmpty()) { opened = if (opened == line.number) 0 else line.number }
            }
        }
        item(key = "note") { Text("Passwords, keys and typed text are never written down. The log is only kept in memory: it ends with the app, and holds the last 2,000 lines.", Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
