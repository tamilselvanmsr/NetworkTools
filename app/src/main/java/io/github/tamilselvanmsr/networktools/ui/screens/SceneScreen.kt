package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.AtTime
import io.github.tamilselvanmsr.networktools.core.control.Doing
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.Line
import io.github.tamilselvanmsr.networktools.core.control.OnArrival
import io.github.tamilselvanmsr.networktools.core.control.Scene
import io.github.tamilselvanmsr.networktools.core.control.SceneLook
import io.github.tamilselvanmsr.networktools.core.control.SceneStep
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.Wish
import io.github.tamilselvanmsr.networktools.core.control.WishLine
import io.github.tamilselvanmsr.networktools.core.control.brief
import io.github.tamilselvanmsr.networktools.core.control.isNear
import io.github.tamilselvanmsr.networktools.core.control.tells
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.Control
import io.github.tamilselvanmsr.networktools.platform.ControlState
import io.github.tamilselvanmsr.networktools.ui.Arrive
import io.github.tamilselvanmsr.networktools.ui.Entry
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.BusyButton
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.KindTile
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Makes a scene, or changes one. Nothing is kept until somebody saves it. */
class SceneModel(application: Application) : ToolModel(application) {
    val hub = services.controls
    val scenes = services.scenes
    var draft by mutableStateOf(Scene("", ""))
        private set

    /** Why coming home cannot be chosen, or "". */
    var problem by mutableStateOf("")
        private set

    init {
        viewModelScope.launch(Problems.handler) { hub.book.load() }
    }

    override fun welcome() = begin(null)
    override fun accept(argument: String) = begin(scenes.find(argument))

    private fun begin(scene: Scene?) {
        problem = ""
        draft = scene ?: Scene(UUID.randomUUID().toString().take(8), "")
    }

    fun change(edit: (Scene) -> Scene) {
        draft = edit(draft)
    }

    /** What a device does in the scene. A wish for nothing takes it out. */
    fun keep(wish: Wish) = change { if (wish.isEmpty) it.without(wish.device) else it.with(wish) }

    fun save() = scenes.save(draft.copy(name = draft.name.trim().ifEmpty { draft.look.label }))
    fun delete() = scenes.delete(draft.id)

    /** Turns coming home on with the network that the phone is on now. */
    fun chooseHome() {
        problem = ""
        viewModelScope.launch(Problems.handler) {
            val here = scenes.here()
            if (here == null) problem = "The phone has to be on your home Wi-Fi once, so that the app learns to know it." else draft = draft.copy(arrival = OnArrival(here.first, here.second))
        }
    }
}

