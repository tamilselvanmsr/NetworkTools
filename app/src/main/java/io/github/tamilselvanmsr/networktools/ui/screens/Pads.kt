package io.github.tamilselvanmsr.networktools.ui.screens

import android.Manifest
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.VerticalAlignCenter
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.core.control.AcMode
import io.github.tamilselvanmsr.networktools.core.control.AcState
import io.github.tamilselvanmsr.networktools.core.control.AndroidTvLine
import io.github.tamilselvanmsr.networktools.core.control.Buzz
import io.github.tamilselvanmsr.networktools.core.control.Choice
import io.github.tamilselvanmsr.networktools.core.control.Dial
import io.github.tamilselvanmsr.networktools.core.control.Doing
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.IrLine
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.Paint
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.platform.Control
import io.github.tamilselvanmsr.networktools.platform.Microphone
import io.github.tamilselvanmsr.networktools.ui.components.ArcDial
import io.github.tamilselvanmsr.networktools.ui.components.BroadSlider
import io.github.tamilselvanmsr.networktools.ui.components.ColorWheel
import io.github.tamilselvanmsr.networktools.ui.components.DirectionRing
import io.github.tamilselvanmsr.networktools.ui.components.FanIcon
import io.github.tamilselvanmsr.networktools.ui.components.Meter
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.RemoteKey
import io.github.tamilselvanmsr.networktools.ui.components.Rocker
import io.github.tamilselvanmsr.networktools.ui.components.Segments
import io.github.tamilselvanmsr.networktools.ui.components.Touchpad
import io.github.tamilselvanmsr.networktools.ui.components.Way4
import io.github.tamilselvanmsr.networktools.ui.components.color
import io.github.tamilselvanmsr.networktools.ui.components.felt
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import io.github.tamilselvanmsr.networktools.ui.components.holdable
import io.github.tamilselvanmsr.networktools.ui.components.icon
import io.github.tamilselvanmsr.networktools.ui.components.keyColors
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import io.github.tamilselvanmsr.networktools.ui.components.tick
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a page of buttons works with. */
class Pad(val control: Control, val kind: GadgetKind, val skills: Skills, val doing: Doing, val isReady: Boolean) {
    operator fun contains(key: Key) = key in skills.keys

    /** Keys that a part of the page has taken. The others are listed at its end. */
    fun of(vararg keys: Key): List<Key> = keys.filter { it in skills.keys }
    fun choices(vararg groups: String): Map<String, List<Choice>> = skills.choices.filter { groups.isEmpty() || it.group in groups }.groupBy { it.group }
}

/** Which arrangement suits a device. This depends on what it can do more than on what it is. */
@Composable
fun PadFor(pad: Pad) {
    val skills = pad.skills
    when {
        skills.climate != null -> AirPad(pad)
        pad.kind == GadgetKind.FAN || skills.speeds > 0 -> FanPad(pad)
        Key.UP in skills.keys && Key.OK in skills.keys || skills.pointer -> ScreenPad(pad)
        skills.brightness || skills.color || pad.kind == GadgetKind.LIGHT -> LightPad(pad)
        skills.volume || skills.position && Key.PLAY_PAUSE in skills.keys || pad.kind.isSound || Key.PLAY_PAUSE in skills.keys -> SoundPad(pad)
        skills.keys.isNotEmpty() || skills.parts.isNotEmpty() || skills.choices.isNotEmpty() || skills.position -> SwitchPad(pad)
    }
}

@Composable
private fun PadKey(pad: Pad, key: Key, modifier: Modifier = Modifier, size: Dp = 60.dp, caption: Boolean = false, icon: ImageVector? = key.icon, text: String = "", tint: Color? = key.color) {
    RemoteKey(key.label, { pad.control.hold(key) }, pad.control::release, modifier, icon, text, tint, size = size, caption = caption, buzz = if (key == Key.POWER || key == Key.POWER_ON || key == Key.POWER_OFF) Buzz.STRONG else Buzz.KEY)
}

@Composable
private fun KeyRow(pad: Pad, keys: List<Key>, size: Dp = 56.dp, caption: Boolean = true) {
    if (keys.isEmpty()) return
    Row(Modifier.fillMaxWidth()) { for (key in keys) PadKey(pad, key, Modifier.weight(1f), size, caption) }
}

/** Buttons that have no place of their own, by their names. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoreKeys(pad: Pad, shown: Set<Key>) {
    // What a collection calls "On" and "Off" goes by one button here.
    val rest = pad.skills.keys.filter { it !in shown }
    val named = pad.skills.choices.filter { it.group == IrLine.BUTTONS }
    if (rest.isEmpty() && named.isEmpty()) return
    Panel {
        Text("More buttons", Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 3) {
            for (key in rest) RemoteKey(key.label, { pad.control.hold(key) }, pad.control::release, Modifier.weight(1f), text = key.label, tint = key.color, size = 48.dp, shape = RoundedCornerShape(14.dp))
            for (choice in named) RemoteKey(choice.title, { pad.control.run { it.choose(choice) } }, {}, Modifier.weight(1f), text = choice.title, tint = colorNamed(choice.title), size = 48.dp, shape = RoundedCornerShape(14.dp))
            // Keeps the last row's buttons as wide as the others.
            repeat((3 - (rest.size + named.size) % 3) % 3) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** The remotes of cheap lights have a button for each colour. */
