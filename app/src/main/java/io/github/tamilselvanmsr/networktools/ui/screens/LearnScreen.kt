package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.control.BroadlinkLine
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.IrButton
import io.github.tamilselvanmsr.networktools.core.control.IrCode
import io.github.tamilselvanmsr.networktools.core.control.IrFile
import io.github.tamilselvanmsr.networktools.core.control.IrRemote
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.KnownIr
import io.github.tamilselvanmsr.networktools.core.control.RadioCode
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.platform.Quiet
import io.github.tamilselvanmsr.networktools.ui.Arrive
import io.github.tamilselvanmsr.networktools.ui.Entry
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PlainField
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import io.github.tamilselvanmsr.networktools.ui.components.icon
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What goes on while a hub waits for a button of the real remote control. */
data class Listening(val name: String, val isRadio: Boolean, /** Of a radio remote, in MHz, once the hub has found it. */ val megahertz: Double? = null, val caught: IrCode? = null, val problem: String? = null)

/** Makes remote controls out of what a hub records, of files, and of codes that people type. */
class LearnModel(application: Application) : ToolModel(application) {
    val hub = services.controls
    val buttons = mutableStateListOf<IrButton>()

    /** Whether leaving would lose something. */
    val isUnsaved: Boolean get() = buttons.isNotEmpty() && buttons.toList() != before?.buttons
    var name by mutableStateOf("")
    var kind by mutableStateOf(GadgetKind.TV)
    var isImport by mutableStateOf(false)
        private set

    /** The key of the hub that records. */
    var recorder by mutableStateOf("")
    var listening by mutableStateOf<Listening?>(null)
        private set

    /** For the remote that is being changed. */
    private var owner = ""
    var remoteId by mutableStateOf("")
        private set
    private var before: IrRemote? = null

    /** The button that the search is for, or null for whatever turns up. */
    var wanted by mutableStateOf<Key?>(null)
        private set

    /** What has been sent already, now and earlier. It comes last the next time. */
    var tried by mutableStateOf<Set<Long>>(emptySet())
        private set
    private var triedBefore: Set<Long> = emptySet()
    private var work: Job? = null
    private var line: BroadlinkLine? = null

    override fun welcome() = accept("")

    override fun accept(argument: String) {
        quit()
        buttons.clear()
        name = ""
        kind = GadgetKind.TV
        error = null
        before = null
        isImport = argument == "import"
        if (argument.startsWith("via ")) recorder = argument.removePrefix("via ")
        val isEdit = argument.startsWith("edit ")
        owner = if (isEdit) argument.removePrefix("edit ").substringBeforeLast(' ') else ""
        remoteId = if (isEdit) argument.substringAfterLast(' ').substringBefore('#') else ""
        wanted = if (isEdit) Key.named(argument.substringAfterLast(' ').substringAfter('#', "")) else null
        tried = emptySet()
        triedBefore = tried
        viewModelScope.launch(Problems.handler) {
            hub.book.load()
            if (hubs().none { it.key == recorder }) recorder = hubs().firstOrNull()?.key.orEmpty()
            if (!isEdit) return@launch
            val saved = withContext(Dispatchers.IO) { hub.book.remote(remoteId) } ?: return@launch
            before = saved.remote
            name = saved.remote.title
            kind = saved.remote.kind
            tried = saved.tried
            triedBefore = tried
            buttons.addAll(saved.remote.buttons)
            survey()
        }
    }

    fun hubs(): List<Gadget> = hub.book.all.value.orEmpty().flatMap { it.ways }.filter { it.way == Way.BROADLINK && it.kind == GadgetKind.HUB }
    private val gadget: Gadget? get() = hubs().firstOrNull { it.key == recorder }
    val hasRadio: Boolean get() = gadget?.details?.get("type")?.toIntOrNull()?.let(BroadlinkLine::family).let { it == BroadlinkLine.Family.PRO || it == BroadlinkLine.Family.PRO4 }

