package io.github.tamilselvanmsr.networktools.ui.screens

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ControlCamera
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsInputHdmi
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tamilselvanmsr.networktools.core.control.AndroidTvLine
import io.github.tamilselvanmsr.networktools.core.control.Choice
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.IrLine
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.TvPlaces
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.platform.Control
import io.github.tamilselvanmsr.networktools.ui.components.DirectionRing
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.RemoteKey
import io.github.tamilselvanmsr.networktools.ui.components.Rocker
import io.github.tamilselvanmsr.networktools.ui.components.Touchpad
import io.github.tamilselvanmsr.networktools.ui.components.Way4
import io.github.tamilselvanmsr.networktools.ui.components.appColor
import io.github.tamilselvanmsr.networktools.ui.components.appPicture
import io.github.tamilselvanmsr.networktools.ui.components.color
import io.github.tamilselvanmsr.networktools.ui.components.felt
import io.github.tamilselvanmsr.networktools.ui.components.icon
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import kotlinx.coroutines.launch

/** What the page of a device with a screen shows in the middle. */
private enum class Face(val title: String) { SOUND("Volume"), REMOTE("Arrows"), TOUCH("Touchpad"), NUMBERS("Numbers"), APPS("Apps"), INPUTS("Inputs") }

private val Face.icon: ImageVector
    get() = when (this) {
        Face.SOUND -> Icons.AutoMirrored.Rounded.VolumeUp
        Face.REMOTE -> Icons.Rounded.ControlCamera
        Face.TOUCH -> Icons.Rounded.TouchApp
        Face.NUMBERS -> Icons.Rounded.Dialpad
        Face.APPS -> Icons.Rounded.Apps
        Face.INPUTS -> Icons.Rounded.SettingsInputHdmi
    }

/** Whether a device is best served with arrows or a pointer: a TV, a box, a projector, or a computer that takes the phone for a keyboard. */
val Pad.hasScreen: Boolean get() = skills.climate == null && kind != GadgetKind.FAN && skills.speeds == 0 && (Key.UP in this && Key.OK in this || skills.pointer || isPartial)

/** Whether it is the infrared remote of something with a screen, which looks like one also while some of its buttons are still unknown. */
private val Pad.isPartial: Boolean get() = control.gadget.way == Way.INFRARED && kind in listOf(GadgetKind.TV, GadgetKind.BOX, GadgetKind.PROJECTOR) && (skills.keys.size > 2 || edit?.isOn == true)

/** Buttons that have a place on the page although they have no code yet. Whoever changes the buttons sees all that a remote control usually has. */
private val Pad.expected: Set<Key>
    get() = if (!isPartial) emptySet() else buildSet {
        addAll(listOf(Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT, Key.OK))
        for (pair in listOf(listOf(Key.VOLUME_UP, Key.VOLUME_DOWN), listOf(Key.CHANNEL_UP, Key.CHANNEL_DOWN))) if (edit?.isOn == true || pair.any { it in this@expected }) addAll(pair)
        if (edit?.isOn == true) addAll(listOf(Key.POWER, Key.BACK, Key.HOME, Key.MENU, Key.MUTE, Key.SOURCE) + Key.digits)
    }

/** What is drawn faintly. A key without a code leads to where it gets one. */
private val Pad.missing: Set<Key> get() = expected - skills.keys
private infix fun Pad.draws(key: Key) = key in this || key in expected
private fun Pad.slots(vararg keys: Key): List<Key> = expected.let { more -> keys.filter { it in this || it in more } }

/** Whether somebody writes on the TV. The page needs to know, since the keyboard takes half of the window. */
class TvTyping {
    var isOn by mutableStateOf(false)
}

/**
 * The remote control for everything with a screen. All of it fits into the window, so that nobody has to scroll to a button. The numbers and the
 * touchpad take the place of the arrows, and the apps that of everything below the first row.
 *
 * @param modifier gives it the height of the window. Without that, it takes what it needs
 * @param status a line at the top that says how the device is, or null
 */
