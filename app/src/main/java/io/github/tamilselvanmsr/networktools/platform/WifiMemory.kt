package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.code.QrReader
import io.github.tamilselvanmsr.networktools.core.wifi.ConfigStore
import io.github.tamilselvanmsr.networktools.core.wifi.SavedWifi
import io.github.tamilselvanmsr.networktools.core.wifi.WifiBook
import io.github.tamilselvanmsr.networktools.core.wifi.WifiCode
import io.github.tamilselvanmsr.networktools.core.wifi.WifiLock
import io.github.tamilselvanmsr.networktools.core.wifi.WifiNow
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The Wi-Fi networks that this phone has been on, and the passwords that somebody has given the app. Android shows its own list of saved
 * networks to no app at all, so this one is written along the way.
 */
class WifiMemory(private val context: Context, private val store: Store, private val network: NetworkMonitor) {
    private val vault = Vault("wifi-passwords")
    private val lock = Mutex()
    private val written = MutableStateFlow<WifiBook?>(null)

    /** Null until it has been read. */
    val book: StateFlow<WifiBook?> = written

    /** The name of the network that the phone is on now, or "". */
    val current = MutableStateFlow("")

    suspend fun load(): WifiBook = lock.withLock { opened() }

    private suspend fun opened(): WifiBook = written.value ?: withContext(Dispatchers.IO) { WifiBook.parse(store.text(NAME, "[]")) }.also { written.value = it }

    private suspend fun change(edit: suspend (WifiBook) -> WifiBook) = lock.withLock {
        val before = opened()
        val next = withContext(Dispatchers.IO) { edit(before) }
        if (next === before) return@withLock
        withContext(Dispatchers.IO) { store.setText(NAME, next.toJson()) }
        written.value = next
    }

    /** The connection that last told its name, with that name. */
    private var named = 0L to ""

    /** Writes down which network the phone is on, for as long as the app is running. */
    suspend fun follow() = network.changes().map { all -> all.firstOrNull { it.kind == LinkKind.WIFI }?.let { listOf(it.handle, it.wifi?.ssid, it.wifi?.bssid, it.ipv4, it.validated) } }.distinctUntilChanged().collectLatest { link ->
        if (link == null) current.value = ""
        // A connection changes many times while it comes up.
        delay(1_500)
        while (attempt { look() } == true) delay(120_000)
    }

    /** @return whether the phone is on Wi-Fi */
    suspend fun look(): Boolean {
        val link = withContext(Dispatchers.IO) { network.connections() }.firstOrNull { it.kind == LinkKind.WIFI }
        val wifi = link?.wifi
        if (wifi == null) {
            current.value = ""
            return false
        }
        // While the app is not in front, Android keeps the name to itself. As long as the connection is the same one, so is the name.
        val ssid = wifi.ssid.ifEmpty { named.second.takeIf { named.first == link.handle }.orEmpty() }
        named = link.handle to ssid
        current.value = ssid
        if (ssid.isEmpty()) return true
        val now = WifiNow(
            ssid, wifi.bssid, wifi.rssi, wifi.frequency, maxOf(0, wifi.downMbps), maxOf(0, wifi.upMbps), wifi.maxDownMbps, wifi.generation, wifi.security, link.ipv4, link.prefix, link.ipv6, link.gateway, link.dns, link.dhcpServer, link.searchDomains, link.mac.orEmpty(), link.validated,
        )
        change { book -> book.record(if (now.bssid.isEmpty()) book.find(ssid)?.latest?.let { now.copy(bssid = it.bssid, frequency = it.frequency) } ?: now else now, System.currentTimeMillis()) }
        return true
    }

    suspend fun password(network: SavedWifi): String = if (network.secret.isEmpty()) "" else withContext(Dispatchers.IO) { vault.reveal(network.secret).orEmpty() }

