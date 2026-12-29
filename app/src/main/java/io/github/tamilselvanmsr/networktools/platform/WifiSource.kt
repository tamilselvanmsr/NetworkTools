package io.github.tamilselvanmsr.networktools.platform

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.net.OuiDatabase
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconDetails
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconElement
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconParser
import io.github.tamilselvanmsr.networktools.core.wifi.WifiNetwork
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Everything an access point has announced. Empty before Android 11. */
internal fun elementsOf(result: ScanResult): List<BeaconElement> = if (Build.VERSION.SDK_INT < 30) emptyList() else result.informationElements.orEmpty().filterNotNull().map { element ->
    val buffer = element.bytes
    BeaconElement(element.id, element.idExt, ByteArray(buffer.remaining()).also { buffer.duplicate().get(it) })
}

data class WifiSnapshot(val networks: List<WifiNetwork>, val throttled: Boolean, val scans: Int, val refused: Int)

class WifiSource(private val context: Context, private val vendors: suspend () -> OuiDatabase) {
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)

    /** Outlives a scan, so that the signal's history goes on from one page to the next. */
    private val seen = LinkedHashMap<String, WifiNetwork>()
    private val seenAt = HashMap<String, Long>()

    val enabled: Boolean get() = wifi?.isWifiEnabled == true

    val locationOn: Boolean
        get() = context.getSystemService(LocationManager::class.java)?.let { Build.VERSION.SDK_INT < 28 || it.isLocationEnabled } ?: false

    /** Android normally allows four scans every two minutes; a developer option lifts that. */
    private val throttled: Boolean get() = Build.VERSION.SDK_INT >= 28 && !(Build.VERSION.SDK_INT >= 30 && !wifi.isScanThrottleEnabled)

    /**
     * Keeps scanning until collection stops. Aggressive mode asks for a new scan as often as Android allows and
     * remembers networks for longer, which brings up weak and distant ones that single scans miss. Where Android sets no limit, one scan
     * follows right after the other.
     */
    @SuppressLint("MissingPermission")
    fun scan(aggressive: Boolean): Flow<WifiSnapshot> = callbackFlow {
        val database = vendors()
        var scans = 0
        var refused = 0

        fun publish() {
            val now = SystemClock.elapsedRealtime()
            val connected = wifi.connectionInfoCompat()
            val results = runCatching { wifi.scanResults }.getOrNull().orEmpty()
            for (result in results) {
                val network = attempt { convert(result, database, connected, now) } ?: continue
                val previous = seen[network.bssid]
                val fresh = previous == null || seenAt[network.bssid] != result.timestamp
                seenAt[network.bssid] = result.timestamp
                seen[network.bssid] = network.copy(history = if (fresh) (previous?.history.orEmpty() + network.rssi).takeLast(40) else previous!!.history)
            }
            val keepMs = if (aggressive) 180_000L else 45_000L
            val current = seen.values.map { it.copy(ageMs = now - (seenAt[it.bssid] ?: 0) / 1000) }
            seen.keys.removeAll(current.filter { it.ageMs > keepMs }.map { it.bssid }.toSet())
            trySend(WifiSnapshot(current.filter { it.ageMs <= keepMs }.sortedByDescending { it.rssi }, throttled, scans, refused))
        }

        val finished = Channel<Unit>(Channel.CONFLATED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                scans++
                finished.trySend(Unit)
                publish()
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), ContextCompat.RECEIVER_EXPORTED)
        launch {
            while (true) {
                publish()
                finished.tryReceive()
                @Suppress("DEPRECATION")
                val hasBegun = runCatching { wifi.startScan() }.getOrDefault(false)
                if (!hasBegun) refused++
                if (aggressive && hasBegun && !throttled) {
                    withTimeoutOrNull(8_000) { finished.receive() }
                    delay(300)
                } else delay(if (throttled) (if (aggressive) 10_000 else 30_000) else if (aggressive) 3_500 else 10_000)
            }
        }
        awaitClose { runCatching { context.unregisterReceiver(receiver) } }
    }.conflate()

    @Suppress("DEPRECATION")
    private fun WifiManager.connectionInfoCompat(): String = runCatching { connectionInfo?.bssid }.getOrNull().orEmpty().uppercase()

    @Suppress("DEPRECATION")
    private fun convert(result: ScanResult, database: OuiDatabase, connected: String, now: Long): WifiNetwork {
        val bssid = result.BSSID.orEmpty().uppercase()
        val width = when (result.channelWidth) {
            ScanResult.CHANNEL_WIDTH_40MHZ -> 40
            ScanResult.CHANNEL_WIDTH_80MHZ -> 80
            ScanResult.CHANNEL_WIDTH_160MHZ, ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
            ScanResult.CHANNEL_WIDTH_320MHZ -> 320
            else -> 20
        }
        val elements = elementsOf(result)
        val details = if (Build.VERSION.SDK_INT >= 30) BeaconParser.parse(elements) else BeaconDetails(wpsEnabled = result.capabilities.contains("WPS"))
        val center = if (width > 20 && result.centerFreq0 > 0) (if (result.channelWidth == ScanResult.CHANNEL_WIDTH_160MHZ && result.centerFreq1 > 0) result.centerFreq1 else result.centerFreq0) else result.frequency
        return WifiNetwork(
            ssid = result.SSID.orEmpty(),
            bssid = bssid,
            rssi = result.level,
            frequency = result.frequency,
            widthMhz = width,
            centerFrequency = center,
            capabilities = result.capabilities.orEmpty(),
            generation = if (Build.VERSION.SDK_INT >= 30) wifiGeneration(result.wifiStandard) else "",
            vendor = database.lookup(bssid),
            details = details,
            connected = bssid.isNotEmpty() && bssid == connected,
            ageMs = now - result.timestamp / 1000,
            elements = elements,
        )
    }
}
