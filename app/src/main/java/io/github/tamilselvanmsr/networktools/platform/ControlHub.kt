package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.os.Build
import io.github.tamilselvanmsr.networktools.core.control.AirLine
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.Beam
import io.github.tamilselvanmsr.networktools.core.control.BroadlinkLine
import io.github.tamilselvanmsr.networktools.core.control.CannotDo
import io.github.tamilselvanmsr.networktools.core.control.Doing
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.Host
import io.github.tamilselvanmsr.networktools.core.control.HubBeam
import io.github.tamilselvanmsr.networktools.core.control.IrFile
import io.github.tamilselvanmsr.networktools.core.control.IrLibrary
import io.github.tamilselvanmsr.networktools.core.control.IrLine
import io.github.tamilselvanmsr.networktools.core.control.IrOnline
import io.github.tamilselvanmsr.networktools.core.control.IrRemote
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.KeyboardLine
import io.github.tamilselvanmsr.networktools.core.control.Line
import io.github.tamilselvanmsr.networktools.core.control.NotAllowed
import io.github.tamilselvanmsr.networktools.core.control.SavedRemote
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.Touch
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.isNear
import io.github.tamilselvanmsr.networktools.core.control.line
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.WakeOnLan
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** The devices and remote controls that belong to the person. What was agreed with them, such as passwords, is encrypted. */
class ControlBook(context: Context, private val store: Store) {
    private val vault = Vault("controls")
    private val lock = Mutex()
    private val folder = File(context.filesDir, "remotes")
    private val saved = MutableStateFlow<List<Appliance>?>(null)

    /** Null until they have been read. */
    val all: StateFlow<List<Appliance>?> = saved

    /** Devices that somebody looks at, but that are not saved. */
    private val passing = ConcurrentHashMap<String, Appliance>()
    private val secrets = ConcurrentHashMap<String, MutableMap<String, String>>()

    suspend fun load(): List<Appliance> = lock.withLock { read() }

    private suspend fun read(): List<Appliance> = saved.value ?: withContext(Dispatchers.IO) {
        val array = runCatching { JSONArray(store.text(NAME, "[]")) }.getOrDefault(JSONArray())
        (0..<array.length()).mapNotNull { index -> array.optJSONObject(index)?.let(Appliance::fromJson) }
    }.also { saved.value = it }

    private suspend fun change(edit: (List<Appliance>) -> List<Appliance>) = lock.withLock {
        val before = read()
        val next = edit(before)
        if (next == before) return@withLock
        withContext(Dispatchers.IO) { store.setText(NAME, JSONArray(next.map { it.toJson() }).toString()) }
        saved.value = next
    }

    suspend fun find(id: String): Appliance? = load().firstOrNull { it.id == id } ?: passing[id]
    fun isSaved(id: String): Boolean = saved.value.orEmpty().any { it.id == id }

    /** Remembers it until the app is closed, or for good once it has worked. */
    fun keepForNow(appliance: Appliance) {
        passing[appliance.id] = appliance
    }

    suspend fun save(appliance: Appliance) = change { all -> if (all.any { it.id == appliance.id }) all.map { if (it.id == appliance.id) appliance else it } else all + appliance }

    suspend fun update(id: String, edit: (Appliance) -> Appliance) {
        passing[id]?.let { passing[id] = edit(it) }
        change { all -> all.map { if (it.id == id) edit(it) else it } }
    }

    /** Devices that have turned up again may have moved, or may offer more now. */
    suspend fun meet(seen: List<Appliance>) = change { all -> all.map { known -> seen.firstOrNull(known::meets)?.let(known::updated) ?: known } }

    suspend fun forget(appliance: Appliance) {
        passing.remove(appliance.id)
        change { all -> all.filterNot { it.id == appliance.id } }
        withContext(Dispatchers.IO) {
            for (way in appliance.ways) {
                secrets.remove(way.key)
                store.setText("$SECRET${way.key}", "")
                if (way.way == Way.INFRARED) file(way.key.removePrefix("ir:")).delete()
            }
        }
    }

