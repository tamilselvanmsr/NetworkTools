package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.Beacon
import io.github.tamilselvanmsr.networktools.core.control.Beacons
import io.github.tamilselvanmsr.networktools.core.control.Finder
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Journal
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.Pace
import io.github.tamilselvanmsr.networktools.core.control.Roster
import io.github.tamilselvanmsr.networktools.core.control.SeenDevice
import io.github.tamilselvanmsr.networktools.core.control.Sighting
import io.github.tamilselvanmsr.networktools.core.control.Stranger
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.brief
import io.github.tamilselvanmsr.networktools.core.control.isNear
import io.github.tamilselvanmsr.networktools.core.control.place
import io.github.tamilselvanmsr.networktools.core.control.tells
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.Bluetooth
import io.github.tamilselvanmsr.networktools.platform.BluetoothState
import io.github.tamilselvanmsr.networktools.platform.Control
import io.github.tamilselvanmsr.networktools.platform.ControlState
import io.github.tamilselvanmsr.networktools.platform.Held
import io.github.tamilselvanmsr.networktools.platform.NameShelf
import io.github.tamilselvanmsr.networktools.platform.Outcome
import io.github.tamilselvanmsr.networktools.platform.openBluetoothDevice
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.KindTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PermissionState
import io.github.tamilselvanmsr.networktools.ui.components.Refreshable
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Segments
import io.github.tamilselvanmsr.networktools.ui.components.SignalBars
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ago
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.clock
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import io.github.tamilselvanmsr.networktools.ui.components.holdable
import io.github.tamilselvanmsr.networktools.ui.components.icon
import io.github.tamilselvanmsr.networktools.ui.components.itemGap
import io.github.tamilselvanmsr.networktools.ui.components.path
import io.github.tamilselvanmsr.networktools.ui.components.rememberNotifications
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import io.github.tamilselvanmsr.networktools.ui.components.tint
import io.github.tamilselvanmsr.networktools.ui.components.wifiLevel
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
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

    /** Whether the phone was on a network with others when it last looked. */
    var isOnNetwork by mutableStateOf(true)
        private set
    var bluetooth by mutableStateOf(BluetoothState.NOT_ALLOWED)
        private set
    private var place: String? = null
    private var searchedAt = 0L
    val watch = services.nearby
    val names = services.names

    /** Whether the names of makers and models are being compared with the web. */
    var isRenewing by mutableStateOf(false)
        private set

    /** What has come of that, or "". */
    var namesNews by mutableStateOf("")
        private set

    /** The address of the headphones that are being connected or disconnected now. */
    var busyWith by mutableStateOf<String?>(null)
        private set

    /** Why that did not work, or "". */
    var outcome by mutableStateOf("")
        private set

    init {
        viewModelScope.launch(Problems.handler) { hub.book.load() }
        viewModelScope.launch(Problems.handler) { hub.bluetooth.readBook() }
    }

    /** @param onAndroid leads to where Android does it, for what it keeps to its own pages */
    fun connect(address: String, onAndroid: () -> Unit) = ask(address, "It has not answered. It has to be on, near, and not busy with another phone or computer.", onAndroid) { hub.bluetooth.connect(address) }
    fun disconnect(address: String, onAndroid: () -> Unit) = ask(address, "Android has taken the order, but it is still connected.", onAndroid) { hub.bluetooth.disconnect(address) }

    private fun ask(address: String, silence: String, onAndroid: () -> Unit, work: suspend () -> Outcome) {
        if (busyWith != null) return
        busyWith = address
        outcome = ""
        viewModelScope.launch(Problems.handler) {
            try {
                when (work()) {
                    Outcome.DONE -> hub.bluetooth.beacons.value.firstOrNull { it.address == address && it.kind.isSound }?.let { hub.control(it.toSound()).run { line -> line.refresh() } }
                    Outcome.SILENT -> outcome = silence
                    Outcome.REFUSED -> onAndroid()
                }
            } finally {
                busyWith = null
            }
        }
    }

    fun pair(address: String) {
        outcome = if (hub.bluetooth.pair(address)) "" else "Android did not start the pairing. Some devices have to be put into pairing mode first, mostly by holding a button."
    }

    /** @return where the page for headphones and speakers finds them */
    fun soundPage(beacon: Beacon): String {
        val gadget = beacon.toSound()
        hub.book.keepForNow(Appliance(gadget.key, listOf(gadget)))
        return gadget.key
    }

    fun renewNames() {
        if (isRenewing) return
        isRenewing = true
        viewModelScope.launch(Problems.handler) {
            namesNews = try {
                val more = names.renew()
                if (more > 0) "%,d names are new.".format(more) else "Nothing new since the last time."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                error.friendly()
            } finally {
                isRenewing = false
            }
        }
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
        isOnNetwork = network != null && !network.target.isShared
        note = when {
            network == null && hub.bluetooth.state != BluetoothState.READY -> "This phone is on no local network, and it cannot look with Bluetooth either. Join your Wi-Fi to find TVs and lights, or turn on Bluetooth."
            network == null -> "This phone is on no local network, so only Bluetooth was searched. TVs and lights are usually on the Wi-Fi."
            network.target.isShared -> "A mobile network has no devices of yours. Join your Wi-Fi to find TVs and lights."
            else -> ""
        }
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
                onStranger = { stranger ->
                    Journal.heard(stranger.address, "Network", "${stranger.name} is here, but takes no orders from this app") { stranger.reason }
                    viewModelScope.launch(Problems.handler) { if (strangers.none { it.address == stranger.address && it.reason == stranger.reason }) strangers = (strangers + stranger).sortedBy { it.name.lowercase() } }
                },
            ) { gadget ->
                if (gadget.address == own) return@search
                Journal.call(gadget.place, gadget.title)
                Journal.heard(gadget.place, if (gadget.port > 0) "Port ${gadget.port}" else "Network", "Can be controlled as ${gadget.way.label}") { listOf(listOf(gadget.maker, gadget.model, gadget.name).filter { it.isNotEmpty() }.joinToString(" · "), "Kind: ${gadget.kind.label}", gadget.details.entries.joinToString("\n") { "${it.key}: ${it.value}" }).filter { it.isNotEmpty() }.joinToString("\n") }
                viewModelScope.launch(Problems.handler) {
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
        viewModelScope.launch(Problems.handler) { work() }
    }
}