@Composable
fun TvPad(pad: Pad, modifier: Modifier = Modifier, typing: TvTyping = remember { TvTyping() }, status: (@Composable () -> Unit)? = null) {
    // Speech, apps and writing go over the network, also where the buttons are infrared.
    val far = pad.net ?: pad
    val apps = far.choices("Apps").values.flatten()
    val others = pad.skills.choices.filter { it.group != "Apps" && it.group != IrLine.BUTTONS }
    val faces = buildList {
        // A receiver has menus as well, but people turn it up and down far more often.
        if (pad.kind.isSound && pad.skills.volume) add(Face.SOUND)
        if (pad draws Key.UP) add(Face.REMOTE)
        if (pad.skills.pointer) add(Face.TOUCH)
        if (pad draws Key.D1) add(Face.NUMBERS)
        if (apps.isNotEmpty() || far.skills.links) add(Face.APPS)
        if (others.isNotEmpty()) add(Face.INPUTS)
    }
    val usual = faces.firstOrNull() ?: Face.REMOTE
    var chosen by rememberSaveable { mutableStateOf<Face?>(null) }
    val face = chosen?.takeIf { it in faces } ?: usual
    val scope = rememberCoroutineScope()
    val talk = remember(far.control) { Talk(far.control) }
    val hunt = remember(far.control) { AppHunt(far.control) }
    DisposableEffect(talk) {
        onDispose {
            talk.stop()
            hunt.stop()
        }
    }
    val ear = rememberPermissions(listOf(Manifest.permission.RECORD_AUDIO))
    // Whoever has just allowed the microphone wants to speak, and not to touch the button again.
    var wantsToTalk by remember { mutableStateOf(false) }
    LaunchedEffect(ear.granted, wantsToTalk) {
        if (!ear.granted || !wantsToTalk) return@LaunchedEffect
        wantsToTalk = false
        scope.launch { talk.begin() }
    }
    fun speak() {
        if (talk.level != null) talk.stop() else if (ear.granted) scope.launch { talk.begin() } else {
            wantsToTalk = true
            ear.request()
        }
    }
    val isWriting = far.skills.text && (typing.isOn || far.doing.wantsText)
    // An app is open now, or its page in the store. Either way the next thing is an arrow.
    fun open(app: Choice) {
        far.control.run { it.choose(app) }
        chosen = null
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val isFixed = constraints.hasBoundedHeight
        val place = TvPlaces.of(if (isFixed) maxHeight.value else null, maxWidth.value, hasStatus = status != null, isWriting, appCount = apps.count { it.isThere }, hasPlayer = pad.playerKeys.isNotEmpty(), letters = LocalDensity.current.fontScale)
        Column(if (isFixed) Modifier.fillMaxHeight() else Modifier, verticalArrangement = Arrangement.spacedBy(TvPlaces.GAP.dp)) {
            if (status != null) Box(Modifier.fillMaxWidth().height(place.status.dp), contentAlignment = Alignment.CenterStart) { status() }
            Surface(Modifier.fillMaxWidth().then(if (isFixed) Modifier.weight(1f) else Modifier), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(horizontal = TvPlaces.SIDE.dp, vertical = TvPlaces.EDGE.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = if (isFixed) Arrangement.SpaceBetween else Arrangement.spacedBy(14.dp)) {
                    FirstRow(pad, faces, face, usual, place, talk, typing, ::speak) { chosen = if (it == face) null else it }
                    if (isWriting) TypeField(far, isWanted = typing.isOn)
                    if (face == Face.APPS || face == Face.INPUTS) Column(Modifier.fillMaxWidth().then(if (isFixed) Modifier.weight(1f).padding(top = 10.dp).verticalScroll(rememberScrollState()) else Modifier), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (face == Face.APPS) AppBoard(far, apps, hunt, ::open) else ChoiceGroups(pad, others.groupBy { it.group })
                    } else {
                        Stage(pad, face, place, talk)
                        val row = pad.secondRow
                        if (row.isNotEmpty()) Row(Modifier.fillMaxWidth()) {
                            for (key in row) PadKey(pad, key, Modifier.weight(1f), place.second.dp, tint = if (key == Key.MUTE && far.doing.muted == true) MaterialTheme.colorScheme.error else key.color)
                        }
                        if (place.hasPlayer) MediaKeys(pad, place.player.dp, hasMore = false)
                        if (place.appRows > 0) AppRows(apps.filter { it.isThere }.take(place.appRows * TvPlaces.APPS), far.doing.scene, ::open)
                    }
                }
            }
        }
    }
}

