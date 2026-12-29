package io.github.tamilselvanmsr.networktools.platform

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.Beacon
import io.github.tamilselvanmsr.networktools.core.control.Beacons
import io.github.tamilselvanmsr.networktools.core.control.Finder
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.KnownHere
import io.github.tamilselvanmsr.networktools.core.control.Pace
import io.github.tamilselvanmsr.networktools.core.control.Roster
import io.github.tamilselvanmsr.networktools.core.control.Sighting
import io.github.tamilselvanmsr.networktools.core.control.SightingLog
import io.github.tamilselvanmsr.networktools.core.lan.DeviceKind
import io.github.tamilselvanmsr.networktools.core.lan.LanDevice
import io.github.tamilselvanmsr.networktools.core.lan.LanScanner
import io.github.tamilselvanmsr.networktools.core.lan.Passage
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What the last look around has brought.
 *
 * @param at in milliseconds since 1970, or 0 before the first one
 * @param onNetwork how many devices are on the network, without this phone
 * @param onBluetooth how many are in the air that are not connected to this phone
 * @param note why a part of it was left out, or ""
 * @param here the names of those on the network, as far as they are known
 * @param linked the names of those that are connected over Bluetooth
 * @param near the names of those in the air
 */
data class Look(val isGoing: Boolean = false, val at: Long = 0, val network: String = "", val onNetwork: Int = 0, val onBluetooth: Int = 0, val note: String = "", val here: List<String> = emptyList(), val linked: List<String> = emptyList(), val near: List<String> = emptyList()) {
    /** "6 devices on Home". */
    val networkCount: String get() = if (onNetwork == 0) "" else "$onNetwork ${if (onNetwork == 1) "device" else "devices"} on $network"

    /** "Bluetooth: 1 connected, 3 in range". */
    val bluetoothCount: String get() = listOfNotNull(if (linked.isEmpty()) null else "${linked.size} connected", if (onBluetooth == 0) null else "$onBluetooth in range").joinToString(", ").let { if (it.isEmpty()) "" else "Bluetooth: $it" }
    val networkNames: String get() = if (here.isEmpty()) "" else if (here.size == onNetwork) Roster.some(here, 4) else here.take(3).let { some -> "${some.joinToString()} and ${onNetwork - some.size} more" }
    val bluetoothNames: String get() = listOf(Roster.some(linked), Roster.some(near)).filter { it.isNotEmpty() }.joinToString(", near: ")
}

/** Newcomers of one look. The first look at a place only counts who is there. */
class Newcomers(val all: List<Sighting>, val greeting: String = "", /** Those of the home network that have come or left. */ val moves: List<Passage> = emptyList(), /** Whether the look was at home. */ val isAtHome: Boolean = false)

/**
 * Looks around every now and then for devices that have not been here before, on the network and over Bluetooth. [NearbyService] keeps it
 * going while the app is not in front.
 */
class NearbyWatch(private val context: Context, private val services: Services) {
    private val store = services.store
    private val power = context.getSystemService(PowerManager::class.java)
    private val wanted = MutableStateFlow(store.flag(ON, false))
    private val chosen = MutableStateFlow(Pace.entries.firstOrNull { it.name == store.text(PACE) } ?: Pace.AUTO)
    private val latest = MutableStateFlow(Look())
    private val written = MutableStateFlow(SightingLog.parse(store.text(LOG, "[]")))
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private val battery = context.getSystemService(BatteryManager::class.java)

    @Volatile
    private var lookedAt = Long.MIN_VALUE / 2

    /** Whether a person has asked for the next look, which then spares nothing. */
    @Volatile
    private var isAsked = false

    /** How many looks in a row have found everything as it was. */
    @Volatile
    private var calm = 0

    /** Where the last look was, who was there, and what they are called. */
    private var before = Triple("", emptyMap<String, String?>(), emptyList<String>())

    val isOn: StateFlow<Boolean> = wanted
    val pace: StateFlow<Pace> = chosen
    val look: StateFlow<Look> = latest
    val log: StateFlow<SightingLog> = written

    init {
        services.controls.book.others = { id -> written.value.appliance(id) }
    }

    fun turn(on: Boolean) {
        wanted.value = on
        store.setFlag(ON, on)
        if (!on) return
        lookNow()
        NearbyService.start(context)
    }

    fun choose(pace: Pace) {
        chosen.value = pace
        store.setText(PACE, pace.name)
        stir()
    }

    /** After a restart of the phone or an update of the app. */
    fun resume() {
        if (wanted.value) NearbyService.start(context)
    }

