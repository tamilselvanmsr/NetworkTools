package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.Intent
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.Beacon
import io.github.tamilselvanmsr.networktools.core.control.Finder
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.Stranger
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.platform.Bluetooth
import io.github.tamilselvanmsr.networktools.platform.BluetoothState
import io.github.tamilselvanmsr.networktools.platform.Control
import io.github.tamilselvanmsr.networktools.platform.ControlState
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.KindTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.Refreshable
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.SignalBars
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.holdable
import io.github.tamilselvanmsr.networktools.ui.components.itemGap
import io.github.tamilselvanmsr.networktools.ui.components.path
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import io.github.tamilselvanmsr.networktools.ui.components.wifiLevel
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Looks for devices that can be controlled, over Wi-Fi and Bluetooth at the same time. */
class ControlModel(application: Application) : ToolModel(application) {
    val hub = services.controls
    var found by mutableStateOf<List<Appliance>>(emptyList())
        private set
    var strangers by mutableStateOf<List<Stranger>>(emptyList())
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var hasSearched by mutableStateOf(false)
        private set

    /** Why there was nothing to search on the network. */
    var note by mutableStateOf("")
        private set
    var bluetooth by mutableStateOf(BluetoothState.NOT_ALLOWED)
        private set
    private var place: String? = null
    private var searchedAt = 0L

    init {
        viewModelScope.launch { hub.book.load() }
    }

    fun lookAtBluetooth() {
        bluetooth = hub.bluetooth.state
    }

    /** @param everyone also tries addresses where nobody has answered so far */
    fun search(lan: LanModel, everyone: Boolean) = begin {
        lookAtBluetooth()
        progress = 0f
        coroutineScope {
            launch { hub.bluetooth.scan(12_000) }
            launch { searchNetwork(lan, everyone) }
        }
        searchedAt = System.currentTimeMillis()
        hasSearched = true
    }

    private suspend fun searchNetwork(lan: LanModel, everyone: Boolean) {
        val chosen = lan.chosen?.id
        if (chosen != place) {
            found = emptyList()
            strangers = emptyList()
        }
        place = chosen
        val network = withContext(Dispatchers.IO) { services.network.lanTarget(chosen) }
        note = if (network == null) "This phone is on no local network, so only Bluetooth was searched. TVs and lights are usually on the Wi-Fi." else if (network.target.isShared) "A mobile network has no devices of yours. Join your Wi-Fi to find TVs and lights." else ""
        if (network == null || network.target.isShared) return
        val own = network.target.selfIp
        val known = lan.online.map { it.device.ip }.filter { it in network && it != own }.mapNotNull(Ip::parseV4)
        val rest = if (everyone) network.target.subnet.limitedTo(1024).hosts().filter { it !in known && Ip.format(it) != own }.toList() else emptyList()
        val all = known + rest
        val checked = AtomicInteger()
        val gadgets = ConcurrentHashMap<String, Gadget>()
        services.withMulticast {
            Finder.search(
                listOf(InetAddress.getByName("255.255.255.255"), Ip.toInet(network.target.subnet.broadcast)), all.map(Ip::toInet), network.binder,
                onChecked = { checked.incrementAndGet().let { if (it % 32 == 0) progress = it.toFloat() / (all.size * Finder.portCount) } },
                onStranger = { stranger -> viewModelScope.launch { if (strangers.none { it.address == stranger.address && it.reason == stranger.reason }) strangers = (strangers + stranger).sortedBy { it.name.lowercase() } } },
            ) { gadget ->
                if (gadget.address == own) return@search
                viewModelScope.launch {
                    val device = lan.find(gadget.address)?.device
                    // The address of its network card wakes it later, when it answers nothing else.
                    val mac = gadget.details["mac"] ?: device?.mac?.let(Mac::normalize)
                    val named = gadget.copy(name = gadget.name.ifEmpty { device?.name?.takeIf { it != device.ip && gadget.model.isEmpty() }.orEmpty() }, details = if (mac == null) gadget.details else gadget.details + ("mac" to mac))
                    // The more somebody has said about a device, the better.
                    gadgets.merge(gadget.key, named) { old, new -> new.copy(name = new.name.ifEmpty { old.name }, maker = new.maker.ifEmpty { old.maker }, model = new.model.ifEmpty { old.model }, details = old.details + new.details) }
                    val before = found.flatMap { it.ways }.filter { !gadgets.containsKey(it.key) }
                    found = Appliance.of(before + gadgets.values)
                }
            }
        }
        hub.book.meet(found)
    }