/** Power, speaking and writing, and what else can stand in the middle. */
@Composable
private fun FirstRow(pad: Pad, faces: List<Face>, face: Face, usual: Face, place: TvPlaces, talk: Talk, typing: TvTyping, onSpeak: () -> Unit, onFace: (Face) -> Unit) {
    val lit = MaterialTheme.colorScheme.primary
    val far = pad.net ?: pad
    val count = pad.powerKeys.size + (if (Key.ASSISTANT in pad || far.skills.voice) 1 else 0) + (if (far.skills.text) 1 else 0) + faces.count { it != usual }
    if (count == 0) return
    val size = minOf(place.first, place.width / count - 6)
    Row(Modifier.fillMaxWidth()) {
        for (key in pad.powerKeys) PadKey(pad, key, Modifier.weight(1f), size.dp, caption = place.hasCaptions)
        if (Key.ASSISTANT in pad || far.skills.voice) {
            if (far.skills.voice) RemoteKey("Speak", onSpeak, {}, Modifier.weight(1f), Key.ASSISTANT.icon, tint = if (talk.level != null) lit else null, size = size.dp, caption = place.hasCaptions)
            else PadKey(pad, Key.ASSISTANT, Modifier.weight(1f), size.dp, caption = place.hasCaptions)
        }
        if (far.skills.text) RemoteKey("Keyboard", { typing.isOn = !typing.isOn }, {}, Modifier.weight(1f), Icons.Rounded.Keyboard, tint = if (typing.isOn) lit else null, size = size.dp, caption = place.hasCaptions)
        for (other in faces) if (other != usual) RemoteKey(other.title, { onFace(other) }, {}, Modifier.weight(1f), other.icon, tint = if (other == face) lit else null, size = size.dp, caption = place.hasCaptions)
    }
}