val SceneLook.icon: ImageVector
    get() = when (this) {
        SceneLook.HOME -> Icons.Rounded.Home
        SceneLook.AWAY -> Icons.AutoMirrored.Rounded.Logout
        SceneLook.NIGHT -> Icons.Rounded.Bedtime
        SceneLook.MORNING -> Icons.Rounded.WbSunny
        SceneLook.FILM -> Icons.Rounded.Movie
        SceneLook.MUSIC -> Icons.Rounded.MusicNote
        SceneLook.WORK -> Icons.Rounded.Work
        SceneLook.MEAL -> Icons.Rounded.Restaurant
        SceneLook.STAR -> Icons.Rounded.Star
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SceneScreen(entry: Entry, onBack: () -> Unit, open: Open, model: SceneModel = viewModel()) {
    Arrive(model, entry)
    val draft = model.draft
    val all by model.scenes.all.collectAsState()
    val saved by model.hub.book.all.collectAsState()
    val isNew = all.none { it.id == draft.id }
    val mine = saved.orEmpty().map(model.hub.book::arranged).filter { it.best.way != Way.SOUND }
    val progress by model.scenes.progress.collectAsState()
    val active by model.scenes.active.collectAsState()
    var isLeaving by remember { mutableStateOf(false) }
    ToolScreen(if (isNew) "New scene" else "Change the scene", onBack, actions = { if (!isNew) IconButton(onClick = { isLeaving = true }) { Icon(Icons.Rounded.Delete, contentDescription = "Delete the scene") } }, footer = {
        Surface(color = MaterialTheme.colorScheme.background) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { model.scenes.start(draft.copy(name = draft.name.ifEmpty { draft.look.label }), isTouched = true) }, Modifier.weight(1f).height(48.dp), enabled = draft.wishes.isNotEmpty(), shape = MaterialTheme.shapes.medium) { Text("Try it") }
                Button(onClick = {
                    model.save()
                    onBack()
                }, Modifier.weight(1f).height(48.dp), enabled = draft.wishes.isNotEmpty(), shape = MaterialTheme.shapes.medium) { Text("Save") }
            }
        }
    }) {
        item(key = "name") {
            Panel {
                OutlinedTextField(draft.name, { name -> model.change { it.copy(name = name.replace('\n', ' ').take(40)) } }, Modifier.fillMaxWidth(), label = { Text("Name") }, placeholder = { Text("Such as “${draft.look.label}”") }, singleLine = true)
                FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (look in SceneLook.entries) Box(Modifier.clip(MaterialTheme.shapes.medium).selectable(look == draft.look, role = Role.RadioButton) { model.change { it.copy(look = look) } }.semantics { contentDescription = look.label }) { IconTile(look.icon, active = look == draft.look, size = 44.dp) }
                }
            }
        }
        val steps = progress[draft.id].orEmpty()
        if (steps.isNotEmpty()) item(key = "steps") { SceneSteps(steps) }
        if (draft.id in active) item(key = "back") { BusyButton("Put everything back", steps.any { it.state == SceneStep.State.WAITING }) { model.scenes.putBack(draft) } }
        item(key = "devices") { SectionTitle("What it does", trailing = if (draft.wishes.isEmpty()) "" else count(draft.wishes.size, "device")) }
        if (mine.isEmpty()) item(key = "none") { Notice("A scene needs devices that this app controls. Connect a TV, a light or another device first.", action = "Look for devices") { onBack() } }
        else item(key = "hint") { Text("Tick a device to keep it as it is now. Touch its name for everything it can do: colours, light scenes, volume, apps and buttons.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        itemsIndexed(mine, key = uniqueKeys(mine) { it.id }) { index, appliance -> ListRow(index == 0, index == mine.lastIndex) { WishRow(appliance, model) { open(Tool.WISH, appliance.id) } } }
        val gone = draft.wishes.filter { wish -> saved != null && mine.none { it.id == wish.device } }
        itemsIndexed(gone, key = uniqueKeys(gone) { "gone-${it.device}" }) { index, wish ->
            ListRow(index == 0, index == gone.lastIndex) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    KindTile(wish.kind, dimmed = true)
                    Column(Modifier.weight(1f)) {
                        Text(wish.title, style = MaterialTheme.typography.titleSmall)
                        Text("Not among your devices any more", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { model.change { it.without(wish.device) } }) { Text("Remove") }
                }
            }
        }
        item(key = "starts") { SectionTitle("Starts by itself") }
        item(key = "clock") { ClockPanel(draft, model) }
        item(key = "arrival") { ArrivalPanel(draft, model) }
    }
    if (isLeaving) AlertDialog(
        onDismissRequest = { isLeaving = false }, title = { Text("Delete “${draft.name}”?") }, text = { Text("The devices stay as they are.") },
        confirmButton = {
            TextButton(onClick = {
                isLeaving = false
                model.delete()
                onBack()
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { isLeaving = false }) { Text("Cancel") } },
    )
}

