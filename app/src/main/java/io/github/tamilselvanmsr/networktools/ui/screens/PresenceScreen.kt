package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.lan.Passage
import io.github.tamilselvanmsr.networktools.core.lan.PresenceBook
import io.github.tamilselvanmsr.networktools.core.lan.Resident
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.HomePace
import io.github.tamilselvanmsr.networktools.platform.HomeService
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.BusyButton
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Hairline
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Segments
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.ago
import io.github.tamilselvanmsr.networktools.ui.components.clock
import io.github.tamilselvanmsr.networktools.ui.components.rememberNotifications
import io.github.tamilselvanmsr.networktools.ui.components.shortly
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PresenceModel(application: Application) : ToolModel(application) {
    val home = services.home
    private val scenes = services.scenes

    /** Why it did not begin, or "". */
    var problem by mutableStateOf("")
        private set
    var isBusy by mutableStateOf(false)
        private set

    /** What the network is known by that the phone is on now, with its name. */
    var here by mutableStateOf<Pair<String, String>?>(null)
        private set

    fun look() {
        viewModelScope.launch(Problems.handler) { here = scenes.here() }
    }

    /** Makes the network that the phone is on now the home. */
    fun begin() {
        if (isBusy) return
        isBusy = true
        problem = ""
        viewModelScope.launch(Problems.handler) {
            try {
                val now = scenes.here()
                here = now
                if (now == null) problem = "Join your home Wi-Fi first." else home.begin(now.first, now.second)
            } finally {
                isBusy = false
            }
        }
    }

    fun turn(on: Boolean) {
        val book = home.book.value
        if (!on) home.end() else if (book.home.isEmpty()) begin() else home.begin(book.home, book.homeName)
    }
}

/** Who is on the home network, and who came and left when. */
@Composable
fun PresenceScreen(onBack: () -> Unit, open: Open, model: PresenceModel = viewModel()) {
    val book by model.home.book.collectAsState()
    val isOn by model.home.wants.collectAsState()
    val tells by model.home.tells.collectAsState()
    val pace by model.home.pace.collectAsState()
    val context = LocalContext.current
    var isHidden by remember { mutableStateOf(true) }
    val notifications = rememberNotifications()
    LifecycleResumeEffect(Unit) {
        model.look()
        isHidden = HomeService.isHidden(context)
        onPauseOrDispose { }
    }
    // The times go on although nothing happens.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    var chosen by rememberSaveable { mutableStateOf("") }
    var showsAll by rememberSaveable { mutableStateOf(false) }
    ToolScreen(Tool.PRESENCE.title, onBack) {
        if (book.home.isEmpty()) {
            item(key = "empty") { EmptyState(Icons.Rounded.Home, "Who's home?", "The app watches which devices are on your home Wi-Fi. It tells you as soon as it notices that one connects or loses the connection, and keeps a timeline of the last 30 days.") }
            item(key = "begin") {
                BusyButton("This Wi-Fi is my home", model.isBusy) {
                    if (!notifications.isAllowed) notifications.ask()
                    model.begin()
                }
            }
            if (model.problem.isNotEmpty()) item(key = "problem") { Notice(model.problem, Tone.WARNING) }
            item(key = "fair") { Fairness() }
            return@ToolScreen
        }
        val here = book.residents.filter { it.isHere }
        item(key = "head") {
            Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                Toggle("Watch “${book.homeName}”", if (!isOn) "Paused. Nothing is written down" else if (book.lookedAt == 0L) "The first look is on its way" else "${here.size} of ${book.residents.size} are here, looked ${ago(book.lookedAt, now)}", isOn, icon = Icons.Rounded.Home) { model.turn(it) }
                Hairline()
                Toggle("Tell me about everybody", "Sound and vibration when a device connects or loses the connection", tells, enabled = isOn, icon = Icons.Rounded.Notifications) { on ->
                    if (on && !notifications.isAllowed) notifications.ask()
                    model.home.tell(on)
                }
            }
        }
        if (isOn && tells && !notifications.isAllowed) item(key = "silent") { Notice("Notifications are off for this app, so it cannot tell you about anybody.", Tone.WARNING, action = "Turn them on") { notifications.ask() } }
        if (isOn) item(key = "pace") {
            Panel(padding = PaddingValues(12.dp)) {
                Segments(HomePace.entries, pace, model.home::choose) { it.label }
                Text(
                    if (pace == HomePace.INSTANT) "You hear of somebody who connects within a second or two, and of somebody who leaves after about ten. This keeps the phone awake while it is at home, which takes noticeably more battery." else "Spares the battery. Android may stretch the pause while the phone sleeps.",
                    Modifier.padding(horizontal = 4.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (pace == HomePace.INSTANT && !isHidden) {
                    Text("Android wants a quiet line in the notification panel for this. You can hide it, and the watch goes on.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { runCatching { context.startActivity(HomeService.settings(context)) } }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Hide it: turn off “Instant watch”") }
                }
            }
        }
        val place = model.here
        if (isOn && place != null && place.first != book.home) item(key = "elsewhere") { Notice("This phone is on “${place.second}” now, not at home. From here, it cannot see who is there.", action = "Make this my home") { model.begin() } }
        val (people, things) = book.residents.sortedWith(compareByDescending<Resident> { it.isHere }.thenBy { it.title.lowercase() }).partition { it.isPerson }
        fun list(title: String, all: List<Resident>) {
            if (all.isEmpty()) return
            item(key = title) { SectionTitle(title, trailing = "${all.count { it.isHere }} of ${all.size} here") }
            itemsIndexed(all, key = uniqueKeys(all) { "$title ${it.key}" }) { index, one -> ListRow(index == 0, index == all.lastIndex) { ResidentRow(one, book, now) { chosen = one.key } } }
        }
        list("People", people)
        list(if (people.isEmpty()) "Devices" else "Other devices", things)
        if (people.isEmpty() && things.isNotEmpty()) item(key = "people") { Text("Touch a phone and turn on “Belongs to somebody” to see it at the top, with the name of the person.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (book.passages.isNotEmpty()) {
            item(key = "history") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Who came and left", Modifier.weight(1f))
                    TextButton(onClick = model.home::clear, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Clear") }
                }
            }
            val shown = if (showsAll) book.passages.take(200) else book.passages.take(12)
            itemsIndexed(shown, key = uniqueKeys(shown) { "${it.key} ${it.time} ${it.isHere}" }) { index, passage -> ListRow(index == 0, index == shown.lastIndex) { PassageRow(passage) } }
            if (!showsAll && book.passages.size > shown.size) item(key = "more") { TextButton(onClick = { showsAll = true }) { Text("Show more") } }
        }
        item(key = "fair") { Fairness() }
        item(key = "forget") { TextButton(onClick = model.home::reset) { Text("Forget this home and everything about it", color = MaterialTheme.colorScheme.error) } }
    }
    book.find(chosen)?.let { one -> ResidentSheet(one, model, open) { chosen = "" } }
}