    /** Waits for the button on the real remote. */
    fun listen(name: String, isRadio: Boolean = listening?.isRadio ?: false) {
        val gadget = gadget ?: return
        work?.cancel()
        listening = Listening(name, isRadio)
        work = viewModelScope.launch(Problems.handler) {
            try {
                val caught = withContext(Dispatchers.IO) {
                    val line = line?.takeIf { it.gadget == gadget && it.isAlive } ?: BroadlinkLine(gadget, hub.binder()).also {
                        line?.close()
                        it.open(Quiet)
                        line = it
                    }
                    val goesOn = { isActive }
                    if (isRadio) line.learnRadio(isActive = goesOn) { found -> listening = listening?.copy(megahertz = found) } else line.learn(isActive = goesOn)
                }
                listening = listening?.copy(caught = caught, problem = if (caught == null) "Nothing has arrived. Hold the remote closer, and press the button once for a moment." else null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                listening = listening?.copy(problem = failure.friendly())
            }
        }
    }

    /** The codes that no button has yet, and how far the search has come. */
    var free by mutableStateOf<List<KnownIr>>(emptyList())
        private set
    var at by mutableIntStateOf(-1)
        private set
    var goesOn by mutableStateOf(false)
        private set
    private var trying: Job? = null

    /** Looks once more what is left to try. */
    fun survey() {
        halt()
        free = IrRemote("", "", kind, buttons.toList()).free().sortedBy { it.command in tried }
        at = -1
    }

    /** Begins with the most likely ones again, for when the device could not have reacted the last time. */
    fun startOver() {
        tried = emptySet()
        survey()
    }

    /** Sends the next code that is still free. @param isSteady goes on by itself until somebody says stop */
    fun tryNext(isSteady: Boolean) {
        halt()
        goesOn = isSteady
        trying = viewModelScope.launch(Problems.handler) {
            do {
                if (at >= free.lastIndex) break
                at++
                tried = tried + free[at].command
                check(free[at])
                if (isSteady) delay(1_800)
            } while (isSteady)
            goesOn = false
        }
    }

    fun halt() {
        trying?.cancel()
        goesOn = false
    }

    /** Sends what has just been recorded, to see whether the device takes it. */
    fun check(code: IrCode) {
        viewModelScope.launch(Problems.handler) {
            try {
                withContext(Dispatchers.IO) {
                    val line = line
                    if (line != null) if (code is RadioCode) line.send(code) else line.send(code.press()) else hub.beam(if (hub.infrared.isThere && code !is RadioCode) "" else recorder).use {
                        it.open(Quiet)
                        if (code is RadioCode) it.send(code) else it.send(code.press())
                    }
                }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                if (listening != null) listening = listening?.copy(problem = failure.friendly()) else error = failure.friendly()
            }
        }
    }

    fun quit() {
        halt()
        val (id, sent) = remoteId to tried
        if (id.isNotEmpty() && sent != triedBefore) {
            triedBefore = sent
            viewModelScope.launch(Dispatchers.IO + Problems.handler) { hub.book.remote(id)?.let { hub.book.setRemote(it.copy(tried = sent)) } }
        }
        work?.cancel()
        listening = null
        line?.let { old -> viewModelScope.launch(Dispatchers.IO + Problems.handler) { runCatching { old.close() } } }
        line = null
    }

    fun put(name: String, code: IrCode) {
        val key = Key.named(name)
        val at = buttons.indexOfFirst { it.name.equals(name, ignoreCase = true) || key != null && it.key == key }
        if (at >= 0) buttons[at] = buttons[at].copy(code = code) else buttons.add(IrButton(name, code))
    }

    /** Takes over a file with codes. */
    fun read(source: Uri) {
        viewModelScope.launch(Problems.handler) {
            try {
                val resolver = getApplication<Application>().contentResolver
                val (title, text) = withContext(Dispatchers.IO) {
                    val title = resolver.query(source, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
                    val bytes = (resolver.openInputStream(source) ?: throw IOException("The file could not be opened")).use { it.readNBytesUpTo(4 * 1024 * 1024) }
                    title to String(bytes)
                }
                val found = IrFile.read(text)
                if (found.isEmpty()) throw IOException("There are no codes in this file that the app can read. It takes .ir files and lists with Pronto or Broadlink codes.")
                found.forEach { put(it.name, it.code) }
                if (name.isBlank()) name = title.substringBeforeLast('.').replace('_', ' ').trim()
                error = null
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                error = failure.friendly()
            }
        }
    }

    private fun java.io.InputStream.readNBytesUpTo(most: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (out.size() < most) {
            val count = read(buffer)
            if (count < 0) break
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }

    /** @param text one code, or several lines with names @return whether it could be read */
    fun type(name: String, text: String): Boolean {
        val one = IrFile.code(text)
        if (one != null) put(name.ifBlank { "Button ${buttons.size + 1}" }, one) else IrFile.read(text).ifEmpty { return false }.forEach { put(it.name, it.code) }
        return true
    }

    /** @param then gets the device's place in the book */
    fun save(then: (String) -> Unit) {
        val old = before
        // The name of a known remote is made of two parts, which stay unless somebody types a new one.
        val remote = if (old != null && old.title == name.trim()) old.copy(kind = kind, buttons = buttons.toList()) else IrRemote(name.trim().ifEmpty { "Own ${kind.label}" }, "", kind, buttons.toList())
        // What the phone cannot send itself goes out through the hub.
        val needsHub = !hub.infrared.isThere || buttons.any { it.code is RadioCode }
        viewModelScope.launch(Problems.handler) {
            try {
                if (remoteId.isNotEmpty()) {
                    withContext(Dispatchers.IO) { hub.book.remote(remoteId)?.let { hub.book.setRemote(it.copy(remote = remote, tried = tried)) } }
                    triedBefore = tried
                    hub.book.update(owner) { whole -> whole.copy(ways = whole.ways.map { if (it.key == "ir:$remoteId") it.copy(maker = remote.brand, model = remote.model, kind = remote.kind, details = if (needsHub && recorder.isNotEmpty()) it.details + ("hub" to recorder) else it.details) else it }) }
                    hub.forgetLine("ir:$remoteId")
                    quit()
                    then(owner)
                } else {
                    val id = hub.book.add(remote, if (needsHub) recorder else "")
                    quit()
                    then(id)
                }
            } catch (failure: IOException) {
                error = failure.friendly()
            }
        }
    }

    override fun onCleared() {
        runCatching { line?.close() }
    }
}

/** The buttons that most remote controls of a kind have. */
internal fun usual(kind: GadgetKind): List<Key> = when (kind) {
    GadgetKind.FAN, GadgetKind.CLIMATE -> listOf(Key.POWER, Key.SPEED_UP, Key.SPEED_DOWN, Key.SPEED, Key.SWING, Key.TIMER, Key.MODE, Key.BOOST, Key.NATURAL, Key.NIGHT, Key.LIGHT, Key.REVERSE, Key.D1, Key.D2, Key.D3, Key.D4, Key.D5, Key.D6)
    GadgetKind.LIGHT -> listOf(Key.POWER_ON, Key.POWER_OFF, Key.BRIGHTER, Key.DIMMER, Key.WARMER, Key.COOLER, Key.RED, Key.GREEN, Key.BLUE, Key.YELLOW, Key.WHITE, Key.NIGHT, Key.MODE, Key.TIMER)
    GadgetKind.SPEAKER, GadgetKind.HEADSET -> listOf(Key.POWER, Key.VOLUME_UP, Key.VOLUME_DOWN, Key.MUTE, Key.PLAY_PAUSE, Key.NEXT, Key.PREVIOUS, Key.SOURCE, Key.BLUETOOTH, Key.HDMI, Key.OPTICAL, Key.AUX, Key.BASS_UP, Key.BASS_DOWN, Key.EQUALIZER)
    GadgetKind.AIR -> listOf(Key.POWER_ON, Key.POWER_OFF, Key.TEMPERATURE_UP, Key.TEMPERATURE_DOWN, Key.MODE, Key.SPEED, Key.SWING, Key.TIMER)
    else -> listOf(Key.POWER, Key.SOURCE, Key.MUTE, Key.VOLUME_UP, Key.VOLUME_DOWN, Key.HOME, Key.CHANNEL_UP, Key.CHANNEL_DOWN, Key.MENU, Key.UP, Key.DOWN, Key.OK, Key.LEFT, Key.RIGHT, Key.BACK, Key.PLAY, Key.PAUSE, Key.INFO, Key.D1, Key.D2, Key.D3, Key.D4, Key.D5, Key.D6, Key.D7, Key.D8, Key.D9, Key.D0)
}

private val kinds = listOf(GadgetKind.TV, GadgetKind.FAN, GadgetKind.LIGHT, GadgetKind.SPEAKER, GadgetKind.BOX, GadgetKind.AIR, GadgetKind.PROJECTOR, GadgetKind.PLAYER, GadgetKind.CLIMATE, GadgetKind.OTHER)

@Composable
fun LearnScreen(entry: Entry, onBack: () -> Unit, swap: Open, model: LearnModel = viewModel()) {
    Arrive(model, entry)
    val saved by model.hub.book.all.collectAsState()
    val hubs = remember(saved) { model.hubs() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source -> source?.let(model::read) }
    var isTyping by remember { mutableStateOf<String?>(null) }
    var isNaming by remember { mutableStateOf(false) }
    var isLeaving by remember { mutableStateOf(false) }
    KeepAwake(model.listening != null)
    val leave = {
        model.quit()
        onBack()
    }
    BackHandler(enabled = model.isUnsaved) { isLeaving = true }
    ToolScreen(if (model.remoteId.isNotEmpty()) "Change the buttons" else if (model.isImport) "Import a remote" else Tool.LEARN.title, { if (model.isUnsaved) isLeaving = true else leave() }, footer = {
        if (model.buttons.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Button(onClick = { model.save { swap(Tool.GADGET, it) } }, Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp).height(50.dp), shape = MaterialTheme.shapes.medium) { Text("Save the remote with ${count(model.buttons.size, "button")}") }
        }
    }) {
        model.error?.let { item(key = "error") { Notice(it, Tone.WARNING) } }
        if (hubs.isEmpty() && !model.isImport) item(key = "nohub") {
            Notice("Phones can send infrared, but none of them can receive it. A Broadlink hub on your Wi-Fi hears the remote for the app and tells its frequency and code: scan once with the hub turned on, and open it, then it is offered here. Without one, open a file or paste codes from the web.")
        } else if (hubs.size > 1) item(key = "hubs") { Choices(hubs, hubs.firstOrNull { it.key == model.recorder } ?: hubs.first(), { model.recorder = it.key }, title = "Record with") { it.title } }
        if (model.free.isNotEmpty()) item(key = "free") { FreeCodes(model) }
        item(key = "bring") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, Modifier.weight(1f).height(48.dp), shape = MaterialTheme.shapes.medium) {
                    Icon(Icons.Rounded.FileOpen, contentDescription = null, Modifier.size(18.dp))
                    Text("Open a file", Modifier.padding(start = 8.dp), maxLines = 1)
                }
                OutlinedButton(onClick = { isTyping = "" }, Modifier.weight(1f).height(48.dp), shape = MaterialTheme.shapes.medium) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, Modifier.size(18.dp))
                    Text("Paste codes", Modifier.padding(start = 8.dp), maxLines = 1)
                }
            }
        }
        item(key = "name") { PlainField(model.name, { model.name = it }, "Name of the device") }
        item(key = "kind") { Choices(kinds, model.kind, { model.kind = it }) { it.label } }
        val canRecord = hubs.isNotEmpty()
        val shown = usual(model.kind)
        if (canRecord || !model.isImport) {
            item(key = "keys") { SectionTitle(if (canRecord) "Touch a button to record it" else "Touch a button to enter its code") }
            items(shown.chunked(3), key = { "keys-" + it.first().name }) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (key in row) KeyTile(key, model.buttons.any { it.key == key }, Modifier.weight(1f)) { if (canRecord) model.listen(key.plain) else isTyping = key.plain }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            item(key = "add") {
                TextButton(onClick = { isNaming = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(18.dp))
                    Text("Another button", Modifier.padding(start = 8.dp))
                }
            }
        }
        if (model.buttons.isNotEmpty()) learned(model)
    }
    if (isLeaving) AlertDialog(
        onDismissRequest = { isLeaving = false }, title = { Text("Leave without saving?") }, text = { Text("${count(model.buttons.size, "button")} would be lost.") },
        confirmButton = {
            TextButton(onClick = {
                isLeaving = false
                leave()
            }) { Text("Leave", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { isLeaving = false }) { Text("Stay") } },
    )
    model.listening?.let { ListenDialog(it, model, shown = usual(model.kind)) }
    isTyping?.let { name -> TypeDialog(name, { isTyping = null }, model::type) }
    if (isNaming) RenameDialog("", { isNaming = false }, "Name of the button") { if (hubs.isNotEmpty()) model.listen(it) else isTyping = it }
}