    /** The next look is due at once, and with all that the radios can do. */
    fun lookNow() {
        isAsked = true
        calm = 0
        lookedAt = Long.MIN_VALUE / 2
        stir()
    }

    /** Something has changed that decides when the next look is due. */
    fun stir() {
        wake.trySend(Unit)
    }

    fun clearLog() = write { SightingLog() }
    fun dismiss(key: String) = write { it - key }

    private fun write(edit: (SightingLog) -> SightingLog) {
        written.update(edit)
        store.setText(LOG, written.value.toJson())
    }

    /** When the next look is due, in milliseconds since the phone was started. */
    val dueAt: Long get() = lookedAt + chosen.value.pause(power?.isInteractive != false, if (battery?.isCharging == true) 0 else calm, power?.isPowerSaveMode == true)

    /** Runs until it is cancelled. @param onNew tells the person about newcomers */
    suspend fun run(onNew: (Newcomers) -> Unit) {
        while (true) {
            val left = dueAt - SystemClock.elapsedRealtime()
            if (left > 0) {
                withTimeoutOrNull(left) { wake.receive() }
                continue
            }
            lookedAt = SystemClock.elapsedRealtime()
            val effort = if (isAsked) Effort.FULL else Effort.LIGHT
            isAsked = false
            attempt { lookAround(effort) }?.let(onNew)
        }
    }

    private suspend fun lookAround(effort: Effort): Newcomers = coroutineScope {
        latest.update { it.copy(isGoing = true) }
        try {
            val network = async { attempt { lookOnNetwork() } ?: Part(note = "The network could not be searched.") }
            val bluetooth = async { attempt { lookOverBluetooth(effort) } ?: Part(note = "Bluetooth could not be searched.") }
            val (near, air) = network.await() to bluetooth.await()
            val fresh = near.fresh + air.fresh
            if (fresh.isNotEmpty()) write { it + fresh }
            // Whoever wants to know who comes and goes does not want to know it ten minutes later.
            calm = if (fresh.isEmpty() && near.isSame) minOf(calm + 1, if (services.home.isOn) ALERT else Int.MAX_VALUE) else 0
            latest.value = Look(false, System.currentTimeMillis(), near.name, near.count, air.count, listOf(near.note, air.note).filter { it.isNotEmpty() }.joinToString(" "), near.names, air.linked, air.names)
            val counts = listOfNotNull(if (near.isFirst && near.count > 0) "${near.count} on ${near.name}" else null, if (air.isFirst && air.count > 0) "${air.count} over Bluetooth" else null)
            Newcomers(fresh, counts.joinToString(" and "), near.moves, near.atHome)
        } finally {
            latest.update { it.copy(isGoing = false) }
        }
    }

    private class Part(val name: String = "", val count: Int = 0, val fresh: List<Sighting> = emptyList(), val isFirst: Boolean = false, val note: String = "", val names: List<String> = emptyList(), val linked: List<String> = emptyList(), val moves: List<Passage> = emptyList(), val atHome: Boolean = false, /** Whether everybody is where they were. */ val isSame: Boolean = true)

    private suspend fun lookOnNetwork(): Part = withContext(Dispatchers.IO) {
        val lan = services.network.lanTarget() ?: return@withContext Part(note = "No Wi-Fi, so only Bluetooth is searched.")
        val target = lan.target
        val name = services.network.lanConnection()?.title.orEmpty().ifEmpty { "this network" }
        val here = present(lan)
        // Where Android keeps the hardware addresses to itself, the addresses on the network have to do.
        val macs: Map<String, String> = here.mapNotNull { (ip, mac) -> mac?.let { ip to it } }.toMap()
        val keys = here.map { (ip, mac) -> mac ?: ip }
        val place = lan.place
        val known = KnownHere.parse(store.text(KNOWN, "{}"))
        val isFirst = !known.isKnown(place)
        val listed = if (isFirst) store.book(place).devices.map { it.mac ?: it.ip } else emptyList()
        val base = if (isFirst) known.plus(place, listed) else known
        val fresh = if (isFirst && listed.isEmpty()) emptyList() else base.newAmong(place, here).toList()
        val after = base.plus(place, keys)
        if (after !== known) store.setText(KNOWN, after.toJson())
        val sightings = if (fresh.isEmpty()) emptyList() else identify(lan, name, fresh.take(MOST), macs) + fresh.drop(MOST).map { ip -> plain(ip, macs[ip], name) }
        val isSame = before.first == place && before.second == here
        // Working out what everybody is called takes a while, so it is only done when somebody has come or gone, and now and then.
        val names = if (isSame && sightings.isEmpty() && calm % 10 != 9) before.third else store.book(place).let { book ->
            here.mapNotNull { (ip, mac) -> sightings.firstOrNull { it.address == ip }?.title?.takeIf { it != ip } ?: book.find(ip, mac)?.toDevice()?.name?.takeIf { it != ip } }
        }
        before = Triple(place, here, names)
        val isAtHome = services.home.isOn && services.home.book.value.home == place
        // Those who are new here get a notification of their own, which says more.
        val moves = if (!isAtHome) emptyList() else services.home.look(here, store.book(place), sightings).let { all -> all.filterNot { move -> move.isHere && sightings.any { it.key == move.key } } }
        Part(name, here.size, sightings, isFirst && listed.isEmpty(), names = names, isSame = isSame, moves = moves, atHome = isAtHome)
    }