@Composable
private fun Fairness() = Text(
    "A sleeping phone may seem to be gone for a while. The app learns which ones do that, and then waits longer for them. While this phone is away itself, it sees nobody at home. Everything stays on this phone. Tell the people you live with that you use it.",
    Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** Since when somebody is here or away, in words. */
fun sinceText(one: Resident): String = when {
    one.isHere && one.missed > 0 && one.since == 0L -> "Here, but silent since ${shortly(one.seen)}"
    one.isHere -> if (one.since == 0L) "Here" else "Here since ${shortly(one.since)}"
    one.since > 0 -> "Away since ${shortly(one.since)}"
    else -> "Away"
}

@Composable
fun ResidentRow(one: Resident, book: PresenceBook, now: Long, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(if (one.isPerson) Icons.Rounded.Person else Icons.Rounded.Devices, active = one.isHere && one.isPerson, dimmed = !one.isHere)
            Column(Modifier.weight(1f)) {
                Text(one.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sinceText(one), style = MaterialTheme.typography.bodySmall, color = if (one.isHere) AppTheme.signals.good else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!one.tells) Icon(Icons.Rounded.NotificationsOff, contentDescription = "No notifications", tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(18.dp))
        }
        if (one.isPerson) DayBar(book.spans(one.key, now - DAY, now), now - DAY, now, Modifier.padding(start = 52.dp, top = 8.dp))
    }
}

private const val DAY = 86_400_000L

/** The last 24 hours as a bar that is filled for the time at home, with the hours below it. */
@Composable
fun DayBar(spans: List<LongRange>, from: Long, until: Long, modifier: Modifier = Modifier) {
    val on = AppTheme.signals.good
    val off = MaterialTheme.colorScheme.surfaceContainerHighest
    val total = (until - from).toFloat()
    Column(modifier.fillMaxWidth().semantics { contentDescription = "At home in the last 24 hours: " + spans.joinToString { "${clock(it.first)} to ${clock(it.last)}" }.ifEmpty { "not at all" } }) {
        Canvas(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape)) {
            drawRect(off)
            for (span in spans) drawRect(on, Offset((span.first - from) / total * size.width, 0f), Size(((span.last - span.first) / total * size.width).coerceAtLeast(2.dp.toPx()), size.height))
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            for (time in listOf(from, (from + until) / 2, until)) Text(if (time == until) "Now" else clock(time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PassageRow(passage: Passage) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (passage.isHere) Icons.AutoMirrored.Rounded.Login else Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = if (passage.isHere) AppTheme.signals.good else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(passage.title + if (passage.isHere) " connected" else " lost the connection", style = MaterialTheme.typography.bodyMedium)
            if (!passage.isSeen) Text("Some time earlier, while nobody was watching", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(shortlyWithDay(passage.time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "14:05", or with the day in front when that was not today. */
private fun shortlyWithDay(time: Long): String = if (DateUtils.isToday(time)) clock(time) else "${DateFormat.getDateInstance(DateFormat.SHORT).format(Date(time))}, ${clock(time)}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResidentSheet(one: Resident, model: PresenceModel, open: Open, onClose: () -> Unit) {
    var label by rememberSaveable(one.key) { mutableStateOf(one.label) }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(one.title, style = MaterialTheme.typography.titleLarge)
            Text(listOf(sinceText(one), one.ip).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(label, { text ->
                label = text.replace('\n', ' ').take(40)
                model.home.edit(one.key) { it.copy(label = label.trim()) }
            }, Modifier.fillMaxWidth(), label = { Text("Your name for it") }, placeholder = { Text(one.name.ifEmpty { "Such as “Phone of Ada”" }) }, singleLine = true)
            Toggle("Belongs to somebody", "Shows it at the top, with a timeline", one.isPerson, icon = Icons.Rounded.Person) { on -> model.home.edit(one.key) { it.copy(chosen = on) } }
            Toggle("Tell me about it", "When it connects or loses the connection", one.tells, icon = Icons.Rounded.Notifications) { on -> model.home.edit(one.key) { it.copy(tells = on) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    onClose()
                    open(Tool.DEVICE, one.ip)
                }) { Text("About the device") }
                TextButton(onClick = {
                    onClose()
                    model.home.forget(one.key)
                }) { Text("Forget", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
