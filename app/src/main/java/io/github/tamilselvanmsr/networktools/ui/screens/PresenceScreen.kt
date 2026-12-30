package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.lan.DeviceKind
import io.github.tamilselvanmsr.networktools.core.lan.Passage
import io.github.tamilselvanmsr.networktools.core.lan.PresenceBook
import io.github.tamilselvanmsr.networktools.core.lan.Resident
import io.github.tamilselvanmsr.networktools.core.lan.Stay
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.HomePace
import io.github.tamilselvanmsr.networktools.platform.HomeService
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.BusyButton
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.Hairline
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Meter
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.Section
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Segments
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.ago
import io.github.tamilselvanmsr.networktools.ui.components.atTime
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.dayName
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.howLong
import io.github.tamilselvanmsr.networktools.ui.components.rememberNotifications
import io.github.tamilselvanmsr.networktools.ui.components.timeAndDay
import io.github.tamilselvanmsr.networktools.ui.components.timeOfDay
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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

    /** Whether the app knows by now where the phone is. */
    var isKnown by mutableStateOf(false)
        private set
    private var following: Job? = null

    /** Keeps an eye on the network that this phone is on, and on who is there, while the page is open. */
    fun follow() {
        following?.cancel()
        following = viewModelScope.launch(Problems.handler) {
            launch {
                services.network.changes().map { all -> all.firstOrNull { it.isLocal }?.handle }.distinctUntilChanged().collectLatest {
                    here = scenes.here()
                    isKnown = true
                }
            }
            combine(home.wants, home.pace) { _, _ -> }.collectLatest { home.attendTo() }
        }
    }

    fun rest() {
        following?.cancel()
        isKnown = false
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

/** The time, again and again, so that lengths of time go on although nothing happens. */
@Composable
private fun rememberNow(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(20_000)
        value = System.currentTimeMillis()
    }
}