    suspend fun add(code: WifiCode, origin: SavedWifi.Origin) = change { it.add(code, if (code.password.isEmpty()) "" else vault.hide(code.password), origin, System.currentTimeMillis()) }
    suspend fun forget(ssid: String) = change { it.without(ssid) }
    suspend fun forgetPassword(ssid: String) = change { book -> book.find(ssid)?.let { book.with(it.copy(secret = "")) } ?: book }

    /** @return what the QR code in a picture says, or null if there is none */
    suspend fun readPicture(picture: Uri): String? = withContext(Dispatchers.IO) {
        fun open() = try {
            context.contentResolver.openInputStream(picture)
        } catch (_: SecurityException) {
            throw IOException("Android does not let this app see that picture. Choose it with “Read a QR code” instead.")
        } ?: throw IOException("This picture cannot be opened")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) throw IOException("This is no picture")
        // A smaller copy is enough to see a code, and a photo of today's cameras would not fit into the memory.
        for (most in listOf(1400, 700)) {
            var part = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / part > most) part *= 2
            val bitmap = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = part }) } ?: throw IOException("This picture cannot be read")
            val (width, height) = bitmap.width to bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            bitmap.recycle()
            for (index in pixels.indices) pixels[index] = pixels[index].let { (((it shr 16) and 0xFF) * 77 + ((it shr 8) and 0xFF) * 150 + (it and 0xFF) * 29) shr 8 }
            QrReader.read(width, height, pixels)?.let { return@withContext it }
        }
        null
    }

    /** Whether this phone is rooted, which is the only way to Android's own list. */
    val hasRoot: Boolean by lazy { (listOf("/system/bin", "/system/xbin", "/sbin", "/su/bin", "/debug_ramdisk", "/product/bin") + System.getenv("PATH").orEmpty().split(':')).any { folder -> folder.isNotEmpty() && File(folder, "su").exists() } }

    /** Reads Android's own list. The app for root asks the person first. @return how many networks were in it */
    suspend fun readAndroidsList(): Int = withContext(Dispatchers.IO) {
        val process = try {
            ProcessBuilder("su", "-c", ConfigStore.places.joinToString("; ") { "cat $it 2>/dev/null" }).redirectErrorStream(false).start()
        } catch (_: IOException) {
            throw IOException("This phone is not rooted, or root was refused")
        }
        val text = try {
            process.outputStream.close()
            process.inputStream.bufferedReader().readText()
        } finally {
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroy()
        }
        val found = ConfigStore.parse(text)
        if (found.isEmpty()) throw IOException("Root gave out nothing. It may have been refused, or this version of Android keeps the list elsewhere.")
        val now = System.currentTimeMillis()
        change { book -> found.fold(book) { all, code -> all.add(code, if (code.password.isEmpty()) "" else vault.hide(code.password), SavedWifi.Origin.ANDROID, now) } }
        found.size
    }

    companion object {
        private const val NAME = "wifi.book"

        /** Lets Android save a network in its own list, after asking the person. */
        @RequiresApi(30)
        fun saveIntent(code: WifiCode): Intent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(
            Settings.EXTRA_WIFI_NETWORK_LIST,
            arrayListOf(
                WifiNetworkSuggestion.Builder().setSsid(code.ssid).setIsHiddenSsid(code.isHidden).apply {
                    when (code.lock) {
                        WifiLock.SAE -> setWpa3Passphrase(code.password)
                        WifiLock.OWE -> setIsEnhancedOpen(true)
                        WifiLock.OPEN -> Unit
                        else -> setWpa2Passphrase(code.password)
                    }
                }.build(),
            ),
        )

        /** Whether Android takes such a network from an app. */
        fun canSave(code: WifiCode): Boolean = Build.VERSION.SDK_INT >= 30 && when (code.lock) {
            WifiLock.OPEN, WifiLock.OWE -> true
            WifiLock.WPA, WifiLock.SAE, WifiLock.UNKNOWN -> code.password.length in 8..63
            WifiLock.WEP, WifiLock.ENTERPRISE -> false
        }
    }
}
