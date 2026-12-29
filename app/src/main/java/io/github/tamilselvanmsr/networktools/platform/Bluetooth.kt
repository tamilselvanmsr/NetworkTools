package io.github.tamilselvanmsr.networktools.platform

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.BatteryState
import android.hardware.input.InputManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.PowerManager
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import io.github.tamilselvanmsr.networktools.core.control.Advert
import io.github.tamilselvanmsr.networktools.core.control.Beacon
import io.github.tamilselvanmsr.networktools.core.control.Beacons
import io.github.tamilselvanmsr.networktools.core.control.CannotDo
import io.github.tamilselvanmsr.networktools.core.control.Dial
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Gatt
import io.github.tamilselvanmsr.networktools.core.control.GattValue
import io.github.tamilselvanmsr.networktools.core.control.Hid
import io.github.tamilselvanmsr.networktools.core.control.Host
import io.github.tamilselvanmsr.networktools.core.control.InputPart
import io.github.tamilselvanmsr.networktools.core.control.Inputs
import io.github.tamilselvanmsr.networktools.core.control.Journal
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.KeyboardPort
import io.github.tamilselvanmsr.networktools.core.control.Line
import io.github.tamilselvanmsr.networktools.core.control.NotAllowed
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.Touch
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.control.Doing
import io.github.tamilselvanmsr.networktools.core.control.SeenBook
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** What has come of the wish to connect a device or to disconnect it. */
enum class Outcome {
    DONE,

    /** Android has taken the order, but the device has not followed. */
    SILENT,

    /** Android keeps this to its own pages. */
    REFUSED,
}

/**
 * How hard the radio listens.
 *
 * @param classicEvery how long to wait before asking for devices with Classic again, in milliseconds. That takes the most power of all
 */
enum class Effort(val classicEvery: Long) {
    /** For looks in the background: about a quarter of the time. */
    LIGHT(300_000),

    /** For a page that shows how strong a signal is: all the time. */
    STEADY(60_000),

    /** For finding one device: all the time, and Classic never comes in between. */
    HUNT(Long.MAX_VALUE),

    /** For somebody who has asked for a search: all the time, Classic included. */
    FULL(0),
}

/** One message of a device. @param time in milliseconds since the phone was started */
class Heard(val address: String, val signal: Int, val time: Long)

/** What stands in the way of using Bluetooth. */
enum class BluetoothState { READY, OFF, NOT_ALLOWED, NONE }

/** The phone's Bluetooth: who is around, connections to small devices, and the phone in the part of a keyboard. The callers see to the permission. */
@SuppressLint("MissingPermission")
class Bluetooth(private val context: Context, private val store: Store) {
    private val manager: BluetoothManager? = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? = manager?.adapter
    private val audio: AudioManager? = context.getSystemService(AudioManager::class.java)
    private val power: PowerManager? = context.getSystemService(PowerManager::class.java)
    private val input: InputManager? = context.getSystemService(InputManager::class.java)

    /** Keyboards, mice and gamepads, as they were at the last look. */
    @Volatile
    private var parts: List<InputPart> = emptyList()
    private val found = MutableStateFlow<List<Beacon>>(emptyList())

    /** Everybody who is around or paired: the connected ones first, then the nearest. */
    val beacons: StateFlow<List<Beacon>> = found
    private val seen = ConcurrentHashMap<String, Beacon>()

    private val heard = MutableSharedFlow<Heard>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Every message that arrives, as it arrives. [beacons] only changes now and then. */
    val signals: SharedFlow<Heard> = heard

    private val written = MutableStateFlow<SeenBook?>(null)

    /** Everybody who has been around at some time. Null until it has been read. */
    val book: StateFlow<SeenBook?> = written
    private val writing = Mutex()
    private var writtenAt = 0L
    private val scanning = Mutex()
    private var discoveredAt = Long.MIN_VALUE / 2

    suspend fun readBook(): SeenBook = writing.withLock { opened() }

    private suspend fun opened(): SeenBook = written.value ?: withContext(Dispatchers.IO) { SeenBook.parse(store.text(BOOK, "[]")) }.also { written.value = it }

    /** @return those who have never been around before */
    private suspend fun note(): List<Beacon> = writing.withLock {
        val now = System.currentTimeMillis()
        val (next, fresh) = opened().record(found.value, now)
        // While the phone looks around every few seconds, the times alone are not worth writing down each time.
        if (fresh.isNotEmpty() || now - writtenAt > 300_000) {
            withContext(Dispatchers.IO) { store.setText(BOOK, next.toJson()) }
            writtenAt = now
        }
        written.value = next
        fresh
    }

    suspend fun forget(address: String) = writing.withLock {
        val next = opened().without(address)
        withContext(Dispatchers.IO) { store.setText(BOOK, next.toJson()) }
        written.value = next
    }

