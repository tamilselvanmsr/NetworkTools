package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeviceUnknown
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.lan.Attachment
import io.github.tamilselvanmsr.networktools.core.lan.CablePower
import io.github.tamilselvanmsr.networktools.core.lan.Correction
import io.github.tamilselvanmsr.networktools.core.lan.DeviceBook
import io.github.tamilselvanmsr.networktools.core.lan.DeviceClassifier
import io.github.tamilselvanmsr.networktools.core.lan.DeviceKind
import io.github.tamilselvanmsr.networktools.core.lan.LanDevice
import io.github.tamilselvanmsr.networktools.core.lan.LanProgress
import io.github.tamilselvanmsr.networktools.core.lan.LanScanner
import io.github.tamilselvanmsr.networktools.core.lan.LanTarget
import io.github.tamilselvanmsr.networktools.core.lan.RouterBrands
import io.github.tamilselvanmsr.networktools.core.lan.RouterSurroundings
import io.github.tamilselvanmsr.networktools.core.lan.reverseName
import io.github.tamilselvanmsr.networktools.core.net.AddressRanges
import io.github.tamilselvanmsr.networktools.core.net.AddressScope
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.scan.PortResult
import io.github.tamilselvanmsr.networktools.core.scan.PortScanner
import io.github.tamilselvanmsr.networktools.core.scan.PortState
import io.github.tamilselvanmsr.networktools.core.scan.ServiceDetector
import io.github.tamilselvanmsr.networktools.core.scan.ServiceNames
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.platform.InterfaceKind
import io.github.tamilselvanmsr.networktools.platform.Lan
import io.github.tamilselvanmsr.networktools.platform.LanOption
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.OverviewModel
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.AddOwnMac
import io.github.tamilselvanmsr.networktools.ui.components.AddressFact
import io.github.tamilselvanmsr.networktools.ui.components.AddressText
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.DelayLabel
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Fact
import io.github.tamilselvanmsr.networktools.ui.components.FactPanel
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.LARGEST_NETWORK
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.MacFact
import io.github.tamilselvanmsr.networktools.ui.components.MacText
import io.github.tamilselvanmsr.networktools.ui.components.NetworkPicker
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.OwnMacFact
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PathView
import io.github.tamilselvanmsr.networktools.ui.components.RunButton
import io.github.tamilselvanmsr.networktools.ui.components.Section
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.ServiceLabels
import io.github.tamilselvanmsr.networktools.ui.components.ServiceRow
import io.github.tamilselvanmsr.networktools.ui.components.SubnetFact
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.addressStyle
import io.github.tamilselvanmsr.networktools.ui.components.addressTint
import io.github.tamilselvanmsr.networktools.ui.components.addressWord
import io.github.tamilselvanmsr.networktools.ui.components.ago
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.dateTime
import io.github.tamilselvanmsr.networktools.ui.components.fact
import io.github.tamilselvanmsr.networktools.ui.components.rememberServiceOpener
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.components.tint
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One line of the device list: somebody who is here, or somebody who was. */
data class LanEntry(val device: LanDevice, val firstSeen: Long, val lastSeen: Long, val online: Boolean, val isNew: Boolean) {
    val key: String get() = "${device.ip}|${device.mac.orEmpty()}"
}

class LanModel(application: Application) : ToolModel(application) {
    var aggressive by mutableStateOf(services.store.flag("lan.aggressive", true))
        private set
    var entries by mutableStateOf<List<LanEntry>>(emptyList())
        private set
    var progress by mutableStateOf<LanProgress?>(null)
        private set
    var subnet by mutableStateOf<Subnet?>(null)
        private set
    var finished by mutableStateOf(false)
        private set
    var narrowed by mutableStateOf(false)
        private set
    /** The networks to choose from. */
    var options by mutableStateOf<List<LanOption>>(emptyList())
        private set
    /** Null means whichever network the phone is on. */
    private var choice by mutableStateOf<String?>(null)
    val chosen: LanOption? get() = options.firstOrNull { it.id == choice } ?: options.firstOrNull { !it.isCustom }
    private val nudge = Channel<Unit>(Channel.CONFLATED)
    private var lookAtEveryone = true
    /** The address of the device whose every port is being checked, and how far that has got. */
    var fullScan by mutableStateOf<Pair<String, Float>?>(null)
        private set
    private var fullScanJob: Job? = null

    /** The interface on which this phone's own MAC address has to be typed in. Empty if Android tells it, or if there is none. */
    var macWanted by mutableStateOf("")
        private set

    val online: List<LanEntry> get() = entries.filter { it.online }
    val offline: List<LanEntry> get() = entries.filterNot { it.online }