private fun colorNamed(name: String): Color? = when (name.lowercase().filter { it.isLetter() }) {
    "red" -> Color(0xFFE5484D)
    "green", "lightgreen", "darkgreen" -> Color(0xFF2E9E50)
    "blue", "darkblue", "lightblue" -> Color(0xFF3B82F6)
    "orange", "darkorange" -> Color(0xFFE07A1F)
    "yellow", "lightyellow", "darkyellow" -> Color(0xFFD19A00)
    "purple", "violet" -> Color(0xFF8B5CF6)
    "pink", "magenta" -> Color(0xFFDB4A9A)
    "cyan", "turquoise", "teal" -> Color(0xFF139B9B)
    else -> null
}

private enum class Face(val title: String) { SOUND("Sound"), REMOTE("Remote"), TOUCH("Touchpad"), NUMBERS("Numbers"), APPS("Apps"), INPUTS("Inputs") }

/** For everything with a screen: a TV, a box, a projector, or a computer that takes the phone for a keyboard. */
@Composable
private fun ScreenPad(pad: Pad) {
    val apps = pad.choices("Apps").values.flatten()
    val others = pad.skills.choices.filter { it.group != "Apps" && it.group != IrLine.BUTTONS }
    val faces = buildList {
        // A receiver has menus as well, but people turn it up and down far more often.
        if (pad.kind.isSound && pad.skills.volume) add(Face.SOUND)
        if (Key.UP in pad) add(Face.REMOTE)
        if (pad.skills.pointer) add(Face.TOUCH)
        if (Key.D1 in pad) add(Face.NUMBERS)
        if (apps.isNotEmpty() || pad.skills.links) add(Face.APPS)
        if (others.isNotEmpty()) add(Face.INPUTS)
    }
    var chosen by rememberSaveable { mutableStateOf<Face?>(null) }
    val face = chosen?.takeIf { it in faces } ?: faces.firstOrNull() ?: Face.REMOTE
    var isTyping by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val talk = remember(pad.control) { Talk(pad.control) }
    DisposableEffect(talk) { onDispose { talk.stop() } }
    val ear = rememberPermissions(listOf(Manifest.permission.RECORD_AUDIO))
    // Whoever has just allowed the microphone wants to speak, and not to touch the button again.
    var wantsToTalk by remember { mutableStateOf(false) }
    LaunchedEffect(ear.granted, wantsToTalk) {
        if (!ear.granted || !wantsToTalk) return@LaunchedEffect
        wantsToTalk = false
        scope.launch { talk.begin() }
    }
    // Boxes with Android TV have no inputs to choose from, so the button for that comes later there.
    val isAndroidTv = pad.control.gadget.way == Way.ANDROID_TV
    val order = if (isAndroidTv) pad.of(Key.ASSISTANT, Key.SETTINGS, Key.SOURCE) else pad.of(Key.SOURCE, Key.ASSISTANT, Key.SEARCH, Key.SETTINGS)
    val room = if (pad.skills.text) 2 else 3
    val first = order.take(room)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (faces.size > 1) Segments(faces, face, { chosen = it }) { it.title }
        Panel(padding = PaddingValues(horizontal = 14.dp, vertical = 18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                val power = if (Key.POWER in pad) listOf(Key.POWER) else pad.of(Key.POWER_ON, Key.POWER_OFF)
                Row(Modifier.fillMaxWidth()) {
                    for (key in power + first) if (key == Key.ASSISTANT && pad.skills.voice) RemoteKey("Speak", {
                        if (talk.level != null) talk.stop() else if (ear.granted) scope.launch { talk.begin() } else {
                            wantsToTalk = true
                            ear.request()
                        }
                    }, {}, Modifier.weight(1f), key.icon, tint = if (talk.level != null) MaterialTheme.colorScheme.primary else null, size = 56.dp, caption = true)
                    else PadKey(pad, key, Modifier.weight(1f), 56.dp, caption = true)
                    if (pad.skills.text) RemoteKey("Keyboard", { isTyping = !isTyping }, {}, Modifier.weight(1f), Icons.Rounded.Keyboard, tint = if (isTyping) MaterialTheme.colorScheme.primary else null, size = 56.dp, caption = true)
                }
                TalkPanel(talk)
                if (pad.skills.text && (isTyping || pad.doing.wantsText)) TypeField(pad, isWanted = isTyping)
                when (face) {
                    Face.SOUND -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        VolumeDial(pad)
                        KeyRow(pad, pad.of(Key.VOLUME_DOWN, Key.MUTE, Key.VOLUME_UP))
                    }
                    Face.REMOTE -> Column(verticalArrangement = Arrangement.spacedBy(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val ways = mapOf(Way4.UP to Key.UP, Way4.RIGHT to Key.RIGHT, Way4.DOWN to Key.DOWN, Way4.LEFT to Key.LEFT)
                        DirectionRing({ pad.control.hold(it?.let(ways::getValue) ?: Key.OK) }, pad.control::release, Modifier.widthIn(max = 260.dp))
                        KeyRow(pad, pad.of(Key.BACK, Key.HOME, Key.MENU).let { keys -> if (keys.size == 3) keys else (keys + pad.of(Key.EXIT, Key.INFO)).take(3) })
                        if (isAndroidTv) Text("Menu only does something inside some apps. On the TV's home screen, hold OK instead.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                    Face.TOUCH -> Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        Touchpad({ x, y -> move(pad, x, y) }, { pad.control.run { it.click() } }, { y -> pad.control.run("scroll") { it.scroll(y) } }, Modifier.fillMaxWidth().height(300.dp)) {
                            Text("Tap to click, two fingers to scroll", Modifier.align(Alignment.BottomCenter).padding(14.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        KeyRow(pad, pad.of(Key.BACK, Key.HOME, Key.MENU))
                    }
                    Face.NUMBERS -> NumberPad(pad)
                    Face.APPS -> AppGrid(pad, apps)
                    Face.INPUTS -> ChoiceGroups(pad, others.groupBy { it.group })
                }
                if (face == Face.REMOTE || face == Face.NUMBERS || face == Face.TOUCH) Rockers(pad)
                if (face == Face.REMOTE || face == Face.TOUCH || face == Face.SOUND) MediaKeys(pad)
            }
        }
        if (face == Face.REMOTE) {
            val shortcuts = pad.of(Key.NETFLIX, Key.YOUTUBE, Key.PRIME, Key.DISNEY)
            val colors = pad.of(Key.RED, Key.GREEN, Key.YELLOW, Key.BLUE)
            if (shortcuts.isNotEmpty() || colors.isNotEmpty()) Panel {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (row in listOf(shortcuts, colors).filter { it.isNotEmpty() }) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (key in row) RemoteKey(key.label, { pad.control.hold(key) }, pad.control::release, Modifier.weight(1f), text = if (key in colors) "●" else key.label, tint = key.color, size = 44.dp, shape = RoundedCornerShape(14.dp))
                    }
                }
            }
            val shown = screenKeys + pad.of(Key.POWER_ON, Key.POWER_OFF)
            // The row at the top has room for a few of them only.
            val hidden = order.drop(room) + (if (pad.of(Key.BACK, Key.HOME, Key.MENU).size == 3) pad.of(Key.EXIT, Key.INFO) else emptyList())
            MoreKeys(pad, shown - hidden.toSet())
        }
        NowPlaying(pad)
    }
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

private val screenKeys = setOf(
    Key.POWER, Key.SOURCE, Key.ASSISTANT, Key.SEARCH, Key.SETTINGS, Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT, Key.OK, Key.BACK, Key.HOME, Key.MENU, Key.EXIT, Key.INFO, Key.VOLUME_UP, Key.VOLUME_DOWN, Key.MUTE, Key.CHANNEL_UP, Key.CHANNEL_DOWN, Key.GUIDE, Key.LAST,
    Key.PREVIOUS, Key.REWIND, Key.PLAY, Key.PAUSE, Key.PLAY_PAUSE, Key.FORWARD, Key.NEXT, Key.STOP, Key.NETFLIX, Key.YOUTUBE, Key.PRIME, Key.DISNEY, Key.RED, Key.GREEN, Key.YELLOW, Key.BLUE, Key.DASH,
) + Key.digits

/** Louder and softer on one side, the channels on the other, and what goes with them in between. */
@Composable
private fun Rockers(pad: Pad) {
    val hasVolume = Key.VOLUME_UP in pad
    val hasChannels = Key.CHANNEL_UP in pad
    if (!hasVolume && !hasChannels) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        if (hasVolume) Rocker("Volume", Icons.Rounded.Add, Icons.Rounded.Remove, Key.VOLUME_UP.label, Key.VOLUME_DOWN.label, { pad.control.hold(if (it) Key.VOLUME_UP else Key.VOLUME_DOWN) }, pad.control::release, value = if (pad.doing.muted == true) "Muted" else pad.doing.volume?.toString().orEmpty())
        val between = pad.of(Key.MUTE, Key.GUIDE, Key.LAST).take(2)
        if (between.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for (key in between) PadKey(pad, key, size = 56.dp, tint = if (key == Key.MUTE && pad.doing.muted == true) MaterialTheme.colorScheme.error else null)
        }
        if (hasChannels) Rocker("Channel", Icons.Rounded.KeyboardArrowUp, Icons.Rounded.KeyboardArrowDown, Key.CHANNEL_UP.label, Key.CHANNEL_DOWN.label, { pad.control.hold(if (it) Key.CHANNEL_UP else Key.CHANNEL_DOWN) }, pad.control::release)
    }
}