/** How many of one sort are connected to this phone, and how many more could be. */
private class Standing(val connected: Int, val available: Int)

/** Somebody who could be connected or controlled: one that takes orders from the app, or one of Bluetooth. */
private class Reachable(val appliance: Appliance? = null, val beacon: Beacon? = null) {
    val isBluetooth: Boolean get() = beacon != null || appliance!!.best.way.isNear
    val key: String get() = appliance?.id ?: beacon!!.address
}

private enum class Reach(val label: String) { ALL("All"), NETWORK("Wi-Fi"), BLUETOOTH("Bluetooth") }

/** How many of a list are shown before somebody asks for the rest. */
private const val FEW = 8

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
    FollowBluetooth(model.hub.bluetooth, access.granted)
    val book by model.hub.bluetooth.book.collectAsState()
    val log by model.watch.log.collectAsState()
    val held by model.hub.held.collectAsState()
    // Headphones and speakers belong to Android, which connects them. They are listed while they are connected, or among the others.
    val mine = saved.orEmpty().filter { it.best.way != Way.SOUND }
    val near = (model.found + beacons.filter { it.obeys && it.isHere }.map { Appliance.of(listOf(it.toGadget())).first() }).filter { seen -> mine.none { it.meets(seen) } && held.none { it.appliance.meets(seen) } }
    // What the app holds on to, or lists as one of the devices, may be known to Android as well, but it is still one device.
    val roster = remember(beacons, book, held, saved) {
        Roster.of(beacons, book?.devices.orEmpty(), System.currentTimeMillis()) { beacon -> beacon.obeys && beacon.isHere || held.any { Beacons.isSame(beacon, it.appliance) } || !beacon.isConnected && !beacon.isPaired && mine.any { Beacons.isSame(beacon, it) } }
    }
    val others = near.map { Reachable(appliance = it) } + roster.available.map { Reachable(beacon = it) }
    val onNetwork = Standing(held.count { !it.appliance.best.way.isNear }, model.found.count { seen -> held.none { it.appliance.meets(seen) } })
    val overBluetooth = Standing(roster.connected.size + held.count { it.appliance.best.way.medium == "Bluetooth" }, others.count { it.isBluetooth })
    val connected = held.map { it.appliance.title } + roster.connected.map { it.title }
    var reach by rememberSaveable { mutableStateOf(Reach.ALL) }
    var showsAll by rememberSaveable { mutableStateOf(false) }
    var showsPaired by rememberSaveable { mutableStateOf(false) }
    var showsNameless by rememberSaveable { mutableStateOf(false) }
    var showsEarlier by rememberSaveable { mutableStateOf(false) }
    var showsStrangers by rememberSaveable { mutableStateOf(false) }
    fun show(appliance: Appliance) {
        model.hub.book.keepForNow(appliance)
        open(Tool.GADGET, appliance.id)
    }
    fun show(beacon: Beacon) = if (beacon.kind.isSound && beacon.isConnected) open(Tool.GADGET, model.soundPage(beacon)) else open(Tool.BLUETOOTH, beacon.address)
    fun isNew(beacon: Beacon) = book?.find(beacon.address)?.first?.let { it > roster.newSince } == true
    Refreshable({ if (!model.running) model.search(lan, everyone = false) }, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().widthIn(max = 720.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(itemGap)) {
            fun beaconList(name: String, beacons: List<Beacon>, isQuiet: Boolean, more: (@Composable () -> Unit)? = null) {
                itemsIndexed(beacons, key = uniqueKeys(beacons) { beacon -> "$name-${beacon.address}" }) { index, beacon ->
                    ListRow(index == 0, index == beacons.lastIndex && more == null) { BeaconRow(beacon, isQuiet, if (name == "earlier") book?.find(beacon.address) else null, isNew(beacon), model) { show(beacon) } }
                }
                if (more != null) item(key = "$name-more") { ListRow(first = false, last = true) { more() } }
            }
            item(key = "scan") {
                ScanPanel(model, connected, onNetwork, overBluetooth, online, access.granted, { if (access.granted) turnOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) else access.request() }, open) { model.search(lan, everyone = true) }
            }
            model.error?.let { item(key = "error") { Notice(it, Tone.WARNING) } }
            if (model.outcome.isNotEmpty()) item(key = "outcome") { Notice(model.outcome, Tone.WARNING) }
            if (connected.isNotEmpty()) {
                item(key = "connected") { SectionTitle("Connected now", trailing = "${connected.size}") }
                itemsIndexed(held, key = uniqueKeys(held) { one -> "held-${one.appliance.id}" }) { index, one -> ListRow(index == 0, index == held.lastIndex && roster.connected.isEmpty()) { HeldRow(one, { model.hub.letGo(one.appliance.id) }) { open(Tool.GADGET, one.appliance.id) } } }
                itemsIndexed(roster.connected, key = uniqueKeys(roster.connected) { beacon -> "connected-${beacon.address}" }) { index, beacon -> ListRow(index == 0 && held.isEmpty(), index == roster.connected.lastIndex) { ConnectedRow(beacon, model) { show(beacon) } } }
            }
            if (mine.isNotEmpty()) {
                item(key = "mine") { SectionTitle("My devices", trailing = "${mine.size}") }
                items(mine.chunked(2), key = { row -> "row-" + row.joinToString { it.id } }) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (appliance in row) ApplianceTile(appliance, model, held.any { it.appliance.id == appliance.id }, Modifier.weight(1f)) { open(Tool.GADGET, appliance.id) }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            if (others.isNotEmpty()) {
                val isMixed = others.any { it.isBluetooth } && others.any { !it.isBluetooth }
                val wanted = others.filter { !isMixed || reach == Reach.ALL || it.isBluetooth == (reach == Reach.BLUETOOTH) }
                val shown = if (showsAll) wanted else wanted.take(FEW)
                item(key = "available") { SectionTitle("Available, not connected", trailing = "${others.size}") }
                if (isMixed) item(key = "reach") { Choices(Reach.entries, reach, { reach = it }) { which -> "${which.label} · ${others.count { which == Reach.ALL || it.isBluetooth == (which == Reach.BLUETOOTH) }}" } }
                itemsIndexed(shown, key = uniqueKeys(shown) { one -> "available-${one.key}" }) { index, one ->
                    ListRow(index == 0, index == shown.lastIndex && wanted.size <= FEW) {
                        one.appliance?.let { FoundRow(it) { show(it) } } ?: one.beacon?.let { BeaconRow(it, isQuiet = false, null, isNew(it), model) { show(it) } }
                    }
                }
                if (wanted.size > FEW) item(key = "available-more") { ListRow(first = false, last = true) { MoreRow(wanted.size - FEW, showsAll) { showsAll = !showsAll } } }
            } else if (mine.isEmpty() && roster.connected.isEmpty() && model.hasSearched && !model.running) item(key = "nothing") {
                Notice(model.note.ifEmpty { "Nothing that takes orders has answered. Turn the TV or light on, and make sure that it is on the same Wi-Fi. With infrared, no network is needed at all." })
            }
            if (roster.paired.isNotEmpty()) {
                item(key = "paired") { SectionTitle("Paired, not connected", trailing = "${roster.paired.size}") }
                val most = 4
                beaconList("paired", if (showsPaired) roster.paired else roster.paired.take(most), isQuiet = true, if (roster.paired.size <= most) null else ({ MoreRow(roster.paired.size - most, showsPaired) { showsPaired = !showsPaired } }))
            }
            if (log.all.isNotEmpty()) {
                item(key = "log") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("New lately", Modifier.weight(1f))
                        TextButton(onClick = model.watch::clearLog, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Clear") }
                    }
                }
                val latest = log.all.take(5)
                itemsIndexed(latest, key = uniqueKeys(latest) { sighting -> "new-${sighting.key}" }) { index, sighting ->
                    ListRow(index == 0, index == latest.lastIndex) {
                        SightingRow(sighting) { sighting.appliance?.let { open(Tool.GADGET, it.id) } ?: open(if (sighting.isBluetooth) Tool.BLUETOOTH else Tool.DEVICE, sighting.address) }
                    }
                }
            }
            if (roster.nameless.isNotEmpty()) {
                item(key = "nameless") { Fold("Nearby, but nobody says who", roster.nameless.size, showsNameless) { showsNameless = !showsNameless } }
                if (showsNameless) beaconList("nameless", roster.nameless, isQuiet = true)
            }
            if (roster.earlier.isNotEmpty()) {
                item(key = "earlier") { Fold("Seen earlier over Bluetooth", roster.earlier.size, showsEarlier) { showsEarlier = !showsEarlier } }
                if (showsEarlier) beaconList("earlier", roster.earlier, isQuiet = true)
            }
            if (model.strangers.isNotEmpty()) {
                item(key = "strangers") { Fold("Seen, but only obeys its maker's app", model.strangers.size, showsStrangers) { showsStrangers = !showsStrangers } }
                if (showsStrangers) itemsIndexed(model.strangers, key = { index, _ -> "stranger-$index" }) { index, stranger -> ListRow(index == 0, index == model.strangers.lastIndex) { StrangerRow(stranger) } }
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
            item(key = "widgets") { ActionCard(Icons.Rounded.Widgets, Tool.WIDGETS.title, Tool.WIDGETS.summary) { open(Tool.WIDGETS, "") } }
            item(key = "watch") { WatchPanel(model, access, open) }
            item(key = "names") { NamesPanel(model) }
            item(key = "journal") { JournalPanel(open) }
        }
    }
}