/** The arrows with the volume and the channels at their sides, as on a remote control in the hand. The numbers and the touchpad appear in the same place. */
@Composable
private fun Stage(pad: Pad, face: Face, place: TvPlaces, talk: Talk) {
    val side = place.stage.dp
    if (talk.level != null) return Box(Modifier.fillMaxWidth().height(side), contentAlignment = Alignment.Center) { TalkPanel(talk) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Says why speaking did not work.
        TalkPanel(talk)
        if (face == Face.TOUCH) return@Column Touchpad({ x, y -> move(pad, x, y) }, { pad.control.run { it.click() } }, { y -> pad.control.run("scroll") { it.scroll(y) } }, Modifier.fillMaxWidth().height(side)) {
            Text("Tap to click, two fingers to scroll", Modifier.align(Alignment.BottomCenter).padding(14.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().widthIn(max = 440.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val hasChannels = pad draws Key.CHANNEL_UP
            Box(Modifier.width(place.rocker.dp), contentAlignment = Alignment.Center) {
                if (pad draws Key.VOLUME_UP) Rocker("Vol", Icons.Rounded.Add, Icons.Rounded.Remove, Key.VOLUME_UP.label, Key.VOLUME_DOWN.label, { pad.hold(if (it) Key.VOLUME_UP else Key.VOLUME_DOWN) }, pad.control::release, Modifier.height(side), width = place.rocker.dp, value = (pad.net ?: pad).doing.let { if (it.muted == true) "Muted" else it.volume?.toString().orEmpty() }, isMoreFaint = Key.VOLUME_UP in pad.missing, isLessFaint = Key.VOLUME_DOWN in pad.missing)
            }
            when (face) {
                Face.SOUND -> Box(Modifier.size(side), contentAlignment = Alignment.Center) { VolumeDial(pad) }
                Face.NUMBERS -> NumberPad(pad, side)
                else -> {
                    val ways = mapOf(Way4.UP to Key.UP, Way4.RIGHT to Key.RIGHT, Way4.DOWN to Key.DOWN, Way4.LEFT to Key.LEFT)
                    DirectionRing({ pad.hold(it?.let(ways::getValue) ?: Key.OK) }, pad.control::release, Modifier.size(side), faint = (ways + (null to Key.OK)).filterValues { it in pad.missing }.keys)
                }
            }
            Box(Modifier.width(place.rocker.dp), contentAlignment = Alignment.Center) {
                if (hasChannels) Rocker("CH", Icons.Rounded.KeyboardArrowUp, Icons.Rounded.KeyboardArrowDown, Key.CHANNEL_UP.label, Key.CHANNEL_DOWN.label, { pad.hold(if (it) Key.CHANNEL_UP else Key.CHANNEL_DOWN) }, pad.control::release, Modifier.height(side), width = place.rocker.dp, isMoreFaint = Key.CHANNEL_UP in pad.missing, isLessFaint = Key.CHANNEL_DOWN in pad.missing)
                else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { for (key in pad.besideArrows) PadKey(pad, key, size = place.second.dp) }
            }
        }
    }
}

/** Fills the square of the arrows, so that nothing else moves when the numbers come. */
@Composable
private fun NumberPad(pad: Pad, side: Dp) {
    val gap = 7.dp
    Column(Modifier.size(side), verticalArrangement = Arrangement.spacedBy(gap)) {
        for (row in listOf(listOf(Key.D1, Key.D2, Key.D3), listOf(Key.D4, Key.D5, Key.D6), listOf(Key.D7, Key.D8, Key.D9), listOf(if (Key.DASH in pad) Key.DASH else Key.LAST, Key.D0, Key.OK))) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            for (key in row) if (pad draws key) RemoteKey(key.label, { pad.hold(key) }, pad.control::release, Modifier.weight(1f), if (key == Key.LAST) key.icon else null, key.label, size = (side - gap * 3) / 4, shape = RoundedCornerShape(16.dp), isFaint = key in pad.missing)
            else Spacer(Modifier.weight(1f))
        }
    }
}

/** The apps that are on the TV for sure, right below the other buttons. */
@Composable
private fun AppRows(apps: List<Choice>, front: String, onOpen: (Choice) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in apps.chunked(TvPlaces.APPS)) Row(Modifier.fillMaxWidth()) {
            for (app in row) AppTile(app, app.id == front, Modifier.weight(1f)) { onOpen(app) }
            repeat(TvPlaces.APPS - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** One app: in its own colour when the TV has it, and grey otherwise. */
@Composable
private fun AppTile(app: Choice, isOn: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val paper = if (app.isThere) appColor(app.title) else colors.surfaceContainerHighest
    val ink = if (!app.isThere) colors.outline else if (paper.luminance() > 0.45f) Color(0xFF14181F) else Color.White
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = felt(action = onClick)).padding(vertical = 2.dp).semantics { if (!app.isThere) stateDescription = if (app.isMissing) "Not on this TV" else "Not found yet" },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(Modifier.size(50.dp).then(if (isOn) Modifier.border(2.5.dp, colors.primary, RoundedCornerShape(16.dp)).padding(4.dp) else Modifier), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().background(paper, RoundedCornerShape(if (isOn) 12.dp else 15.dp)), contentAlignment = Alignment.Center) {
                val picture = appPicture(app.title)
                if (picture != null) Icon(picture, contentDescription = null, tint = ink, modifier = Modifier.size(28.dp))
                else Text(app.title.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = ink)
            }
            if (app.isMissing) Icon(Icons.Rounded.Download, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.align(Alignment.BottomEnd).size(18.dp).background(colors.surfaceContainer, CircleShape).padding(2.dp))
        }
        Text(app.title, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp), color = if (app.isThere) colors.onSurface else colors.outline, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** All apps: first those that the TV has, then the others in grey, which lead to their page in the store. */
@Composable
private fun AppBoard(pad: Pad, apps: List<Choice>, hunt: AppHunt, onOpen: (Choice) -> Unit) {
    val (here, others) = apps.partition { it.isThere }
    val unknown = others.count { !it.isMissing }
    @Composable
    fun Part(title: String, text: String, all: List<Choice>) {
        if (all.isEmpty()) return
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title.isNotEmpty()) Text(title, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleSmall)
            if (text.isNotEmpty()) Text(text, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (row in all.chunked(TvPlaces.BOARD)) Row(Modifier.fillMaxWidth()) {
                for (app in row) AppTile(app, app.id == pad.doing.scene, Modifier.weight(1f)) { onOpen(app) }
                repeat(TvPlaces.BOARD - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    if (hunt.isOn || unknown > 0 && pad.control.line is AndroidTvLine) Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = MaterialTheme.colorScheme.onPrimaryContainer
        if (hunt.isOn) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = ink) else Icon(Icons.Rounded.Search, contentDescription = null, tint = ink)
        Column(Modifier.weight(1f)) {
            Text(if (hunt.isOn) "Looking for your apps…" else "Which apps does this TV have?", style = MaterialTheme.typography.titleSmall, color = ink)
            Text(if (hunt.isOn) "$unknown to go" else "It never says. The app can open each for a moment to find out. Takes a minute or two.", style = MaterialTheme.typography.bodySmall, color = ink)
        }
        TextButton(onClick = felt { if (hunt.isOn) hunt.stop() else hunt.begin() }, enabled = pad.isReady || hunt.isOn) { Text(if (hunt.isOn) "Stop" else "Find", color = ink) }
    }
    Part(if (others.isEmpty()) "" else "On this TV", "", here)
    Part("Not on this TV", if (unknown > 0) "Touch one to open it, or to see it in the TV's Play Store. Those without an arrow have not been found yet." else "Touch one to see it in the TV's Play Store.", others)
    if (pad.skills.links) LinkField(pad)
}

/** The search for the apps of a TV that never says what it has. */
@Stable
private class AppHunt(private val control: Control) {
    var isOn by mutableStateOf(false)
        private set

    @Volatile
    private var isWanted = false

    fun begin() {
        isOn = true
        isWanted = true
        // It takes its turn among the other orders, so that nothing comes in between.
        control.run {
            try {
                (control.line as? AndroidTvLine)?.findApps { isWanted }
            } finally {
                isOn = false
            }
        }
    }

    fun stop() {
        isWanted = false
        isOn = false
    }
}

/** What few people need: the coloured buttons, those for single apps, and all that have no place of their own. Stands below the remote control. */
@Composable
fun TvExtras(pad: Pad) {
    val shortcuts = pad.of(Key.NETFLIX, Key.YOUTUBE, Key.PRIME, Key.DISNEY)
    val colors = pad.of(Key.RED, Key.GREEN, Key.YELLOW, Key.BLUE)
    val shown = buildSet {
        // One button for both has taken the place of these two, whose codes may do something else.
        val isApart = pad.control.gadget.way == Way.INFRARED && Key.PLAY_PAUSE in pad
        addAll(pad.powerKeys + pad.secondRow + pad.playerKeys.filter { !isApart || it != Key.PLAY && it != Key.PAUSE } + shortcuts + colors)
        addAll(listOf(Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT, Key.OK, Key.ASSISTANT, Key.VOLUME_UP, Key.VOLUME_DOWN))
        addAll(if (pad draws Key.CHANNEL_UP) listOf(Key.CHANNEL_UP, Key.CHANNEL_DOWN) else pad.besideArrows)
        if (pad draws Key.D1) addAll(Key.digits + if (Key.DASH in pad) Key.DASH else Key.LAST)
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NowPlaying(pad)
        if (shortcuts.isNotEmpty() || colors.isNotEmpty()) Panel {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (row in listOf(shortcuts, colors).filter { it.isNotEmpty() }) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (key in row) RemoteKey(key.label, { pad.hold(key) }, pad.control::release, Modifier.weight(1f), text = if (key in colors) "●" else key.label, tint = key.color, size = 44.dp, shape = RoundedCornerShape(14.dp))
                }
            }
        }
        MoreKeys(pad, shown)
    }
}

private val Pad.powerKeys: List<Key> get() = if (Key.POWER in this) listOf(Key.POWER) else of(Key.POWER_ON, Key.POWER_OFF).ifEmpty { slots(Key.POWER) }
private val Pad.playerKeys: List<Key> get() = of(Key.PREVIOUS, Key.REWIND, Key.PLAY, Key.PAUSE, Key.PLAY_PAUSE, Key.FORWARD, Key.NEXT)

/** Beside the arrows where a device has no channels. */
private val Pad.besideArrows: List<Key> get() = of(Key.GUIDE, Key.INFO, Key.LAST).filter { it !in secondRow }.take(2)

/** Home stands in the middle, and what is needed less at the edges. */
private val Pad.secondRow: List<Key>
    get() {
        val middle = slots(Key.BACK, Key.HOME, Key.MENU)
        // A box has no inputs to choose from, while a TV does.
        val more = (if (control.gadget.way == Way.ANDROID_TV) of(Key.MUTE, Key.SETTINGS, Key.SOURCE) else slots(Key.MUTE, Key.SOURCE, Key.SETTINGS)) + of(Key.EXIT, Key.INFO, Key.SEARCH)
        val edges = more.take(5 - middle.size)
        val left = (edges.size + 1) / 2
        return edges.take(left) + middle + edges.drop(left)
    }

/** Steps of the pointer come faster than most TVs take them, so those that wait are joined into one. */
private val waiting = java.util.concurrent.atomic.AtomicReference(0 to 0)

private fun move(pad: Pad, x: Int, y: Int) {
    waiting.updateAndGet { (a, b) -> a + x to b + y }
    pad.control.run("move") { line ->
        val (a, b) = waiting.getAndSet(0 to 0)
        if (a != 0 || b != 0) line.move(a, b)
    }
}