    /** Who answers on a network right now, with the hardware address where it is known. This phone and the router do not count. */
    suspend fun present(lan: Lan): Map<String, String?> = withContext(Dispatchers.IO) {
        val answers = ConcurrentHashMap.newKeySet<String>()
        lan.link.sweep(lan.target.subnet.limitedTo(1024).hosts().toList(), 900) { address, _, _ -> answers += Ip.format(address) }
        val neighbours = lan.link.neighbours().filter { it.ip in lan && Mac.isUsable(it.mac) }
        val macs = neighbours.mapNotNull { neighbour -> Mac.normalize(neighbour.mac)?.let { neighbour.ip to it } }.toMap()
        // A phone may be on the same network twice, for instance by cable and by Wi-Fi.
        val own = services.network.connections().mapTo(HashSet()) { it.ipv4 }
        (answers + neighbours.filter { it.confirmed }.map { it.ip } - own - lan.target.selfIp - lan.target.gateway.orEmpty()).filter { it in lan }.associateWith { macs[it] }
    }

    private suspend fun plain(ip: String, mac: String?, network: String): Sighting {
        val vendor = mac?.let { services.vendors().lookup(it) }.orEmpty()
        return Sighting(mac ?: ip, vendor.ifEmpty { ip }, GadgetKind.OTHER, listOfNotNull(ip, "On $network", mac), ip, network, System.currentTimeMillis(), isBluetooth = false)
    }

    /** Takes a closer look at newcomers: what they are called, what they are, and whether they take orders. */
    private suspend fun identify(lan: Lan, network: String, addresses: List<String>, macs: Map<String, String>): List<Sighting> = services.withMulticast {
        coroutineScope {
            val gadgets = ConcurrentHashMap<String, Gadget>()
            val book = store.book(lan.place)
            val search = launch {
                withTimeoutOrNull(12_000) {
                    Finder.search(listOf(InetAddress.getByName("255.255.255.255"), Ip.toInet(lan.target.subnet.broadcast)), addresses.mapNotNull(Ip::parseV4).map(Ip::toInet), lan.binder, 6_000) { gadget -> if (gadget.address in addresses) gadgets[gadget.key] = gadget }
                }
            }
            val devices = addresses.map { ip ->
                async {
                    var last: List<LanDevice> = emptyList()
                    val single = lan.target.copy(subnet = Subnet(Ip.parseV4(ip)!!, 32), more = emptyMap())
                    withTimeoutOrNull(20_000) { LanScanner(single, lan.link, services.vendors(), services.models(), false, book, lan.binder, onDevices = { last = it }).run() }
                    last.firstOrNull { it.ip == ip }
                }
            }.awaitAll()
            search.join()
            val appliances = Appliance.of(gadgets.values)
            addresses.mapIndexed { index, ip ->
                val device = devices[index]
                val mac = macs[ip] ?: device?.mac
                val appliance = appliances.firstOrNull { it.address == ip }?.let { found -> if (mac == null) found else found.copy(ways = found.ways.map { if ("mac" in it.details) it else it.copy(details = it.details + ("mac" to mac)) }) }
                if (device == null) return@mapIndexed plain(ip, mac, network)
                val title = appliance?.ways?.firstNotNullOfOrNull { way -> way.name.ifEmpty { null } } ?: device.name.takeIf { it != ip } ?: appliance?.title ?: device.vendor ?: ip
                val kind = appliance?.kind?.takeIf { it != GadgetKind.OTHER } ?: device.kind.likeness
                val what = listOf(device.typeLabel.takeIf { device.kind != DeviceKind.UNKNOWN } ?: kind.label.takeIf { kind != GadgetKind.OTHER }.orEmpty(), device.vendor.orEmpty().takeIf { !title.contains(it, ignoreCase = true) }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" by ")
                Sighting(
                    macs[ip] ?: ip, title, kind,
                    listOfNotNull(what.ifEmpty { null }, ip, "On $network", mac?.let { "MAC address $it" }, appliance?.let { all -> "Can be controlled: ${all.ways.joinToString { it.way.label }}" }, device.ports.takeIf { it.isNotEmpty() }?.let { ports -> "Open ports: ${ports.take(8).joinToString { "${it.port}" }}" }),
                    ip, network, System.currentTimeMillis(), isBluetooth = false, appliance = appliance,
                )
            }
        }
    }