    private var place = ""
    private var book = DeviceBook()
    private var live = emptyMap<String, LanDevice>()
    private val missed = HashMap<String, Int>()
    private var newSince = Long.MAX_VALUE

    fun chooseAggressive(value: Boolean) {
        aggressive = value
        services.store.setFlag("lan.aggressive", value)
    }

    /**
     * Keeps the list honest while it is on screen: who is here, who has left. The first round greets every address,
     * later ones mostly the devices already known.
     */
    suspend fun watch() {
        var round = 0
        while (true) {
            readOptions()
            if (!running && fullScan == null) {
                val everyone = lookAtEveryone || round % 8 == 0
                lookAtEveryone = false
                attempt { lookAround(everyone) }
                round++
            }
            withTimeoutOrNull(if (round <= 1) 4_000 else 12_000) { nudge.receive() }
        }
    }

    private suspend fun readOptions() {
        attempt { withContext(Dispatchers.IO) { services.network.lanOptions() } }?.let { options = it }
    }

    /** Runs while the page is open: brings up mobile data next to Wi-Fi, and finds the provider's routers behind each connection. */
    suspend fun lookFurther() = services.network.withMobile {
        services.network.changes().map { all -> all.map { listOf(it.interfaceName, it.ipv4, it.gateway) } }.distinctUntilChanged().collectLatest {
            readOptions()
            nudge.trySend(Unit)
            // The routes of a new connection arrive one after another.
            delay(500)
            attempt { services.network.findRouters() }
            readOptions()
            nudge.trySend(Unit)
        }
    }

    /** Greets every address again now instead of at the next round. */
    fun lookAgain() {
        lookAtEveryone = true
        nudge.trySend(Unit)
    }

    fun choose(option: LanOption) {
        if (option.id == chosen?.id) return
        stop()
        stopEveryPort()
        choice = option.id
        subnet = option.subnet
        place = ""
        entries = emptyList()
        progress = null
        finished = false
        narrowed = false
        lookAgain()
    }

    fun addNetwork(network: Subnet, name: String) {
        services.store.setNetworks(services.store.networks().filterNot { it.first == network } + (network to name))
        options = services.network.lanOptions()
        options.firstOrNull { it.isCustom && it.subnet == network }?.let(::choose)
    }

    fun removeNetwork(option: LanOption) {
        services.store.setNetworks(services.store.networks().filterNot { it.first == option.subnet })
        services.store.forget(Lan.placeOf(option.subnet))
        val wasChosen = option.id == chosen?.id
        options = options - option
        if (wasChosen) options.firstOrNull { !it.isCustom }?.let(::choose) ?: run { choice = null }
    }

    /** Mobile networks hand out another address every time, and strangers are nobody to remember. */
    private fun isKept(place: String) = !place.startsWith(Lan.PASSING)

    private suspend fun lookAround(everyone: Boolean) = withContext(Dispatchers.IO) {
        val lan = services.network.lanTarget(chosen?.id)
        if (lan == null) {
            withContext(Dispatchers.Main) {
                subnet = null
                place = ""
                entries = emptyList()
            }
            return@withContext
        }
        val target = lan.target
        // Strangers are left in peace until somebody asks for a scan.
        val near = target.subnet.limitedTo(if (target.isShared || chosen?.block?.isGuess == true) 1 else 1024)
        val vendors = services.vendors()
        settle(lan)
        val known = book.devices.mapNotNull { Ip.parseV4(it.ip) }.filter { it in target }
        val addresses = (known + target.more.keys.mapNotNull(Ip::parseV4) + if (everyone) near.hosts().toList() else emptyList()).distinct()
        val answers = ConcurrentHashMap<String, Double>()
        val limits = ConcurrentHashMap<String, Int>()
        lan.link.sweep(addresses, 900) { address, rtt, ttl ->
            answers[Ip.format(address)] = rtt
            if (ttl != null) limits[Ip.format(address)] = ttl
        }
        val neighbours = lan.link.neighbours().filter { it.confirmed && it.ip in lan }.associateBy { it.ip }
        val seen = (answers.keys + neighbours.keys + target.selfIp).filter { it in lan }.map { ip ->
            val mac = (neighbours[ip]?.mac ?: target.self.mac?.takeIf { ip == target.selfIp })?.let(Mac::normalize)
            val before = live[ip]?.takeIf { mac == null || it.mac == null || it.mac == mac }
            val device = before ?: LanDevice(ip, mac, mac?.let(vendors::lookup), isGateway = ip == target.gateway, isSelf = ip == target.selfIp, role = target.more[ip].orEmpty(), remembered = book.find(ip, mac)?.details)
            val self = if (device.isSelf && before == null) describeSelf(device, target) else if (device.role.isNotEmpty() && before == null) device.copy(dnsName = reverseName(ip, target, lan.binder).orEmpty()) else device
            DeviceClassifier.classify(self.copy(mac = device.mac ?: mac, vendor = device.vendor ?: mac?.let(vendors::lookup), rttMs = answers[ip] ?: device.rttMs, ttl = limits[ip] ?: device.ttl, isScanned = false))
        }
        val point = target.wifi?.let { point -> point.copy(vendor = (vendors.lookup(point.bssid) ?: RouterSurroundings.registered(point.bssid)?.let(vendors::lookup)).orEmpty()) }
        // A scan that began in the meantime knows better.
        if (!running && fullScan == null) keep(RouterSurroundings.arrange(seen, point), emptySet(), wholeNetwork = true)
    }