/** The buttons that a remote may have besides those that people have published, such as for speech or an app. */
private val rare = listOf(Key.HOME, Key.ASSISTANT, Key.APPS, Key.NETFLIX, Key.YOUTUBE, Key.PRIME, Key.DISNEY, Key.SETTINGS, Key.SEARCH, Key.GUIDE, Key.INFO, Key.SOURCE, Key.MENU, Key.LIVE_TV, Key.AUDIO, Key.SUBTITLE, Key.MUTE, Key.LAST, Key.ASPECT, Key.SLEEP)

/** What a button is most likely for, those that nearly every remote has first. */
internal fun likely(kind: GadgetKind): List<Key> = (usual(kind) + when (kind) {
    GadgetKind.TV, GadgetKind.BOX, GadgetKind.PROJECTOR, GadgetKind.PLAYER -> rare + listOf(Key.PLAY_PAUSE, Key.STOP, Key.PREVIOUS, Key.NEXT, Key.REWIND, Key.FORWARD, Key.RECORD, Key.EXIT, Key.PICTURE, Key.EQUALIZER, Key.FREEZE, Key.TIMER, Key.TELETEXT, Key.RED, Key.GREEN, Key.YELLOW, Key.BLUE, Key.DASH, Key.USB, Key.HDMI, Key.EJECT, Key.POWER_ON, Key.POWER_OFF)
    else -> Key.entries
}).distinctBy { it.label }