    private suspend fun lookOverBluetooth(effort: Effort): Part {
        val bluetooth = services.controls.bluetooth
        when (bluetooth.state) {
            BluetoothState.READY -> Unit
            BluetoothState.OFF -> return Part(note = "Bluetooth is off.")
            BluetoothState.NOT_ALLOWED -> return Part(note = "Bluetooth needs your permission.")
            BluetoothState.NONE -> return Part()
        }
        // These two versions only show Bluetooth devices to an app that is in front.
        if (Build.VERSION.SDK_INT in 29..30 && !isInFront()) return Part(count = latest.value.onBluetooth, note = "On this version of Android, Bluetooth is only searched while the app is open.")
        val isFirst = bluetooth.readBook().devices.isEmpty()
        val fresh = bluetooth.scan(if (effort == Effort.FULL) FULL_LOOK else SHORT_LOOK, effort)
        val (linked, near) = bluetooth.beacons.value.filter { it.isHere }.partition { it.isConnected }
        val worth = if (isFirst) emptyList() else fresh.filter { !it.isPaired && (it.signal ?: -100) > FAINT }
        return Part("Bluetooth", near.size, worth.map(::sighting), isFirst, names = near.filter { it.name.isNotEmpty() }.map { it.title }, linked = linked.map { it.title })
    }

    private fun sighting(beacon: Beacon): Sighting {
        val appliance = if (beacon.obeys) Appliance.of(listOf(beacon.toGadget())).first() else null
        return Sighting(
            beacon.address, beacon.title, beacon.kind,
            listOfNotNull(beacon.summary.ifEmpty { "Bluetooth device" }, beacon.signal?.let { "Bluetooth, ${Beacons.distance(it)} ($it dBm)" }, "Address ${beacon.address}", beacon.offers.takeIf { it.isNotEmpty() }?.let { "Offers ${it.joinToString()}" }, if (appliance != null) "Can be controlled without pairing" else beacon.hint.ifEmpty { null }) + beacon.readings.map { "${it.first}: ${it.second}" },
            beacon.address, "", System.currentTimeMillis(), isBluetooth = true, appliance = appliance,
        )
    }

    private fun isInFront(): Boolean = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND

    private companion object {
        const val ON = "nearby.on"
        const val PACE = "nearby.pace"
        const val LOG = "nearby.log"
        const val KNOWN = "nearby.known"

        /** At its lighter pace, Android listens for one second in four. This covers two of those seconds, just as three seconds more would. */
        const val SHORT_LOOK = 5_500L

        /** Asking for devices with Classic takes 12.8 seconds. */
        const val FULL_LOOK = 14_000L

        /** A closer look takes seconds, so when many come at once, the rest only gets a name. */
        const val MOST = 6

        /** In dBm. Whoever is fainter than this is likely next door. */
        const val FAINT = -92

        /** With so many calm looks behind it, the phone still looks once a minute, or every five minutes while its screen is off. */
        const val ALERT = 7
    }
}

/** The nearest thing among the devices that can be controlled. */
private val DeviceKind.likeness: GadgetKind
    get() = when (this) {
        DeviceKind.TV -> GadgetKind.TV
        DeviceKind.STREAMER, DeviceKind.CONSOLE -> GadgetKind.BOX
        DeviceKind.PHONE, DeviceKind.PHONE_VOIP -> GadgetKind.PHONE
        DeviceKind.COMPUTER, DeviceKind.SERVER, DeviceKind.STORAGE -> GadgetKind.COMPUTER
        DeviceKind.SPEAKER -> GadgetKind.SPEAKER
        DeviceKind.CAMERA -> GadgetKind.CAMERA
        DeviceKind.LIGHT -> GadgetKind.LIGHT
        DeviceKind.PLUG -> GadgetKind.PLUG
        DeviceKind.ROUTER, DeviceKind.ACCESS_POINT, DeviceKind.SMART_HOME -> GadgetKind.HUB
        DeviceKind.PRINTER -> GadgetKind.PRINTER
        DeviceKind.UNKNOWN -> GadgetKind.OTHER
    }