    private suspend fun describeSelf(device: LanDevice, target: LanTarget): LanDevice = target.self.let {
        device.copy(apiName = it.name, apiMaker = it.maker, apiModel = it.modelCode, apiOs = it.os, product = services.models().lookup(it.modelCode), ipv6 = it.ipv6)
    }

    /** Opens the right device book when the network has changed. */
    private suspend fun settle(lan: Lan) {
        val target = lan.target
        val here = lan.place
        val opened = if (here == place) null else if (isKept(here)) services.store.book(here) else DeviceBook()
        withContext(Dispatchers.Main) {
            subnet = target.subnet
            macWanted = if (services.network.hidesMac && lan.network != null && lan.isNear) lan.interfaceName else ""
            if (opened == null) return@withContext
            place = here
            book = opened
            live = emptyMap()
            missed.clear()
            finished = false
            newSince = if (opened.devices.isEmpty()) Long.MAX_VALUE else System.currentTimeMillis()
            show()
        }
    }

    private suspend fun keep(devices: List<LanDevice>, checked: Set<Int>, wholeNetwork: Boolean) {
        val (updated, settled) = withContext(Dispatchers.Default) {
            val next = book.record(devices, System.currentTimeMillis(), checked)
            next to devices.associateBy { it.ip }.mapValues { (_, device) -> DeviceClassifier.classify(device.copy(remembered = next.find(device.ip, device.mac)?.details)) }
        }
        val at = place
        withContext(Dispatchers.Main) {
            book = updated
            if (wholeNetwork) live.keys.forEach { missed[it] = (missed[it] ?: 0) + 1 }
            live = live + settled
            devices.forEach { missed[it.ip] = 0 }
            show()
        }
        if (isKept(at)) withContext(Dispatchers.IO) { services.store.setBook(at, updated) }
    }

    private fun show() {
        // Several may have been at an address one after the other, but only one of them is there now.
        val holders = live.mapValues { (ip, device) -> book.find(ip, device.mac) }
        entries = book.devices.map { known ->
            val device = live[known.ip]?.takeIf { holders[known.ip] == known }
            // Sleeping phones miss a few greetings, so one silence does not make anybody leave.
            val here = device != null && (missed[known.ip] ?: 0) < ABSENT_AFTER
            LanEntry(device ?: known.toDevice(), known.firstSeen, known.lastSeen, here, known.firstSeen >= newSince)
        }.sortedWith(compareByDescending<LanEntry> { it.online }.then(compareBy(Ip.comparator) { it.device.ip }))
    }

    fun scan() = begin {
        val lan = withContext(Dispatchers.IO) { services.network.lanTarget(chosen?.id) } ?: throw java.io.IOException("This phone is not connected to anything. Connect it, or turn on your hotspot, then scan again.")
        val limited = lan.target.copy(subnet = lan.target.subnet.limitedTo(if (lan.target.isShared) LARGEST_SHARED else LARGEST_NETWORK))
        narrowed = limited.subnet.prefix != lan.target.subnet.prefix
        finished = false
        progress = null
        withContext(Dispatchers.IO) { settle(lan) }
        val scanner = LanScanner(
            limited, lan.link, services.vendors(), services.models(), aggressive, book, lan.binder, { progress = it },
            { found -> viewModelScope.launch(Problems.handler) { if (running) preview(found) } },
        )
        val result = services.withMulticast { scanner.run() }
        live = emptyMap()
        missed.clear()
        keep(result, scanner.checkedPorts, wholeNetwork = true)
        finished = true
    }

    /** Devices as they turn up during a scan, ahead of the book. */
    private fun preview(found: List<LanDevice>) {
        val now = System.currentTimeMillis()
        val current = found.distinctBy { it.ip }.map { device ->
            val known = book.find(device.ip, device.mac)
            LanEntry(device, known?.firstSeen ?: now, now, true, newSince != Long.MAX_VALUE && (known == null || known.firstSeen >= newSince))
        }
        val absent = book.devices.filter { known -> found.none { it.ip == known.ip || it.mac != null && it.mac == known.mac } }.map { LanEntry(it.toDevice(), it.firstSeen, it.lastSeen, false, false) }
        entries = current + absent.sortedWith(compareBy(Ip.comparator) { it.device.ip })
    }