    /** Whoever is known to be here is asked at most every few minutes. */
    fun refresh(lan: LanModel) {
        if (running || lan.online.isEmpty() && lan.chosen != null || place == lan.chosen?.id && System.currentTimeMillis() - searchedAt < 180_000) return
        search(lan, everyone = false)
    }

    fun change(work: suspend () -> Unit) {
        viewModelScope.launch { work() }
    }
}

private fun Beacon.toSpeaker() = Appliance("sound:$address", listOf(Gadget("sound:$address", Way.SOUND, GadgetKind.SPEAKER, address, 0, maker, "", name)))

/** Everything that this phone can be a remote control for. */
@Composable
fun ControlPage(open: Open, lan: LanModel, model: ControlModel = viewModel()) {
    val online = lan.online.size
    val saved by model.hub.book.all.collectAsState()
    val beacons by model.hub.bluetooth.beacons.collectAsState()
    val access = rememberPermissions(Bluetooth.permissions)
    val turnOn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { model.lookAtBluetooth() }
    LaunchedEffect(access.granted) {
        model.lookAtBluetooth()
        if (access.granted && model.hasSearched) model.search(lan, everyone = false)
    }
    LifecycleResumeEffect(Unit) {
        model.lookAtBluetooth()
        onPauseOrDispose { }
    }
    LaunchedEffect(online, lan.chosen?.id) { model.refresh(lan) }
    val mine = saved.orEmpty()
    val near = (model.found + beacons.filter { it.obeys }.map { Appliance.of(listOf(it.toGadget())).first() } + beacons.filter { it.isConnected && it.kind == GadgetKind.SPEAKER }.map { it.toSpeaker() }).filter { seen -> mine.none { it.meets(seen) } }
    val around = beacons.filter { beacon -> !beacon.obeys && !(beacon.isConnected && beacon.kind == GadgetKind.SPEAKER) }
    var showsAround by rememberSaveable { mutableStateOf(false) }
    var showsStrangers by rememberSaveable { mutableStateOf(false) }
    fun show(appliance: Appliance) {
        model.hub.book.keepForNow(appliance)
        open(Tool.GADGET, appliance.id)
    }
    Refreshable({ if (!model.running) model.search(lan, everyone = false) }, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().widthIn(max = 720.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(itemGap)) {
            item(key = "scan") { ScanPanel(model, model.found.sumOf { it.ways.size }, beacons.size, access.granted, { if (access.granted) turnOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) else access.request() }, { open(Tool.INFRARED, "") }) { model.search(lan, everyone = true) } }
            model.error?.let { item(key = "error") { Notice(it, Tone.WARNING) } }
            if (mine.isNotEmpty()) {
                item(key = "mine") { SectionTitle("My devices") }
                items(mine.chunked(2), key = { row -> "row-" + row.joinToString { it.id } }) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (appliance in row) ApplianceTile(appliance, model, Modifier.weight(1f)) { open(Tool.GADGET, appliance.id) }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            if (near.isNotEmpty()) {
                item(key = "near") { SectionTitle("Found nearby", trailing = count(near.size, "device")) }
                itemsIndexed(near, key = { _, appliance -> "near-${appliance.id}" }) { index, appliance -> ListRow(index == 0, index == near.lastIndex) { FoundRow(appliance) { show(appliance) } } }
            } else if (mine.isEmpty() && model.hasSearched && !model.running) item(key = "nothing") {
                Notice(model.note.ifEmpty { "Nothing that takes orders has answered. Turn the TV or light on, and make sure that it is on the same Wi-Fi. With infrared, no network is needed at all." })
            }
            item(key = "more") { SectionTitle("More remote controls") }
            item(key = "more-1") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionCard(Icons.Rounded.SettingsRemote, Tool.INFRARED.title, "TV, air conditioner, fan and more, by brand", Modifier.weight(1f)) { open(Tool.INFRARED, "") }
                    ActionCard(Icons.Rounded.Keyboard, Tool.KEYBOARD.title, "For TVs and computers with Bluetooth", Modifier.weight(1f)) { open(Tool.KEYBOARD, "") }
                }
            }
            item(key = "more-2") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionCard(Icons.Rounded.Hub, Tool.LEARN.title, "Record buttons through an infrared hub", Modifier.weight(1f)) { open(Tool.LEARN, "") }
                    ActionCard(Icons.Rounded.Upload, "Import a remote", "A file with codes, or a code from the web", Modifier.weight(1f)) { open(Tool.LEARN, "import") }
                }
            }
            if (model.strangers.isNotEmpty()) {
                item(key = "strangers") { Fold("Seen, but only obeys its maker's app", model.strangers.size, showsStrangers) { showsStrangers = !showsStrangers } }
                if (showsStrangers) itemsIndexed(model.strangers, key = { index, _ -> "stranger-$index" }) { index, stranger -> ListRow(index == 0, index == model.strangers.lastIndex) { StrangerRow(stranger) } }
            }
            if (around.isNotEmpty()) {
                item(key = "around") { Fold("Others around with Bluetooth", around.size, showsAround) { showsAround = !showsAround } }
                if (showsAround) itemsIndexed(around.take(80), key = { _, beacon -> "ble-${beacon.address}" }) { index, beacon -> ListRow(index == 0, index == minOf(around.size, 80) - 1) { BeaconRow(beacon) { show(Appliance.of(listOf(beacon.toGadget())).first()) } } }
            }
        }
    }
}