    private fun has(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    val state: BluetoothState
        get() = when {
            adapter == null -> BluetoothState.NONE
            permissions.any { !has(it) } -> BluetoothState.NOT_ALLOWED
            !adapter.isEnabled -> BluetoothState.OFF
            else -> BluetoothState.READY
        }

    /** Devices that the phone is paired with. */
    suspend fun paired(): List<Beacon> {
        lookAtPaired()
        return found.value.filter { it.isPaired }
    }

    /** Everything that is paired or connected, as it is now. This only asks Android, and sends nothing. */
    suspend fun lookAtPaired() = withContext(Dispatchers.IO) {
        if (state != BluetoothState.READY) {
            // Nobody is around for a phone that does not listen.
            seen.clear()
            found.value = emptyList()
            return@withContext
        }
        parts = inputParts()
        val links = links()
        val bonded = runCatching { adapter?.bondedDevices }.getOrNull().orEmpty().associateBy { it.address }
        for ((address, device) in bonded) seen[address] = classic(device, seen[address]?.signal, links[address].orEmpty())
        for ((address, beacon) in seen) if (address !in bonded) {
            val isLinked = !links[address].isNullOrEmpty()
            if (beacon.isPaired && beacon.signal == null && !isLinked) seen.remove(address) else if (beacon.isPaired || beacon.isConnected != isLinked) seen[address] = beacon.copy(isPaired = false, isConnected = isLinked, links = links[address].orEmpty())
        }
        show()
    }

    /** Android tells who connects and who leaves. This passes it on to [beacons] for as long as it runs. */
    suspend fun follow() {
        val news = Channel<Unit>(Channel.CONFLATED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                write(intent)
                news.trySend(Unit)
            }
        }
        // A mouse is connected first, and only then becomes something that moves the pointer.
        val plugged = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(id: Int) {
                news.trySend(Unit)
            }

            override fun onInputDeviceRemoved(id: Int) {
                news.trySend(Unit)
            }

            override fun onInputDeviceChanged(id: Int) = Unit
        }
        val filter = IntentFilter()
        for (action in listOf(
            BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED, BluetoothDevice.ACTION_BOND_STATE_CHANGED, BluetoothDevice.ACTION_NAME_CHANGED, BluetoothAdapter.ACTION_STATE_CHANGED,
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED, BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED, HID_STATE, BATTERY, BluetoothDevice.ACTION_PAIRING_REQUEST,
        )) filter.addAction(action)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        runCatching { input?.registerInputDeviceListener(plugged, Handler(Looper.getMainLooper())) }
        try {
            while (true) {
                attempt { lookAtPaired() }
                withTimeoutOrNull(60_000) { news.receive() }
                // The news come in bunches: first the line, then music, then calls, then the battery.
                delay(500)
            }
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
            runCatching { input?.unregisterInputDeviceListener(plugged) }
        }
    }

    /** Tells the journal what Android has just announced. */
    private fun write(intent: Intent) {
        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        val place = device?.address.orEmpty()
        if (device != null) runCatching { device.name }.getOrNull()?.let { Journal.call(place, it) }
        fun state(name: String) = when (intent.getIntExtra(name, -1)) {
            BluetoothProfile.STATE_CONNECTED -> "connected"
            BluetoothProfile.STATE_CONNECTING -> "connecting"
            BluetoothProfile.STATE_DISCONNECTING -> "disconnecting"
            else -> "disconnected"
        }

        fun bond(name: String) = when (intent.getIntExtra(name, -1)) {
            BluetoothDevice.BOND_BONDED -> "paired"
            BluetoothDevice.BOND_BONDING -> "pairing"
            else -> "not paired"
        }
        val action = intent.action.orEmpty()
        val extras = { intent.extras?.let { all -> all.keySet().filter { it != BluetoothDevice.EXTRA_DEVICE && it != BluetoothDevice.EXTRA_PAIRING_KEY }.joinToString("\n") { key -> "${key.substringAfterLast('.')} = ${@Suppress("DEPRECATION") all.get(key)}" } }.orEmpty().let { "$action\n$it" } }
        val (path, title) = when (action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> "Bluetooth link" to "Connected"
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> "Bluetooth link" to "Disconnected"
            BluetoothDevice.ACTION_BOND_STATE_CHANGED -> "Bluetooth pairing" to "From ${bond(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE)} to ${bond(BluetoothDevice.EXTRA_BOND_STATE)}"
            BluetoothDevice.ACTION_PAIRING_REQUEST -> "Bluetooth pairing" to "Android asks you: ${variants[intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1)] ?: "whether to pair"}"
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> "Bluetooth A2DP" to "Music: ${state(BluetoothProfile.EXTRA_STATE)}"
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> "Bluetooth HFP" to "Calls: ${state(BluetoothProfile.EXTRA_STATE)}"
            HID_STATE -> "Bluetooth HID" to "Keyboard or mouse: ${state(BluetoothProfile.EXTRA_STATE)}"
            BATTERY -> "Bluetooth" to "Battery at ${intent.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1)} %"
            BluetoothAdapter.ACTION_STATE_CHANGED -> "Bluetooth" to if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) == BluetoothAdapter.STATE_ON) "Bluetooth is on" else "Bluetooth is going on or off"
            else -> return
        }
        Journal.step(place, path, title, extras)
    }

    /** What is there for typing and pointing, over Bluetooth or by cable. */
    private fun inputParts(): List<InputPart> = runCatching { InputDevice.getDeviceIds().toList() }.getOrDefault(emptyList()).mapNotNull { id ->
        val device = runCatching { InputDevice.getDevice(id) }.getOrNull()?.takeIf { !it.isVirtual && (Build.VERSION.SDK_INT < 29 || it.isExternal) } ?: return@mapNotNull null
        val battery = if (Build.VERSION.SDK_INT >= 31) runCatching { device.batteryState }.getOrNull()?.takeIf { it.isPresent } else null
        InputPart(
            device.name.orEmpty(), device.vendorId, device.productId, types = device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC, points = device.supportsSource(InputDevice.SOURCE_MOUSE), touches = device.supportsSource(InputDevice.SOURCE_TOUCHPAD),
            plays = device.supportsSource(InputDevice.SOURCE_GAMEPAD) || device.supportsSource(InputDevice.SOURCE_JOYSTICK), draws = device.supportsSource(InputDevice.SOURCE_STYLUS),
            battery = if (Build.VERSION.SDK_INT >= 31) battery?.capacity?.takeIf { it in 0f..1f }?.let { (it * 100).roundToInt() } else null, isCharging = Build.VERSION.SDK_INT >= 31 && battery?.status == BatteryState.STATUS_CHARGING,
        )
    }

    /** @param links what the device is connected for */
    private fun classic(device: BluetoothDevice, signal: Int?, links: Set<String>): Beacon {
        val old = seen[device.address]
        val own = runCatching { device.name }.getOrNull().orEmpty()
        val name = runCatching { if (Build.VERSION.SDK_INT >= 30) device.alias else null }.getOrNull().orEmpty().ifEmpty { own }.ifEmpty { old?.name.orEmpty() }
        val byClass = runCatching { device.bluetoothClass }.getOrNull()?.let { Beacons.kindOf(it.deviceClass or it.majorDeviceClass) } ?: GadgetKind.OTHER
        val isConnected = links.isNotEmpty() || isLinked(device)
        // A person may have given it another name, but Android files keyboards and mice under their own.
        val inputs = if (isConnected) Inputs.of(listOf(own, name), parts) else emptyList()
        val settled = Beacons.settle(byClass, name, inputs).let { if (it == GadgetKind.OTHER || it == GadgetKind.INPUT) Beacons.settle(byClass, own, inputs) else it }
        val kind = if (settled == GadgetKind.OTHER || settled == GadgetKind.INPUT && old?.kind?.isInput == true) old?.kind ?: settled else settled
        // Android does not always know which kind of Bluetooth a device speaks. One that only exchanges data speaks the new kind.
        val type = runCatching { device.type }.getOrNull() ?: BluetoothDevice.DEVICE_TYPE_UNKNOWN
        val isClassic = if (type == BluetoothDevice.DEVICE_TYPE_UNKNOWN) old?.isClassic ?: (links != setOf("Data")) else type != BluetoothDevice.DEVICE_TYPE_LE
        return Beacon(
            device.address, name, old?.maker.orEmpty().ifEmpty { inputs.firstNotNullOfOrNull { Inputs.makerOf(it.vendor).ifEmpty { null } } ?: Beacons.makerOf(name).ifEmpty { Beacons.makerOf(own) } }, kind, signal, old?.canConnect ?: false, old?.obeys ?: false, runCatching { device.bondState }.getOrNull() == BluetoothDevice.BOND_BONDED, isConnected,
            old?.readings.orEmpty(), old?.hint.orEmpty(), old?.details.orEmpty(), old?.seen ?: 0, isClassic, links, if (isConnected) battery(device) ?: Inputs.battery(inputs) else null, old?.offers.orEmpty(), old?.twin.orEmpty(), old?.guess.orEmpty(), inputs,
        )
    }

    /** Android knows whether a device is connected, but officially only tells for one purpose at a time. */
    private fun isLinked(device: BluetoothDevice): Boolean = runCatching { BluetoothDevice::class.java.getMethod("isConnected").invoke(device) as Boolean }.getOrDefault(false)

    /** Headsets tell Android how full their battery is. The way to ask for it is not official either. */
    private fun battery(device: BluetoothDevice): Int? = runCatching { BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(device) as Int }.getOrNull()?.takeIf { it in 0..100 }

    private val purposes = listOfNotNull(BluetoothProfile.A2DP to "Music", BluetoothProfile.HEADSET to "Calls", HID_HOST to "Input", if (Build.VERSION.SDK_INT >= 29) BluetoothProfile.HEARING_AID to "Hearing aid" else null, if (Build.VERSION.SDK_INT >= 33) BluetoothProfile.LE_AUDIO to "LE Audio" else null)
    private val proxies = ConcurrentHashMap<Int, BluetoothProfile>()

    /** When each of those that have not answered was asked. Many phones lack some, but one that Bluetooth has only just started may still come. */
    private val missing = ConcurrentHashMap<Int, Long>()

    /** Opening one takes a moment, so they stay open. */
    private suspend fun proxy(purpose: Int): BluetoothProfile? {
        proxies[purpose]?.let { return it }
        val now = SystemClock.elapsedRealtime()
        if (now - (missing[purpose] ?: (now - RETRY)) < RETRY) return null
        return profile(purpose).also { if (it == null) missing[purpose] = now else proxies[purpose] = it }
    }

    /** What each device is connected for. A headset may be connected for calls only, for instance while a computer has its music. */
    private suspend fun links(): Map<String, Set<String>> {
        val all = HashMap<String, MutableSet<String>>()
        for ((purpose, label) in purposes) for (device in runCatching { proxy(purpose)?.connectedDevices }.getOrNull().orEmpty()) all.getOrPut(device.address) { linkedSetOf() } += label
        for (device in runCatching { manager?.getConnectedDevices(BluetoothProfile.GATT) }.getOrNull().orEmpty()) all.getOrPut(device.address) { linkedSetOf() } += "Data"
        return all
    }

    /** Android leaves both to its own settings, and only some versions let other apps ask for it. */
    suspend fun connect(address: String): Outcome = demand(address, "connect", true)
    suspend fun disconnect(address: String): Outcome = demand(address, "disconnect", false)

    private suspend fun demand(address: String, what: String, wanted: Boolean): Outcome = withContext(Dispatchers.IO) {
        val device = device(address)?.takeIf { state == BluetoothState.READY } ?: return@withContext Outcome.REFUSED
        runCatching { device.name }.getOrNull()?.let { Journal.call(address, it) }
        // Whoever is to be disconnected only needs to hear it from where it is connected.
        val links = links()[address].orEmpty()
        val isTaken = purposes.filter { (_, label) -> wanted || links.isEmpty() || label in links }.count { (purpose, label) ->
            val proxy = proxy(purpose) ?: return@count false
            val answer = runCatching { proxy.javaClass.getMethod(what, BluetoothDevice::class.java).invoke(proxy, device) as Boolean }
            Journal.sent(address, "Android", "$what for $label") { "${proxy.javaClass.simpleName}.$what(${device.address}) → ${answer.getOrNull() ?: answer.exceptionOrNull()?.let { error -> (error.cause ?: error).toString() }}" }
            answer.getOrDefault(false)
        } > 0
        if (!isTaken) {
            Journal.failed(address, "Android", "Android keeps this to its own Bluetooth page")
            return@withContext Outcome.REFUSED
        }
        repeat(if (wanted) 20 else 8) {
            delay(500)
            if (address in links() == wanted) {
                lookAtPaired()
                return@withContext Outcome.DONE
            }
        }
        Journal.failed(address, "Android", "Android has taken the order, but nothing has happened for ${if (wanted) 10 else 4} seconds")
        Outcome.SILENT
    }

    /** Android asks the person, and then tells through [follow]. */
    fun pair(address: String): Boolean = runCatching {
        adapter?.cancelDiscovery()
        device(address)?.createBond() == true
    }.getOrDefault(false).also { Journal.sent(address, "Bluetooth pairing", if (it) "Asked Android to pair" else "Android did not start the pairing") { "BluetoothDevice.createBond() → $it" } }

    private suspend fun profile(kind: Int): BluetoothProfile? = withTimeoutOrNull(3000) {
        suspendCancellableCoroutine { waiting ->
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    if (waiting.isActive) waiting.resume(proxy)
                }

                override fun onServiceDisconnected(profile: Int) {
                    proxies.remove(profile)
                }
            }
            if (runCatching { adapter?.getProfileProxy(context, listener, kind) }.getOrNull() != true && waiting.isActive) waiting.resume(null)
        }
    }

    /** Whether somebody would hear it if the phone's Bluetooth was busy with something else. */
    private val isPlaying: Boolean
        get() = audio != null && (audio.isMusicActive || audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) && audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.isBluetooth }

    /**
     * Listens for everything around, new and old kinds of Bluetooth at once.
     *
     * @param isQuiet for looking around in the background: with less power, and with the old kind once a minute at most
     * @return those who have never been around before
     */
    suspend fun scan(durationMs: Long, effort: Effort = Effort.FULL): List<Beacon> = scanning.withLock { listenAround(durationMs, effort) }

    private suspend fun listenAround(durationMs: Long, effort: Effort): List<Beacon> = withContext(Dispatchers.IO) {
        val isQuiet = effort != Effort.FULL
        if (state != BluetoothState.READY) return@withContext emptyList()
        val begin = SystemClock.elapsedRealtime()
        val scanner = adapter?.bluetoothLeScanner
        val listener = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = keep(result)
            override fun onBatchScanResults(results: List<ScanResult>) = results.forEach(::keep)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != BluetoothDevice.ACTION_FOUND) return
                val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
                val isNew = !seen.containsKey(device.address)
                // A headset that answers here may well be connected, so what is known about that stays.
                heard.tryEmit(Heard(device.address, intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, -100).toInt(), SystemClock.elapsedRealtime()))
                seen[device.address] = classic(device, intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, -100).toInt(), seen[device.address]?.links.orEmpty()).copy(seen = SystemClock.elapsedRealtime())
                if (isNew) seen[device.address]?.let { beacon ->
                    Journal.call(beacon.address, beacon.name)
                    Journal.heard(beacon.address, "Bluetooth Classic", "Answers the search: ${beacon.kind.label}, ${beacon.signal} dBm") { "Class ${runCatching { "0x%06X".format(device.bluetoothClass.hashCode()) }.getOrDefault("unknown")}" }
                }
            }
        }
        lookAtPaired()
        ContextCompat.registerReceiver(context, receiver, IntentFilter(BluetoothDevice.ACTION_FOUND), ContextCompat.RECEIVER_EXPORTED)
        try {
            val settings = ScanSettings.Builder().setScanMode(if (effort == Effort.LIGHT) ScanSettings.SCAN_MODE_BALANCED else ScanSettings.SCAN_MODE_LOW_LATENCY).apply {
                // Hears the faintest too, and every message of each.
                if (effort != Effort.LIGHT) setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE).setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
                if (adapter?.isLeExtendedAdvertisingSupported == true) setLegacy(false).setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
            }.build()
            // While the screen is off, Android only passes on what somebody has asked for by name.
            val filters = if (power?.isInteractive == false) Beacons.wanted.map { (maker, service) -> ScanFilter.Builder().apply { if (maker != null) setManufacturerData(maker, ByteArray(0)) else setServiceUuid(ParcelUuid(UUID.fromString("%08x-0000-1000-8000-00805f9b34fb".format(service)))) }.build() } else null
            runCatching { scanner?.startScan(filters, settings, listener) }
            // Asking for the old kind of Bluetooth takes the radio away from headphones, which then stutter.
            val asks = !isPlaying && begin - discoveredAt > effort.classicEvery
            if (asks) {
                discoveredAt = begin
                runCatching { adapter?.startDiscovery() }
            }
            fun note() = Journal.step("", "Bluetooth", "Listens for ${durationMs / 1000} seconds: Low Energy" + if (asks) ", and asks for devices with Classic" else "")
            if (isQuiet) Journal.routinely(::note) else note()
            val end = begin + durationMs
            while (SystemClock.elapsedRealtime() < end) {
                delay(700)
                show()
            }
        } finally {
            runCatching { scanner?.stopScan(listener) }
            runCatching { adapter?.cancelDiscovery() }
            runCatching { context.unregisterReceiver(receiver) }
            // Whoever has kept silent all the time is not around any more. A short look misses some, so those get a second chance.
            val since = if (isQuiet) begin - 45_000 else begin
            for ((address, beacon) in seen) if (beacon.seen < since) if (beacon.isPaired || beacon.isConnected) seen[address] = beacon.copy(signal = null) else seen.remove(address)
            show()
        }
        note()
    }

    private fun show() {
        found.value = Beacons.merge(seen.values).sortedWith(compareByDescending<Beacon> { it.isConnected }.thenByDescending { it.signal?.div(6) ?: -100 }.thenBy { it.title.lowercase() })
    }

    private fun keep(result: ScanResult) {
        val device = result.device
        heard.tryEmit(Heard(device.address, result.rssi, SystemClock.elapsedRealtime()))
        val old = seen[device.address]
        val name = (if (old?.isPaired == true) old.name else "").ifEmpty { result.scanRecord?.deviceName ?: runCatching { device.name }.getOrNull() ?: old?.name.orEmpty() }
        val fresh = Beacons.read(device.address, name, result.scanRecord?.bytes?.let(Advert::parse) ?: Advert.Empty, result.rssi, result.isConnectable, SystemClock.elapsedRealtime())
        // One message does not hold everything, and some send several in turns.
        seen[device.address] = if (old == null) fresh.copy(isPaired = device.bondState == BluetoothDevice.BOND_BONDED) else fresh.copy(
            maker = fresh.maker.ifEmpty { old.maker }, kind = if (fresh.kind == GadgetKind.OTHER || old.isClassic && old.kind != GadgetKind.OTHER) old.kind else fresh.kind, isClassic = old.isClassic, links = old.links, battery = old.battery, offers = old.offers + fresh.offers, readings = fresh.readings.ifEmpty { old.readings }, hint = fresh.hint.ifEmpty { old.hint },
            canConnect = fresh.canConnect || old.canConnect, obeys = fresh.obeys || old.obeys, details = old.details + fresh.details, isPaired = old.isPaired, isConnected = old.isConnected, guess = fresh.guess.ifEmpty { old.guess }, inputs = old.inputs, twin = old.twin,
        )
        if (old != null) return
        Journal.call(fresh.address, fresh.name)
        fun note() = Journal.heard(fresh.address, "Bluetooth LE", "New in the air: ${fresh.title}, ${fresh.signal} dBm") { "${fresh.summary.ifEmpty { "Of an unknown kind" }}${if (fresh.offers.isEmpty()) "" else ", offers ${fresh.offers.joinToString()}"}\nAdvertisement: ${Journal.hex(result.scanRecord?.bytes?.dropLastWhile { it.toInt() == 0 }?.toByteArray() ?: ByteArray(0))}" }
        // Nameless ones come and go by the dozen.
        if (fresh.name.isEmpty()) Journal.routinely(::note) else note()
    }

    /**
     * How well a device that is connected already is heard. Those mostly fall silent for everybody else, so listening does not find them.
     * It only reads what the radio knows about the connection. Runs until it is cancelled, or ends when the device does not take part.
     */
    suspend fun measure(address: String) {
        val device = device(address)?.takeIf { state == BluetoothState.READY } ?: return
        val open = CompletableDeferred<Boolean>()
        val lost = CompletableDeferred<Unit>()
        val listener = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) open.complete(true) else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    open.complete(false)
                    lost.complete(Unit)
                }
            }

            override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) heard.tryEmit(Heard(address, rssi, SystemClock.elapsedRealtime()))
            }
        }
        val gatt = runCatching { device.connectGatt(context, false, listener, BluetoothDevice.TRANSPORT_LE) }.getOrNull() ?: return
        try {
            if (withTimeoutOrNull(12_000) { open.await() } != true) return
            while (!lost.isCompleted && runCatching { gatt.readRemoteRssi() }.getOrDefault(false)) delay(500)
        } finally {
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
        }
    }

    fun gatt(address: String): Gatt = AndroidGatt(context, (adapter ?: throw IOException("This phone has no Bluetooth")).also { if (state != BluetoothState.READY) throw IOException("Bluetooth is off, or this app may not use it") }.getRemoteDevice(address))

    /** Whether the phone can be a keyboard. Android knows how since version 9, but some makers have left it out. */
    val canType: Boolean get() = Build.VERSION.SDK_INT >= 28 && adapter != null

    private var role: KeyboardRole? = null

    /** Makes the phone look like a keyboard to others, for as long as somebody needs it. */
    @RequiresApi(28)
    internal suspend fun keyboard(): KeyboardRole = withContext(Dispatchers.IO) {
        role?.takeIf { it.isRegistered } ?: run {
            // Android takes the part away from apps that nobody looks at.
            endKeyboard()
            if (state != BluetoothState.READY) throw IOException("Bluetooth is off, or this app may not use it")
            val proxy = profile(BluetoothProfile.HID_DEVICE) as? BluetoothHidDevice ?: throw IOException("The maker of this phone has left out the part of Android that makes it a keyboard")
            KeyboardRole(proxy).also { role = it }
        }
    }

    fun endKeyboard() {
        // Before Android 9, there never is one.
        if (Build.VERSION.SDK_INT >= 28) role?.let {
            it.end()
            runCatching { adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, it.proxy) }
        }
        role = null
    }

    fun device(address: String): BluetoothDevice? = runCatching { adapter?.getRemoteDevice(address) }.getOrNull()

    companion object {
        private const val BOOK = "bluetooth.seen"
        private const val RETRY = 600_000L

        /** Android's part for keyboards and mice, and what it tells about them. It has no official names. */
        private const val HID_HOST = 4
        private const val HID_STATE = "android.bluetooth.input.profile.action.CONNECTION_STATE_CHANGED"
        private const val BATTERY = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"

        /** What Android asks the person when two devices are to be paired. */
        private val variants = mapOf(0 to "type in the PIN of the device", 1 to "type in the number that the device shows", 2 to "compare the numbers on both", 3 to "whether to pair", 4 to "type this number on the device", 5 to "type this PIN on the device")

        /** What Android wants the person to agree to before the first scan. */
        val permissions: List<String> = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE) else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
}

