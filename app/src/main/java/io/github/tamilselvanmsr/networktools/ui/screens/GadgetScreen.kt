package io.github.tamilselvanmsr.networktools.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.BluetoothLine
import io.github.tamilselvanmsr.networktools.core.control.Buzz
import io.github.tamilselvanmsr.networktools.core.control.Doing
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Gatt
import io.github.tamilselvanmsr.networktools.core.control.GattValue
import io.github.tamilselvanmsr.networktools.core.control.IrFile
import io.github.tamilselvanmsr.networktools.core.control.IrLine
import io.github.tamilselvanmsr.networktools.core.control.IrRemote
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.Names
import io.github.tamilselvanmsr.networktools.core.control.Pronto
import io.github.tamilselvanmsr.networktools.core.control.RadioCode
import io.github.tamilselvanmsr.networktools.core.control.SavedRemote
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.asks
import io.github.tamilselvanmsr.networktools.core.control.brief
import io.github.tamilselvanmsr.networktools.core.control.isNear
import io.github.tamilselvanmsr.networktools.core.control.place
import io.github.tamilselvanmsr.networktools.core.control.short
import io.github.tamilselvanmsr.networktools.platform.Ask
import io.github.tamilselvanmsr.networktools.platform.Control
import io.github.tamilselvanmsr.networktools.platform.ControlState
import io.github.tamilselvanmsr.networktools.ui.HardKeys
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.Hairline
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.KindTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PlainField
import io.github.tamilselvanmsr.networktools.ui.components.SecretField
import io.github.tamilselvanmsr.networktools.ui.components.Section
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.icon
import io.github.tamilselvanmsr.networktools.ui.components.path
import io.github.tamilselvanmsr.networktools.ui.components.purpose
import io.github.tamilselvanmsr.networktools.ui.components.rememberNotifications
import io.github.tamilselvanmsr.networktools.ui.components.tint
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/** The remote control for one device, with a choice where it understands several languages. */
@Composable
fun GadgetScreen(id: String, onBack: () -> Unit, open: Open, model: ControlModel = viewModel()) {
    val saved by model.hub.book.all.collectAsState()
    val passing by produceState<Appliance?>(null, id) { value = model.hub.book.find(id) }
    val mine = saved?.firstOrNull { it.id == id }
    val appliance = mine ?: passing
    if (appliance == null) return ToolScreen(Tool.GADGET.title, onBack) {
        if (saved != null) item { EmptyState(androidx.compose.material.icons.Icons.Rounded.TouchApp, "This device is not here any more", "Go back and scan again.") }
    }
    var way by rememberSaveable { mutableStateOf((if (mine != null) model.hub.book.arranged(mine) else appliance).best.key) }
    val gadget = appliance.ways.firstOrNull { it.key == way } ?: appliance.best
    val control = remember(gadget) { model.hub.control(gadget) }
    LifecycleStartEffect(control) {
        control.begin(quiet = false)
        model.hub.use(id)
        onStopOrDispose { control.end(quiet = false) }
    }
    val state by control.state.collectAsState()
    val skills by control.skills.collectAsState()
    val doing by control.doing.collectAsState()
    val hint by control.hint.collectAsState()
    val ask by control.ask.collectAsState()
    val problem by control.problem.collectAsState()
    val context = LocalContext.current
    val typing = remember(control) { TvTyping() }
    // Infrared carries no voice and opens no apps. Where the same box is on the network as well, those go there.
    val partner = appliance.ways.firstOrNull { it.way == Way.ANDROID_TV && model.hub.book.isSettled(it) }?.takeIf { gadget.way == Way.INFRARED }
    val net = partner?.let { NetPad(it, appliance.kind, model) }
    val netTrouble = remember(net?.control) { net?.control?.problem ?: MutableStateFlow<String?>(null) }
    val netProblem by netTrouble.collectAsState()
    if (netProblem != null) LaunchedEffect(netProblem) {
        delay(4000L + netProblem!!.length * 35L)
        netTrouble.value = null
    }
    val isHub = gadget.way == Way.BROADLINK && gadget.kind == GadgetKind.HUB
    // What has worked once is worth keeping. Headphones have a place of their own on the front page, as Android keeps them already.
    LaunchedEffect(state, skills) { if (state == ControlState.Ready && (skills != Skills() || isHub) && mine == null && gadget.way != Way.SOUND) model.hub.book.save(appliance) }
    val notifications = rememberNotifications()
    val held by model.hub.held.collectAsState()
    val isHeld = held.any { it.appliance.id == id }
    val vibrates by model.hub.haptics.isOn.collectAsState()
    // Once the person has said "Disconnect", the page does not hold on to the device again by itself.
    var hasLetGo by remember(control) { mutableStateOf(false) }
    var hasFailed by remember(control) { mutableStateOf(false) }
    LaunchedEffect(state, appliance, hasLetGo, doing.on == true) {
        if (state != ControlState.Ready || hasLetGo || isHub) return@LaunchedEffect
        if (gadget.way != Way.INFRARED && gadget.way != Way.SOUND) notifications.askOnce()
        model.hub.hold(appliance, control)
    }
    // A connection that breaks off, or does not come about, is felt as long as somebody looks at the page.
    LaunchedEffect(control) {
        var before = control.state.value
        control.state.collect { now ->
            if (now is ControlState.Failed && before !is ControlState.Failed && !hasFailed) model.hub.haptics.play(Buzz.FAILED)
            // It tries again every few seconds, and nobody has to feel each time.
            if (now !is ControlState.Connecting) hasFailed = now is ControlState.Failed
            before = now
        }
    }
    if (problem != null) LaunchedEffect(problem) {
        // Long sentences take longer to read.
        delay(4000L + problem!!.length * 35L)
        control.problem.value = null
    }
    if (Key.VOLUME_UP in skills.keys && gadget.way != Way.SOUND) DisposableEffect(control) {
        HardKeys.onVolume = { isUp, isDown ->
            if (isDown) model.hub.haptics.play(Buzz.KEY)
            if (isDown) control.hold(if (isUp) Key.VOLUME_UP else Key.VOLUME_DOWN) else control.release()
        }
        onDispose { HardKeys.onVolume = null }
    }
    // Goes up whenever a button has changed.
    var edition by remember { mutableIntStateOf(0) }
    var isEditing by rememberSaveable { mutableStateOf(false) }
    var touched by remember { mutableStateOf<Touched?>(null) }
    val remote by produceState<SavedRemote?>(null, gadget, edition) { value = if (gadget.way == Way.INFRARED) withContext(Dispatchers.IO) { model.hub.book.remote(gadget.key.removePrefix("ir:")) } else null }
    // The hub that sends for it. Null for the phone itself.
    val sender = gadget.details["hub"]?.takeIf { it.isNotEmpty() }?.let { key -> saved.orEmpty().firstOrNull { appliance -> appliance.ways.any { it.key == key } }?.title ?: "A hub that is not here any more" }
    var isRenaming by remember { mutableStateOf(false) }
    var isRemoving by remember { mutableStateOf(false) }
    fun leave() {
        hasLetGo = true
        model.hub.letGo(id)
        onBack()
    }
    val own = remote?.takeIf { it.scheme == null && gadget.way == Way.INFRARED }
    val edit = own?.let { PadEdit(isEditing, { key -> touched = Touched(own.remote.find(key.plain), key.plain) }) { index -> touched = Touched(index, own.remote.buttons.getOrNull(index)?.name.orEmpty()) } }
    ToolScreen(appliance.title, onBack, actions = {
        if (own != null) IconButton(onClick = { isEditing = !isEditing }) { Icon(if (isEditing) Icons.Rounded.Check else Icons.Rounded.Edit, contentDescription = if (isEditing) "Done" else "Change the buttons") }
        var isOpen by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { isOpen = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "More") }
            DropdownMenu(isOpen, { isOpen = false }) {
                @Composable
                fun Entry(text: String, action: () -> Unit) = DropdownMenuItem({ Text(text) }, {
                    isOpen = false
                    action()
                })
                Entry("Name") { isRenaming = true }
                if (appliance.ways.none { it.way == Way.INFRARED }) Entry("Add its infrared remote") { open(Tool.INFRARED, "for $id") }
                if (own != null) {
                    Entry("All buttons on one list") { open(Tool.LEARN, "edit $id ${own.id}") }
                    Entry("Share as a file") { context.shareRemote(own.remote) }
                }
                if (model.hub.haptics.isThere) Entry(if (vibrates) "Turn vibration off" else "Turn vibration on") { model.hub.haptics.turn(!vibrates) }
                if (isHeld) Entry("Disconnect", ::leave)
                if (mine != null) Entry("Remove") { isRemoving = true }
            }
        }
    }) {
        val pad = Pad(control, appliance.kind, skills, doing, state == ControlState.Ready, net, edit)
        // A remote control gets the whole window, so what there is to say goes into one line above it.
        val isRemote = pad.hasScreen && ask == null && state != ControlState.Unpaired
        if (isRemote) {
            item(key = "remote") {
                // The keyboard takes half of the window, and small windows have no room for everything.
                val isTall = LocalConfiguration.current.screenHeightDp >= 620 && !typing.isOn && !doing.wantsText
                TvPad(pad, if (isTall) Modifier.fillParentMaxHeight() else Modifier, typing) {
                    if (isEditing) return@TvPad EditLine { isEditing = false }
                    val failed = state as? ControlState.Failed
                    val canWake = "mac" in gadget.details && !gadget.way.isNear
                    StatusLine(gadget, appliance.ways, state, net?.doing ?: doing, hint, problem ?: failed?.message ?: OFFLINE.takeIf { state == ControlState.Offline } ?: netProblem, if (failed == null) "" else if (canWake) "Wake up" else "Try again", { if (canWake) control.press(Key.POWER) else control.retry() }) { way = it.key }
                }
            }
            item(key = "extras") { TvExtras(pad) }
        }
        if (!isRemote && isEditing && own != null) item(key = "editing") { EditLine { isEditing = false } }
        if (!isRemote) item(key = "head") { Head(appliance, gadget, state, remote, isAway = gadget.way == Way.SOUND && doing.on == false) }
        if (!isRemote && appliance.ways.size > 1) item(key = "ways") { WayPanel(appliance.ways, gadget, { it.way.asks && !model.hub.book.isSettled(it) }) { way = it.key } }
        if (state == ControlState.Unpaired) item(key = "pair") { PairPanel(gadget, control::pair) }
        ask?.let { question -> item(key = "ask") { AskPanel(question) } }
        if (!isRemote && hint.isNotEmpty()) item(key = "hint") { Hint(hint) }
        if (!isRemote && problem != null) item(key = "problem") { Notice(problem!!, Tone.WARNING) }
        if (!isRemote && state == ControlState.Offline) item(key = "offline") { Notice(OFFLINE, Tone.WARNING) }
        (state as? ControlState.Failed)?.takeIf { !isRemote }?.let { failed ->
            item(key = "failed") {
                val canWake = "mac" in gadget.details && !gadget.way.isNear && !control.isStrange
                Notice(failed.message, Tone.WARNING, action = if (canWake) "Wake it up" else "Try again") { if (canWake) control.press(Key.POWER) else if (control.isStrange) control.pair() else control.retry() }
            }
        }
        if (skills != Skills()) {
            if (!pad.hasScreen) item(key = "pad") { PadFor(pad) }
        } else if (state == ControlState.Connecting && hint.isEmpty() && ask == null && gadget.way.effort.isNotEmpty() && mine == null) item(key = "effort") { Hint("${gadget.way.effort}. Keep an eye on it.") }
        if (gadget.way == Way.INFRARED && net == null && pad.hasScreen) saved.orEmpty().filter { other -> other.id != id && other.ways.none { it.way == Way.INFRARED } && other.ways.any { it.way == Way.ANDROID_TV } }.takeIf { it.isNotEmpty() && appliance.ways.size == 1 && mine != null }?.let { boxes ->
            item(key = "join") {
                JoinPanel(boxes) { box ->
                    model.change {
                        model.hub.book.join(id, box.id)
                        onBack()
                        open(Tool.GADGET, box.id)
                    }
                }
            }
        }
        if (own != null && own.remote.buttons.any { it.code !is RadioCode }) {
            val missing = usual(own.remote.kind).filter { it !in own.remote.keys && it.digit == null }.map { it.label }.take(4)
            item(key = "missing") { ActionCard(Icons.Rounded.Search, "Find missing buttons", if (missing.isEmpty()) "Tries the codes that are still free, one by one" else "No code yet for ${missing.joinToString(", ")}. The app can try those that are left, one by one", Modifier.fillMaxWidth()) { open(Tool.LEARN, "edit $id ${own.id}") } }
        }
        if (gadget.way == Way.SOUND) item(key = "sound") { SoundPanel(gadget.address, model, open) }
        if (isHub) item(key = "hub") { HubPanel(gadget, saved.orEmpty(), state == ControlState.Ready || mine != null, open) }
        ((if (state == ControlState.Ready) control.line else null) as? BluetoothLine)?.gatt?.let { gatt -> item(key = "gatt") { GattPanel(gatt, control, isLight = skills != Skills()) } }
        if (own != null) item(key = "codes") { CodePanel(own.remote) { touched = Touched(it, own.remote.buttons[it].name) } }
        if (isHeld) item(key = "leave") { OutlinedButton(onClick = ::leave, Modifier.fillMaxWidth().height(48.dp), shape = MaterialTheme.shapes.medium) { Text("Disconnect") } }
        item(key = "facts") {
            FactPanel(
                "About it", fact("Way", gadget.way.label), fact("Sent by", sender), fact("Address", gadget.address.takeIf { it.isNotEmpty() }?.let { if (gadget.port > 0 && !gadget.way.isNear) "$it:${gadget.port}" else it }, true), fact("MAC address", gadget.details["mac"], true), fact("Maker", gadget.maker.takeIf { it != appliance.title }), fact("Model", gadget.model),
                fact("Kind", appliance.kind.label), *doing.facts.filter { (name) -> name !in listOf("Maker", "Model") }.map { fact(it.first, it.second) }.toTypedArray(),
            )
        }
        item(key = "journal") { JournalPanel(open, appliance.ways.mapTo(HashSet()) { it.place }) }
        if (gadget.way == Way.INFRARED) item(key = "blind") { Text("Infrared goes one way only: the device never answers, so the app cannot know whether it has listened. ${if (sender == null) "Point the phone's upper edge at it." else "Nothing may stand between it and $sender."}", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    val now = touched
    if (now != null && own != null) ButtonSheet(now, own.remote, { code -> control.run { (control.line as? IrLine)?.check(code) } }, { name ->
        touched = null
        open(Tool.LEARN, "edit $id ${own.id}" + Key.named(name)?.let { "#${it.plain}" }.orEmpty())
    }, { changed ->
        touched = null
        model.change {
            withContext(Dispatchers.IO) { model.hub.book.remote(own.id)?.let { model.hub.book.setRemote(it.copy(remote = changed)) } }
            edition++
            // Reads the codes anew.
            control.retry()
        }
    }) { touched = null }
    if (isRenaming) RenameDialog(appliance.name.ifEmpty { appliance.title }, { isRenaming = false }) { name -> model.change { if (mine == null) model.hub.book.save(appliance.copy(name = name)) else model.hub.book.update(id) { it.copy(name = name) } } }
    if (isRemoving) AlertDialog(
        onDismissRequest = { isRemoving = false }, title = { Text("Remove ${appliance.title}?") }, text = { Text("The app forgets this device and what was agreed with it. Nothing changes on the device itself.") },
        confirmButton = {
            TextButton(onClick = {
                isRemoving = false
                onBack()
                model.hub.letGo(id)
                model.change { model.hub.book.forget(appliance) }
            }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { isRemoving = false }) { Text("Cancel") } },
    )
}

private const val OFFLINE = "This phone is on no Wi-Fi. It connects by itself as soon as it is back."

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Head(appliance: Appliance, gadget: Gadget, state: ControlState, remote: SavedRemote?, isAway: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        KindTile(appliance.kind, size = 46.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(listOf(appliance.maker, appliance.model).filter { it.isNotEmpty() && !appliance.title.contains(it, ignoreCase = true) }.joinToString(" ").ifEmpty { appliance.kind.label }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Label(gadget.way.label, gadget.way.tint, icon = gadget.way.icon)
                gadget.way.path.let { (name, tint) -> if (!gadget.way.label.startsWith(name)) Label(name, tint) }
                // The frequency that the lamp flickers with.
                remote?.let { own -> (if (own.scheme != null) listOf(38_000) else own.remote.buttons.map { it.code.carrier }).map(::frequency).distinct().take(2).forEach { Label(it, Tint.SLATE) } }
            }
        }
        when (state) {
            ControlState.Connecting -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
            ControlState.Ready -> if (isAway) Label("Not connected", Tint.SLATE) else Label(if (gadget.way == Way.INFRARED) "Ready" else "Connected", Tint.GREEN)
            is ControlState.Failed -> Label("Not connected", Tint.RED)
            ControlState.Unpaired -> Label("Not paired", Tint.SLATE)
            ControlState.Offline -> Label("No Wi-Fi", Tint.SLATE)
        }
    }
}

/**
 * How a TV is, in one line above its remote control, with a small button for each way to control it.
 *
 * @param trouble what has just gone wrong, or null
 * @param action what can be done about it, or ""
 */
@Composable
private fun StatusLine(gadget: Gadget, ways: List<Gadget>, state: ControlState, doing: Doing, hint: String, trouble: String?, action: String, onAction: () -> Unit, onWay: (Gadget) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val colors = MaterialTheme.colorScheme
        if (state == ControlState.Connecting || hint.isNotEmpty()) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        else Box(Modifier.size(9.dp).background(if (state == ControlState.Ready && trouble == null) AppTheme.signals.good else AppTheme.signals.critical, CircleShape))
        Column(Modifier.weight(1f)) {
            if (trouble != null || hint.isNotEmpty()) Text(trouble ?: hint, style = MaterialTheme.typography.bodySmall, color = if (trouble != null) colors.error else colors.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
            else {
                Text(if (state == ControlState.Connecting) "Connecting…" else doing.brief().ifEmpty { if (gadget.way != Way.INFRARED) "Connected" else if (gadget.details["hub"].isNullOrEmpty()) "Point the phone at it" else "The hub sends for it" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(gadget.way.label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (action.isNotEmpty()) TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(action) }
        if (ways.size > 1) Row(Modifier.background(colors.surfaceContainer, RoundedCornerShape(14.dp)).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (one in ways) {
                val isChosen = one == gadget
                Box(
                    Modifier.size(width = 42.dp, height = 36.dp).clip(RoundedCornerShape(11.dp)).background(if (isChosen) one.way.tint.picture else Color.Transparent).selectable(isChosen, role = Role.RadioButton) { onWay(one) }.semantics { contentDescription = "${one.way.label}: ${one.way.purpose}" },
                    contentAlignment = Alignment.Center,
                ) { Icon(one.way.icon, contentDescription = null, tint = if (isChosen) one.way.tint.onPicture else colors.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
            }
        }
    }
}

/** Says that a touch changes a button now, instead of sending it. */
@Composable
private fun EditLine(onDone: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(14.dp)).background(colors.primaryContainer).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Touch a button to change it", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = colors.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = onDone) { Text("Done", color = colors.onPrimaryContainer) }
    }
}

/** What a device can do over the network, for a remote control whose buttons are infrared. Connected for as long as the page is open. */
@Composable
private fun NetPad(gadget: Gadget, kind: GadgetKind, model: ControlModel): Pad {
    val control = remember(gadget) { model.hub.control(gadget) }
    LifecycleStartEffect(control) {
        control.begin(quiet = true)
        onStopOrDispose { control.end(quiet = true) }
    }
    val state by control.state.collectAsState()
    val skills by control.skills.collectAsState()
    val doing by control.doing.collectAsState()
    return Pad(control, kind, if (state == ControlState.Ready) skills else Skills(), doing, state == ControlState.Ready)
}

/** For an infrared remote whose box is among the devices already. As one device, it has the buttons of both. */
@Composable
private fun JoinPanel(boxes: List<Appliance>, onJoin: (Appliance) -> Unit) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Speak, Apps and Keyboard on this remote", style = MaterialTheme.typography.titleSmall)
            Text("Infrared only carries buttons. If this is one of your devices on the Wi-Fi, join them, and the rest goes over the Wi-Fi from here.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (box in boxes.take(4)) OutlinedButton(onClick = { onJoin(box) }, Modifier.fillMaxWidth().height(48.dp), shape = MaterialTheme.shapes.medium) { Text("It is ${box.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** The ways to control one and the same device, each with what it is good for. They stay one device, since it has one name, one place and one power button. */
@Composable
private fun WayPanel(ways: List<Gadget>, chosen: Gadget, /** Whether it has to be paired first. */ isStrange: (Gadget) -> Boolean, onChoose: (Gadget) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${ways.size} ways to control it", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Large letters need the whole width.
        for (row in ways.chunked(if (LocalDensity.current.fontScale > 1.15f) 1 else 2)) Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (gadget in row) {
                val isChosen = gadget == chosen
                val shape = MaterialTheme.shapes.medium
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(shape).background(if (isChosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer).border(1.5.dp, if (isChosen) MaterialTheme.colorScheme.primary else Color.Transparent, shape)
                        .selectable(isChosen, role = Role.RadioButton) { onChoose(gadget) }.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconTile(gadget.way.icon, active = isChosen, size = 36.dp, tint = gadget.way.tint)
                    Column(Modifier.weight(1f)) {
                        val ink = if (isChosen) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                        Text(gadget.way.label, style = MaterialTheme.typography.titleSmall, color = ink)
                        Text(gadget.way.purpose, style = MaterialTheme.typography.bodySmall, color = if (isChosen) ink else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (isStrange(gadget)) Text("Pair it once", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

/** Stands where the remote control will be, until the person wants to pair. Before that, nothing appears on the screen of the device. */
@Composable
private fun PairPanel(gadget: Gadget, onPair: () -> Unit) {
    Panel {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            IconTile(gadget.way.icon, size = 60.dp, tint = gadget.way.tint)
            Text("Not paired with this phone", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text("${gadget.way.effort}.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Button(onClick = onPair, Modifier.fillMaxWidth().height(52.dp), shape = MaterialTheme.shapes.medium) { Text("Connect and pair") }
        }
    }
}

/** "38 kHz" or "433.92 MHz". */
fun frequency(hertz: Int): String = if (hertz >= 1_000_000) "%.2f MHz".format(hertz / 1_000_000.0) else "%.1f kHz".format(hertz / 1000.0).replace(".0 ", " ")

/** A hub does nothing by itself: it sends for the remotes that belong to it, and records new ones. */
@Composable
private fun HubPanel(hub: Gadget, all: List<Appliance>, isSaved: Boolean, open: Open) {
    val own = all.filter { appliance -> appliance.ways.any { it.details["hub"] == hub.key } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionCard(Icons.Rounded.SettingsRemote, "Find a remote", "Codes for TVs, fans and more, by brand", Modifier.weight(1f)) { if (isSaved) open(Tool.INFRARED, "via ${hub.key}") }
            ActionCard(Icons.Rounded.RadioButtonChecked, "Record a remote", "Point it at the hub and press its buttons", Modifier.weight(1f)) { if (isSaved) open(Tool.LEARN, "via ${hub.key}") }
        }
        if (own.isNotEmpty()) Section("It sends for") {
            for ((index, appliance) in own.withIndex()) {
                if (index > 0) Hairline()
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { open(Tool.GADGET, appliance.id) }.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    KindTile(appliance.kind)
                    Text(appliance.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.primaryContainer).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.TouchApp, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

/**
 * For the code that a TV shows, or for the login of the maker's app. It is a part of the page and no window of its own, so the keyboard never covers it.
 */
@Composable
private fun AskPanel(ask: Ask) {
    // The writing mark always stays behind the last digit, wherever somebody touches the boxes.
    var typed by remember(ask) { mutableStateOf(TextFieldValue()) }
    var name by remember(ask) { mutableStateOf("") }
    var password by remember(ask) { mutableStateOf("") }
    val focus = remember(ask) { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val isCode = ask.length > 0
    val isFull = if (isCode) typed.text.length == ask.length else name.isNotBlank() && password.isNotEmpty()
    fun done() {
        if (!isFull) return
        keyboard?.hide()
        ask.answer(if (isCode) listOf(typed.text) else listOf(name.trim(), password))
    }
    LaunchedEffect(ask) {
        // The page first has to be there before the keyboard comes.
        delay(150)
        if (isCode) runCatching { focus.requestFocus() }.onSuccess { keyboard?.show() }
    }
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(ask.title, style = MaterialTheme.typography.titleMedium)
            Text(ask.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (isCode) BasicTextField(
                typed, { next ->
                    val text = next.text.uppercase().filter { if (ask.isHex) it in "0123456789ABCDEF" else it.isDigit() }.take(ask.length)
                    val isNew = text != typed.text
                    typed = TextFieldValue(text, TextRange(text.length))
                    // Nobody has to look for a button after the last one.
                    if (isNew && text.length == ask.length) done()
                }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, textStyle = TextStyle(color = androidx.compose.ui.graphics.Color.Transparent), cursorBrush = SolidColor(androidx.compose.ui.graphics.Color.Transparent),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = if (ask.isHex) KeyboardType.Password else KeyboardType.Number, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { done() }),
                decorationBox = { field ->
                    Box {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (index in 0..<ask.length) {
                                val isNext = index == typed.text.length
                                Box(
                                    Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(12.dp)).background(if (isNext) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                                        .then(if (isNext) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else Modifier),
                                    contentAlignment = Alignment.Center,
                                ) { Text(typed.text.getOrNull(index)?.toString().orEmpty(), style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false) }
                            }
                        }
                        Box(Modifier.matchParentSize()) { field() }
                    }
                },
            ) else {
                PlainField(name, { name = it }, "Email address or name")
                SecretField(password, { password = it }, "Password", onGo = { done() })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { ask.answer(null) }, Modifier.weight(1f).height(48.dp), shape = MaterialTheme.shapes.medium) { Text("Cancel") }
                Button(onClick = { done() }, Modifier.weight(1f).height(48.dp), enabled = isFull, shape = MaterialTheme.shapes.medium) { Text("Connect") }
            }
        }
    }
}

@Composable
fun RenameDialog(before: String, onClose: () -> Unit, title: String = "Name", onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(before) }
    fun save() {
        val chosen = name.trim()
        onClose()
        if (chosen.isNotEmpty()) onSave(chosen)
    }
    AlertDialog(
        onDismissRequest = onClose, title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() })) },
        confirmButton = { TextButton(onClick = { save() }) { Text("Save") } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/** What each button sends, for the curious and for other programs. */
@Composable
private fun CodePanel(remote: IrRemote, onOpen: (Int) -> Unit) {
    val context = LocalContext.current
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { isOpen = !isOpen }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Codes and frequencies", style = MaterialTheme.typography.titleSmall)
                Text(count(remote.buttons.size, "button"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(if (isOpen) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = if (isOpen) "Hide" else "Show")
        }
        AnimatedVisibility(isOpen) {
            Column {
                remote.buttons.forEachIndexed { index, button ->
                    Hairline()
                    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Change this button") { onOpen(index) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (button.key ?: Key.like(button.name))?.icon?.let { Icon(it, contentDescription = null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) } ?: Spacer(Modifier.size(22.dp))
                        Column(Modifier.weight(1f)) {
                            Text(button.key?.label ?: button.label, style = MaterialTheme.typography.bodyMedium)
                            Text(button.code.summary, style = MaterialTheme.typography.bodySmall.copy(fontFamily = AppTheme.mono.fontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Label(frequency(button.code.carrier), Tint.SLATE)
                        IconButton(onClick = { context.copyText("${button.label}: code", if (button.code is RadioCode) button.code.write() else Pronto.write(button.code)) }, Modifier.size(36.dp)) { Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy the code of ${button.label}", Modifier.size(18.dp)) }
                    }
                }
            }
        }
    }
}

/** Hands a remote over as a file that other programs read as well. */
fun Context.shareRemote(remote: IrRemote) {
    val folder = File(cacheDir, "shared").apply { mkdirs() }
    val file = File(folder, remote.title.ifEmpty { "Remote" }.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(60) + ".ir")
    file.writeText(IrFile.write(remote))
    val address = FileProvider.getUriForFile(this, "$packageName.files", file)
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, address).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share ${file.name}"))
}

private val serviceNames = mapOf(0x1800 to "Generic access", 0x1801 to "Generic attribute", 0x180A to "Device information", 0x180F to "Battery", 0x180D to "Heart rate", 0x1812 to "Keyboard and mouse", 0x181A to "Environment", 0x1805 to "Time", 0x1809 to "Thermometer", 0x1816 to "Cycling", 0x1826 to "Fitness machine", 0xFE59 to "Firmware update")
private val valueNames = mapOf(
    0x2A00 to "Name", 0x2A01 to "Appearance", 0x2A04 to "Connection wishes", 0x2AA6 to "Address resolution", 0x2A05 to "Service changed", 0x2A19 to "Battery level", 0x2A29 to "Maker", 0x2A24 to "Model", 0x2A25 to "Serial number", 0x2A26 to "Firmware", 0x2A27 to "Hardware", 0x2A28 to "Software", 0x2A23 to "System ID", 0x2A50 to "Product ID",
    0x2A37 to "Heart rate", 0x2A6E to "Temperature", 0x2A6F to "Humidity", 0x2A4D to "Input", 0x2A4B to "Input format",
)

/** Everything that a Bluetooth device lets anybody read and write, for devices whose language nobody has written down. */
@Composable
private fun GattPanel(gatt: Gatt, control: Control, isLight: Boolean) {
    var isOpen by rememberSaveable { mutableStateOf(!isLight) }
    val contents = remember(gatt) { mutableStateMapOf<GattValue, ByteArray>() }
    var writing by remember { mutableStateOf<GattValue?>(null) }
    Section("Inside this device") {
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { isOpen = !isOpen }.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Bluetooth, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(if (isLight) "Its values, for the curious" else "The app does not know this device's language. These are the values that it lets anybody see and change.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Icon(if (isOpen) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = if (isOpen) "Hide" else "Show")
        }
        if (isOpen) for ((service, values) in gatt.values.groupBy { it.service }) {
            Text(serviceNames[service.short] ?: service.short?.let { Names.service(it) ?: "Service %04X".format(it) } ?: "Own service", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
            if (service.short == null) Text("$service", style = MaterialTheme.typography.labelSmall.copy(fontFamily = AppTheme.mono.fontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (value in values) {
                Hairline()
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(valueNames[value.id.short] ?: value.id.short?.let { Names.value(it) ?: "Value %04X".format(it) } ?: "Value ${value.id.toString().take(8)}", style = MaterialTheme.typography.bodyMedium)
                        contents[value]?.let { bytes -> Text(readable(bytes), style = MaterialTheme.typography.bodySmall.copy(fontFamily = AppTheme.mono.fontFamily), color = MaterialTheme.colorScheme.primary) }
                    }
                    if (value.canRead) TextButton(onClick = { control.run { gatt.read(value).let { contents[value] = it } } }) { Text("Read") }
                    if (value.canListen) TextButton(onClick = { control.run { gatt.listen(value) { contents[value] = it } } }) { Text("Follow") }
                    if (value.canWrite || value.canWriteBlind) TextButton(onClick = { writing = value }) { Text("Write") }
                }
            }
        }
    }
    writing?.let { value ->
        RenameDialog(contents[value]?.joinToString(" ") { "%02X".format(it) }.orEmpty(), { writing = null }, "Write bytes, or \"text\" in quotes") { text ->
            val bytes = if (text.length >= 2 && text.startsWith('"') && text.endsWith('"')) text.drop(1).dropLast(1).toByteArray() else text.filter { it.isLetterOrDigit() }.takeIf { it.length % 2 == 0 && it.all { char -> char in "0123456789abcdefABCDEF" } }?.chunked(2)?.map { it.toInt(16).toByte() }?.toByteArray()
            if (bytes == null) control.problem.value = "Write pairs of hexadecimal digits such as 7E 04 04 F0, or text in quotes." else control.run { gatt.write(value, bytes) }
        }
    }
}

/** As text where it is one, and always as hexadecimal digits. */
private fun readable(bytes: ByteArray): String {
    val digits = bytes.take(64).joinToString(" ") { "%02X".format(it) }
    val text = String(bytes).trimEnd('\u0000')
    return if (text.length >= 2 && text.all { it in ' '..'~' }) "“$text”  $digits" else digits.ifEmpty { "Empty" }
}