/** The buttons of a player on one bar: the one that everybody wants in the middle, and as much room for a thumb on each of the others. */
@Composable
private fun MediaKeys(pad: Pad) {
    val play = if (Key.PLAY_PAUSE in pad) listOf(Key.PLAY_PAUSE) else pad.of(Key.PLAY, Key.PAUSE)
    val before = pad.of(Key.PREVIOUS, Key.REWIND)
    val after = pad.of(Key.FORWARD, Key.NEXT)
    val hasStop = Key.STOP in pad
    if (before.isEmpty() && play.isEmpty() && after.isEmpty() && !hasStop) return
    // Google Cast only controls what was sent to it, so without that there is nothing to press.
    val isIdle = pad.control.gadget.way == Way.CAST && pad.doing.playing == null
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().widthIn(max = 420.dp).clip(RoundedCornerShape(36.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (key in before) PlayerKey(pad, key, Modifier.weight(1f), !isIdle)
            for (key in play) PlayerKey(pad, key, Modifier.weight(1.15f), !isIdle, isMain = true)
            for (key in after) PlayerKey(pad, key, Modifier.weight(1f), !isIdle)
            // Without the others around it, the button to stop finds its place here.
            if (hasStop && play.isEmpty()) PlayerKey(pad, Key.STOP, Modifier.weight(1f), !isIdle)
        }
        if (isIdle) Text("Nothing is being cast right now. These buttons only control what was started with Cast.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        else if (hasStop && play.isNotEmpty()) RemoteKey(Key.STOP.label, { pad.control.hold(Key.STOP) }, pad.control::release, Modifier.width(120.dp), text = Key.STOP.label, size = 40.dp, shape = RoundedCornerShape(20.dp))
    }
}

/** One button of the bar. The whole field answers, and lights up at once. */
@Composable
private fun PlayerKey(pad: Pad, key: Key, modifier: Modifier, isEnabled: Boolean, isMain: Boolean = false) {
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isPressed) 0.9f else 1f, label = "player key")
    val colors = MaterialTheme.colorScheme
    val back by animateColorAsState(if (isMain) (if (isPressed) colors.primaryContainer else colors.primary) else if (isPressed) colors.primaryContainer else Color.Transparent, label = "player back")
    val front = if (isPressed) colors.onPrimaryContainer else if (isMain) colors.onPrimary else colors.onSurface
    val label = if (key == Key.PLAY_PAUSE && pad.doing.playing != null) (if (pad.doing.playing == true) "Pause" else "Play") else key.label
    val icon = if (key == Key.PLAY_PAUSE && pad.doing.playing == true) Icons.Rounded.Pause else key.icon
    Box(modifier.height(60.dp).alpha(if (isEnabled) 1f else 0.38f).holdable(label, isEnabled, { isPressed = it }, onDown = { pad.control.hold(key) }, onUp = pad.control::release), contentAlignment = Alignment.Center) {
        Box(Modifier.scale(scale).then(if (isMain) Modifier.size(60.dp) else Modifier.fillMaxWidth().padding(horizontal = 2.dp).height(52.dp)).clip(RoundedCornerShape(30.dp)).background(back), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, contentDescription = null, tint = front, modifier = Modifier.size(if (isMain) 34.dp else 28.dp)) else Text(key.label, style = MaterialTheme.typography.labelLarge, color = front)
        }
    }
}

