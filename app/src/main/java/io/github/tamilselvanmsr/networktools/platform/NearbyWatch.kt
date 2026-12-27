package io.github.tamilselvanmsr.networktools.platform

import android.app.ActivityManager
import android.content.Context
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
import io.github.tamilselvanmsr.networktools.core.control.Sighting
import io.github.tamilselvanmsr.networktools.core.control.SightingLog
import io.github.tamilselvanmsr.networktools.core.lan.DeviceKind
import io.github.tamilselvanmsr.networktools.core.lan.LanDevice
import io.github.tamilselvanmsr.networktools.core.lan.LanScanner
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
 * @param onBluetooth how many are in the air that are not paired with this phone
 * @param note why a part of it was left out, or ""
 */
data class Look(val isGoing: Boolean = false, val at: Long = 0, val network: String = "", val onNetwork: Int = 0, val onBluetooth: Int = 0, val note: String = "")

/** Newcomers of one look. The first look at a place only counts who is there. */
class Newcomers(val all: List<Sighting>, val greeting: String = "")

/**
 * Looks around every now and then for devices that have not been here before, on the network and over Bluetooth. [NearbyService] keeps it
 * going while the app is not in front.
 */
class NearbyWatch(private val context: Context, private val services: Services) {
    private val store = services.store
    private val power = context.getSystemService(PowerManager::class.java)
    private val wanted = MutableStateFlow(store.flag(ON, false))
    private val chosen = MutableStateFlow(Pace.entries.firstOrNull { it.name == store.text(PACE) } ?: Pace.MINUTE)
    private val latest = MutableStateFlow(Look())
    private val written = MutableStateFlow(SightingLog.parse(store.text(LOG, "[]")))
    private val wake = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var lookedAt = Long.MIN_VALUE / 2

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