    private fun secretsOf(key: String): MutableMap<String, String> = secrets.getOrPut(key) {
        val text = store.text("$SECRET$key").takeIf { it.isNotEmpty() }?.let(vault::reveal)
        val json = runCatching { JSONObject(text ?: "{}") }.getOrDefault(JSONObject())
        ConcurrentHashMap(json.keys().asSequence().associateWith { json.optString(it) })
    }

    fun secret(key: String, name: String): String? = secretsOf(key)[name]

    fun setSecret(key: String, name: String, value: String?) {
        val all = secretsOf(key)
        if (value == null) all.remove(name) else all[name] = value
        store.setText("$SECRET$key", vault.hide(JSONObject(all.toMap()).toString()))
    }

    private fun file(id: String) = File(folder, "${id.filter { it.isLetterOrDigit() || it == '-' }}.json")

    fun remote(id: String): SavedRemote? = runCatching { SavedRemote.fromJson(JSONObject(file(id).readText())) }.getOrNull()

    /** Recorded codes are long, so each remote has a file of its own. */
    fun setRemote(remote: SavedRemote) {
        folder.mkdirs()
        file(remote.id).writeText(remote.toJson().toString())
    }

    /** Adds a remote control. @param to the device that it is for, or "" to make it a device of its own @return where to find it */
    suspend fun add(remote: IrRemote, hub: String = "", to: String = "", edit: (SavedRemote) -> SavedRemote = { it }): String {
        val saved = edit(SavedRemote(UUID.randomUUID().toString().take(8), remote))
        withContext(Dispatchers.IO) { setRemote(saved) }
        val gadget = saved.toGadget(hub)
        val owner = if (to.isEmpty()) null else find(to)
        val whole = owner?.copy(ways = (owner.ways.filterNot { it.way == Way.INFRARED } + gadget).sortedBy { it.way }) ?: Appliance(gadget.key, listOf(gadget))
        save(whole)
        return whole.id
    }

    private companion object {
        const val NAME = "appliances"
        const val SECRET = "control."
    }
}

/** Something that a device wants to know from the person. */
class Ask(val title: String, val text: String, /** Of a code. 0 when a name and a password are wanted. */ val length: Int, val isHex: Boolean) {
    private val answer = CompletableFuture<List<String>?>()

    /** Null gives up. */
    fun answer(values: List<String>?) {
        answer.complete(values)
    }

    internal fun await(): List<String>? = answer.get()
}

/** For work that nobody has to be asked about. */
object Quiet : Host {
    override fun hint(text: String) = Unit
    override fun code(title: String, text: String, length: Int, isHex: Boolean): String? = null
    override fun login(title: String, text: String): Pair<String, String>? = null
    override fun get(name: String): String? = null
    override fun set(name: String, value: String?) = Unit
}

sealed interface ControlState {
    data object Connecting : ControlState
    data object Ready : ControlState
    data class Failed(val message: String) : ControlState
}

/**
 * The work with one device. Everything that the page wants goes in line here, so the page never waits. What a slider says
 * overtakes what it said before.
 */
class Control(val gadget: Gadget, private val book: ControlBook, private val scope: CoroutineScope, private val wake: () -> Boolean, private val make: () -> Line, private val onEnd: (Control) -> Unit) {
    val state = MutableStateFlow<ControlState>(ControlState.Connecting)
    val ask = MutableStateFlow<Ask?>(null)
    val hint = MutableStateFlow("")

    /** Why the last command did not work, for a moment. */
    val problem = MutableStateFlow<String?>(null)
    val skills = MutableStateFlow(Skills())
    val doing = MutableStateFlow(Doing())

    /** The line itself, for what only one kind of device has. Commands go through [run]. */
    @Volatile
    var line: Line? = null
        private set

