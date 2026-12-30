package io.github.tamilselvanmsr.networktools.platform

import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.StrictMode
import androidx.core.content.edit
import io.github.tamilselvanmsr.networktools.BuildConfig
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.lan.DeviceBook
import io.github.tamilselvanmsr.networktools.core.lan.ModelDatabase
import io.github.tamilselvanmsr.networktools.core.net.OuiDatabase
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Everything the screens share. Created once with the process. */
class Services(private val context: Context, val problems: ProblemBook) {
    val store = Store(context)
    val apps = Apps(context)
    val usage = UsageSource(context, apps)
    val unlocker = Unlocker(context, store)
    val captures = Captures(context)
    val network = NetworkMonitor(context, store)
    val cells = CellSource(context)
    val wifi = WifiSource(context, ::vendors)
    val networks = WifiMemory(context, store, network)
    val remotes = RemoteHub(context, store)
    val haptics = Haptics(context, store)
    val controls = ControlHub(context, store, network, haptics)
    val nearby = NearbyWatch(context, this)
    val names = NameShelf(context, store)
    val home = HomeWatch(context, this)
    val scenes = SceneHub(context, this)
    val widgets = Widgets(context, this)
    val guard = Guard(context, store, unlocker, ThreatLists(context, store))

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

    fun text(name: String, default: String = ""): String = preferences.getString("text.$name", null) ?: default

    fun setText(name: String, value: String) = preferences.edit { putString("text.$name", value) }

    fun lines(name: String): List<String> = text("lines.$name").split('\n').filter { it.isNotBlank() }

    fun setLines(name: String, lines: List<String>) = setText("lines.$name", lines.joinToString("\n"))

    /** Networks to scan that somebody has typed in, with the names they gave them. */
    fun networks(): List<Pair<Subnet, String>> = lines("networks").mapNotNull { line -> Subnet.parse(line.substringBefore(' '))?.let { it to line.substringAfter(' ', "") } }

    fun setNetworks(networks: List<Pair<Subnet, String>>) = setLines("networks", networks.map { (subnet, name) -> "$subnet ${name.replace('\n', ' ')}".trim() })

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
    val problems: ProblemBook by lazy { ProblemBook(this) }
    val services: Services by lazy { Services(this, problems) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + Problems.handler)

    override fun onCreate() {
        super.onCreate()
        // Before anything else can go wrong.
        problems.watch()
        val networks = services.networks
        scope.launch { networks.follow() }
        scope.launch { services.widgets.keep() }
        scope.launch { services.scenes.keep() }
        scope.launch { services.controls.keep() }
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var count = 0

            override fun onActivityStarted(activity: Activity) {
                services.controls.isSeen.value = ++count > 0
            }

            override fun onActivityStopped(activity: Activity) {
                services.controls.isSeen.value = --count > 0
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        scope.launch {
            services.names.load()
            services.names.keepFresh(services.controls.shelf)
        }
        // On top of Android's own rule, which refuses network calls on the main thread.
        if (BuildConfig.DEBUG) StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder(StrictMode.getThreadPolicy()).detectDiskReads().detectDiskWrites().detectCustomSlowCalls().penaltyLog().build())
    }
}