/** What the phone has to look and to speak with, and the button to look again. */
@Composable
private fun ScanPanel(model: ControlModel, onNetwork: Int, onBluetooth: Int, isAllowed: Boolean, onBluetoothWanted: () -> Unit, onInfrared: () -> Unit, onScan: () -> Unit) {
    Panel(padding = PaddingValues(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Sweep(model.running, Modifier.size(64.dp))
            Column(Modifier.weight(1f)) {
                Text(if (model.running) "Looking around…" else "Remote control", style = MaterialTheme.typography.titleLarge)
                Text(if (model.running) "On the network and over Bluetooth" else "For TVs, lights, speakers, fans and more", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Sense(Icons.Rounded.Wifi, "Wi-Fi", if (onNetwork > 0) "$onNetwork found" else if (model.running) "Searching" else "Ready", true, Modifier.weight(1f))
            val bluetooth = when (model.bluetooth) {
                BluetoothState.READY -> if (onBluetooth > 0) "$onBluetooth around" else if (model.running) "Searching" else "Ready"
                BluetoothState.OFF -> "Turn on"
                BluetoothState.NOT_ALLOWED -> "Allow"
                BluetoothState.NONE -> "None"
            }
            Sense(Icons.Rounded.Bluetooth, "Bluetooth", bluetooth, isAllowed && model.bluetooth == BluetoothState.READY, Modifier.weight(1f), if (model.bluetooth == BluetoothState.OFF || model.bluetooth == BluetoothState.NOT_ALLOWED) onBluetoothWanted else null)
            Sense(Icons.Rounded.SettingsRemote, "Infrared", if (model.hub.infrared.isThere) "Ready" else "Not built in", model.hub.infrared.isThere, Modifier.weight(1f), onInfrared)
        }
        if (model.running) {
            LinearProgressIndicator(progress = { model.progress }, Modifier.fillMaxWidth().padding(top = 14.dp))
            OutlinedButton(onClick = model::stop, Modifier.fillMaxWidth().padding(top = 12.dp).height(48.dp), shape = MaterialTheme.shapes.medium) {
                Icon(Icons.Rounded.Stop, contentDescription = null, Modifier.size(20.dp))
                Text("Stop", Modifier.padding(start = 8.dp))
            }
        } else Button(onClick = onScan, Modifier.fillMaxWidth().padding(top = 14.dp).height(48.dp), shape = MaterialTheme.shapes.medium) {
            Icon(Icons.Rounded.Radar, contentDescription = null, Modifier.size(20.dp))
            Text("Scan everything nearby", Modifier.padding(start = 8.dp))
        }
    }
}

/** One of the ways in which the phone reaches others. */
@Composable
private fun Sense(icon: ImageVector, name: String, state: String, isOn: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Column(modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, modifier = Modifier.size(16.dp))
            Text(name, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
        Text(state, style = MaterialTheme.typography.titleSmall, color = if (!isOn && onClick != null && (state == "Allow" || state == "Turn on")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A radar that turns while the search goes on. */
@Composable
private fun Sweep(isOn: Boolean, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val angle = if (isOn) rememberInfiniteTransition(label = "sweep").animateFloat(0f, 360f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "angle").value else 0f
    Canvas(modifier) {
        val radius = size.minDimension / 2
        for (ring in 1..3) drawCircle(color.copy(alpha = if (isOn) 0.35f else 0.2f), radius * ring / 3 - 1.dp.toPx(), style = Stroke(1.2.dp.toPx()))
        drawCircle(color, 3.dp.toPx())
        if (isOn) rotate(angle) {
            drawCircle(Brush.sweepGradient(0f to Color.Transparent, 0.7f to Color.Transparent, 1f to color.copy(alpha = 0.55f)), radius)
            drawLine(color, center, center + Offset(radius, 0f), 2.dp.toPx())
        } else for ((x, y) in listOf(0.45f to -0.3f, -0.5f to 0.15f, 0.15f to 0.62f)) drawCircle(color.copy(alpha = 0.7f), 2.6.dp.toPx(), center + Offset(x * radius, y * radius))
    }
}

/** Devices that say by themselves how they are, without disturbing anybody. */
private val telling = setOf(Way.WIZ, Way.YEELIGHT, Way.LIFX, Way.KASA, Way.TAPO, Way.MAGIC_HOME, Way.GOVEE, Way.TASMOTA, Way.SHELLY, Way.WLED, Way.HUE, Way.NANOLEAF, Way.ELGATO, Way.DENON, Way.YAMAHA, Way.ONKYO, Way.SOUNDTOUCH, Way.ROKU, Way.CAST, Way.RENDERER, Way.SOUND, Way.INFRARED)

/** A device on the front page. A touch opens its page, and the button in the corner turns it on and off right away. */
@Composable
private fun ApplianceTile(appliance: Appliance, model: ControlModel, modifier: Modifier, onOpen: () -> Unit) {
    val gadget = appliance.best
    // The control is shared with the device's page, so both know the same.
    val control = remember(gadget) { model.hub.control(gadget) }
    if (gadget.way in telling) LifecycleStartEffect(control) {
        control.begin(quiet = true)
        onStopOrDispose { control.end(quiet = true) }
    }
    val doing by control.doing.collectAsState()
    val state by control.state.collectAsState()
    val skills by control.skills.collectAsState()
    val isOn = doing.on == true || doing.climate?.on == true
    val isGone = gadget.way in telling && state is ControlState.Failed
    val text = when {
        isGone -> "Does not answer"
        doing.climate != null -> doing.climate!!.let { if (it.on) "${it.mode.label} · ${it.temperature}°" else "Off" }
        doing.title.isNotEmpty() -> doing.title
        doing.on == true && doing.speed != null -> "On · Speed ${doing.speed}"
        doing.on == true && doing.brightness != null -> "On · ${doing.brightness}%"
        doing.on == true && doing.volume != null -> "On · Volume ${doing.volume}"
        doing.on != null -> if (isOn) "On" else "Off"
        doing.volume != null -> "Volume ${doing.volume}"
        else -> gadget.way.label
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.clip(MaterialTheme.shapes.large).clickable(onClick = onOpen)) {
        Column(Modifier.heightIn(min = 124.dp).padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.Top) {
                KindTile(appliance.kind, size = 42.dp, dimmed = isGone)
                Spacer(Modifier.weight(1f))
                if (gadget.way != Way.SOUND && !(gadget.way == Way.BROADLINK && gadget.kind == GadgetKind.HUB) && (gadget.way !in telling || skills.keys.isEmpty() || skills.keys.any { it == Key.POWER || it == Key.POWER_ON || it == Key.POWER_OFF })) QuickPower(control, isOn, gadget.way in telling)
            }
            Column(Modifier.padding(top = 10.dp)) {
                Text(appliance.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(text, style = MaterialTheme.typography.bodySmall, color = if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun QuickPower(control: Control, isOn: Boolean, isHeld: Boolean) {
    var isPressed by remember { mutableStateOf(false) }
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(if (isOn) MaterialTheme.colorScheme.primary else if (isPressed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh).semantics { contentDescription = if (isOn) "Turn off" else "Turn on or off" }.holdable("", true, { isPressed = it }, {
            // The others are only called for this one command.
            if (!isHeld) control.begin(quiet = true)
            val skills = control.skills.value
            val on = control.doing.value.on ?: control.doing.value.climate?.on
            if (skills.switches && on != null) control.run { it.power(!on) } else if (skills.keys.isEmpty() || Key.POWER in skills.keys) control.press(Key.POWER) else control.press(Key.POWER_ON)
            if (!isHeld) control.end(quiet = true)
        }, {}),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, tint = if (isOn) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(21.dp)) }
}

@Composable
private fun FoundRow(appliance: Appliance, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Control", onClick = onOpen).padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        KindTile(appliance.kind)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(appliance.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(appliance.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (way in appliance.ways.take(2)) Label(way.way.label, way.way.path.second)
                if (appliance.ways.size > 2) Label("+${appliance.ways.size - 2}", appliance.ways[2].way.path.second)
            }
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun StrangerRow(stranger: Stranger) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        KindTile(stranger.kind, dimmed = true)
        Column(Modifier.weight(1f)) {
            Text(stranger.name, style = MaterialTheme.typography.titleSmall)
            Text(listOf(stranger.maker, stranger.address).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stranger.reason, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun BeaconRow(beacon: Beacon, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = beacon.canConnect, onClickLabel = "Look inside", onClick = onOpen).padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        KindTile(beacon.kind, dimmed = beacon.name.isEmpty())
        Column(Modifier.weight(1f)) {
            Text(beacon.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(beacon.maker.takeIf { it !in beacon.title }.orEmpty(), beacon.address, if (beacon.isPaired) "paired" else "").filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall.copy(fontFamily = AppTheme.mono.fontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (beacon.readings.isNotEmpty()) Text(beacon.readings.joinToString("  ·  ") { it.second }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            if (beacon.hint.isNotEmpty()) Text(beacon.hint, style = MaterialTheme.typography.bodySmall)
        }
        beacon.signal?.let { signal ->
            Column(horizontalAlignment = Alignment.End) {
                SignalBars(wifiLevel(signal + 5), "Signal $signal dBm")
                Text("$signal dBm", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A heading that hides what is below it until somebody wants to know. */
@Composable
private fun Fold(title: String, count: Int, isOpen: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp), modifier = Modifier.fillMaxWidth()) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("$count", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(if (isOpen) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = if (isOpen) "Hide" else "Show", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