    private class Order(val slot: String?, val made: Long, val act: (Line) -> Unit)

    private val orders = Channel<Order>(Channel.UNLIMITED)
    private val latest = ConcurrentHashMap<String, Order>()
    private var users = 0
    private var pages = 0
    private var job: Job? = null
    private var ending: Job? = null

    /** Nobody is looking at the device's own page, so nobody can answer questions. */
    @Volatile
    private var isQuiet = true

    @Volatile
    private var held: Key? = null

    @Synchronized
    fun begin(quiet: Boolean) {
        users++
        ending?.cancel()
        ending = null
        if (!quiet) pages++
        isQuiet = pages == 0
        if (job?.isActive != true) job = scope.launch(Dispatchers.IO) { work() } else if (!quiet && state.value is ControlState.Failed) retry()
    }

    /** The connection stays for a moment: people come back, and buttons on the list are pressed twice. */
    @Synchronized
    fun end(quiet: Boolean) {
        if (!quiet && --pages <= 0) {
            pages = 0
            isQuiet = true
            release()
            ask.value?.answer(null)
        }
        if (--users > 0) return
        users = 0
        ending = scope.launch {
            delay(LINGER)
            stop()
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        // Whoever waits for the device wakes up when the connection closes.
        line?.let { old -> scope.launch(Dispatchers.IO) { runCatching { old.close() } } }
        line = null
        onEnd(this)
    }

    fun retry() {
        state.value = ControlState.Connecting
        orders.trySend(Order(null, now()) { })
    }

    private fun now() = System.nanoTime() / 1_000_000

    private suspend fun work() {
        try {
            connect()
            var silent = 0
            while (scope.isActive) {
                val order = withTimeoutOrNull(if (state.value is ControlState.Failed) 12_000 else REFRESH) { orders.receive() }
                val next = if (order?.slot == null) order else latest.remove(order.slot)
                val line = line
                when {
                    next == null && order != null -> Unit
                    line == null || state.value !is ControlState.Ready || !line.isAlive -> if (connect() && next != null) follow(next)
                    next != null -> follow(next)
                    else -> try {
                        line.refresh()
                        silent = 0
                    } catch (_: CannotDo) {
                    } catch (error: IOException) {
                        // One lost answer is no reason to worry anybody.
                        if (++silent >= 2) state.value = ControlState.Failed(error.friendly())
                    }
                }
            }
        } finally {
            line?.close()
        }
    }

    private suspend fun connect(): Boolean {
        line?.let { runCatching { it.close() } }
        state.value = ControlState.Connecting
        val fresh = try {
            make()
        } catch (error: Exception) {
            state.value = ControlState.Failed(error.friendly())
            return false
        }
        line = fresh
        val watching = scope.launch {
            launch { fresh.skills.collect { skills.value = it } }
            launch { fresh.state.collect { doing.value = it } }
        }
        watchers?.cancel()
        watchers = watching
        try {
            fresh.open(host)
            // Tells the list of devices that it can be used without anybody's help from now on.
            if (book.secret(gadget.key, SETTLED) == null) book.setSecret(gadget.key, SETTLED, "yes")
            state.value = ControlState.Ready
            return true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            state.value = ControlState.Failed(error.friendly())
            return false
        } finally {
            hint.value = ""
            ask.value = null
        }
    }

    private var watchers: Job? = null

    private suspend fun follow(order: Order) {
        // Nobody wants a button to act long after it was pressed.
        if (now() - order.made > 6000) return
        val line = line ?: return
        try {
            try {
                order.act(line)
            } catch (error: IOException) {
                if (error is CannotDo || error is NotAllowed) throw error
                // The device may have hung up in the meantime.
                if (connect()) order.act(this.line ?: return) else return
            }
            if (order.slot != null) delay(line.pace)
        } catch (error: IOException) {
            problem.value = error.friendly()
        } catch (error: RuntimeException) {
            problem.value = "The device answered with something unexpected."
        }
    }

    /** @param slot commands with the same one replace each other while they wait */
    fun run(slot: String? = null, act: (Line) -> Unit) {
        val order = Order(slot, now(), act)
        if (slot == null || latest.put(slot, order) == null) orders.trySend(order)
    }

    fun press(key: Key) {
        // A sleeping TV hears nothing but its own name.
        if ((key == Key.POWER || key == Key.POWER_ON) && state.value !is ControlState.Ready && wake()) scope.launch {
            hint.value = "Sent a wake-up call. Give it a few seconds."
            delay(4000)
            hint.value = ""
            retry()
        }
        run { it.press(key) }
    }

    /** A finger goes down on a button. [release] has to follow. */
    fun hold(key: Key) {
        held = key
        run { line ->
            line.press(key, if (line.holds) Touch.DOWN else Touch.TAP)
            if (line.holds || !key.repeats) return@run
            var pause = FIRST
            while (held == key) {
                Thread.sleep(20)
                pause -= 20
                if (pause > 0 || held != key) continue
                line.again(key)
                pause = line.pace.coerceIn(60, 160)
            }
        }
    }

    fun release() {
        val key = held ?: return
        held = null
        run { line -> if (line.holds) line.press(key, Touch.UP) }
    }

    private val host = object : Host {
        override fun hint(text: String) {
            this@Control.hint.value = text
        }

        private fun ask(question: Ask): List<String>? {
            if (isQuiet) return null
            this@Control.ask.value = question
            return question.await().also { this@Control.ask.value = null }
        }

        override fun code(title: String, text: String, length: Int, isHex: Boolean): String? = ask(Ask(title, text, length, isHex))?.firstOrNull()
        override fun login(title: String, text: String): Pair<String, String>? = ask(Ask(title, text, 0, false))?.let { it[0] to it[1] }
        override fun get(name: String): String? = book.secret(gadget.key, name)
        override fun set(name: String, value: String?) = book.setSecret(gadget.key, name, value)
    }

    companion object {
        const val SETTLED = "settled"
        private const val LINGER = 25_000L
        private const val REFRESH = 5_000L
        private const val FIRST = 380L
    }
}

/** Everything about controlling other devices. Lives as long as the app. */
class ControlHub(private val context: Context, private val store: Store, private val network: NetworkMonitor) {
    val book = ControlBook(context, store)
    val infrared = Infrared(context)
    val bluetooth = Bluetooth(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val controls = ConcurrentHashMap<String, Control>()

    private val lock = Mutex()
    private var ownLibrary: IrLibrary? = null
    private var index: List<IrOnline.Entry>? = null

    /** The remote controls that come with the app. */
    suspend fun library(): IrLibrary = lock.withLock { ownLibrary ?: withContext(Dispatchers.IO) { runCatching { context.assets.open("remotes.dat").use(IrLibrary::load) }.getOrDefault(IrLibrary.Empty) }.also { ownLibrary = it } }

    /** The list of the big collection on the web, kept for a month. */
    suspend fun online(): List<IrOnline.Entry> = lock.withLock {
        index ?: withContext(Dispatchers.IO) {
            val file = File(context.cacheDir, "remotes-index.txt")
            val paths = if (file.exists() && System.currentTimeMillis() - file.lastModified() < 30L * 24 * 60 * 60 * 1000) file.readLines() else IrOnline.parseIndex(fetch(IrOnline.INDEX, 24 * 1024 * 1024)).map { it.path }.also { file.writeText(it.joinToString("\n")) }
            paths.mapNotNull(IrOnline::entry).sortedWith(compareBy({ it.kind }, { it.brand.lowercase() }, { it.model.lowercase() }))
        }.also { index = it }
    }

    suspend fun download(entry: IrOnline.Entry): IrRemote = withContext(Dispatchers.IO) {
        val file = File(File(context.cacheDir, "remotes").apply { mkdirs() }, "%08x.ir".format(entry.path.hashCode()))
        val text = if (file.exists()) file.readText() else fetch(entry.url, 4 * 1024 * 1024).also { file.writeText(it) }
        IrRemote(entry.brand, entry.model, entry.kind, IrFile.parse(text)).also { if (it.buttons.isEmpty()) throw IOException("This file holds no codes that the app can read") }
    }

    private fun fetch(address: String, most: Int): String {
        val connection = java.net.URL(address).openConnection() as java.net.HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("User-Agent", "NetworkTools")
            if (connection.responseCode != 200) throw IOException(if (connection.responseCode == 403 || connection.responseCode == 429) "GitHub takes no more questions from this address for now. Try again in an hour." else "The collection could not be read (${connection.responseCode})")
            val out = java.io.ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                    if (out.size() > most) throw IOException("The answer is too long")
                }
            }
            return out.toString("UTF-8")
        } finally {
            connection.disconnect()
        }
    }

    /** What sends for an infrared remote. @param hub the key of a hub's gadget, or "" for the phone */
    fun beam(hub: String): Beam {
        if (hub.isEmpty()) return infrared
        val gadget = book.all.value.orEmpty().flatMap { it.ways }.firstOrNull { it.key == hub } ?: throw IOException("The hub that sends for this remote is not among your devices any more")
        return HubBeam(BroadlinkLine(gadget, binder()))
    }

    /** The network that the devices are on. Android would send everything over mobile data when Wi-Fi has no internet. */
    fun binder(): NetBinder = runCatching { network.lanTarget()?.binder }.getOrNull() ?: NetBinder.Default

    private fun own(gadget: Gadget): Line = when (gadget.way) {
        Way.INFRARED -> {
            val id = gadget.key.removePrefix("ir:")
            val remote = book.remote(id) ?: throw IOException("The codes of this remote are gone")
            val beam = beam(gadget.details["hub"].orEmpty())
            remote.scheme?.let { scheme -> AirLine(gadget, scheme, remote.air, beam) { state -> book.setRemote(remote.copy(air = state)) } } ?: IrLine(gadget, remote.remote, beam)
        }
        Way.KEYBOARD -> if (Build.VERSION.SDK_INT >= 28) KeyboardLine(gadget, AndroidKeyboard(bluetooth, gadget.address) { block -> runBlocking { block() } }) else throw CannotDo("This takes Android 9 or newer")
        Way.SOUND -> SoundLine(gadget, context)
        else -> throw CannotDo()
    }

    /** The work with a device, shared by all pages. */
    fun control(gadget: Gadget): Control = controls.compute(gadget.key) { _, old ->
        // The device may have got another address since.
        if (old != null && old.gadget == gadget) old else {
            old?.let { scope.launch { it.stop() } }
            Control(gadget, book, scope, { wake(gadget) }, { gadget.line(binder(), { bluetooth.gatt(it.address) }, ::own) }) { ended -> controls.remove(gadget.key, ended) }
        }
    }!!

    /** For a remote whose codes have changed. The next page that wants it starts anew. */
    fun forgetLine(key: String) {
        controls.remove(key)?.stop()
    }

    /** Whether there is somebody to call. TVs with "wake on LAN" listen for that even while they sleep. */
    private fun wake(gadget: Gadget): Boolean {
        val mac = gadget.details["mac"] ?: return false
        if (gadget.way.isNear) return false
        scope.launch(Dispatchers.IO) {
            val lan = runCatching { network.lanTarget() }.getOrNull()
            for (address in listOfNotNull("255.255.255.255", lan?.target?.subnet?.let { Ip.format(it.broadcast) }, gadget.address)) runCatching { WakeOnLan.send(mac, address, binder = lan?.binder ?: NetBinder.Default) }
        }
        return true
    }
}