    fun find(ip: String): LanEntry? = entries.firstOrNull { it.device.ip == ip }

    /** Every one of the 65,535 ports of one device. */
    fun scanEveryPort(ip: String) {
        fullScanJob?.cancel()
        fullScan = ip to 0f
        fullScanJob = viewModelScope.launch(Problems.handler) {
            try {
                val lan = withContext(Dispatchers.IO) { services.network.lanTarget(chosen?.id) } ?: return@launch
                val address = Ip.parseV4(ip)?.let(Ip::toInet) ?: return@launch
                val open = java.util.concurrent.CopyOnWriteArrayList<PortResult>()
                var done = 0
                PortScanner.tcp(address, (1..65535).toList().toIntArray(), connections = 400, timeoutMs = 1000, binder = lan.binder) { result ->
                    if (++done % 256 == 0) fullScan = ip to done / 65_535f
                    if (result.state == PortState.OPEN) {
                        open += result
                        launch { showPort(result) }
                    }
                }
                val before = live[ip]?.ports.orEmpty().associateBy { it.port }
                val results = withContext(Dispatchers.IO) { open.map { result -> async { before[result.port]?.takeIf { it.service != null } ?: result.copy(service = ServiceDetector.detect(ip, result.port, 2000, lan.binder)) } }.awaitAll() }
                live[ip]?.let { device -> keep(listOf(DeviceClassifier.classify(device.copy(ports = results.sortedBy { it.port }))), (1..65535).toSet(), wholeNetwork = false) }
            } finally {
                fullScan = null
            }
        }
    }

    private fun showPort(result: PortResult) {
        val device = live[result.host]?.takeIf { device -> device.ports.none { it.port == result.port } } ?: return
        live = live + (result.host to device.copy(ports = (device.ports + result).sortedBy { it.port }))
        show()
    }

    fun stopEveryPort() {
        fullScanJob?.cancel()
    }

    /** Android keeps this phone's own MAC address to itself, but somebody has looked it up. */
    fun setOwnMac(mac: String) {
        val own = entries.firstOrNull { it.device.isSelf }?.device ?: return
        viewModelScope.launch(Problems.handler) {
            val vendor = withContext(Dispatchers.IO) {
                services.network.rememberMac(macWanted, mac)
                services.vendors().lookup(mac)
            }
            // An address typed in earlier must not stay behind as a device of its own.
            book = DeviceBook(book.devices.map { if (it.ip == own.ip && it.mac == own.mac) it.copy(mac = null, vendor = null) else it })
            keep(listOf(own.copy(mac = mac, vendor = vendor)), emptySet(), wholeNetwork = false)
        }
    }

    /** Keeps what a person says about a device. It wins over what any scan finds. */
    fun correct(entry: LanEntry, correction: Correction) {
        book = book.corrected(entry.device.ip, entry.device.mac, correction)
        live[entry.device.ip]?.let { device -> live = live + (device.ip to DeviceClassifier.classify(device.copy(remembered = book.find(device.ip, device.mac)?.details))) }
        show()
        val (at, kept) = place to book
        if (isKept(at)) viewModelScope.launch(Dispatchers.IO + Problems.handler) { services.store.setBook(at, kept) }
    }

    /** Takes a device off the list. It comes back as new if it shows up again. */
    fun forget(entry: LanEntry) {
        book = book.without(entry.device.ip, entry.device.mac)
        live = live - entry.device.ip
        show()
        val (at, kept) = place to book
        if (isKept(at)) viewModelScope.launch(Dispatchers.IO + Problems.handler) { services.store.setBook(at, kept) }
    }

    fun report(): String = buildString {
        appendLine("Devices on $subnet")
        for (entry in entries) {
            val device = entry.device
            appendLine()
            appendLine("${device.ip}  ${device.name}${if (entry.online) "" else "  (offline)"}")
            val lines = listOf(
                device.aliases.joinToString(), listOf(device.typeLabel, device.manufacturer, device.model).filter { it.isNotEmpty() }.distinct().joinToString(", "), device.os,
                listOfNotNull(device.mac, device.vendor).joinToString("  "), device.ipv6.joinToString("  "), "First seen ${dateTime(entry.firstSeen)}, last seen ${dateTime(entry.lastSeen)}",
            )
            for (line in lines) if (line.isNotEmpty()) appendLine("  $line")
            if (device.offers.isNotEmpty()) appendLine("  Services: " + device.offers.joinToString { "${it.port} ${it.name}".trim() })
        }
    }

