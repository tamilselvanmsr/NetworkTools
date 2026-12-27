package io.github.tamilselvanmsr.networktools.platform

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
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
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.KeyboardPort
import io.github.tamilselvanmsr.networktools.core.control.Line
import io.github.tamilselvanmsr.networktools.core.control.NotAllowed
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.Touch
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** What stands in the way of using Bluetooth. */
enum class BluetoothState { READY, OFF, NOT_ALLOWED, NONE }

/** The phone's Bluetooth: who is around, connections to small devices, and the phone in the part of a keyboard. The callers see to the permission. */
@SuppressLint("MissingPermission")
class Bluetooth(private val context: Context) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val found = MutableStateFlow<List<Beacon>>(emptyList())

    /** The nearest first. */
    val beacons: StateFlow<List<Beacon>> = found
    private val seen = ConcurrentHashMap<String, Beacon>()

    private fun has(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    val state: BluetoothState
        get() = when {
            adapter == null -> BluetoothState.NONE
            permissions.any { !has(it) } -> BluetoothState.NOT_ALLOWED
            !adapter.isEnabled -> BluetoothState.OFF
            else -> BluetoothState.READY
        }

    /** Devices that the phone is paired with, among them those that it plays its sound through. */
    suspend fun paired(): List<Beacon> = withContext(Dispatchers.IO) {
        if (state != BluetoothState.READY) return@withContext emptyList()
        val playing = players().map { it.address }.toSet()
        runCatching { adapter!!.bondedDevices.orEmpty().map { classic(it, null, it.address in playing) } }.getOrDefault(emptyList())
    }

    private fun classic(device: BluetoothDevice, signal: Int?, isConnected: Boolean): Beacon {
        val old = seen[device.address]
        val name = runCatching { (if (Build.VERSION.SDK_INT >= 30) device.alias else null) ?: device.name }.getOrNull().orEmpty().ifEmpty { old?.name.orEmpty() }
        val kind = device.bluetoothClass?.let { Beacons.kindOf(it.deviceClass or it.majorDeviceClass) } ?: GadgetKind.OTHER
        val isPhone = device.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.PHONE
        return Beacon(
            device.address, name, old?.maker.orEmpty().ifEmpty { if (isPhone) "Phone" else "" }, if (kind == GadgetKind.OTHER) old?.kind ?: kind else kind, signal, old?.canConnect ?: false, old?.obeys ?: false, device.bondState == BluetoothDevice.BOND_BONDED, isConnected,
            old?.readings.orEmpty(), old?.hint.orEmpty(), old?.details.orEmpty(), SystemClock.elapsedRealtime(),
        )
    }

    /** Whatever takes the phone's sound over Bluetooth right now. */
    private suspend fun players(): List<BluetoothDevice> = (profile(BluetoothProfile.A2DP) as? BluetoothA2dp)?.let { proxy ->
        runCatching { proxy.connectedDevices }.getOrNull().orEmpty().also { adapter?.closeProfileProxy(BluetoothProfile.A2DP, proxy) }
    }.orEmpty()

    private suspend fun profile(kind: Int): BluetoothProfile? = withTimeoutOrNull(3000) {
        suspendCancellableCoroutine { waiting ->
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    if (waiting.isActive) waiting.resume(proxy)
                }

                override fun onServiceDisconnected(profile: Int) = Unit
            }
            if (runCatching { adapter?.getProfileProxy(context, listener, kind) }.getOrNull() != true && waiting.isActive) waiting.resume(null)
        }
    }

    /** Listens for everything around, new and old kinds of Bluetooth at once. */
    suspend fun scan(durationMs: Long) = withContext(Dispatchers.IO) {
        if (state != BluetoothState.READY) return@withContext
        seen.clear()
        val scanner = adapter?.bluetoothLeScanner
        val listener = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = keep(result)
            override fun onBatchScanResults(results: List<ScanResult>) = results.forEach(::keep)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != BluetoothDevice.ACTION_FOUND) return
                val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
                seen[device.address] = classic(device, intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, -100).toInt(), isConnected = false)
            }
        }
        paired().forEach { seen.putIfAbsent(it.address, it) }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(BluetoothDevice.ACTION_FOUND), ContextCompat.RECEIVER_EXPORTED)
        try {
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).apply { if (adapter?.isLeExtendedAdvertisingSupported == true) setLegacy(false).setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED) }.build()
            runCatching { scanner?.startScan(null, settings, listener) }
            runCatching { adapter?.startDiscovery() }
            val end = SystemClock.elapsedRealtime() + durationMs
            while (SystemClock.elapsedRealtime() < end) {
                delay(700)
                show()
            }
        } finally {
            runCatching { scanner?.stopScan(listener) }
            runCatching { adapter?.cancelDiscovery() }
            runCatching { context.unregisterReceiver(receiver) }
            show()
        }
    }

    private fun show() {
        found.value = seen.values.sortedWith(compareByDescending<Beacon> { it.isConnected }.thenByDescending { it.signal?.div(6) ?: -100 }.thenBy { it.title.lowercase() })
    }

    private fun keep(result: ScanResult) {
        val device = result.device
        val old = seen[device.address]
        val name = result.scanRecord?.deviceName ?: runCatching { device.name }.getOrNull() ?: old?.name.orEmpty()
        val fresh = Beacons.read(device.address, name, result.scanRecord?.bytes?.let(Advert::parse) ?: Advert.Empty, result.rssi, result.isConnectable, SystemClock.elapsedRealtime())
        // One message does not hold everything, and some send several in turns.
        seen[device.address] = if (old == null) fresh.copy(isPaired = device.bondState == BluetoothDevice.BOND_BONDED) else fresh.copy(
            maker = fresh.maker.ifEmpty { old.maker }, kind = if (fresh.kind == GadgetKind.OTHER) old.kind else fresh.kind, readings = fresh.readings.ifEmpty { old.readings }, hint = fresh.hint.ifEmpty { old.hint },
            canConnect = fresh.canConnect || old.canConnect, obeys = fresh.obeys || old.obeys, details = old.details + fresh.details, isPaired = old.isPaired, isConnected = old.isConnected,
        )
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

    init {
        var tries = 0
        while (true) {
            answers.clear()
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
    }

    private fun await(step: String, timeoutMs: Long): Answer {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (true) {
            val answer = answers.poll((end - System.nanoTime()).coerceAtLeast(0), TimeUnit.NANOSECONDS) ?: throw IOException("The device does not answer")
            if (answer.step == "gone") throw IOException("The connection has ended")
            if (answer.step != step) continue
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

    override fun read(value: GattValue): ByteArray = known.getValue(value).let { item -> ask("read") { gatt!!.readCharacteristic(item) }.bytes }

    @Suppress("DEPRECATION")
    override fun write(value: GattValue, bytes: ByteArray) {
        val item = known.getValue(value)
        val kind = if (value.canWriteBlind) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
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
        listeners[item.uuid] = onChange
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
    }

    override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
        if (state == BluetoothProfile.STATE_CONNECTED) listener.value = device else if (state == BluetoothProfile.STATE_DISCONNECTED && listener.value?.address == device.address) listener.value = null
    }

    /** Computers ask for this while they start. */
    override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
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
        if (!proxy.sendReport(device, id, report)) throw IOException("The Bluetooth connection has ended")
    }

    fun end() {
        runCatching { listener.value?.let { proxy.disconnect(it) } }
        runCatching { proxy.unregisterApp() }
        isRegistered = false
        executor.shutdown()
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

/** The speaker or headphones that play the phone's own sound. */
class SoundLine(gadget: Gadget, context: Context) : Line(gadget, NetBinder.Default) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val most = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

    override fun open(host: Host) {
        can(Skills(keys.keys + setOf(Key.VOLUME_UP, Key.VOLUME_DOWN, Key.MUTE), volume = true))
        refresh()
    }

    override fun refresh() {
        val out = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER }
        val rates = out?.sampleRates?.filter { it > 0 }?.maxOrNull()
        now {
            it.copy(
                on = out != null, volume = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100.0 / most).roundToInt(), muted = audio.isStreamMute(AudioManager.STREAM_MUSIC), playing = audio.isMusicActive,
                source = "Whatever this phone plays", facts = listOfNotNull("Steps of volume" to "$most", rates?.let { rate -> "Sample rate" to "%.1f kHz".format(rate / 1000.0) }),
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
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                Thread.sleep(250)
            }
        }
        refresh()
    }

    override fun turn(dial: Dial, value: Int) {
        if (dial != Dial.VOLUME) throw CannotDo()
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (value * most / 100.0).roundToInt(), 0)
        refresh()
    }

    private companion object {
        val keys = mapOf(Key.PLAY_PAUSE to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, Key.NEXT to KeyEvent.KEYCODE_MEDIA_NEXT, Key.PREVIOUS to KeyEvent.KEYCODE_MEDIA_PREVIOUS, Key.STOP to KeyEvent.KEYCODE_MEDIA_STOP, Key.FORWARD to KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, Key.REWIND to KeyEvent.KEYCODE_MEDIA_REWIND)
    }
}