/** What each device has made of the scene. */
@Composable
fun SceneSteps(steps: List<SceneStep>) {
    Panel(padding = PaddingValues(14.dp)) {
        Text(SceneStep.sum(steps), style = MaterialTheme.typography.titleSmall)
        for (step in steps) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            when (step.state) {
                SceneStep.State.WAITING -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                SceneStep.State.DONE -> Icon(Icons.Rounded.CheckCircle, contentDescription = "Done", tint = AppTheme.signals.good, modifier = Modifier.size(18.dp))
                else -> Icon(Icons.Rounded.Warning, contentDescription = "Not done", tint = AppTheme.signals.warning, modifier = Modifier.size(18.dp))
            }
            Text(if (step.text.isEmpty()) step.title else "${step.title}: ${step.text}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** One device, whether it belongs to the scene, and what the scene does to it. */
@Composable
private fun WishRow(appliance: Appliance, model: SceneModel, onOpen: () -> Unit) {
    val gadget = appliance.best
    val control = remember(gadget) { model.hub.control(gadget) }
    // Some TVs show something on their screen when they are asked, so those have to wait until somebody opens their page.
    val isAsked = gadget.way.tells
    LifecycleStartEffect(control) {
        if (isAsked) control.begin(quiet = true)
        onStopOrDispose { if (isAsked) control.end(quiet = true) }
    }
    val doing by control.doing.collectAsState()
    val skills by control.skills.collectAsState()
    val state by control.state.collectAsState()
    val wish = model.draft.wishes.firstOrNull { it.device == appliance.id }
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Set what it does", onClick = onOpen).padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        KindTile(appliance.kind, dimmed = wish == null)
        Column(Modifier.weight(1f)) {
            Text(appliance.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                wish?.describe() ?: ("Not in the scene" + if (isAsked && state is ControlState.Failed) " · does not answer" else doing.brief().let { if (it.isEmpty()) "" else " · now: $it" }),
                style = MaterialTheme.typography.bodySmall, color = if (wish != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Checkbox(wish != null, { isIn ->
            val now = Wish.capture(appliance, doing, skills)
            if (!isIn) model.change { it.without(appliance.id) } else if (now != null) model.change { it.with(now) } else onOpen()
        }, Modifier.semantics { contentDescription = "${appliance.title} in the scene" })
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The page of a device with everything that it can do, for setting what it does in the scene that is being made.
 *
 * @param id of its appliance
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WishScreen(id: String, onBack: () -> Unit, model: SceneModel = viewModel()) {
    val saved by model.hub.book.all.collectAsState()
    val appliance = saved?.firstOrNull { it.id == id }?.let(model.hub.book::arranged)
    // Android may have ended the app in the meantime, and the draft with it.
    if (saved != null && appliance == null || model.draft.id.isEmpty()) LaunchedEffect(Unit) { onBack() }
    if (appliance == null) return ToolScreen("", onBack) { }
    val gadget = appliance.best
    val control = remember(gadget) { model.hub.control(gadget) }
    LifecycleStartEffect(control) {
        control.begin(quiet = true)
        onStopOrDispose { control.end(quiet = true) }
    }
    val skills by control.skills.collectAsState()
    val now by control.doing.collectAsState()
    val state by control.state.collectAsState()
    val trouble by control.problem.collectAsState()
    val wish = model.draft.wishes.firstOrNull { it.device == id }
    var isLive by rememberSaveable { mutableStateOf(true) }
    val wantsLive by rememberUpdatedState(isLive)
    // Most devices say how they are a moment after they have said what they can do.
    val isKnown = now != Doing()
    val editor = remember(control, skills, isKnown) {
        if (skills == Skills()) null else Editor(appliance, skills, now, model) { act -> if (wantsLive) control.run { act(it) } }
    }
    DisposableEffect(editor) {
        editor?.control?.begin(quiet = true)
        onDispose { editor?.control?.stop() }
    }
    ToolScreen(appliance.title, onBack) {
        item(key = "sum") {
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    KindTile(appliance.kind, size = 48.dp, dimmed = wish == null)
                    Column(Modifier.weight(1f)) {
                        Text(if (wish == null) "Not in the scene yet" else "In the scene", style = MaterialTheme.typography.titleMedium)
                        Text(if (wish == null) "Use the buttons below as you would on its own page. The scene does the same." else "Touch a word to take it away.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (wish != null) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((text, rest) in wish.pieces()) InputChip(selected = true, onClick = {
                        model.keep(rest)
                        editor?.take(rest)
                    }, label = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) }, trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = "Remove", Modifier.size(16.dp)) })
                }
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val current = Wish.capture(appliance, now, skills)
                    OutlinedButton(onClick = {
                        current?.let {
                            model.keep(it)
                            editor?.take(it)
                        }
                    }, enabled = current != null, shape = MaterialTheme.shapes.medium) { Text("As it is now") }
                    if (wish != null) TextButton(onClick = {
                        val none = Wish(id, appliance.title, appliance.kind)
                        model.keep(none)
                        editor?.take(none)
                    }) { Text("Leave it alone") }
                }
            }
        }
        if (editor == null) {
            val canWake = "mac" in gadget.details && !gadget.way.isNear
            if (state is ControlState.Failed) item(key = "failed") { Notice("It does not answer. To set what it does, it has to be on once.", Tone.WARNING, action = if (canWake) "Wake it up" else "Try again") { if (canWake) control.press(Key.POWER) else control.retry() } }
            else if (state == ControlState.Offline) item(key = "offline") { Notice("This phone is on no Wi-Fi, so the device cannot say what it can do.", Tone.WARNING) }
            else if (state == ControlState.Unpaired) item(key = "strange") { Notice("It has to be paired with this phone first. Open its own page on the Control page for that.", Tone.WARNING) }
            else item(key = "wait") { Notice("Asking the device what it can do…") }
            return@ToolScreen
        }
        item(key = "live") {
            Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) { Toggle("Show it on the device", if (isLive) "The device follows while you set it" else "Only written down for the scene", isLive, icon = Icons.Rounded.Visibility) { isLive = it } }
        }
        item(key = "trouble") { Trouble(editor, trouble.takeIf { isLive }) }
        item(key = "pad") {
            val shown by editor.control.doing.collectAsState()
            PadFor(Pad(editor.control, appliance.kind, editor.line.skills.collectAsState().value, shown, isReady = true))
        }
        if (Key.POWER in skills.keys && !Wish.canTurn(skills, now)) item(key = "blind") { Text("This device never says whether it is on. Its button for on and off is pressed as you set it here, and may do the opposite of what you want when somebody else has used it.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Why the last touch did not do anything. */
@Composable
private fun Trouble(editor: Editor, live: String?) {
    val own by editor.control.problem.collectAsState()
    val text = own ?: live ?: return
    LaunchedEffect(own) {
        delay(4_000)
        editor.control.problem.value = null
    }
    Notice(text, Tone.WARNING)
}

/** The page of a device with nobody behind it but the scene that is being made. */
private class Editor(appliance: Appliance, skills: Skills, now: Doing, model: SceneModel, live: ((Line) -> Unit) -> Unit) {
    private val gadget = appliance.best.copy(key = "scene ${appliance.id}", address = "")
    val line = WishLine(gadget, skills, model.draft.wishes.firstOrNull { it.device == appliance.id } ?: Wish(appliance.id, appliance.title, appliance.kind), now, { wish -> model.viewModelScope.launch(Problems.handler) { model.keep(wish) } }, live)
    val control = Control(gadget, model.hub.book, model.viewModelScope, { false }, { line }, isDraft = true) { }

    /** Everything goes through the same line, so that two touches never meet. */
    fun take(wish: Wish) = control.run { line.take(wish) }
}

private fun timeText(minute: Int): String = "%02d:%02d".format(minute / 60 % 24, minute % 60)

/** @param onPick the minute of the day */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeButton(minute: Int, label: String, onPick: (Int) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { isOpen = true }, shape = MaterialTheme.shapes.medium) { Text(if (label.isEmpty()) timeText(minute) else "$label ${timeText(minute)}") }
    if (!isOpen) return
    val state = rememberTimePickerState(minute / 60 % 24, minute % 60, is24Hour = true)
    AlertDialog(
        onDismissRequest = { isOpen = false }, text = { TimePicker(state) },
        confirmButton = {
            TextButton(onClick = {
                isOpen = false
                onPick(state.hour * 60 + state.minute)
            }) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = { isOpen = false }) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClockPanel(draft: Scene, model: SceneModel) {
    val context = LocalContext.current
    val at = draft.at
    var isExact by remember { mutableStateOf(model.scenes.isExact) }
    LifecycleResumeEffect(Unit) {
        // Somebody may come back from the page that allows it.
        isExact = model.scenes.isExact
        onPauseOrDispose { }
    }
    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        Toggle("At a time of the day", if (at == null) "Such as “Good night” at 23:00" else "At ${timeText(at.minute)}" + if (at.days.isEmpty() || at.days.size == 7) ", every day" else "", at != null, icon = Icons.Rounded.Schedule) { on -> model.change { it.copy(at = if (on) AtTime(20 * 60) else null) } }
        AnimatedVisibility(at != null) {
            Column(Modifier.padding(bottom = 8.dp)) {
                if (at != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                    TimeButton(at.minute, "") { minute -> model.change { it.copy(at = it.at?.copy(minute = minute)) } }
                    for (day in DayOfWeek.entries) FilterChip(selected = day in at.days || at.days.isEmpty(), onClick = {
                        model.change { scene ->
                            // Without a choice it is every day, so the first touch takes this one away.
                            val before = at.days.ifEmpty { DayOfWeek.entries.toSet() }
                            val after = if (day in before) before - day else before + day
                            scene.copy(at = at.copy(days = if (after.size == 7) emptySet() else after))
                        }
                    }, label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)) })
                }
                if (!isExact) Notice("Android may start it up to ten minutes late, and later still while the phone sleeps. To have it on time, allow exact alarms.", action = "Allow") {
                    if (Build.VERSION.SDK_INT >= 31) runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null))) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArrivalPanel(draft: Scene, model: SceneModel) {
    val arrival = draft.arrival
    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        Toggle("When I come home", if (arrival == null) "When this phone joins your home Wi-Fi" else "When this phone joins “${arrival.name}”", arrival != null, icon = Icons.Rounded.Home) { on -> if (on) model.chooseHome() else model.change { it.copy(arrival = null) } }
        if (model.problem.isNotEmpty() && arrival == null) Text(model.problem, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        AnimatedVisibility(arrival != null) {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (arrival != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TimeButton(arrival.from, "From") { minute -> model.change { it.copy(arrival = it.arrival?.copy(from = minute)) } }
                    TimeButton(arrival.until, "Until") { minute -> model.change { it.copy(arrival = it.arrival?.copy(until = minute)) } }
                }
                Text("It starts when you have been away for at least 15 minutes. While this phone sleeps, that can take a few minutes more.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The scenes as large buttons, for the top of the Control page. A second touch on one that is on puts everything back. */
@Composable
fun SceneBoard(scenes: List<Scene>, progress: Map<String, List<SceneStep>>, active: Set<String>, onTouch: (Scene) -> Unit, onEdit: (Scene) -> Unit, onNew: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Scenes", Modifier.weight(1f))
            if (scenes.size < Scene.MOST) TextButton(onClick = onNew, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("New scene") }
        }
        for (row in scenes.chunked(2)) Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (scene in row) SceneButton(scene, progress[scene.id].orEmpty(), scene.id in active, Modifier.weight(1f).fillMaxHeight(), { onTouch(scene) }) { onEdit(scene) }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
        for (scene in scenes) {
            val missing = progress[scene.id].orEmpty().filter { it.state == SceneStep.State.SILENT || it.state == SceneStep.State.FAILED }
            if (missing.isNotEmpty()) Notice("${scene.name}: " + missing.joinToString(". ") { "${it.title}: ${it.text}" }, Tone.WARNING)
        }
    }
}

@Composable
private fun SceneButton(scene: Scene, steps: List<SceneStep>, isOn: Boolean, modifier: Modifier, onTouch: () -> Unit, onEdit: () -> Unit) {
    val isBusy = steps.any { it.state == SceneStep.State.WAITING }
    Surface(shape = MaterialTheme.shapes.large, color = if (isOn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.clip(MaterialTheme.shapes.large).toggleable(isOn, enabled = !isBusy, role = Role.Switch) { onTouch() }) {
        Column(Modifier.heightIn(min = 104.dp).padding(start = 12.dp, top = 12.dp, end = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.Top) {
                IconTile(scene.look.icon, active = isOn, size = 44.dp)
                Spacer(Modifier.weight(1f))
                if (isBusy) CircularProgressIndicator(Modifier.padding(10.dp).size(20.dp), strokeWidth = 2.dp) else IconButton(onClick = onEdit, Modifier.size(40.dp)) { Icon(Icons.Rounded.Edit, contentDescription = "Change “${scene.name}”", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
            }
            Column(Modifier.padding(top = 10.dp, end = 8.dp)) {
                Text(scene.name, style = MaterialTheme.typography.titleSmall, color = if (isOn) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val rest = listOfNotNull(count(scene.wishes.size, "device"), scene.at?.let { timeText(it.minute) }, if (scene.arrival != null) "coming home" else null).joinToString(" · ")
                val isFine = steps.all { it.state == SceneStep.State.DONE }
                Text(if (isOn && isFine && !isBusy) "On · touch to undo" else SceneStep.sum(steps).ifEmpty { rest }, style = MaterialTheme.typography.bodySmall, color = if (isOn) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