    fun lookNow() {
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
    val dueAt: Long get() = lookedAt + chosen.value.pause(power?.isInteractive != false)

    /** Runs until it is cancelled. @param onNew tells the person about newcomers */
    suspend fun run(onNew: (Newcomers) -> Unit) {
        while (true) {
            val left = dueAt - SystemClock.elapsedRealtime()
            if (left > 0) {
                withTimeoutOrNull(left) { wake.receive() }
                continue
            }
            lookedAt = SystemClock.elapsedRealtime()
            attempt { lookAround() }?.let(onNew)
        }
    }

    private suspend fun lookAround(): Newcomers = coroutineScope {
        latest.update { it.copy(isGoing = true) }
        try {
            val network = async { attempt { lookOnNetwork() } ?: Part(note = "The network could not be searched.") }
            val bluetooth = async { attempt { lookOverBluetooth() } ?: Part(note = "Bluetooth could not be searched.") }
            val (near, air) = network.await() to bluetooth.await()
            val fresh = near.fresh + air.fresh
            if (fresh.isNotEmpty()) write { it + fresh }
            latest.value = Look(false, System.currentTimeMillis(), near.name, near.count, air.count, listOf(near.note, air.note).filter { it.isNotEmpty() }.joinToString(" "))
            val counts = listOfNotNull(if (near.isFirst && near.count > 0) "${near.count} on ${near.name}" else null, if (air.isFirst && air.count > 0) "${air.count} over Bluetooth" else null)
            Newcomers(fresh, counts.joinToString(" and "))
        } finally {
            latest.update { it.copy(isGoing = false) }
        }
    }

    private class Part(val name: String = "", val count: Int = 0, val fresh: List<Sighting> = emptyList(), val isFirst: Boolean = false, val note: String = "")

    private suspend fun lookOnNetwork(): Part = withContext(Dispatchers.IO) {
        val lan = services.network.lanTarget() ?: return@withContext Part(note = "No Wi-Fi, so only Bluetooth is searched.")
        val target = lan.target
        val name = services.network.lanConnection()?.title.orEmpty().ifEmpty { "this network" }
        val answers = ConcurrentHashMap.newKeySet<String>()
        lan.link.sweep(target.subnet.limitedTo(1024).hosts().toList(), 900) { address, _, _ -> answers += Ip.format(address) }
        val neighbours = lan.link.neighbours().filter { it.ip in lan && Mac.isUsable(it.mac) }
        val macs: Map<String, String> = neighbours.mapNotNull { neighbour -> Mac.normalize(neighbour.mac)?.let { neighbour.ip to it } }.toMap()
        // Where Android keeps the hardware addresses to itself, the addresses on the network have to do.
        // A phone may be on the same network twice, for instance by cable and by Wi-Fi.
        val own = services.network.connections().mapTo(HashSet()) { it.ipv4 }
        val here = (answers + neighbours.filter { it.confirmed }.map { it.ip } - own - target.selfIp - target.gateway.orEmpty()).filter { it in lan }.associateWith { macs[it] }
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
        Part(name, here.size, sightings, isFirst && listed.isEmpty())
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
                val what = listOf(device.kind.label.takeIf { device.kind != DeviceKind.UNKNOWN } ?: kind.label.takeIf { kind != GadgetKind.OTHER }.orEmpty(), device.vendor.orEmpty().takeIf { !title.contains(it, ignoreCase = true) }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" by ")
                Sighting(
                    macs[ip] ?: ip, title, kind,
                    listOfNotNull(what.ifEmpty { null }, ip, "On $network", mac?.let { "MAC address $it" }, appliance?.let { all -> "Can be controlled: ${all.ways.joinToString { it.way.label }}" }, device.ports.takeIf { it.isNotEmpty() }?.let { ports -> "Open ports: ${ports.take(8).joinToString { "${it.port}" }}" }),
                    ip, network, System.currentTimeMillis(), isBluetooth = false, appliance = appliance,
                )
            }
        }
    }

    private suspend fun lookOverBluetooth(): Part {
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
        val fresh = bluetooth.scan(if (chosen.value == Pace.TEN_SECONDS) 5_500 else 8_000, isQuiet = true)
        val around = bluetooth.beacons.value.count { it.isHere && !it.isPaired }
        val worth = if (isFirst) emptyList() else fresh.filter { !it.isPaired && (it.signal ?: -100) > FAINT }
        return Part("Bluetooth", around, worth.map(::sighting), isFirst)
    }

    private fun sighting(beacon: Beacon): Sighting {
        val appliance = if (beacon.obeys) Appliance.of(listOf(beacon.toGadget())).first() else null
        val what = listOf(beacon.kind.label.takeIf { beacon.kind != GadgetKind.OTHER }.orEmpty(), beacon.maker.takeIf { !beacon.title.contains(it, ignoreCase = true) }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" by ")
        return Sighting(
            beacon.address, beacon.title, beacon.kind,
            listOfNotNull(what.ifEmpty { "Bluetooth device" }, beacon.signal?.let { "Bluetooth, ${Beacons.distance(it)} ($it dBm)" }, "Address ${beacon.address}", beacon.offers.takeIf { it.isNotEmpty() }?.let { "Offers ${it.joinToString()}" }, if (appliance != null) "Can be controlled without pairing" else beacon.hint.ifEmpty { null }) + beacon.readings.map { "${it.first}: ${it.second}" },
            beacon.address, "", System.currentTimeMillis(), isBluetooth = true, appliance = appliance,
        )
    }

    private fun isInFront(): Boolean = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND

    private companion object {
        const val ON = "nearby.on"
        const val PACE = "nearby.pace"
        const val LOG = "nearby.log"
        const val KNOWN = "nearby.known"

        /** A closer look takes seconds, so when many come at once, the rest only gets a name. */
        const val MOST = 6

        /** In dBm. Whoever is fainter than this is likely next door. */
        const val FAINT = -92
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
        DeviceKind.PRINTER, DeviceKind.UNKNOWN -> GadgetKind.OTHER
    }