    private companion object {
        /** Greetings in a row without an answer. */
        const val ABSENT_AFTER = 3

        /** The most strangers that a scan greets. */
        const val LARGEST_SHARED = 256L
    }
}

fun DeviceKind.icon(): ImageVector = when (this) {
    DeviceKind.ROUTER -> Icons.Rounded.Router
    DeviceKind.ACCESS_POINT -> Icons.Rounded.WifiTethering
    DeviceKind.PHONE -> Icons.Rounded.Smartphone
    DeviceKind.COMPUTER -> Icons.Rounded.Computer
    DeviceKind.SERVER -> Icons.Rounded.Dns
    DeviceKind.STORAGE -> Icons.Rounded.Storage
    DeviceKind.PRINTER -> Icons.Rounded.Print
    DeviceKind.TV -> Icons.Rounded.Tv
    DeviceKind.STREAMER -> Icons.Rounded.Cast
    DeviceKind.SPEAKER -> Icons.Rounded.Speaker
    DeviceKind.CAMERA -> Icons.Rounded.Videocam
    DeviceKind.CONSOLE -> Icons.Rounded.SportsEsports
    DeviceKind.LIGHT -> Icons.Rounded.Lightbulb
    DeviceKind.PLUG -> Icons.Rounded.Power
    DeviceKind.SMART_HOME -> Icons.Rounded.Home
    DeviceKind.PHONE_VOIP -> Icons.Rounded.Phone
    DeviceKind.UNKNOWN -> Icons.Rounded.DeviceUnknown
}