/** Android calls back for each step of a connection, and forgets a request that comes before the last one is done. This puts them in line. */
@SuppressLint("MissingPermission")
private class AndroidGatt(context: Context, private val device: BluetoothDevice) : BluetoothGattCallback(), Gatt {
    private class Answer(val step: String, val status: Int, val bytes: ByteArray = ByteArray(0))

    private val answers = ArrayBlockingQueue<Answer>(16)
    private val listeners = ConcurrentHashMap<UUID, (ByteArray) -> Unit>()
    private var gatt: BluetoothGatt? = null
    private var known: Map<GattValue, BluetoothGattCharacteristic> = emptyMap()

    @Volatile
    override var isOpen = false
        private set
    override val values: List<GattValue> get() = known.keys.toList()

    private val path = "Bluetooth LE GATT"

    init {
        var tries = 0
        while (true) {
            answers.clear()
            Journal.step(device.address, path, "Opening a connection" + if (tries > 0) ", try ${tries + 1}" else "")
            val gatt = device.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE).also { gatt = it } ?: throw IOException("Android did not open a connection")
            try {
                await("connect", 12_000)
                break
            } catch (error: IOException) {
                gatt.close()
                // Android's Bluetooth is known for failing at first and working right after.
                if (++tries == 3) throw IOException("The device does not let anybody in. It may be connected to another phone, or too far away.", error)
                Thread.sleep(300)
            }
        }
        isOpen = true
        Journal.step(device.address, path, "Connected, asks for its services")
        try {
            ask("services") { gatt!!.discoverServices() }
        } catch (error: IOException) {
            close()
            throw error
        }
        known = gatt!!.services.flatMap { service ->
            service.characteristics.map { item ->
                fun can(what: Int) = item.properties and what != 0
                GattValue(
                    service.uuid, item.uuid, can(BluetoothGattCharacteristic.PROPERTY_READ), can(BluetoothGattCharacteristic.PROPERTY_WRITE), can(BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE),
                    can(BluetoothGattCharacteristic.PROPERTY_NOTIFY) || can(BluetoothGattCharacteristic.PROPERTY_INDICATE),
                ) to item
            }
        }.toMap()
        Journal.heard(device.address, path, "${gatt!!.services.size} services with ${known.size} values") { known.keys.groupBy { it.service }.entries.joinToString("\n") { (service, values) -> "$service\n" + values.joinToString("\n") { value -> "   ${value.id}" + listOfNotNull(if (value.canRead) "read" else null, if (value.canWrite || value.canWriteBlind) "write" else null, if (value.canListen) "notify" else null).joinToString(prefix = " (", postfix = ")") } } }
    }

    private fun await(step: String, timeoutMs: Long): Answer {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (true) {
            val answer = answers.poll((end - System.nanoTime()).coerceAtLeast(0), TimeUnit.NANOSECONDS) ?: throw IOException("The device does not answer")
            if (answer.step == "gone") throw IOException("The connection has ended")
            if (answer.step != step) continue
            if (answer.status != BluetoothGatt.GATT_SUCCESS) Journal.failed(device.address, path, "The step “$step” failed with status ${answer.status} (0x%02X)".format(answer.status))
            if (answer.status == BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION || answer.status == BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION) throw NotAllowed("The device wants to be paired with this phone for that")
            if (answer.status != BluetoothGatt.GATT_SUCCESS) throw IOException("The device refused (${answer.status})")
            return answer
        }
    }

    @Synchronized
    private fun ask(step: String, act: () -> Boolean): Answer {
        if (!isOpen) throw IOException("The connection has ended")
        answers.clear()
        // Busy for a moment.
        var tries = 0
        while (!act()) if (++tries == 20) throw IOException("Android did not take the request") else Thread.sleep(25)
        return await(step, 6000)
    }

    override fun read(value: GattValue): ByteArray = known.getValue(value).let { item ->
        Journal.sent(device.address, path, "Read ${value.id}")
        ask("read") { gatt!!.readCharacteristic(item) }.bytes.also { bytes -> Journal.heard(device.address, path, "Value of ${value.id}") { Journal.show(bytes) } }
    }

    @Suppress("DEPRECATION")
    override fun write(value: GattValue, bytes: ByteArray) {
        val item = known.getValue(value)
        val kind = if (value.canWriteBlind) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        Journal.sent(device.address, path, "Write to ${value.id}" + if (value.canWriteBlind) ", without a receipt" else "") { Journal.show(bytes) }
        ask("write") {
            if (Build.VERSION.SDK_INT >= 33) gatt!!.writeCharacteristic(item, bytes, kind) == BluetoothStatusCodes.SUCCESS else {
                item.writeType = kind
                item.value = bytes
                gatt!!.writeCharacteristic(item)
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun listen(value: GattValue, onChange: (ByteArray) -> Unit) {
        val item = known.getValue(value)
        Journal.sent(device.address, path, "Wants to hear about changes of ${value.id}")
        listeners[item.uuid] = { bytes ->
            Journal.heard(device.address, path, "Change of ${value.id}") { Journal.show(bytes) }
            onChange(bytes)
        }
        if (!gatt!!.setCharacteristicNotification(item, true)) throw IOException("The device does not report changes")
        val switch = item.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")) ?: return
        val on = if (item.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        ask("switch") {
            if (Build.VERSION.SDK_INT >= 33) gatt!!.writeDescriptor(switch, on) == BluetoothStatusCodes.SUCCESS else {
                switch.value = on
                gatt!!.writeDescriptor(switch)
            }
        }
    }

    override fun close() {
        isOpen = false
        listeners.clear()
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
    }

    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        if (newState == BluetoothProfile.STATE_CONNECTED) answers.offer(Answer("connect", status)) else {
            isOpen = false
            answers.offer(Answer("gone", status))
            Journal.step(device.address, path, "Disconnected, status $status (0x%02X)".format(status))
        }
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        answers.offer(Answer("services", status))
    }

    @Deprecated("For Android before 13")
    @Suppress("DEPRECATION")
    override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
        answers.offer(Answer("read", status, characteristic.value ?: ByteArray(0)))
    }

    override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
        answers.offer(Answer("read", status, value))
    }

    override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
        answers.offer(Answer("write", status))
    }

    override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
        answers.offer(Answer("switch", status))
    }

    @Deprecated("For Android before 13")
    @Suppress("DEPRECATION")
    override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        listeners[characteristic.uuid]?.invoke(characteristic.value ?: return)
    }

    override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        listeners[characteristic.uuid]?.invoke(value)
    }
}