/** Speaking to a TV through the phone. @param control the work with the TV */
@Stable
private class Talk(private val control: Control) {
    /** How loud it is right now, or null while nobody listens. */
    var level by mutableStateOf<Float?>(null)
        private set
    var trouble by mutableStateOf("")
        private set

    /** Whether everything is said, and the TV looks for the answer. */
    var isSpoken by mutableStateOf(false)
        private set

    /** Whether the TV takes it in already. */
    var isHeard by mutableStateOf(false)
        private set

    @Volatile
    private var isWanted = false

    fun stop() {
        isWanted = false
    }

    suspend fun begin() = withContext(Dispatchers.IO) {
        val line = control.line as? AndroidTvLine ?: return@withContext
        isWanted = true
        trouble = ""
        level = 0f
        try {
            Microphone({ isWanted }) { level = it }.use { microphone ->
                line.talk({
                    microphone.begin()
                    isHeard = true
                }, { isSpoken = true }, microphone::next)
                if (isHeard && microphone.isSilent) trouble = "The microphone heard nothing at all. Android may be blocking it: look for its switch in the quick settings."
            }
        } catch (error: IOException) {
            trouble = error.friendly()
        } finally {
            isWanted = false
            isHeard = false
            isSpoken = false
            level = null
        }
    }
}

/** What the phone hears, while it listens for the TV. */
@Composable
private fun TalkPanel(talk: Talk) {
    val level = talk.level
    if (level == null) {
        if (talk.trouble.isNotEmpty()) Text(talk.trouble, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        return
    }
    val view = LocalView.current
    LaunchedEffect(talk.isHeard) { if (talk.isHeard) view.tick(Buzz.STRONG) }
    val shown by animateFloatAsState((level * 6).coerceIn(0.06f, 1f), label = "level")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.primaryContainer).clickable(onClickLabel = "Finish") { talk.stop() }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (talk.isSpoken) "The TV is thinking…" else if (talk.isHeard) "Speak now" else "One moment…", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        if (talk.isSpoken) LinearProgressIndicator(Modifier.fillMaxWidth()) else Meter(shown, MaterialTheme.colorScheme.primary)
        Text(if (talk.isSpoken) "The microphone is off." else if (talk.isHeard) "It ends by itself when you stop, or when you touch it." else "The TV opens its assistant. The phone vibrates when you can speak.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun NumberPad(pad: Pad) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        for (row in listOf(listOf(Key.D1, Key.D2, Key.D3), listOf(Key.D4, Key.D5, Key.D6), listOf(Key.D7, Key.D8, Key.D9), listOf(if (Key.DASH in pad) Key.DASH else Key.LAST, Key.D0, Key.OK))) {
            Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) { for (key in row) if (key in pad) PadKey(pad, key, size = 62.dp, icon = if (key == Key.LAST) key.icon else null, text = key.label) else Spacer(Modifier.size(62.dp)) }
        }
    }
}