@Composable
fun LanScreen(onBack: () -> Unit, open: Open, model: LanModel) {
    val context = LocalContext.current
    KeepAwake(model.running)
    LifecycleStartEffect(model) {
        val job = lifecycleScope.launch(Problems.handler) { model.lookFurther() }
        onStopOrDispose { job.cancel() }
    }
    val network = model.chosen
    ToolScreen(
        Tool.LAN.title, onBack,
        actions = { if (model.entries.isNotEmpty()) IconButton(onClick = { context.shareText("device list", model.report()) }) { Icon(Icons.Rounded.Share, contentDescription = "Share the list") } },
        onRefresh = { if (!model.running) model.scan() },
    ) {
        item {
            Panel {
                NetworkPicker(model.options, model.chosen, model::choose, model::addNetwork, model::removeNetwork, enabled = !model.running)
                if (network?.isShared != true) Toggle("Aggressive", "Checks up to 10,000 ports on every device. Takes a few minutes", model.aggressive, enabled = !model.running, onChange = model::chooseAggressive)
                RunButton(model.running, "Scan network", model::scan, model::stop, Modifier.padding(top = 6.dp))
                val progress = model.progress
                if (model.running && progress != null) {
                    LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
                    Text(progress.stage, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        model.error?.let { item { Notice(it, Tone.WARNING) } }
        when {
            network?.kind == InterfaceKind.MOBILE -> item(key = "about") { Notice("The routers here belong to your provider, the other addresses to its customers. A scan greets them and leaves their ports alone. Few will answer.") }
            network?.kind == InterfaceKind.PROVIDER -> item(key = "about") { Notice("What your connection goes through after your own router. " + if (network.scope == AddressScope.CGNAT || network.block.more.keys.any { AddressRanges.scopeOf(it) == AddressScope.CGNAT }) "The provider shares one public address among many customers here (CGNAT)." else "These routers have private addresses, so there is a second NAT on the way.") }
            network?.block?.isGuess == true -> item(key = "about") { Notice("This VPN does not say how large its network is. A scan tries the 256 addresses around this phone.") }
        }
        if (model.narrowed) item { Notice("This network is very large. A scan covers ${if (network?.isShared == true) "256" else "4,096"} of its addresses${if (model.entries.any { it.device.isSelf }) ", those around this phone" else ""}.") }
        val online = model.online
        val offline = model.offline
        val onMac = model::setOwnMac.takeIf { model.macWanted.isNotEmpty() }
        if (model.finished && online.isEmpty()) item { Notice("Nobody answered on ${model.subnet}. Check that this phone has a way there, through its router or a VPN.", Tone.WARNING) }
        if (model.finished && network?.isNear == true && online.size == 1 && online.first().device.isSelf) item { Notice("Only this phone was found. Guest networks and some access points keep devices from seeing each other.") }
        if (model.finished && network?.isNear == true && online.size > 2 && online.count { it.device.mac == null && !it.device.isSelf } > online.size / 2) {
            item { Notice("Android is hiding most hardware addresses from this build. The \"full\" build of the app can read them.") }
        }
        if (model.entries.isEmpty()) {
            if (!model.running && model.error == null) item { EmptyState(Icons.Rounded.Lan, "See what is on your network", "Finds phones, computers, TVs, lights, cameras and anything else connected to the same network.") }
            return@ToolScreen
        }
        val fresh = online.count { it.isNew }
        item(key = "online") { SectionTitle("${online.size} online", trailing = if (fresh == 0) "" else "$fresh new since last time") }
        itemsIndexed(online, key = uniqueKeys(online) { entry -> entry.key }) { index, entry -> ListRow(index == 0, index == online.lastIndex) { DeviceRow(entry, model.subnet, onMac) { open(Tool.DEVICE, entry.device.ip) } } }
        if (offline.isNotEmpty()) {
            item(key = "offline") { SectionTitle("${offline.size} offline", trailing = "Seen here before") }
            itemsIndexed(offline, key = uniqueKeys(offline) { entry -> "offline ${entry.key}" }) { index, entry -> ListRow(index == 0, index == offline.lastIndex) { DeviceRow(entry, model.subnet, onMac) { open(Tool.DEVICE, entry.device.ip) } } }
        }
    }
}

/** What kind of device it is, with a badge that says whether it is there: a tick, or an empty ring. */
@Composable
private fun DeviceIcon(device: LanDevice, online: Boolean, size: Dp = 40.dp) {
    Box(Modifier.semantics { contentDescription = "${device.typeLabel}, ${if (online) "online" else "offline"}" }) {
        IconTile(device.kind.icon(), Modifier.padding(end = 4.dp, bottom = 4.dp), active = device.isSelf || device.isGateway, size = size, dimmed = !online)
        Box(Modifier.align(Alignment.BottomEnd).size(16.dp).background(MaterialTheme.colorScheme.surfaceContainer, CircleShape).padding(2.dp), contentAlignment = Alignment.Center) {
            if (online) {
                Box(Modifier.fillMaxSize().background(AppTheme.signals.good, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(9.dp)) }
            } else {
                Box(Modifier.fillMaxSize().border(2.dp, MaterialTheme.colorScheme.outline, CircleShape))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeviceRow(entry: LanEntry, subnet: Subnet?, /** Null where nobody has to type in the MAC address. */ onMac: ((String) -> Unit)?, onClick: () -> Unit) {
    val device = entry.device
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        DeviceIcon(device, entry.online)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(device.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                when {
                    !entry.online -> Text(ago(entry.lastSeen), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    device.isSelf -> Label("This phone", Tint.BLUE)
                    device.rttMs != null -> DelayLabel(device.rttMs)
                    else -> Label("Online", Tint.SLATE)
                }
            }
            val second = device.subtitle
            if (second.isNotEmpty()) Text(second, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                AddressText(device.ip, subnet = subnet)
                if (device.isGateway) Label("Gateway", Tint.BLUE)
                if (device.role.isNotEmpty() && device.role != device.name) Label(device.role, Tint.VIOLET)
                if (device.role.isNotEmpty()) addressWord(device.ip)?.let { Label(it, addressTint(device.ip) ?: Tint.SLATE) }
                if (entry.isNew) Label("New", Tint.ORANGE)
                if (device.smart?.state?.isNotEmpty() == true) Label(device.smart.state.substringBefore(','), Tint.SLATE)
            }
            if (device.mac != null) MacText(device.mac, device.vendor.orEmpty(), device.hasPrivateMac) else if (device.isSelf && onMac != null) AddOwnMac(onMac, Modifier.padding(top = 2.dp))
            ServiceLabels(device.offers, Modifier.padding(top = 5.dp))
        }
    }
}

/** The most reasons to list. The best come first. */
private const val MOST_REASONS = 8

/** Something that hangs on the router. Only what has an address of its own has a page to open. */
@Composable
private fun AttachmentRow(item: Attachment, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().then(if (item.ip.isEmpty()) Modifier else Modifier.clickable(onClick = onOpen)).padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconTile(if (item.what == Attachment.What.PORT) Icons.Rounded.Lan else Icons.Rounded.WifiTethering)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleSmall)
            Text(listOf(item.what.label, item.ip, item.mac).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            if (item.power != CablePower.NONE) Text(item.power.label, style = MaterialTheme.typography.bodyMedium)
            Text(item.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Lets a person say what a device is called and what it is. */
@Composable
private fun CorrectionDialog(device: LanDevice, onCancel: () -> Unit, onSave: (Correction) -> Unit) {
    var name by remember { mutableStateOf(device.correction?.name.orEmpty()) }
    var kind by remember { mutableStateOf(device.correction?.kind) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("What is it?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("What you enter here stays, whatever a scan finds. Leave the name empty to let the app choose it.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, placeholder = { Text(device.name) }, singleLine = true, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
                Choices(listOf<DeviceKind?>(null) + (DeviceKind.entries - DeviceKind.UNKNOWN), kind, { kind = it }, title = "Type", wraps = true) { it?.label ?: "Let the app decide" }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(Correction(name.trim(), kind)) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceScreen(ip: String, onBack: () -> Unit, open: Open, model: LanModel, overview: OverviewModel) {
    val entry = model.find(ip)
    val openService = rememberServiceOpener(open)
    if (entry == null) {
        // A notification may lead here before the app has had its first look at the network.
        var isPatient by remember { mutableStateOf(true) }
        LaunchedEffect(ip) {
            delay(9_000)
            isPatient = false
        }
        ToolScreen(ip, onBack, onRefresh = model::lookAgain) {
            item { if (isPatient) EmptyState(Icons.Rounded.DeviceUnknown, "Looking for $ip…", "This takes a few seconds.") else EmptyState(Icons.Rounded.DeviceUnknown, "No details for $ip", "It does not answer now. Pull down to look again.") }
        }
        return
    }
    val device = entry.device
    val offers = device.offers
    val checking = model.fullScan?.takeIf { it.first == ip }
    KeepAwake(checking != null)
    var correcting by remember(entry.key) { mutableStateOf(false) }
    if (correcting) CorrectionDialog(device, { correcting = false }) { correction ->
        correcting = false
        model.correct(entry, correction)
    }
    // A device on another network leaves through a connection that this phone knows nothing about.
    val isHere = overview.connection.isLocal && Ip.parseV4(device.ip)?.let { address -> overview.connection.subnet?.contains(address) } == true
    ToolScreen(device.name, onBack, onRefresh = model::lookAgain) {
        item {
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    DeviceIcon(device, entry.online, 52.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(device.name, style = MaterialTheme.typography.titleLarge)
                        if (device.isGateway && device.subtitle.isNotEmpty()) Text(device.subtitle, style = MaterialTheme.typography.bodyMedium)
                        device.aliases.take(3).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        Text("${device.typeLabel} · ${if (entry.online) "Online" else "Offline, last seen ${ago(entry.lastSeen)}"}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                            AddressText(device.ip, subnet = model.subnet, style = addressStyle)
                            if (entry.online && !device.isSelf) DelayLabel(device.rttMs)
                        }
                    }
                }
                val web = offers.mapNotNull { it.link }.firstOrNull { it.uri.startsWith("http") }
                FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (web != null) Button(onClick = { openService(web) }, shape = MaterialTheme.shapes.medium) { Text("Open web page") }
                    OutlinedButton(onClick = { open(Tool.PING, device.ip) }, shape = MaterialTheme.shapes.medium) { Text("Ping") }
                    if (web != null) OutlinedButton(onClick = { open(Tool.WEB, web.uri) }, shape = MaterialTheme.shapes.medium) { Text("Inspect web page") }
                    if (device.mac != null && !device.isSelf) OutlinedButton(onClick = { open(Tool.WAKE, device.mac) }, shape = MaterialTheme.shapes.medium) { Text("Wake") }
                    OutlinedButton(onClick = { correcting = true }, shape = MaterialTheme.shapes.medium) { Text("Correct") }
                    if (!entry.online) OutlinedButton(onClick = {
                        model.forget(entry)
                        onBack()
                    }, shape = MaterialTheme.shapes.medium) { Text("Forget") }
                }
            }
        }
        if (isHere) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Way to the internet")
                val path = internetPath(overview, model.entries.firstOrNull { it.device.isGateway }, open, entry)
                Panel { PathView(path.nodes, path.links) }
            }
        }
        val attached = device.attachments
        if (device.isGateway && attached.isNotEmpty()) {
            item(key = "attached") { SectionTitle("Connected to the router") }
            itemsIndexed(attached, key = uniqueKeys(attached) { "attached ${it.what} ${it.name} ${it.mac}" }) { index, item -> ListRow(index == 0, index == attached.lastIndex) { AttachmentRow(item) { open(Tool.DEVICE, item.ip) } } }
        }
        item(key = "services") { SectionTitle(if (offers.isEmpty()) "Services" else count(offers.size, "service")) }
        itemsIndexed(offers, key = uniqueKeys(offers) { service -> "${service.protocol}-${service.port}" }) { index, service -> ListRow(index == 0, index == offers.lastIndex) { ServiceRow(device.ip, service, openService) } }
        item(key = "every-port") {
            Panel {
                if (checking == null) {
                    Text(if (offers.isEmpty()) "None found so far. Some devices only listen on unusual ports." else "Some devices also listen on unusual ports.", style = MaterialTheme.typography.bodyMedium)
                    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { model.scanEveryPort(device.ip) }, enabled = entry.online && !model.running, shape = MaterialTheme.shapes.medium) { Text("Check every port") }
                        OutlinedButton(onClick = { open(Tool.PORTS, device.ip) }, shape = MaterialTheme.shapes.medium) { Text("Port scanner") }
                    }
                } else {
                    Text("Checking all 65,535 ports · ${(checking.second * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(progress = { checking.second }, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
                    OutlinedButton(onClick = model::stopEveryPort, shape = MaterialTheme.shapes.medium) { Text("Stop") }
                }
            }
        }
        item {
            FactPanel(
                "What it is",
                fact("Manufacturer", device.manufacturer.takeIf { it != device.vendor }), fact("Model", device.model), fact("Platform", device.os), fact("Type", device.typeLabel.takeIf { device.kind != DeviceKind.UNKNOWN }),
                fact("Provider", device.router.provider.takeIf { device.isGateway }), fact("Certificate name", RouterBrands.certificateNames(device).joinToString().takeIf { device.isGateway }), fact("State", device.smart?.state), fact("Firmware", device.smart?.firmware), fact("Hardware", if (device.isSelf) "${Build.BOARD} (${Build.HARDWARE})" else null),
                fact("Security patch", if (device.isSelf) Build.VERSION.SECURITY_PATCH else null), fact("MAC registered to", if (device.hasPrivateMac) "Nobody: the device made this address up to avoid being tracked" else device.vendor),
            )
        }
        val reasons = (device.clues + if (device.isGateway) device.router.clues else emptyList()).distinct()
        if (reasons.isNotEmpty() && device.kind != DeviceKind.UNKNOWN) item(key = "reasons") {
            Section("How the app knows") {
                for (reason in reasons.take(MOST_REASONS)) Text("• $reason", Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
                Text(if (device.isGuess) "This is a guess. Tap Correct if it is wrong." else "Tap Correct if it is wrong.", Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            val subnet = model.subnet
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Section("Addresses") {
                    AddressFact("IPv4", device.ip, subnet)
                    if (device.isSelf) OwnMacFact(device.mac, model.macWanted.isNotEmpty(), model::setOwnMac) else MacFact(device.mac, device.vendor.orEmpty(), device.hasPrivateMac)
                    if (isHere) AddressFact("Public IPv4", overview.public?.ipv4)
                    device.ipv6.forEachIndexed { index, address -> AddressFact(if (index == 0) "IPv6" else "", address) }
                    SubnetFact(subnet)
                    Fact("DNS name", device.dnsName, mono = true)
                    Fact("Local name", device.mdnsName.takeIf { it.isNotEmpty() }?.let { "$it.local" }, mono = true)
                }
                if (isHere && overview.public != null) Text("${overview.nat.label}: ${overview.nat.summary}", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            FactPanel(
                "History", fact("First seen", dateTime(entry.firstSeen)), fact("Last seen", if (entry.online) "Now" else dateTime(entry.lastSeen)), fact("Found by", device.foundBy.joinToString()), fact("Hop limit", device.ttl?.toString()),
            )
        }
        item {
            FactPanel(
                "Windows file sharing",
                fact("Computer", device.smb?.computer ?: device.netbios?.name), fact("Workgroup", device.smb?.domain?.ifEmpty { null } ?: device.netbios?.workgroup), fact("Version", device.smb?.dialect),
                fact("Signing", device.smb?.let { if (it.signingRequired) "Required" else "Optional, which allows relay attacks" }),
            )
        }
        item {
            FactPanel(
                "SNMP", fact("Description", device.snmp?.description), fact("Location", device.snmp?.location), fact("Contact", device.snmp?.contact),
                fact("Up for", device.snmp?.uptimeSeconds?.let { "${it / 86_400} days ${it / 3600 % 24} h" }),
            )
        }
        for (upnp in device.upnp.filter { it.friendlyName.isNotEmpty() || it.model.isNotEmpty() }.distinctBy { it.friendlyName + it.model + it.deviceType }) {
            item {
                FactPanel(
                    "UPnP", fact("Name", upnp.friendlyName), fact("Maker", upnp.manufacturer), fact("Model", upnp.model), fact("About", upnp.modelDescription), fact("Serial", upnp.serial, true),
                    fact("Type", upnp.deviceType), fact("Services", upnp.services.joinToString()), fact("Software", upnp.server), fact("Description", upnp.location, true),
                )
            }
        }
        for (service in device.services.sortedBy { it.type }.distinctBy { it.instance }) {
            item {
                FactPanel(
                    "Announces ${ServiceNames.of(service.typeName)}",
                    *(listOf(fact("Name", service.label), fact("Type", service.type.removeSuffix(".local"), true), fact("Port", service.port.takeIf { it > 0 }?.toString(), true)) + service.txt.filter { it.value.length in 1..120 }.map { fact(it.key, it.value, true) }).toTypedArray(),
                )
            }
        }
    }
}