/** Who is on the home network, and who came and left when. @param key of the device whose page to show, or "" for all of them */
@Composable
fun PresenceScreen(key: String, onBack: () -> Unit, open: Open, model: PresenceModel = viewModel()) {
    if (key.isNotEmpty()) return ResidentPage(key, onBack, open, model)
    val book by model.home.book.collectAsState()
    val isOn by model.home.wants.collectAsState()
    val tells by model.home.tells.collectAsState()
    val pace by model.home.pace.collectAsState()
    val context = LocalContext.current
    var isHidden by remember { mutableStateOf(true) }
    val notifications = rememberNotifications()
    LifecycleResumeEffect(Unit) {
        model.follow()
        isHidden = HomeService.isHidden(context)
        onPauseOrDispose { model.rest() }
    }
    val now by rememberNow()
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
        val place = model.here
        val isAtHome = place != null && place.first == book.home
        // Whoever was there at the last look may have left since.
        val isLive = isOn && book.isWatched(now) && (isAtHome || !model.isKnown)
        item(key = "head") {
            Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                Toggle("Watch “${book.homeName}”", if (!isOn) "Paused. Nothing is written down" else if (book.lookedAt == 0L) "The first look is on its way" else if (isLive) "${here.size} of ${book.residents.size} are here right now" else "${if (isAtHome || !model.isKnown) "Looking… " else ""}Last look ${ago(book.lookedAt, maxOf(now, book.lookedAt))}", isOn, icon = Icons.Rounded.Home) { model.turn(it) }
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
        if (isOn && place != null && !isAtHome) item(key = "elsewhere") { Notice("This phone is on “${place.second}” now, not at home. From here, it cannot see who is there. The list shows who was there at the last look.", action = "Make this my home") { model.begin() } }
        if (isOn && place == null && model.isKnown) item(key = "offline") { Notice("This phone is not on “${book.homeName}” now, so it cannot see who is there. The list shows who was there at the last look.", Tone.WARNING) }
        val (people, things) = book.residents.sortedWith(compareByDescending<Resident> { it.isHere }.thenBy { it.title.lowercase() }).partition { it.isPerson }
        fun list(title: String, all: List<Resident>) {
            if (all.isEmpty()) return
            item(key = title) { SectionTitle(title, trailing = "${all.count { it.isHere }} of ${all.size} ${if (isLive) "here" else "were here"}") }
            itemsIndexed(all, key = uniqueKeys(all) { "$title ${it.key}" }) { index, one -> ListRow(index == 0, index == all.lastIndex) { ResidentRow(one, book, now, isLive) { open(Tool.PRESENCE, one.key) } } }
        }
        list("People", people)
        list(if (people.isEmpty()) "Devices" else "Other devices", things)
        if (people.isEmpty() && things.isNotEmpty()) item(key = "people") { Text("Touch a phone and turn on “Belongs to somebody” to see it at the top, with the name of the person.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (book.residents.isNotEmpty()) item(key = "legend") { DayLegend() }
        if (book.passages.isNotEmpty()) {
            item(key = "history") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Who came and left", Modifier.weight(1f))
                    TextButton(onClick = model.home::clear, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Clear") }
                }
            }
            val history = book.history()
            val shown = history.take(if (showsAll) 300 else 15)
            for ((day, passages) in shown.groupBy { dayOf(it.time) }) {
                item(key = "day $day") { DayTitle(dayName(day)) }
                itemsIndexed(passages, key = uniqueKeys(passages) { "${it.key} ${it.time} ${it.isHere}" }) { index, passage -> ListRow(index == 0, index == passages.lastIndex) { PassageRow(passage, book) { open(Tool.PRESENCE, passage.key) } } }
            }
            if (!showsAll && history.size > shown.size) item(key = "more") { TextButton(onClick = { showsAll = true }) { Text("Show more") } }
            if (history.size < book.passages.size) item(key = "short") { Quiet("Breaks of less than five minutes are left out here. The page of each device counts them.") }
        }
        item(key = "fair") { Fairness() }
        item(key = "forget") { TextButton(onClick = model.home::reset) { Text("Forget this home and everything about it", color = MaterialTheme.colorScheme.error) } }
    }
}

@Composable
private fun Fairness() = Text(
    "A sleeping phone may seem to be gone for a while. The app learns which ones do that, and then waits longer for them. While this phone is away itself, it sees nobody at home. Everything stays on this phone. Tell the people you live with that you use it.",
    Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** A sentence in small letters. */
@Composable
private fun Quiet(text: String) = Text(text, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun DayTitle(text: String) = Text(text, Modifier.padding(start = 4.dp, top = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

private fun dayOf(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()

/** How long somebody has been here or away, in words. @param stays the latest first */
fun standing(one: Resident, stays: List<Stay>, now: Long, /** null while somebody is watching */ lastLook: Long? = null): String {
    val last = stays.firstOrNull()
    val left = last?.until ?: one.since.takeIf { it > 0 }
    return when {
        one.isHere && lastLook != null -> "Was here ${atTime(lastLook)}"
        one.isHere && last != null -> (if (last.isSure) "Here for " else "Here for at least ") + howLong(last.length(now))
        one.isHere -> "Here"
        left != null -> "Away for ${howLong(maxOf(0, now - left))}"
        else -> "Away"
    }
}

/** When that began. "" when nobody has seen it. */
fun beginning(one: Resident, stays: List<Stay>): String {
    val last = stays.firstOrNull()
    val left = last?.until ?: one.since.takeIf { it > 0 }
    return when {
        one.isHere && last != null -> if (last.isSure) "Connected ${atTime(last.from)}" else "First seen ${atTime(last.from)}"
        !one.isHere && left != null -> "Left ${atTime(left)}"
        else -> ""
    }
}

private val Resident.picture: ImageVector get() = if (kind == DeviceKind.UNKNOWN) (if (isPerson) Icons.Rounded.Person else Icons.Rounded.DevicesOther) else kind.icon()

@Composable
fun ResidentRow(one: Resident, book: PresenceBook, now: Long, isLive: Boolean = true, onClick: () -> Unit) {
    val stays = remember(book, one.key) { book.stays(one.key) }
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Show the history", onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(one.picture, active = isLive && one.isHere && one.isPerson, dimmed = !one.isHere || !isLive)
            Column(Modifier.weight(1f)) {
                Text(one.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(standing(one, stays, now, book.lookedAt.takeIf { !isLive }), style = MaterialTheme.typography.bodyMedium, color = if (one.isHere && isLive) AppTheme.signals.good else MaterialTheme.colorScheme.onSurfaceVariant)
                beginning(one, stays).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (!one.tells) Icon(Icons.Rounded.NotificationsOff, contentDescription = "No notifications", tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(18.dp))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DayBar(book.spans(one.key, now - DAY, book.known(now)), book.unknown(one.key, now - DAY, now), now - DAY, now, Modifier.padding(start = 52.dp, top = 8.dp))
    }
}

private const val DAY = 86_400_000L

/**
 * The last 24 hours as a bar with the hours below it.
 *
 * @param spans at home
 * @param unknown while nobody was watching. What is drawn there is paler, or only a line
 */
@Composable
fun DayBar(spans: List<LongRange>, unknown: List<LongRange>, from: Long, until: Long, modifier: Modifier = Modifier) {
    val on = AppTheme.signals.good
    val off = MaterialTheme.colorScheme.outlineVariant
    val total = (until - from).toFloat()
    Column(modifier.fillMaxWidth().semantics { contentDescription = "At home in the last 24 hours: " + spans.joinToString { "${timeOfDay(it.first)} to ${timeOfDay(it.last)}" }.ifEmpty { "not at all" } }) {
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            fun part(range: LongRange, color: Color, height: Float) = drawRect(color, Offset((range.first - from) / total * size.width, (size.height - height) / 2), Size(((range.last - range.first) / total * size.width).coerceAtLeast(2.dp.toPx()), height))
            val thin = 2.dp.toPx()
            // Away is a grey bar, and where nobody has looked there is only a line.
            var at = from
            for (gap in unknown.sortedBy { it.first }) {
                if (gap.first > at) part(at..gap.first, off, size.height)
                at = maxOf(at, gap.last)
            }
            if (at < until) part(at..until, off, size.height)
            for (gap in unknown) part(gap, off, thin)
            for (span in spans) part(span, on, size.height)
        }
        Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            for (time in listOf(from, (from + until) / 2, until)) Text(if (time == until) "Now" else timeOfDay(time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** What the colours of the bars stand for. */
@Composable
fun DayLegend() = Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
    @Composable
    fun Entry(text: String, color: Color, height: Dp) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(16.dp).height(height).background(color))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Entry("At home", AppTheme.signals.good, 10.dp)
    Entry("Away", MaterialTheme.colorScheme.outlineVariant, 10.dp)
    Entry("Not watched", MaterialTheme.colorScheme.outlineVariant, 2.dp)
}

@Composable
private fun PassageRow(passage: Passage, book: PresenceBook, onClick: () -> Unit) {
    val lasted = remember(book, passage) { book.lasted(passage) }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (passage.isHere) Icons.AutoMirrored.Rounded.Login else Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = if (passage.isHere) AppTheme.signals.good else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(book.find(passage.key)?.title ?: passage.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val length = if (lasted == null) "" else if (passage.isHere) ", was away for ${howLong(lasted)}" else ", was here for ${howLong(lasted)}"
            Text((if (passage.isHere) "Connected" else "Left") + if (passage.isSeen) length else " some time before, while nobody was watching", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(timeOfDay(passage.time), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Everything about one device: how long it has been here, its days, every stay, and what to do when it comes and goes. */
@Composable
private fun ResidentPage(key: String, onBack: () -> Unit, open: Open, model: PresenceModel) {
    val book by model.home.book.collectAsState()
    val now by rememberNow()
    LifecycleResumeEffect(Unit) {
        model.follow()
        onPauseOrDispose { model.rest() }
    }
    val isOn by model.home.wants.collectAsState()
    val isLive = isOn && book.isWatched(now) && (!model.isKnown || model.here?.first == book.home)
    val one = book.find(key) ?: return ToolScreen(Tool.PRESENCE.title, onBack) { item { EmptyState(Icons.Rounded.DevicesOther, "Nothing is known about it", "It was forgotten. It comes back as soon as it answers again.") } }
    val stays = remember(book, key) { book.stays(key) }
    val days = remember(book, key, now) { book.days(key, book.known(now), ZoneId.systemDefault()) }
    var label by rememberSaveable(key) { mutableStateOf(one.label) }
    var showsAll by rememberSaveable { mutableStateOf(false) }
    ToolScreen(one.title, onBack) {
        item(key = "head") {
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(one.picture, active = one.isHere && isLive, dimmed = !one.isHere || !isLive, size = 52.dp)
                    Column(Modifier.weight(1f)) {
                        Text(standing(one, stays, now, book.lookedAt.takeIf { !isLive }), style = MaterialTheme.typography.titleLarge, color = if (one.isHere && isLive) AppTheme.signals.good else MaterialTheme.colorScheme.onSurface)
                        beginning(one, stays).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                DayBar(book.spans(key, now - DAY, book.known(now)), book.unknown(key, now - DAY, now), now - DAY, now, Modifier.padding(top = 16.dp))
                Box(Modifier.padding(top = 8.dp)) { DayLegend() }
            }
        }
        item(key = "days") {
            Section("Time at home") {
                val today = days.first().first
                for ((day, time) in days) {
                    // Before the first look there is nothing to tell.
                    if (day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() <= minOf(book.knownSince(one), stays.lastOrNull()?.from ?: Long.MAX_VALUE)) continue
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(dayName(day, today), Modifier.width(92.dp), style = MaterialTheme.typography.bodyMedium)
                        Box(Modifier.weight(1f)) { Meter(time / DAY.toFloat(), AppTheme.signals.good) }
                        Text(if (time == 0L) "Not here" else howLong(time), Modifier.width(92.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, maxLines = 1)
                    }
                }
            }
        }
        if (stays.isNotEmpty()) {
            item(key = "stays") { SectionTitle("History", trailing = if (stays.size == 1) "1 stay" else "${stays.size} stays") }
            val shown = stays.take(if (showsAll) 200 else 12)
            itemsIndexed(shown, key = { index, stay -> "$index ${stay.from}" }) { index, stay -> ListRow(index == 0, index == shown.lastIndex) { StayRow(stay, stays.getOrNull(index + 1), book.known(now), isLive) } }
            if (!showsAll && stays.size > shown.size) item(key = "more") { TextButton(onClick = { showsAll = true }) { Text("Show all ${stays.size}") } }
        }
        item(key = "settings") {
            Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                OutlinedTextField(label, { text ->
                    label = text.replace('\n', ' ').take(40)
                    model.home.edit(key) { it.copy(label = label.trim()) }
                }, Modifier.fillMaxWidth().padding(bottom = 6.dp), label = { Text("Your name for it") }, placeholder = { Text(one.name.ifEmpty { "Such as “Phone of Ada”" }) }, singleLine = true)
                Toggle("Belongs to somebody", "Shows it at the top, among the people", one.isPerson, icon = Icons.Rounded.Person) { on -> model.home.edit(key) { it.copy(chosen = on) } }
                Toggle("Tell me about it", "When it connects or loses the connection", one.tells, icon = Icons.Rounded.Notifications) { on -> model.home.edit(key) { it.copy(tells = on) } }
            }
        }
        item(key = "facts") {
            FactPanel(
                "About it", fact("Kind", one.kind.label.takeIf { one.kind != DeviceKind.UNKNOWN }), fact("Name", one.name.takeIf { one.label.isNotEmpty() }), fact("Address", one.ip, true), fact("MAC address", one.key.takeIf { ':' in it }, true),
                fact("First seen", one.first.takeIf { it > 0 }?.let(::timeAndDay)), fact("Last answer", if (one.seen > 0) timeAndDay(one.seen) else null), fact("Watched since", book.begun.takeIf { it > 0 }?.let(::timeAndDay)),
            )
        }
        item(key = "actions") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { open(Tool.DEVICE, one.ip) }) { Text("Services and details") }
                TextButton(onClick = {
                    onBack()
                    model.home.forget(key)
                }) { Text("Forget", color = MaterialTheme.colorScheme.error) }
            }
        }
        item(key = "note") { Quiet("Breaks of less than five minutes do not end a stay, since phones and computers often sleep for a moment.") }
    }
}

/** One stay with its beginning, its end and its length. @param before the one before it, which tells how long the device had been away */
@Composable
private fun StayRow(stay: Stay, before: Stay?, now: Long, isLive: Boolean) {
    val until = stay.until
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(dayName(dayOf(stay.from)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${timeOfDay(stay.from)} – " + if (until == null) (if (isLive) "now" else "last look ${atTime(now)}") else if (dayOf(until) == dayOf(stay.from)) timeOfDay(until) else timeAndDay(until), style = MaterialTheme.typography.titleSmall)
            val more = listOfNotNull(
                if (!stay.isSure) "Was already here when the watch began" else null, before?.until?.let { "Had been away for ${howLong(stay.from - it)}" }, if (stay.breaks > 0) count(stay.breaks, "short break") else null,
            )
            if (more.isNotEmpty()) Text(more.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(howLong(stay.length(now)), style = MaterialTheme.typography.titleSmall, color = if (until == null && isLive) AppTheme.signals.good else MaterialTheme.colorScheme.onSurface)
    }
}
