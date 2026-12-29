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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.OnArrival
import io.github.tamilselvanmsr.networktools.core.control.Scene
import io.github.tamilselvanmsr.networktools.core.control.SceneLook
import io.github.tamilselvanmsr.networktools.core.control.SceneStep
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.Wish
import io.github.tamilselvanmsr.networktools.core.control.brief
import io.github.tamilselvanmsr.networktools.core.control.tells
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.ControlState
import io.github.tamilselvanmsr.networktools.ui.Arrive
import io.github.tamilselvanmsr.networktools.ui.Entry
import io.github.tamilselvanmsr.networktools.ui.ToolModel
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
fun SceneScreen(entry: Entry, onBack: () -> Unit, model: SceneModel = viewModel()) {
    Arrive(model, entry)
    val draft = model.draft
    val all by model.scenes.all.collectAsState()
    val saved by model.hub.book.all.collectAsState()
    val isNew = all.none { it.id == draft.id }
    val mine = saved.orEmpty().filter { it.best.way != Way.SOUND }
    val progress by model.scenes.progress.collectAsState()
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
        item(key = "devices") { SectionTitle("What it does", trailing = if (draft.wishes.isEmpty()) "" else count(draft.wishes.size, "device")) }
        if (mine.isEmpty()) item(key = "none") { Notice("A scene needs devices that this app controls. Connect a TV, a light or another device first.", action = "Look for devices") { onBack() } }
        else item(key = "hint") { Text("First set your devices the way you like them. Then choose “As it is now” for each that belongs to the scene.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        itemsIndexed(mine, key = uniqueKeys(mine) { it.id }) { index, appliance -> ListRow(index == 0, index == mine.lastIndex) { WishRow(appliance, model) } }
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

private enum class Aim(val label: String) { NONE("Leave it alone"), SAME("As it is now"), OFF("Off"), ON("On"), KEYS("Press buttons") }

/** One device and what the scene does to it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WishRow(appliance: Appliance, model: SceneModel) {
    val gadget = appliance.best
    val control = remember(gadget) { model.hub.control(gadget) }
    var isOpen by rememberSaveable { mutableStateOf(false) }
    // Some TVs show something on their screen when they are asked, so those have to wait until somebody opens their row.
    val isAsked = isOpen || gadget.way.tells
    LifecycleStartEffect(control, isAsked) {
        if (isAsked) control.begin(quiet = true)
        onStopOrDispose { if (isAsked) control.end(quiet = true) }
    }
    val doing by control.doing.collectAsState()
    val skills by control.skills.collectAsState()
    val state by control.state.collectAsState()
    val wish = model.draft.wishes.firstOrNull { it.device == appliance.id }
    val current = Wish.capture(appliance, doing, skills)
    val canTurn = Wish.canTurn(skills, doing)
    val plain = Wish(appliance.id, appliance.title, appliance.kind)
    fun choose(aim: Aim) = model.change { scene ->
        when (aim) {
            Aim.NONE -> scene.without(appliance.id)
            Aim.SAME -> if (current != null) scene.with(current) else scene
            Aim.OFF -> scene.with(doing.climate?.takeIf { skills.climate != null }?.let { plain.copy(climate = it.copy(on = false)) } ?: plain.copy(on = false))
            Aim.ON -> scene.with(doing.climate?.takeIf { skills.climate != null }?.let { plain.copy(climate = it.copy(on = true)) } ?: plain.copy(on = true))
            Aim.KEYS -> scene.with(plain.copy(keys = wish?.keys.orEmpty()))
        }
    }
    Column {
        Row(Modifier.fillMaxWidth().clickable { isOpen = !isOpen }.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            KindTile(appliance.kind, dimmed = wish == null)
            Column(Modifier.weight(1f)) {
                Text(appliance.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    wish?.describe() ?: ("Not in the scene" + if (isAsked && state is ControlState.Failed) " · does not answer" else doing.brief().let { if (it.isEmpty()) "" else " · now: $it" }),
                    style = MaterialTheme.typography.bodySmall, color = if (wish != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(if (isOpen) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = if (isOpen) "Hide the choices" else "Show the choices", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(isOpen) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (aim in Aim.entries) {
                        val isThere = when (aim) {
                            Aim.NONE -> true
                            Aim.SAME -> current != null
                            // A device that sleeps right now does not say what it can do, but it will.
                            Aim.OFF, Aim.ON -> canTurn || wish?.on != null || skills == Skills() && gadget.way != Way.INFRARED && gadget.way != Way.KEYBOARD
                            Aim.KEYS -> skills.keys.isNotEmpty() || wish?.keys?.isNotEmpty() == true
                        }
                        if (!isThere) continue
                        val isChosen = when (aim) {
                            Aim.NONE -> wish == null
                            Aim.SAME -> wish != null && wish == current
                            Aim.OFF -> wish != null && wish != current && (wish.on == false || wish.climate?.on == false)
                            Aim.ON -> wish != null && wish == plain.copy(on = true) && wish != current
                            Aim.KEYS -> wish != null && wish.on == null && wish.climate == null && (wish.keys.isNotEmpty() || wish.isEmpty)
                        }
                        FilterChip(selected = isChosen, onClick = { choose(aim) }, label = { Text(aim.label) })
                    }
                }
                if (skills == Skills()) Text(if (state is ControlState.Failed) "It does not answer right now, so the app cannot ask it what it can do." else "Asking the device what it can do…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (wish != null && (wish.keys.isNotEmpty() || wish.isEmpty)) KeysOf(wish, skills, model)
                if (!canTurn && Key.POWER in skills.keys) Text("Nobody can tell whether it is on. Its button for on and off may do the opposite of what you want.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The buttons that are pressed one after the other. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeysOf(wish: Wish, skills: Skills, model: SceneModel) {
    var isChoosing by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        wish.keys.forEachIndexed { index, key ->
            InputChip(selected = true, onClick = { model.change { it.with(wish.copy(keys = wish.keys.filterIndexed { at, _ -> at != index })) } }, label = { Text("${index + 1}. ${key.label}") }, trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = "Remove", Modifier.size(16.dp)) })
        }
        if (wish.keys.size < MOST_KEYS) Box {
            AssistChip(onClick = { isChoosing = true }, label = { Text("Add a button") }, leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(16.dp)) })
            DropdownMenu(isChoosing, { isChoosing = false }) {
                for (key in skills.keys.sorted()) DropdownMenuItem({ Text(key.label) }, {
                    isChoosing = false
                    model.change { it.with(wish.copy(keys = wish.keys + key)) }
                })
            }
        }
    }
}

private const val MOST_KEYS = 8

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

/** The scenes as large buttons, for the top of the Control page. */
@Composable
fun SceneBoard(scenes: List<Scene>, progress: Map<String, List<SceneStep>>, onStart: (Scene) -> Unit, onEdit: (Scene) -> Unit, onNew: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Scenes", Modifier.weight(1f))
            if (scenes.size < Scene.MOST) TextButton(onClick = onNew, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("New scene") }
        }
        for (row in scenes.chunked(2)) Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (scene in row) SceneButton(scene, progress[scene.id].orEmpty(), Modifier.weight(1f).fillMaxHeight(), { onStart(scene) }) { onEdit(scene) }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
        for (scene in scenes) {
            val missing = progress[scene.id].orEmpty().filter { it.state == SceneStep.State.SILENT || it.state == SceneStep.State.FAILED }
            if (missing.isNotEmpty()) Notice("${scene.name}: " + missing.joinToString(". ") { "${it.title}: ${it.text}" }, Tone.WARNING)
        }
    }
}

@Composable
private fun SceneButton(scene: Scene, steps: List<SceneStep>, modifier: Modifier, onStart: () -> Unit, onEdit: () -> Unit) {
    val isBusy = steps.any { it.state == SceneStep.State.WAITING }
    val isDone = steps.isNotEmpty() && steps.all { it.state == SceneStep.State.DONE }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.clip(MaterialTheme.shapes.large).clickable(enabled = !isBusy, onClickLabel = "Start the scene", onClick = onStart)) {
        Column(Modifier.heightIn(min = 104.dp).padding(start = 12.dp, top = 12.dp, end = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.Top) {
                IconTile(scene.look.icon, active = isDone, size = 44.dp)
                Spacer(Modifier.weight(1f))
                if (isBusy) CircularProgressIndicator(Modifier.padding(10.dp).size(20.dp), strokeWidth = 2.dp) else IconButton(onClick = onEdit, Modifier.size(40.dp)) { Icon(Icons.Rounded.Edit, contentDescription = "Change “${scene.name}”", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
            }
            Column(Modifier.padding(top = 10.dp, end = 8.dp)) {
                Text(scene.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val rest = listOfNotNull(count(scene.wishes.size, "device"), scene.at?.let { timeText(it.minute) }, if (scene.arrival != null) "coming home" else null).joinToString(" · ")
                Text(SceneStep.sum(steps).ifEmpty { rest }, style = MaterialTheme.typography.bodySmall, color = if (isDone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