/** What has to be on the screen, so that a button can do anything at all. */
private fun advice(wanted: Collection<Key>): String = when {
    wanted.any { it in listOf(Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT, Key.OK, Key.BACK) } -> "Arrows, OK and Back do nothing until a menu is on the screen. Open one first, and again whenever it has closed by itself."
    wanted.any { it.digit != null || it == Key.CHANNEL_UP || it == Key.CHANNEL_DOWN } -> "Numbers and channels only work while the TV is on its own antenna or cable input."
    else -> ""
}

/** Tries the codes that are still free. The device tells by what it does which button each of them is. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FreeCodes(model: LearnModel) {
    var isFound by remember { mutableStateOf(false) }
    var chosen by remember { mutableIntStateOf(-1) }
    var isNaming by remember { mutableStateOf(false) }
    fun name(name: String) {
        model.free.getOrNull(chosen)?.let { model.put(name, it) }
        isFound = false
    }
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (isFound) "Which one was it?" else model.wanted?.let { "Find “${it.label}”" } ?: "Find missing buttons", style = MaterialTheme.typography.titleMedium)
            if (!isFound) {
                Text("The real remote may have buttons whose codes nobody has published. The app sends the ${model.free.size} codes that are still free, one by one. Watch the device, and say when something happens. A code may also open a menu or change a setting, so stop when that is not what you want.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val before = model.free.count { it.command in model.tried }
                if (model.at < 0 && before > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$before of them were sent before and come last.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = model::startOver) { Text("Start over") }
                }
                val setting = advice(model.wanted?.let(::listOf) ?: usual(model.kind).filter { key -> model.buttons.none { it.key == key } })
                if (setting.isNotEmpty()) {
                    val menu = model.buttons.firstOrNull { it.key == Key.MENU } ?: model.buttons.firstOrNull { it.key == Key.SOURCE }
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.primaryContainer).padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(setting, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        if (menu != null && setting.startsWith("Arrows")) TextButton(onClick = { model.check(menu.code) }) { Text("Open", color = MaterialTheme.colorScheme.onPrimaryContainer) }
                    }
                }
                if (model.at >= 0) {
                    LinearProgressIndicator(progress = { (model.at + 1f) / model.free.size }, Modifier.fillMaxWidth())
                    Text("${model.at + 1} of ${model.free.size} · ${model.free[model.at].summary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { model.tryNext(isSteady = false) }, Modifier.weight(1f).height(50.dp), enabled = !model.goesOn && model.at < model.free.lastIndex, shape = MaterialTheme.shapes.medium) { Text("Next one", maxLines = 1) }
                    OutlinedButton(onClick = { if (model.goesOn) model.halt() else model.tryNext(isSteady = true) }, Modifier.weight(1f).height(50.dp), enabled = model.goesOn || model.at < model.free.lastIndex, shape = MaterialTheme.shapes.medium) { Text(if (model.goesOn) "Stop" else "One by one", maxLines = 1) }
                }
                Button(onClick = {
                    model.halt()
                    chosen = model.at
                    isFound = true
                }, Modifier.fillMaxWidth().height(50.dp), enabled = model.at >= 0, shape = MaterialTheme.shapes.medium) { Text("Something happened") }
            } else {
                Text("Send them again until it happens once more.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (index in maxOf(0, model.at - 2)..model.at) Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (index == chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh).clickable {
                        chosen = index
                        model.check(model.free[index])
                    }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (index == model.at) "The last one" else if (index == model.at - 1) "The one before" else "Two before", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Icon(Icons.Rounded.SettingsRemote, contentDescription = "Send again", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Text("What did it do?", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val open = (listOfNotNull(model.wanted) + likely(model.kind)).distinct().filter { key -> model.buttons.none { it.key == key } }
                    for (key in open) AssistChip(onClick = { name(key.plain) }, label = { Text(key.label) }, leadingIcon = key.icon?.let { picture -> ({ Icon(picture, contentDescription = null, Modifier.size(18.dp)) }) })
                    AssistChip(onClick = { isNaming = true }, label = { Text("Something else…") })
                }
                TextButton(onClick = { isFound = false }) { Text("It was nothing, go on") }
            }
        }
    }
    if (isNaming) RenameDialog("", { isNaming = false }, "Name of the button", ::name)
}

private fun LazyListScope.learned(model: LearnModel) {
    item(key = "learned") { SectionTitle("Its codes", trailing = "${model.buttons.size}") }
    itemsIndexed(model.buttons, key = { index, button -> "button-$index-${button.name}" }) { index, button ->
        ListRow(index == 0, index == model.buttons.lastIndex) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (button.key ?: Key.like(button.name))?.icon?.let { Icon(it, contentDescription = null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) } ?: Spacer(Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text(button.key?.label ?: button.label, style = MaterialTheme.typography.titleSmall)
                    Text(button.code.summary, style = MaterialTheme.typography.bodySmall.copy(fontFamily = AppTheme.mono.fontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Label(frequency(button.code.carrier), Tint.SLATE)
                IconButton(onClick = { model.check(button.code) }, Modifier.size(40.dp)) { Icon(Icons.Rounded.SettingsRemote, contentDescription = "Send ${button.label}", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) }
                IconButton(onClick = { model.buttons.removeAt(index) }, Modifier.size(40.dp)) { Icon(Icons.Rounded.Delete, contentDescription = "Remove ${button.label}", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
internal fun KeyTile(key: Key, isKnown: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 64.dp).clip(MaterialTheme.shapes.medium).background(if (isKnown) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick).padding(6.dp)) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val picture = key.icon
            if (picture != null) Icon(picture, contentDescription = null, Modifier.size(22.dp), tint = if (isKnown) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
            else if (key.digit != null) Text("${key.digit}", style = MaterialTheme.typography.titleLarge)
            if (key.digit == null) Text(key.label, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (isKnown) Icon(Icons.Rounded.CheckCircle, contentDescription = "Recorded", Modifier.align(Alignment.TopEnd).size(16.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

/** Waits together with the hub, and shows what has come in. */
@Composable
private fun ListenDialog(state: Listening, model: LearnModel, shown: List<Key>) {
    val caught = state.caught
    val label = Key.named(state.name)?.label ?: state.name
    val next = shown.firstOrNull { key -> key.plain != state.name && model.buttons.none { it.key == key } }
    AlertDialog(
        onDismissRequest = model::quit,
        title = { Text(if (caught == null) "Record “$label”" else "Got it") },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (model.hasRadio && caught == null) Choices(listOf(false, true), state.isRadio, { model.listen(state.name, it) }) { if (it) "Radio" else "Infrared" }
                when {
                    caught != null -> {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AppTheme.signals.good, modifier = Modifier.size(52.dp))
                        Label(frequency(caught.carrier), Tint.TEAL, style = MaterialTheme.typography.titleMedium)
                        Text(caught.summary, style = AppTheme.mono, textAlign = TextAlign.Center)
                        state.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    }
                    state.problem != null -> Text(state.problem, style = MaterialTheme.typography.bodyMedium)
                    else -> {
                        Ripples()
                        Text(
                            if (!state.isRadio) "Point the remote at the hub from a hand's width away, and press the button once."
                            else if (state.megahertz == null) "Hold the button down until the hub has found the frequency."
                            else "Found %.2f MHz. Let go, and now press the button shortly, a few times.".format(state.megahertz),
                            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (caught != null) Row {
                TextButton(onClick = { model.check(caught) }) { Text("Test") }
                Button(onClick = {
                    model.put(state.name, caught)
                    if (next != null) model.listen(next.plain) else model.quit()
                }) { Text(if (next != null) "Next: ${next.label}" else "Keep") }
            } else if (state.problem != null) Button(onClick = { model.listen(state.name) }) { Text("Try again") }
        },
        dismissButton = {
            TextButton(onClick = {
                if (caught != null) model.put(state.name, caught)
                model.quit()
            }) { Text(if (caught != null) "Keep and end" else "Cancel") }
        },
    )
}

/** Rings that run together: something is on its way in. */
@Composable
private fun Ripples() {
    val color = MaterialTheme.colorScheme.primary
    val wave by rememberInfiniteTransition(label = "ripples").animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "wave")
    Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) { for (ring in 0..2) ((wave + ring / 3f) % 1f).let { drawCircle(color.copy(alpha = 0.4f * it), size.minDimension / 2 * (1f - 0.6f * it)) } }
        Box(Modifier.size(48.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.RadioButtonChecked, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary) }
    }
}

@Composable
private fun TypeDialog(name: String, onClose: () -> Unit, onDone: (String, String) -> Boolean) {
    var title by remember { mutableStateOf(name) }
    var text by remember { mutableStateOf("") }
    var isWrong by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose, title = { Text(if (name.isEmpty()) "Paste codes" else "Code for “${Key.named(name)?.label ?: name}”") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (name.isEmpty()) OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Name of the button") }, singleLine = true, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences))
                OutlinedTextField(
                    text, {
                        text = it
                        isWrong = false
                    }, Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 240.dp), label = { Text("Code") }, textStyle = AppTheme.mono, shape = MaterialTheme.shapes.medium, isError = isWrong,
                    supportingText = { Text(if (isWrong) "This is none of the forms that the app knows" else "Pronto (0000 006D …), Broadlink (JgBQ…), or \"NEC 4 8\". Several at once: one line each, with the name in front.") },
                )
            }
        },
        confirmButton = { Button(onClick = { if (onDone(title.trim(), text)) onClose() else isWrong = true }, enabled = text.isNotBlank()) { Text("Take over") } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