/** What is typed here appears on the other screen, letter by letter. */
@Composable
private fun TypeField(pad: Pad, /** By the person, who then gets the keyboard at once. */ isWanted: Boolean) {
    var value by remember { mutableStateOf(TextFieldValue()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(isWanted) { if (isWanted) runCatching { focus.requestFocus() } }
    fun send(text: String) = pad.control.run { it.type(text) }
    OutlinedTextField(
        value, { next ->
            // Keyboards change words as they please, so only the difference goes out.
            val same = value.text.commonPrefixWith(next.text).length
            val text = "\b".repeat(value.text.length - same) + next.text.substring(same)
            if (text.isNotEmpty()) send(text)
            value = next
        },
        Modifier.fillMaxWidth().focusRequester(focus), label = { Text("Type on the device") }, singleLine = true, shape = MaterialTheme.shapes.medium,
        trailingIcon = {
            Row {
                IconButton(onClick = felt {
                    send("\b")
                    if (value.text.isNotEmpty()) value = value.text.dropLast(1).let { TextFieldValue(it, TextRange(it.length)) }
                }) { @Suppress("DEPRECATION") Icon(Icons.Rounded.Backspace, contentDescription = "Delete", Modifier.size(20.dp)) }
                IconButton(onClick = felt {
                    send("\n")
                    value = TextFieldValue()
                }) { Icon(Icons.AutoMirrored.Rounded.KeyboardReturn, contentDescription = "Enter", Modifier.size(20.dp)) }
            }
        },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = {
            send("\n")
            value = TextFieldValue()
        }),
    )
}

@Composable
private fun LinkField(pad: Pad) {
    var link by rememberSaveable { mutableStateOf("") }
    fun open() {
        val address = link.trim().let { if (it.isEmpty() || "://" in it) it else "https://$it" }
        if (address.isNotEmpty()) pad.control.run { it.show(address) }
    }
    OutlinedTextField(
        link, { link = it }, Modifier.fillMaxWidth(), label = { Text("Open or play a link") }, placeholder = { Text("https://…", color = MaterialTheme.colorScheme.outline) }, singleLine = true, shape = MaterialTheme.shapes.medium,
        trailingIcon = { IconButton(onClick = felt { open() }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open on the device", Modifier.size(20.dp)) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { open() }),
    )
}

/** Two in a row, each with the first letter of its name in a colour of its own. */
@Composable
private fun AppGrid(pad: Pad, apps: List<Choice>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (pad.skills.links) LinkField(pad)
        // What the TV does not have makes room for the others.
        for (row in apps.sortedBy { it.isMissing }.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (app in row) {
                val isOn = pad.doing.scene.isNotEmpty() && pad.doing.scene == app.id
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (isOn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh).clickable(role = Role.Button, onClick = felt { pad.control.run { it.choose(app) } }).padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(36.dp).alpha(if (app.isMissing) 0.4f else 1f).background(Color(0xFF000000.toInt() or Paint.rgb((app.title.hashCode() and 0xFFFF) % 360f, 0.55f, 0.62f)), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                        Text(app.title.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = Color.White)
                    }
                    Column {
                        Text(app.title, style = MaterialTheme.typography.labelLarge, color = if (app.isMissing) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (app.isMissing) Text("Not on this TV", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceGroups(pad: Pad, groups: Map<String, List<Choice>>) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        for ((group, choices) in groups) Column {
            if (group.isNotEmpty()) Text(group, style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (choice in choices) FilterChip(pad.doing.scene == choice.id || pad.doing.source.isNotEmpty() && pad.doing.source == choice.title, felt { pad.control.run { it.choose(choice) } }, { Text(choice.title) })
            }
        }
    }
}

/** On or off as one large button. */
@Composable
private fun PowerDisc(pad: Pad, size: Dp = 132.dp, icon: ImageVector = Icons.Rounded.PowerSettingsNew, spin: Float = 0f) {
    val on = pad.doing.on
    val tint = if (on == true) MaterialTheme.colorScheme.primary else null
    var isPressed by remember { mutableStateOf(false) }
    val (back, front) = keyColors(isPressed, null)
    Box(
        Modifier.size(size).clip(CircleShape).background(if (tint != null && !isPressed) tint else back).semantics { contentDescription = if (on == true) "Turn off" else "Turn on" }.holdable("", true, { isPressed = it }, Buzz.STRONG, { toggle(pad) }, {}),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = if (tint != null && !isPressed) MaterialTheme.colorScheme.onPrimary else front, modifier = Modifier.size(size * 0.42f).rotate(spin)) }
}

private fun toggle(pad: Pad) = if (pad.skills.switches && pad.doing.on != null) (!pad.doing.on).let { on -> pad.control.run { it.power(on) } } else pad.control.press(if (Key.POWER in pad) Key.POWER else Key.POWER_ON)

private val Doing.word: String get() = if (on == true) "On" else if (on == false) "Off" else ""

/** Lights and plugs may have several outlets or lamps. */
@Composable
private fun Parts(pad: Pad) {
    if (pad.skills.parts.isEmpty()) return
    val view = LocalView.current
    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        for (part in pad.skills.parts) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(part.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(pad.doing.parts[part.id] == true, { on ->
                view.tick(Buzz.STRONG)
                pad.control.run { it.switch(part.id, on) }
            })
        }
    }
}

private enum class LightFace(val title: String) { COLOR("Colour"), WHITE("White"), SCENES("Scenes") }

private val swatches = listOf(0xFF3B30, 0xFF8A00, 0xFFD60A, 0x34C759, 0x00C7BE, 0x0A84FF, 0x8E5CF7, 0xFF2D92)

@Composable
private fun LightPad(pad: Pad) {
    val (skills, doing) = pad.skills to pad.doing
    val scenes = skills.choices.filter { it.group != IrLine.BUTTONS }
    val faces = buildList {
        if (skills.color) add(LightFace.COLOR)
        if (skills.warmth != null) add(LightFace.WHITE)
        if (scenes.isNotEmpty()) add(LightFace.SCENES)
    }
    var chosen by rememberSaveable { mutableStateOf<LightFace?>(null) }
    val face = chosen?.takeIf { it in faces } ?: if (doing.warmth != null && LightFace.WHITE in faces) LightFace.WHITE else faces.firstOrNull()
    val glow = if (doing.on == false) Color.Gray else Color(0xFF000000.toInt() or (doing.color ?: doing.warmth?.let(Paint::white) ?: 0xFFE2B0))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (skills.brightness || skills.switches) Panel {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    // The light itself, as bright and in the colour that it has.
                    Box(Modifier.size(76.dp).background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(glow.copy(alpha = if (doing.on == false) 0.12f else 0.25f + 0.55f * (doing.brightness ?: 80) / 100f), Color.Transparent)), CircleShape))
                    Icon(GadgetKind.LIGHT.icon, contentDescription = null, tint = if (doing.on == false) MaterialTheme.colorScheme.outline else if (glow.luminance() > 0.7f && MaterialTheme.colorScheme.background.luminance() > 0.5f) Color(0xFFE0A100) else glow, modifier = Modifier.size(42.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(listOf(doing.word, doing.brightness?.takeIf { doing.on != false }?.let { "$it%" }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "Light" }, style = MaterialTheme.typography.headlineSmall)
                    val scene = scenes.firstOrNull { it.id == doing.scene }?.title
                    val detail = scene ?: doing.warmth?.let { "White, $it K" } ?: doing.color?.let { "#%06X".format(it) }
                    if (detail != null && doing.on != false) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                PowerDisc(pad, 64.dp)
            }
        }
        if (skills.brightness) BroadSlider("Brightness", (doing.brightness ?: 100) / 100f, "${doing.brightness ?: 100}%", { value -> pad.control.run("brightness") { it.turn(Dial.BRIGHTNESS, (value * 100).roundToInt().coerceAtLeast(1)) } }, icon = Icons.Rounded.BrightnessMedium, fill = Color(0xFFFFC94D))
        if (faces.size > 1) Segments(faces, face!!, { chosen = it }) { it.title }
        when (face) {
            LightFace.COLOR -> Panel {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.fillMaxWidth()) {
                    ColorWheel(doing.color, { rgb -> pad.control.run("color") { it.paint(rgb) } }, Modifier.widthIn(max = 280.dp).padding(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        for (rgb in swatches) Box(
                            Modifier.size(34.dp).then(if (doing.color == rgb) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier).padding(4.dp).background(Color(0xFF000000.toInt() or rgb), CircleShape).clip(CircleShape)
                                .clickable(onClickLabel = "Use this colour", role = Role.Button, onClick = felt { pad.control.run("color") { it.paint(rgb) } }).semantics { contentDescription = "Colour #%06X".format(rgb) },
                        )
                    }
                }
            }
            LightFace.WHITE -> skills.warmth?.let { range ->
                Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        val value = (doing.warmth ?: 4000).coerceIn(range)
                        BroadSlider(
                            "Warmth", (value - range.first).toFloat() / (range.last - range.first), "$value K", { share -> pad.control.run("warmth") { it.turn(Dial.WARMTH, ((range.first + share * (range.last - range.first)) / 50).roundToInt() * 50) } },
                            icon = Icons.Rounded.Thermostat, track = (0..6).map { Color(0xFF000000.toInt() or Paint.white(range.first + (range.last - range.first) * it / 6)) },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for ((name, kelvin) in listOf("Candle" to 2200, "Warm" to 2700, "Neutral" to 4000, "Daylight" to 6500)) RemoteKey(name, { pad.control.run("warmth") { it.turn(Dial.WARMTH, kelvin.coerceIn(range)) } }, {}, Modifier.weight(1f), text = name, size = 46.dp, shape = RoundedCornerShape(14.dp))
                        }
                    }
                }
            }
            LightFace.SCENES -> Panel {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in scenes.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (scene in row) RemoteKey(scene.title, { pad.control.toggle(scene) }, {}, Modifier.weight(1f), text = scene.title, tint = if (doing.scene == scene.id) MaterialTheme.colorScheme.primary else null, size = 48.dp, shape = RoundedCornerShape(14.dp))
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            null -> Unit
        }
        Parts(pad)
        if (!skills.brightness) KeyPanel(pad, listOf(pad.of(Key.POWER, Key.POWER_ON, Key.POWER_OFF).takeIf { !skills.switches || !skills.keys.contains(Key.POWER) }.orEmpty() + pad.of(Key.BRIGHTER, Key.DIMMER), pad.of(Key.RED, Key.GREEN, Key.BLUE, Key.WHITE), pad.of(Key.WARMER, Key.COOLER, Key.NIGHT), pad.of(Key.FLASH, Key.STROBE, Key.FADE, Key.SMOOTH)))
        MoreKeys(pad, setOf(Key.POWER, Key.POWER_ON, Key.POWER_OFF, Key.BRIGHTER, Key.DIMMER, Key.RED, Key.GREEN, Key.BLUE, Key.WHITE, Key.WARMER, Key.COOLER, Key.NIGHT, Key.FLASH, Key.STROBE, Key.FADE, Key.SMOOTH))
    }
}

@Composable
private fun KeyPanel(pad: Pad, rows: List<List<Key>>) {
    val full = rows.filter { it.isNotEmpty() }
    if (full.isEmpty()) return
    Panel(padding = PaddingValues(horizontal = 14.dp, vertical = 18.dp)) { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { for (row in full) KeyRow(pad, row) } }
}

/** What is on, with a line to jump along. */
@Composable
private fun NowPlaying(pad: Pad) {
    val doing = pad.doing
    if (doing.title.isEmpty() && doing.length == null) return
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
            Column(Modifier.weight(1f)) {
                Text(doing.title.ifEmpty { "Playing" }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (doing.source.isNotEmpty()) Text(doing.source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val length = doing.length
        if (length != null && length > 0) {
            val position = (doing.position ?: 0).coerceIn(0, length)
            if (pad.skills.position) BroadSlider(clock(position), position.toFloat() / length, clock(length), { share -> pad.control.run("position") { it.turn(Dial.POSITION, (share * length).roundToInt()) } }, Modifier.padding(top = 14.dp), steps = length.coerceIn(10, 1000))
            else Meter(position.toFloat() / length, MaterialTheme.colorScheme.primary, Modifier.padding(top = 14.dp))
        }
    }
}

private fun clock(seconds: Int): String = if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)

@Composable
private fun VolumeDial(pad: Pad) {
    val doing = pad.doing
    ArcDial("Volume", doing.volume ?: 0, 0..100, { value -> pad.control.run("volume") { it.turn(Dial.VOLUME, value) } }, Modifier.widthIn(max = 250.dp), colors = listOf(AppTheme.signals.series3, AppTheme.signals.series1)) {
        Text(if (doing.muted == true) "Muted" else doing.volume?.toString() ?: "–", style = if (doing.muted == true) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displayMedium)
        Text("Volume", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SoundPad(pad: Pad) {
    val skills = pad.skills
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NowPlaying(pad)
        Panel(padding = PaddingValues(horizontal = 14.dp, vertical = 18.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                if (skills.volume) VolumeDial(pad)
                MediaKeys(pad)
                val power = if (Key.POWER in pad) listOf(Key.POWER) else pad.of(Key.POWER_ON, Key.POWER_OFF)
                if (skills.volume) KeyRow(pad, pad.of(Key.VOLUME_DOWN, Key.MUTE, Key.VOLUME_UP) + power) else {
                    KeyRow(pad, power + pad.of(Key.SOURCE, Key.BLUETOOTH, Key.EQUALIZER).take(3))
                    Rockers(pad)
                    KeyRow(pad, pad.of(Key.BASS_DOWN, Key.BASS_UP))
                }
            }
        }
        val groups = skills.choices.filter { it.group != IrLine.BUTTONS }.groupBy { it.group }
        if (groups.isNotEmpty()) Panel { ChoiceGroups(pad, groups) }
        if (skills.links) Panel { LinkField(pad) }
        val shown = setOf(Key.POWER, Key.POWER_ON, Key.POWER_OFF, Key.VOLUME_UP, Key.VOLUME_DOWN, Key.MUTE, Key.PREVIOUS, Key.REWIND, Key.PLAY, Key.PAUSE, Key.PLAY_PAUSE, Key.FORWARD, Key.NEXT, Key.STOP) + if (skills.volume) emptySet() else setOf(Key.SOURCE, Key.BLUETOOTH, Key.EQUALIZER, Key.BASS_DOWN, Key.BASS_UP)
        MoreKeys(pad, shown)
    }
}

@Composable
private fun FanPad(pad: Pad) {
    val (skills, doing) = pad.skills to pad.doing
    val speed = if (doing.on == false) 0 else doing.speed ?: if (doing.on == true) 1 else 0
    // It turns as the fan does, or gently where nobody knows.
    val isMoving = speed > 0
    val turn by rememberInfiniteTransition(label = "fan").animateFloat(0f, 360f, infiniteRepeatable(tween(if (isMoving) 2600 / (speed + 1) else 100_000, easing = LinearEasing), RepeatMode.Restart), label = "turn")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel(padding = PaddingValues(horizontal = 14.dp, vertical = 20.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                if (skills.speeds > 0) ArcDial("Speed", speed, 0..skills.speeds, { value -> pad.control.run("speed") { line -> if (value == 0) line.power(false) else line.turn(Dial.SPEED, value) } }, Modifier.widthIn(max = 260.dp), colors = listOf(AppTheme.signals.series3, AppTheme.signals.series1), hasTicks = true) {
                    PowerDisc(pad, 116.dp, FanIcon, if (isMoving) turn else 0f)
                    Text(if (speed == 0) "Off" else "Speed $speed", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
                } else Box(Modifier.size(132.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape), contentAlignment = Alignment.Center) { Icon(FanIcon, contentDescription = null, tint = AppTheme.signals.series3, modifier = Modifier.size(72.dp)) }
                val digits = Key.digits.drop(1).filter { it in pad }
                if (digits.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Speed", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    for (row in digits.chunked(if (digits.size == 4) 4 else 3)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { for (key in row) PadKey(pad, key, size = 56.dp, text = key.label) }
                }
                val power = if (skills.speeds > 0) emptyList() else if (Key.POWER in pad) listOf(Key.POWER) else pad.of(Key.POWER_ON, Key.POWER_OFF)
                KeyRow(pad, power + pad.of(Key.SPEED_DOWN, Key.SPEED, Key.SPEED_UP))
                pad.of(Key.SWING, Key.TIMER, Key.MODE, Key.LIGHT, Key.NATURAL, Key.SLEEP, Key.BOOST, Key.REVERSE).let { keys -> for (row in keys.chunked(if (keys.size in 5..6) 3 else 4)) KeyRow(pad, row) }
            }
        }
        if (skills.brightness) BroadSlider("Light", (doing.brightness ?: 100) / 100f, "${doing.brightness ?: 100}%", { value -> pad.control.run("brightness") { it.turn(Dial.BRIGHTNESS, (value * 100).roundToInt().coerceAtLeast(1)) } }, icon = Icons.Rounded.BrightnessMedium, fill = Color(0xFFFFC94D))
        Parts(pad)
        val groups = skills.choices.filter { it.group != IrLine.BUTTONS }.groupBy { it.group }
        if (groups.isNotEmpty()) Panel { ChoiceGroups(pad, groups) }
        MoreKeys(pad, setOf(Key.POWER, Key.POWER_ON, Key.POWER_OFF, Key.SPEED, Key.SPEED_UP, Key.SPEED_DOWN, Key.SWING, Key.TIMER, Key.MODE, Key.LIGHT, Key.NATURAL, Key.SLEEP, Key.BOOST, Key.REVERSE) + Key.digits.drop(1))
    }
}

/** What an air conditioner's own remote shows on its display. Every touch sends all of it. */
@Composable
private fun AirPad(pad: Pad) {
    val range = pad.skills.climate ?: return
    val now = pad.doing.climate ?: AcState()
    fun send(edit: (AcState) -> AcState) {
        val next = edit(now)
        pad.control.run("climate") { it.cool(next) }
    }
    val colors = when (now.mode) {
        AcMode.HEAT -> listOf(Color(0xFFFFC233), Color(0xFFE5484D))
        AcMode.COOL -> listOf(Color(0xFF2F6BFF), Color(0xFF35C3E8))
        AcMode.DRY -> listOf(Color(0xFF159A8C), Color(0xFF6CD0C4))
        AcMode.FAN -> listOf(Color(0xFF8A94A1), Color(0xFFB9C1CB))
        AcMode.AUTO -> listOf(Color(0xFF2F6BFF), Color(0xFF29B98A), Color(0xFFF2B01E))
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 20.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ArcDial("Temperature", now.temperature, range, { value -> send { it.copy(on = true, temperature = value) } }, Modifier.widthIn(max = 280.dp), colors, "${now.temperature} degrees", hasTicks = true) {
                    Text(if (now.on) now.mode.label else "Off", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${now.temperature}°", style = MaterialTheme.typography.displayMedium, color = if (now.on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        RemoteKey("Cooler", { send { it.copy(on = true, temperature = (it.temperature - 1).coerceIn(range)) } }, {}, icon = Icons.Rounded.Remove, size = 48.dp)
                        RemoteKey("Warmer", { send { it.copy(on = true, temperature = (it.temperature + 1).coerceIn(range)) } }, {}, icon = Icons.Rounded.Add, size = 48.dp)
                    }
                }
                RemoteKey(if (now.on) "Turn off" else "Turn on", { send { it.copy(on = !it.on) } }, {}, buzz = Buzz.STRONG, icon = Icons.Rounded.PowerSettingsNew, tint = if (now.on) Color(0xFFE5484D) else Color(0xFF2E9E50), size = 64.dp, caption = true)
            }
        }
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (mode in AcMode.entries) Tile(mode.label, mode.icon, now.mode == mode, Modifier.weight(1f)) { send { it.copy(on = true, mode = mode) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((level, name) in listOf("Auto", "Low", "Medium", "High").withIndex()) Tile(name, FanIcon, now.fan == level, Modifier.weight(1f), dots = level) { send { it.copy(on = true, fan = level) } }
                    Tile("Swing", Icons.Rounded.SwapVert, now.swing, Modifier.weight(1f)) { send { it.copy(on = true, swing = !it.swing) } }
                }
            }
        }
    }
}

/** A choice with a picture, one of several in a row. @param dots counts under the picture, for levels */
@Composable
private fun Tile(label: String, icon: ImageVector, isOn: Boolean, modifier: Modifier = Modifier, dots: Int = 0, onClick: () -> Unit) {
    val front = if (isOn) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh).clickable(role = Role.RadioButton, onClick = felt(action = onClick)).padding(vertical = 10.dp).heightIn(min = 52.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, contentDescription = null, tint = front, modifier = Modifier.size(22.dp))
        if (dots > 0) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { repeat(dots) { Box(Modifier.size(4.dp).background(front, CircleShape)) } }
        Text(label, style = MaterialTheme.typography.labelSmall, color = front, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** Plugs, curtains, and whatever else only has a few buttons. */
@Composable
private fun SwitchPad(pad: Pad) {
    val (skills, doing) = pad.skills to pad.doing
    val hasPower = skills.keys.any { it == Key.POWER || it == Key.POWER_ON || it == Key.POWER_OFF }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (hasPower && (skills.switches && doing.on != null || skills.keys.size == 1)) Panel(padding = PaddingValues(vertical = 28.dp, horizontal = 16.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                PowerDisc(pad)
                Text(doing.word.ifEmpty { "On and off" }, style = MaterialTheme.typography.titleLarge)
                doing.facts.firstOrNull { it.second.endsWith(" W") }?.let { Text("${it.second} right now", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        } else if (hasPower) KeyPanel(pad, listOf(pad.of(Key.POWER_ON, Key.POWER, Key.POWER_OFF)))
        if (skills.position) Panel {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                BroadSlider("Open", (doing.position ?: 0) / 100f, doing.position?.let { "$it%" } ?: "–", { value -> pad.control.run("position") { it.turn(Dial.POSITION, (value * 100).roundToInt()) } }, icon = Icons.Rounded.VerticalAlignCenter)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RemoteKey("Open", { pad.control.run("position") { it.turn(Dial.POSITION, 100) } }, {}, Modifier.weight(1f), icon = Icons.Rounded.KeyboardArrowUp, size = 52.dp, shape = RoundedCornerShape(16.dp), caption = true)
                    if (Key.STOP in pad) RemoteKey("Stop", { pad.control.press(Key.STOP) }, {}, Modifier.weight(1f), icon = Key.STOP.icon, size = 52.dp, shape = RoundedCornerShape(16.dp), caption = true)
                    RemoteKey("Close", { pad.control.run("position") { it.turn(Dial.POSITION, 0) } }, {}, Modifier.weight(1f), icon = Icons.Rounded.KeyboardArrowDown, size = 52.dp, shape = RoundedCornerShape(16.dp), caption = true)
                }
            }
        }
        Parts(pad)
        val groups = skills.choices.filter { it.group != IrLine.BUTTONS }.groupBy { it.group }
        if (groups.isNotEmpty()) Panel { ChoiceGroups(pad, groups) }
        MoreKeys(pad, setOf(Key.POWER, Key.POWER_ON, Key.POWER_OFF) + if (skills.position) setOf(Key.STOP, Key.UP, Key.DOWN) else emptySet())
    }
}