/** The phone registered with Android as a keyboard with a mouse. */
@RequiresApi(28)
@SuppressLint("MissingPermission")
internal class KeyboardRole(val proxy: BluetoothHidDevice) : BluetoothHidDevice.Callback() {
    private val executor = Executors.newSingleThreadExecutor()

    /** The device that listens to the keyboard. Android has one at a time. */
    val listener = MutableStateFlow<BluetoothDevice?>(null)

    @Volatile
    var isRegistered = false
        private set

    init {
        val description = BluetoothHidDeviceAppSdpSettings("Network Tools", "Remote control, keyboard and mouse", "Network Tools", BluetoothHidDevice.SUBCLASS1_COMBO, Hid.descriptor)
        if (!proxy.registerApp(description, null, null, executor, this)) throw IOException("Another app on this phone is a keyboard already")
        val end = System.nanoTime() + 4_000_000_000
        while (!isRegistered && System.nanoTime() < end) Thread.sleep(50)
        if (!isRegistered) throw IOException("Android did not make this phone a keyboard")
    }

    override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
        isRegistered = registered
        if (!registered) listener.value = null
        Journal.step(pluggedDevice?.address.orEmpty(), PATH, if (registered) "This phone is a keyboard with a mouse now" else "This phone is no keyboard any more") { if (registered) "Report descriptor: ${Journal.hex(Hid.descriptor)}" else "" }
    }

    override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
        Journal.step(device.address, PATH, when (state) {
            BluetoothProfile.STATE_CONNECTED -> "The device takes this phone as its keyboard"
            BluetoothProfile.STATE_CONNECTING -> "Connecting"
            BluetoothProfile.STATE_DISCONNECTING -> "Disconnecting"
            else -> "Disconnected"
        })
        if (state == BluetoothProfile.STATE_CONNECTED) listener.value = device else if (state == BluetoothProfile.STATE_DISCONNECTED && listener.value?.address == device.address) listener.value = null
    }

    /** Computers ask for this while they start. */
    override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
        Journal.heard(device.address, PATH, "Asks for report $id of type $type")
        proxy.replyReport(device, type, id, ByteArray(if (id.toInt() == Hid.MOUSE) 4 else if (id.toInt() == Hid.MEDIA) 2 else 8))
    }

    fun connect(device: BluetoothDevice) {
        if (listener.value?.address == device.address) return
        listener.value?.let { proxy.disconnect(it) }
        if (!proxy.connect(device)) throw IOException("Android did not call the device")
        val end = System.nanoTime() + 12_000_000_000
        while (listener.value?.address != device.address) {
            if (System.nanoTime() > end) throw IOException("The device does not take this phone as a keyboard. On the device, remove the phone from the paired ones, then pair again from this page.")
            Thread.sleep(50)
        }
    }

    fun send(id: Int, report: ByteArray) {
        val device = listener.value ?: throw IOException("The Bluetooth connection has ended")
        Journal.sent(device.address, PATH, "${if (id == Hid.MOUSE) "Mouse" else if (id == Hid.MEDIA) "Media key" else "Keyboard"} report $id" + if (report.all { it.toInt() == 0 }) ", everything let go" else "") { Journal.hex(report) }
        if (!proxy.sendReport(device, id, report)) throw IOException("The Bluetooth connection has ended")
    }

    fun end() {
        runCatching { listener.value?.let { proxy.disconnect(it) } }
        runCatching { proxy.unregisterApp() }
        isRegistered = false
        executor.shutdown()
    }

    private companion object {
        const val PATH = "Bluetooth HID"
    }
}