/** Who is connected and how many could be, what the phone has to look and to speak with, and the button to look again. */
@Composable
private fun ScanPanel(model: ControlModel, connected: List<String>, network: Standing, bluetooth: Standing, online: Int, isAllowed: Boolean, onBluetoothWanted: () -> Unit, open: Open, onScan: () -> Unit) {
    Panel(padding = PaddingValues(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Sweep(model.running, Modifier.size(64.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val available = network.available + bluetooth.available
                Text(if (connected.isNotEmpty() || available > 0) "${connected.size} connected, $available available" else if (model.running) "Looking around…" else "Remote control", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (connected.isNotEmpty()) Roster.some(connected) else if (model.running) "On the network and over Bluetooth" else if (available > 0) "Nothing is connected right now" else "For TVs, lights, speakers, fans and more",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        fun state(tally: Standing) = if (model.hasSearched || model.running || tally.connected + tally.available > 0) "${tally.connected} connected" else "Ready"
        fun more(tally: Standing) = if (model.hasSearched || tally.connected + tally.available > 0) "${tally.available} available" else if (model.running) "Searching" else ""
        Row(Modifier.padding(top = 14.dp).height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val isThere = model.isOnNetwork
            Sense(Icons.Rounded.Wifi, "Wi-Fi", if (isThere) state(network) else "Not joined", isThere, Modifier.weight(1f), if (isThere) listOf(more(network), if (online > 0) "$online online" else "").filter { it.isNotEmpty() }.joinToString(" · ") else "", isThere && network.connected > 0) { open(Tool.LAN, "") }
            val isReady = isAllowed && model.bluetooth == BluetoothState.READY
            val word = when (model.bluetooth) {
                BluetoothState.READY -> state(bluetooth)
                BluetoothState.OFF -> "Turn on"
                BluetoothState.NOT_ALLOWED -> "Allow"
                BluetoothState.NONE -> "None"
            }
            Sense(Icons.Rounded.Bluetooth, "Bluetooth", word, isReady, Modifier.weight(1f), if (isReady) more(bluetooth) else "", isReady && bluetooth.connected > 0, if (model.bluetooth == BluetoothState.OFF || model.bluetooth == BluetoothState.NOT_ALLOWED) onBluetoothWanted else null)
        }
        Row(Modifier.padding(top = 8.dp).fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { open(Tool.INFRARED, "") }.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            val isThere = model.hub.infrared.isThere
            Icon(Icons.Rounded.SettingsRemote, contentDescription = null, tint = if (isThere) Icons.Rounded.SettingsRemote.tint.picture else MaterialTheme.colorScheme.outline, modifier = Modifier.size(16.dp))
            Text("Infrared", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (isThere) "Ready" else "Not built in", style = MaterialTheme.typography.titleSmall)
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

/** One of the ways in which the phone reaches others. @param more a second line below [state], or "" */
@Composable
private fun Sense(icon: ImageVector, name: String, state: String, isOn: Boolean, modifier: Modifier = Modifier, more: String = "", isActive: Boolean = false, onClick: (() -> Unit)? = null) {
    Column(modifier.fillMaxHeight().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = if (isOn) icon.tint.picture else MaterialTheme.colorScheme.outline, modifier = Modifier.size(16.dp))
            Text(name, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
        Text(state, style = MaterialTheme.typography.titleSmall, color = if (isActive) AppTheme.signals.good else if (!isOn && onClick != null && (state == "Allow" || state == "Turn on")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (more.isNotEmpty()) Text(more, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

/** A device on the front page. A touch opens its page, and the button in the corner turns it on and off right away. */
@Composable
private fun ApplianceTile(appliance: Appliance, model: ControlModel, isHeld: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    val gadget = appliance.best
    // The control is shared with the device's page, so both know the same.
    val control = remember(gadget) { model.hub.control(gadget) }
    if (gadget.way.tells) LifecycleStartEffect(control) {
        control.begin(quiet = true)
        onStopOrDispose { control.end(quiet = true) }
    }
    val doing by control.doing.collectAsState()
    val state by control.state.collectAsState()
    val skills by control.skills.collectAsState()
    val isOn = doing.on == true || doing.climate?.on == true
    val isGone = gadget.way.tells && state is ControlState.Failed
    val text = if (isGone) "Does not answer" else doing.brief().ifEmpty { if (isHeld) "Connected" else gadget.way.label }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.clip(MaterialTheme.shapes.large).clickable(onClick = onOpen)) {
        Column(Modifier.heightIn(min = 124.dp).padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.Top) {
                KindTile(appliance.kind, size = 42.dp, dimmed = isGone)
                Spacer(Modifier.weight(1f))
                if (gadget.way != Way.SOUND && !(gadget.way == Way.BROADLINK && gadget.kind == GadgetKind.HUB) && (!gadget.way.tells || skills.keys.isEmpty() || skills.keys.any { it == Key.POWER || it == Key.POWER_ON || it == Key.POWER_OFF })) QuickPower(control, isOn, gadget.way.tells)
            }
            Column(Modifier.padding(top = 10.dp)) {
                Text(appliance.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(text, style = MaterialTheme.typography.bodySmall, color = if (isOn || isHeld && !isGone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

/** The search in the background: whether it is on, how often it looks, and what the last look has brought. */
@Composable
private fun WatchPanel(model: ControlModel, bluetooth: PermissionState, open: Open) {
    val watch = model.watch
    val isOn by watch.isOn.collectAsState()
    val pace by watch.pace.collectAsState()
    val look by watch.look.collectAsState()
    val notifications = rememberNotifications()
    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        Toggle("Look around in the background", if (isOn) "A notification tells you when somebody new turns up." else "Tells you when a new device turns up on the Wi-Fi or over Bluetooth, also while you use other apps.", isOn) { on ->
            if (on && !notifications.isAllowed) notifications.ask() else if (on && !bluetooth.granted) bluetooth.request()
            watch.turn(on)
        }
        AnimatedVisibility(isOn) {
            Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("One look every", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Segments(Pace.entries, pace, { watch.choose(it) }) { it.label }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (look.isGoing) "Looking around now…" else if (look.at == 0L) "The first look is on its way" else "Last look at ${clock(look.at)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = watch::lookNow, enabled = !look.isGoing) { Text("Look now") }
                }
                Counted(Icons.Rounded.Wifi, look.networkCount, look.networkNames) { open(Tool.LAN, "") }
                Counted(Icons.Rounded.Bluetooth, look.bluetoothCount.removePrefix("Bluetooth: "), look.bluetoothNames)
                if (look.note.isNotEmpty()) Text(look.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!notifications.isAllowed) Notice("Notifications are off for this app, so it cannot tell you about anybody.", Tone.WARNING, action = "Turn them on") { notifications.ask() }
                Text("With the screen off, it looks every 5 minutes at most, to spare the battery. “Stop” in its notification ends it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** How many the last look has found, and who they are. */
@Composable
private fun Counted(icon: ImageVector, count: String, names: String, onClick: (() -> Unit)? = null) {
    if (count.isEmpty()) return
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = icon.tint.picture, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(count.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.titleSmall)
            if (names.isNotEmpty()) Text(names, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (onClick != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}

/** Something that the app itself keeps connected. */
@Composable
private fun HeldRow(held: Held, onLetGo: () -> Unit, onOpen: () -> Unit) {
    val state by held.control.state.collectAsState()
    val appliance = held.appliance
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open", onClick = onOpen).padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(appliance.kind.icon, active = state is ControlState.Ready, size = 46.dp, tint = appliance.kind.tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(appliance.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val text = when (state) {
                ControlState.Ready -> "Connected over ${appliance.best.way.medium}"
                ControlState.Connecting -> "Connecting…"
                is ControlState.Failed -> "Connection lost, trying again"
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onLetGo) { Text("Disconnect") }
    }
}

/** Something that is connected to this phone over Bluetooth right now. */
@Composable
private fun ConnectedRow(beacon: Beacon, model: ControlModel, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open", onClick = onOpen).padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(beacon.kind.icon, active = true, size = 46.dp, tint = beacon.kind.tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(beacon.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // What it is matters more than how it is connected, and the headphones say both.
            val purpose = beacon.links.filter { it != "Data" && it != "Input" }.joinToString(" and ") { it.lowercase() }
            Text(listOf(beacon.summary, if (purpose.isEmpty()) "" else "for $purpose").filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { "Connected over Bluetooth" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            beacon.battery?.let { Battery(it) }
        }
        LinkButton(beacon, model)
    }
}

/** Connects or disconnects a device that belongs to this phone. Where Android keeps that to itself, it leads to the device's page there. */
@Composable
private fun LinkButton(beacon: Beacon, model: ControlModel) {
    val context = LocalContext.current
    val isBusy = model.busyWith == beacon.address
    TextButton(onClick = { model.link(beacon, context) }, enabled = model.busyWith == null) { Text(if (beacon.isConnected) (if (isBusy) "Disconnecting" else "Disconnect") else if (isBusy) "Connecting" else "Connect") }
}

/** Turns the connection to one of the phone's own devices round. */
fun ControlModel.link(beacon: Beacon, context: Context) {
    if (beacon.isConnected) disconnect(beacon.address) { context.openBluetoothDevice(beacon.address, "Android only does this on its own page. Touch “Disconnect” here.") }
    else connect(beacon.address) { context.openBluetoothDevice(beacon.address, "Android only does this on its own page. Touch “Connect” here.") }
}

@Composable
private fun SightingRow(sighting: Sighting, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open", onClick = onOpen).padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        KindTile(sighting.kind)
        Column(Modifier.weight(1f)) {
            Text(sighting.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sighting.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(ago(sighting.time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** @param isQuiet for those that are away or belong to the phone anyway, and so need no attention */
@Composable
private fun BeaconRow(beacon: Beacon, isQuiet: Boolean, seen: SeenDevice?, isNew: Boolean, model: ControlModel, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Details", onClick = onOpen).padding(horizontal = 14.dp, vertical = if (isQuiet) 7.dp else 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        KindTile(beacon.kind, size = if (isQuiet) 32.dp else 40.dp, dimmed = isQuiet || beacon.name.isEmpty())
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(beacon.title, Modifier.weight(1f, fill = false), style = if (isQuiet) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall, color = if (isQuiet) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (beacon.isPaired && !isQuiet) Label("Yours", Tint.INDIGO) else if (isNew && !isQuiet) Label("New", Tint.ORANGE)
            }
            val what = beacon.summary
            Text(
                listOf(what, if (seen != null) "last seen ${ago(seen.last)}" else if (isQuiet && beacon.signal == null && !beacon.isPaired) "not in range" else beacon.signal?.let(Beacons::distance).orEmpty(), beacon.address.takeIf { what.isEmpty() }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ").replaceFirstChar(Char::uppercase),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (beacon.readings.isNotEmpty()) Text(beacon.readings.joinToString("  ·  ") { it.second }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            if (beacon.hint.isNotEmpty()) Text(beacon.hint, style = MaterialTheme.typography.bodySmall)
        }
        beacon.signal?.let { signal ->
            Column(horizontalAlignment = Alignment.End) {
                SignalBars(wifiLevel(signal + 5), "Signal $signal dBm")
                Text("$signal dBm", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (beacon.isPaired) LinkButton(beacon, model)
    }
}

/** The way to the rest of a list that would push everything else off the page. */
@Composable
private fun MoreRow(hidden: Int, isOpen: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (isOpen) "Show fewer" else "Show $hidden more", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Icon(if (isOpen) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

/** What the app knows by name about makers, services and models, and where it gets more. */
@Composable
private fun NamesPanel(model: ControlModel) {
    val stock by model.names.stock.collectAsState()
    val renews by model.names.renewsItself.collectAsState()
    val isHere = stock.names > 0
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(if (isHere) Icons.Rounded.DownloadDone else Icons.Rounded.CloudDownload, tint = if (isHere) Tint.GREEN else Tint.BLUE)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (isHere) "%,d names of makers and models".format(stock.names) else "Know more devices by name", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (isHere) "They tell who made a device, which model it is and what it offers. Last compared with GitHub ${ago(stock.checkedAt)}."
                    else "Two public collections on GitHub list who makes what: the official numbers of Bluetooth, and those of USB devices. The app fetches them, about ${bytesText(NameShelf.SIZE)}, and keeps them on this phone. Nobody learns what you own.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (model.namesNews.isNotEmpty()) Text(model.namesNews, style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = model::renewNames, enabled = !model.isRenewing, shape = MaterialTheme.shapes.medium) {
                    if (model.isRenewing) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(18.dp), strokeWidth = 2.dp)
                    Text(if (model.isRenewing) "Checking" else if (isHere) "Check for new names" else "Get the names")
                }
            }
        }
        if (isHere) Toggle("Check by itself, once a week", "Names and infrared remotes, on Wi-Fi only", renews) { model.names.renewItself(it) }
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
