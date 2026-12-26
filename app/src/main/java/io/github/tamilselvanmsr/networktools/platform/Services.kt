package io.github.tamilselvanmsr.networktools.platform

import android.app.Application
import android.content.Context
import android.net.wifi.WifiManager
import android.os.StrictMode
import androidx.core.content.edit
import io.github.tamilselvanmsr.networktools.BuildConfig
import io.github.tamilselvanmsr.networktools.core.lan.DeviceBook
import io.github.tamilselvanmsr.networktools.core.lan.ModelDatabase
import io.github.tamilselvanmsr.networktools.core.net.OuiDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Everything the screens share. Created once with the process. */
class Services(private val context: Context) {
    val network = NetworkMonitor(context)
    val cells = CellSource(context)
    val wifi = WifiSource(context, ::vendors)
    val store = Store(context)

    private val lock = Mutex()
    private var database: OuiDatabase? = null

    /** Parsing the vendor list takes a moment, so it happens in the background on first use. */
    suspend fun vendors(): OuiDatabase = lock.withLock {
        database ?: withContext(Dispatchers.IO) { runCatching { context.assets.open("oui.dat").use(OuiDatabase::load) }.getOrDefault(OuiDatabase.Empty) }.also { database = it }
    }

    private var modelList: ModelDatabase? = null

    /** Which phone a model code stands for. */
    suspend fun models(): ModelDatabase = lock.withLock {
        modelList ?: withContext(Dispatchers.IO) { runCatching { ModelDatabase(context.assets.open("models.dat").use { it.readBytes() }) }.getOrDefault(ModelDatabase.Empty) }.also { modelList = it }
    }

    /** Wi-Fi chips drop multicast to save power unless someone asks for it; discovery depends on multicast. */
    suspend fun <T> withMulticast(block: suspend () -> T): T {
        val lock = context.applicationContext.getSystemService(WifiManager::class.java)?.createMulticastLock("network-tools")
        runCatching { lock?.acquire() }
        try {
            return block()
        } finally {
            runCatching { lock?.release() }
        }
    }
}

data class SpeedRecord(val time: Long, val downloadBps: Double, val uploadBps: Double, val latencyMs: Double, val network: String)

/** Small things worth remembering between launches. Nothing here leaves the phone. */
class Store(context: Context) {
    private val preferences = context.getSharedPreferences("network-tools", Context.MODE_PRIVATE)

    fun recents(tool: String): List<String> = preferences.getString("recent.$tool", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    fun remember(tool: String, value: String) {
        val clean = value.trim()
        if (clean.isEmpty()) return
        preferences.edit { putString("recent.$tool", (listOf(clean) + recents(tool).filterNot { it.equals(clean, ignoreCase = true) }).take(8).joinToString("\n")) }
    }

    fun flag(name: String, default: Boolean): Boolean = preferences.getBoolean("flag.$name", default)

    fun setFlag(name: String, value: Boolean) = preferences.edit { putBoolean("flag.$name", value) }

    /** The devices seen on a network, so that newcomers stand out and absent ones stay listed. */
    fun book(place: String): DeviceBook = preferences.getString("book.$place", null)?.let(DeviceBook::parse) ?: DeviceBook()

    fun setBook(place: String, book: DeviceBook) = preferences.edit { putString("book.$place", book.toJson()) }

    fun forget(place: String) = preferences.edit { remove("book.$place") }

    fun speedHistory(): List<SpeedRecord> = runCatching {
        val array = JSONArray(preferences.getString("speed.history", "[]"))
        (0 until array.length()).map { array.getJSONObject(it) }.map { SpeedRecord(it.getLong("t"), it.getDouble("d"), it.getDouble("u"), it.getDouble("l"), it.optString("n")) }
    }.getOrDefault(emptyList())

    fun addSpeed(record: SpeedRecord) {
        val array = JSONArray()
        for (item in (listOf(record) + speedHistory()).take(50)) {
            array.put(JSONObject().put("t", item.time).put("d", item.downloadBps).put("u", item.uploadBps).put("l", item.latencyMs).put("n", item.network))
        }
        preferences.edit { putString("speed.history", array.toString()) }
    }

    fun clearSpeed() = preferences.edit { remove("speed.history") }
}

class NetworkToolsApp : Application() {
    val services: Services by lazy { Services(this) }

    override fun onCreate() {
        super.onCreate()
        // On top of Android's own rule, which refuses network calls on the main thread.
        if (BuildConfig.DEBUG) StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder(StrictMode.getThreadPolicy()).detectDiskReads().detectDiskWrites().detectCustomSlowCalls().penaltyLog().build())
    }
}