/** One device that the phone is a keyboard for. */
@RequiresApi(28)
internal class AndroidKeyboard(private val bluetooth: Bluetooth, private val address: String, private val run: (suspend () -> KeyboardRole) -> KeyboardRole) : KeyboardPort {
    private var role: KeyboardRole? = null
    override val isOpen: Boolean get() = role?.listener?.value?.address == address

    override fun open(host: Host) {
        val role = run { bluetooth.keyboard() }.also { role = it }
        role.connect(bluetooth.device(address) ?: throw IOException("Android does not know this device any more"))
    }

    override fun send(id: Int, report: ByteArray) = (role ?: throw IOException("Not connected")).send(id, report)

    /** Others may use it still, so [Bluetooth.endKeyboard] ends it. */
    override fun close() = Unit
}

/** Whether sound goes there over Bluetooth. */
private val AudioDeviceInfo.isBluetooth: Boolean get() = type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || Build.VERSION.SDK_INT >= 31 && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER) || Build.VERSION.SDK_INT >= 28 && type == AudioDeviceInfo.TYPE_HEARING_AID

/** The speaker or headphones that play the phone's own sound. The line is there even while they are not, so that their page can offer to connect them. */
class SoundLine(gadget: Gadget, context: Context, private val bluetooth: Bluetooth) : Line(gadget, NetBinder.Default) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val most = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    override fun open(host: Host) {
        runBlocking { bluetooth.lookAtPaired() }
        refresh()
    }

    override fun refresh() {
        val beacon = bluetooth.beacons.value.firstOrNull { it.address == gadget.address }
        val isConnected = beacon?.isConnected == true
        // Volume and buttons work on what the phone plays, so without a connection there is nothing for them to do here.
        can(if (isConnected) Skills(keys.keys + setOf(Key.VOLUME_UP, Key.VOLUME_DOWN, Key.MUTE), volume = true) else Skills())
        val outs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.isBluetooth && it.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
        val out = outs.firstOrNull { it.productName?.toString() == beacon?.name } ?: outs.singleOrNull()
        val rate = out?.sampleRates?.filter { it > 0 }?.maxOrNull()
        now {
            if (!isConnected) Doing(on = false) else it.copy(
                on = true, volume = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100.0 / most).roundToInt(), muted = audio.isStreamMute(AudioManager.STREAM_MUSIC), playing = audio.isMusicActive,
                source = if (out == null && outs.isEmpty()) "Connected for calls only" else if (out == null) "Sound goes to ${outs[0].productName}" else "Whatever this phone plays",
                facts = listOfNotNull(beacon?.battery?.let { level -> "Battery" to "$level %" }, beacon?.links?.takeIf { links -> links.isNotEmpty() }?.let { links -> "Connected for" to links.joinToString(", ") }, rate?.let { "Sample rate" to "%.1f kHz".format(rate / 1000.0) }, "Steps of volume" to "$most"),
            )
        }
    }

    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        when (key) {
            Key.VOLUME_UP -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
            Key.VOLUME_DOWN -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
            Key.MUTE -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0)
            else -> (keys[key] ?: throw CannotDo()).let { code ->
                Journal.sent(gadget.address, "Android", "Media key ${KeyEvent.keyCodeToString(code)}, for the app that plays")
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                Thread.sleep(250)
            }
        }
        refresh()
    }

    override fun turn(dial: Dial, value: Int) {
        if (dial != Dial.VOLUME) throw CannotDo()
        Journal.sent(gadget.address, "Android", "Volume of music to ${(value * most / 100.0).roundToInt()} of $most")
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (value * most / 100.0).roundToInt(), 0)
        refresh()
    }

    private companion object {
        val keys = mapOf(Key.PLAY_PAUSE to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, Key.NEXT to KeyEvent.KEYCODE_MEDIA_NEXT, Key.PREVIOUS to KeyEvent.KEYCODE_MEDIA_PREVIOUS, Key.STOP to KeyEvent.KEYCODE_MEDIA_STOP, Key.FORWARD to KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, Key.REWIND to KeyEvent.KEYCODE_MEDIA_REWIND)
    }
}
