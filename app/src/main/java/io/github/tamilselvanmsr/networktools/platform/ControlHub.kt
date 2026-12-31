package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.os.Build
import android.os.SystemClock
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.control.AirLine
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.Beam
import io.github.tamilselvanmsr.networktools.core.control.BroadlinkLine
import io.github.tamilselvanmsr.networktools.core.control.Buzz
import io.github.tamilselvanmsr.networktools.core.control.CannotDo
import io.github.tamilselvanmsr.networktools.core.control.Choice
import io.github.tamilselvanmsr.networktools.core.control.Doing
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.Host
import io.github.tamilselvanmsr.networktools.core.control.HubBeam
import io.github.tamilselvanmsr.networktools.core.control.IrLine
import io.github.tamilselvanmsr.networktools.core.control.IrRemote
import io.github.tamilselvanmsr.networktools.core.control.Journal
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.KeyboardLine
import io.github.tamilselvanmsr.networktools.core.control.Line
import io.github.tamilselvanmsr.networktools.core.control.NotAllowed
import io.github.tamilselvanmsr.networktools.core.control.NotPaired
import io.github.tamilselvanmsr.networktools.core.control.SavedRemote
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.Ties
import io.github.tamilselvanmsr.networktools.core.control.ToldLine
import io.github.tamilselvanmsr.networktools.core.control.Touch
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.asks
import io.github.tamilselvanmsr.networktools.core.control.isNear
import io.github.tamilselvanmsr.networktools.core.control.line
import io.github.tamilselvanmsr.networktools.core.control.place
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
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

    /** Where else to look for a device, such as among those that a notification has told about. */
    var others: (String) -> Appliance? = { null }

    /** And among those that the last search has found on the network. */
    var nearby: (String) -> Appliance? = { null }

    suspend fun find(id: String): Appliance? = load().firstOrNull { it.id == id } ?: passing[id] ?: others(id) ?: nearby(id)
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
        ConcurrentHashMap(json.keys().asSequence().associateWith { json.optString(it) }).also { all -> all.values.forEach(Journal::hide) }
    }

    fun secret(key: String, name: String): String? = secretsOf(key)[name]

    fun setSecret(key: String, name: String, value: String?) {
        val all = secretsOf(key)
        Journal.hide(value)
        if (value == null) all.remove(name) else all[name] = value
        store.setText("$SECRET$key", vault.hide(JSONObject(all.toMap()).toString()))
    }

    /** The infrared remote of a device that is on the network as well becomes one of its ways. @param id of the remote @param owner of the device */
    suspend fun join(id: String, owner: String) {
        val own = load().firstOrNull { it.id == id }?.ways?.firstOrNull { it.way == Way.INFRARED } ?: return
        change { all -> all.filterNot { it.id == id }.map { if (it.id == owner) it.copy(ways = (it.ways.filterNot { way -> way.way == Way.INFRARED } + own).sortedBy { way -> way.way }) else it } }
    }

    /** Whether a device lets this phone in without any questions, since it has done so before. */
    fun isSettled(gadget: Gadget): Boolean = secret(gadget.key, SETTLED) != null
    fun settle(gadget: Gadget) = setSecret(gadget.key, SETTLED, "yes")

    /** The same device, with a way in front that works without questions if there is one. For all places where nobody could answer them. */
    fun arranged(appliance: Appliance): Appliance {
        if (appliance.ways.size < 2) return appliance
        val ready = appliance.ways.firstOrNull { !it.way.asks || isSettled(it) } ?: return appliance
        return if (ready == appliance.best) appliance else appliance.copy(ways = listOf(ready) + (appliance.ways - ready))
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
        const val SETTLED = "settled"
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

    /** The device would ask the person something, so nothing happens until the person wants that. See [Control.pair]. */
    data object Unpaired : ControlState

    /** This phone is on no network that could lead to the device. It rests until that changes, and nothing goes out over mobile data. */
    data object Offline : ControlState
}

/**
 * The work with one device. Everything that the page wants goes in line here, so the page never waits. What a slider says
 * overtakes what it said before.
 */
class Control(val gadget: Gadget, private val book: ControlBook, private val scope: CoroutineScope, private val wake: () -> Boolean, private val make: () -> Line, /** Whether the phone is on a network that could lead there. */ private val isReachable: () -> Boolean = { true }, /** Whether no device is behind it, but only a draft of what one should do. */ private val isDraft: Boolean = false, private val onEnd: (Control) -> Unit) {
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

    /** Whether the connection is kept although nobody may be looking. */
    @Volatile
    private var isKept = false

    /** When somebody has last used it or looked at its page, in milliseconds since the phone was started. */
    @Volatile
    var usedAt = SystemClock.elapsedRealtime()
        private set

    /** Since when it has not answered. Null while it does. */
    @Volatile
    var lostAt: Long? = null
        private set
    private var job: Job? = null
    private var ending: Job? = null

    init {
        Journal.call(gadget.place, gadget.title)
    }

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
        usedAt = SystemClock.elapsedRealtime()
        if (!quiet) pages++
        isQuiet = pages == 0
        if (job?.isActive != true) job = scope.launch(Dispatchers.IO) { work() } else if (!quiet && (state.value is ControlState.Failed || state.value == ControlState.Unpaired || state.value == ControlState.Offline)) retry()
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
        usedAt = SystemClock.elapsedRealtime()
        if (--users > 0 || isKept) return
        users = 0
        ending = scope.launch {
            delay(LINGER)
            stop()
        }
    }

    /** Keeps the connection until [letGo], also when every page is closed. */
    @Synchronized
    fun keep() {
        isKept = true
        ending?.cancel()
        ending = null
        if (job?.isActive != true) job = scope.launch(Dispatchers.IO) { work() }
    }

    @Synchronized
    fun letGo() {
        isKept = false
        if (users <= 0) stop()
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

    /** Whether the person wants to answer the device's questions now. Good for one try. */
    @Volatile
    private var mayPair = false

    /** Whether the device still has questions before it lets this phone in. */
    val isStrange: Boolean get() = !isDraft && gadget.way.asks && !book.isSettled(gadget)

    /** Connects to a device that has questions, such as the code on its screen. Only a touch on the page may lead here. */
    fun pair() {
        mayPair = true
        retry()
    }

    /** The phone has joined another network, or none. The old connection is of no use then. */
    @Synchronized
    fun move() {
        if (gadget.way.isNear || job?.isActive != true) return
        if (isReachable()) retry() else {
            state.value = ControlState.Offline
            line?.let { old -> scope.launch(Dispatchers.IO) { runCatching { old.close() } } }
        }
    }

    private fun now() = System.nanoTime() / 1_000_000

    private suspend fun work() {
        try {
            connect()
            var silent = 0
            while (scope.isActive) {
                // A connection that is only kept needs no more than a sign of life now and then.
                val isIdle = isKept && users <= 0
                val order = withTimeoutOrNull(if (state.value is ControlState.Failed || state.value == ControlState.Offline) (if (isIdle) 30_000 else 12_000) else if (isIdle) IDLE else REFRESH) { orders.receive() }
                val next = if (order?.slot == null) order else latest.remove(order.slot)
                val line = line
                when {
                    next == null && (order != null || state.value == ControlState.Unpaired) -> Unit
                    line == null || state.value !is ControlState.Ready || !line.isAlive -> {
                        val isBack = connect()
                        lostAt = if (isBack) null else lostAt ?: SystemClock.elapsedRealtime()
                        if (isBack && next != null) follow(next)
                    }
                    next != null -> follow(next)
                    else -> try {
                        Journal.routinely { line.refresh() }
                        silent = 0
                    } catch (_: CannotDo) {
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        // One lost or strange answer is no reason to worry anybody.
                        if (++silent >= 2) state.value = ControlState.Failed(error.friendly())
                    }
                }
            }
        } finally {
            line?.close()
        }
    }

    private suspend fun connect(): Boolean {
        if (isStrange && !mayPair) {
            state.value = ControlState.Unpaired
            return false
        }
        line?.let { runCatching { it.close() } }
        if (!isDraft && !gadget.way.isNear && !isReachable()) {
            state.value = ControlState.Offline
            return false
        }
        state.value = ControlState.Connecting
        Journal.step(gadget.place, gadget.way.label, "Connecting to ${gadget.title}") { listOf("Kind" to gadget.kind.label, "Maker" to gadget.maker, "Model" to gadget.model, "Address" to gadget.address, "Port" to if (gadget.port > 0) "${gadget.port}" else "").plus(gadget.details.toList()).filter { it.second.isNotEmpty() }.joinToString("\n") { "${it.first}: ${it.second}" } }
        val fresh = try {
            make()
        } catch (error: Exception) {
            Journal.failed(gadget.place, gadget.way.label, "Not connected: ${error.friendly()}", error)
            state.value = ControlState.Failed(error.friendly())
            return false
        }
        line = fresh
        val watching = scope.launch {
            // The buttons stay where they are until it is known which ones there are now.
            launch { fresh.skills.collect { if (it != Skills() || state.value == ControlState.Ready) skills.value = it } }
            launch {
                fresh.state.collect {
                    doing.value = it
                    if (it.scene.isEmpty() && (it.color != null || it.warmth != null)) plain = it
                }
            }
        }
        watchers?.cancel()
        watchers = watching
        try {
            fresh.open(host)
            // Tells the list of devices that it can be used without anybody's help from now on.
            if (!isDraft && !book.isSettled(gadget)) book.settle(gadget)
            skills.value = fresh.skills.value
            state.value = ControlState.Ready
            Journal.step(gadget.place, gadget.way.label, "Ready") { fresh.skills.value.describe() }
            return true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: NotPaired) {
            state.value = ControlState.Unpaired
            Journal.step(gadget.place, gadget.way.label, "It does not know this phone any more. It is only paired again when you touch “Connect”")
            return false
        } catch (error: Exception) {
            state.value = ControlState.Failed(error.friendly())
            Journal.failed(gadget.place, gadget.way.label, "Not connected: ${error.friendly()}", error)
            return false
        } finally {
            hint.value = ""
            ask.value = null
            mayPair = false
        }
    }

    private var watchers: Job? = null

    private suspend fun follow(order: Order) {
        // Nobody wants a button to act long after it was pressed.
        if (now() - order.made > 6000) return Journal.step(gadget.place, gadget.way.label, "Left out an order that had waited for more than 6 seconds")
        val line = line ?: return
        try {
            try {
                order.act(ToldLine(line))
            } catch (error: IOException) {
                if (error is CannotDo || error is NotAllowed) throw error
                // The device may have hung up in the meantime.
                Journal.failed(gadget.place, gadget.way.label, "The order did not get through, so the connection is opened once more", error)
                if (connect()) order.act(ToldLine(this.line ?: return)) else return
            }
            if (order.slot != null) delay(line.pace)
        } catch (error: IOException) {
            problem.value = error.friendly()
            Journal.failed(gadget.place, gadget.way.label, "It did not work: ${error.friendly()}", error)
        } catch (error: RuntimeException) {
            problem.value = "The device answered with something unexpected."
            Journal.failed(gadget.place, gadget.way.label, "The device answered with something unexpected", error)
        }
    }

    /** @param slot commands with the same one replace each other while they wait */
    fun run(slot: String? = null, act: (Line) -> Unit) {
        usedAt = SystemClock.elapsedRealtime()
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

    /** Sends the call that a sleeping TV or computer listens for. Unlike [press], nothing else follows it. @return whether there is somebody to call */
    fun rouse(): Boolean = wake()

    /** How a light was the last time that it had no scene of its own. */
    @Volatile
    private var plain = Doing()

    /** Starts a light scene, or ends it when it is the one that is on. */
    fun toggle(choice: Choice) = run { line -> if (line.state.value.scene == choice.id) line.leave(choice, plain) else line.choose(choice) }

    /** Turns it on or off, whichever it is not. */
    fun switch() {
        val on = doing.value.on ?: doing.value.climate?.on
        val keys = skills.value.keys
        if (skills.value.switches && on != null) run { it.power(!on) } else if (keys.isEmpty() || Key.POWER in keys) press(Key.POWER) else press(if (on == true && Key.POWER_OFF in keys) Key.POWER_OFF else Key.POWER_ON)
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
            if (text.isNotEmpty()) Journal.step(gadget.place, gadget.way.label, "Waits for you: $text")
        }

        private fun ask(question: Ask): List<String>? {
            if (isQuiet) return null
            Journal.step(gadget.place, gadget.way.label, "Asks you: ${question.title}")
            this@Control.ask.value = question
            return question.await().also { this@Control.ask.value = null }
        }

        override fun code(title: String, text: String, length: Int, isHex: Boolean): String? = ask(Ask(title, text, length, isHex))?.firstOrNull()
        override fun login(title: String, text: String): Pair<String, String>? = ask(Ask(title, text, 0, false))?.let { it[0] to it[1] }?.also { (name, password) -> listOf(name, password).forEach(Journal::hide) }
        override fun get(name: String): String? = book.secret(gadget.key, name)
        override fun set(name: String, value: String?) = book.setSecret(gadget.key, name, value)
        override fun mayPair(): Boolean = mayPair
    }

    companion object {
        private const val LINGER = 25_000L
        private const val REFRESH = 5_000L
        private const val IDLE = 20_000L
        private const val FIRST = 380L
    }
}

/** A device whose connection stays while other pages and apps are in front. A notification stands for it. */
class Held(val appliance: Appliance, val control: Control)

/** Everything about controlling other devices. Lives as long as the app. */
class ControlHub(private val context: Context, private val store: Store, private val network: NetworkMonitor, val haptics: Haptics) {
    val book = ControlBook(context, store)
    val infrared = Infrared(context)
    val bluetooth = Bluetooth(context, store)
    val shelf = RemoteShelf(context, store)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + Problems.handler)
    private val controls = ConcurrentHashMap<String, Control>()

    private val kept = MutableStateFlow<List<Held>>(emptyList())
    val held: StateFlow<List<Held>> = kept
    private var tidying: Job? = null

    /** When each device has last been used, by the id of its appliance, so that the widgets put those in front. */
    val used = MutableStateFlow(runCatching { JSONObject(store.text(USED, "{}")).let { all -> all.keys().asSequence().associateWith(all::optLong) } }.getOrDefault(emptyMap()))

    fun use(id: String) {
        used.update { all -> (all + (id to System.currentTimeMillis())).entries.sortedByDescending { it.value }.take(60).associate { it.key to it.value } }
        store.setText(USED, JSONObject(used.value).toString())
    }

    init {
        book.nearby = { id -> strangers.value.firstOrNull { it.id == id } }
    }

    /** Whether headphones that Android has connected get a notification too, although nobody is looking around in the background. */
    val showsSound = MutableStateFlow(false)

    /** What the app connects to by itself. Survives the end of the app. */
    @Volatile
    private var ties = Ties.parse(store.text(TIES, "{}"))

    @Synchronized
    private fun tie(edit: (Ties) -> Ties) {
        val next = edit(ties)
        if (next == ties) return
        ties = next
        store.setText(TIES, next.toJson())
    }

    private val reach = MutableStateFlow(true)

    /** Whether the phone is on a network that could lead to devices at home. */
    val isOnLan: StateFlow<Boolean> = reach

    /** Whether somebody sees the app right now. */
    val isSeen = MutableStateFlow(false)

    /** Runs as long as the app. Lets go of the network's devices when the phone leaves it, and brings them back when it returns. */
    suspend fun keep() = coroutineScope {
        launch {
            var before: List<Pair<Long, String>>? = null
            network.changes().map { all -> all.filter { it.isLocal || it.vpn }.map { it.handle to it.ipv4 } }.distinctUntilChanged().collectLatest { now ->
                // A connection changes many times while it comes up.
                delay(600)
                reach.value = withContext(Dispatchers.IO) { network.reachesLan() }
                // The first time is no change, and whoever has connected in the meantime is right already.
                if (before != null && before != now || !reach.value) for (control in controls.values) control.move()
                before = now
                if (reach.value) return@collectLatest
                // Whoever only walks through the door is back in a moment.
                delay(GRACE)
                for (one in kept.value) if (!one.control.gadget.way.isNear) letGo(one.appliance.id, isFelt = false)
            }
        }
        // Android lets nobody begin with this in the background, and nobody would see it either.
        combine(reach, isSeen) { isOn, isSeen -> isOn && isSeen }.distinctUntilChanged().collectLatest { isUseful -> if (isUseful) bringBack() }
    }

    /** Connects once more to what was connected before. */
    private suspend fun bringBack() = coroutineScope {
        delay(1_200)
        val all = book.load().map(book::arranged)
        for (appliance in all) if (appliance.id in ties.wanted && kept.value.none { it.appliance.id == appliance.id } && !appliance.best.way.isNear) launch {
            val control = control(appliance.best)
            control.begin(quiet = true)
            try {
                withTimeoutOrNull(9_000) { control.state.first { it == ControlState.Ready } } ?: return@launch
                hold(appliance, control, isAsked = false)
            } finally {
                control.end(quiet = true)
            }
        }
    }

    /**
     * Keeps a device connected, and shows a notification that leads back to it. An infrared remote has no connection to keep.
     *
     * @param isAsked whether a person has opened its page. Otherwise it stays quiet, and leaves alone what somebody has disconnected
     */
    fun hold(appliance: Appliance, control: Control, isAsked: Boolean = true) {
        if (control.gadget.way == Way.INFRARED) return
        if (control.gadget.way == Way.SOUND) {
            // Android keeps these connected by itself, so there is nothing to hold.
            if (control.doing.value.on != true || showsSound.value) return
            showsSound.value = true
            return NearbyService.start(context)
        }
        // A device that has been found once more may go by another name now, but it is still one device.
        fun isSame(one: Held) = one.appliance.id == appliance.id || one.appliance.meets(appliance)
        if (!isAsked && !ties.mayHold(appliance.id)) return
        tie { it.held(appliance.id, isAsked) }
        val before = kept.value.filter(::isSame)
        if (before.singleOrNull()?.let { it.control === control && it.appliance == appliance } == true) return
        control.keep()
        kept.update { all -> all.filterNot(::isSame) + Held(appliance, control) }
        for (one in before) if (one.control !== control) one.control.letGo()
        if (before.isEmpty() && isAsked) haptics.play(Buzz.CONNECTED)
        NearbyService.start(context)
        if (tidying?.isActive != true) tidying = scope.launch {
            while (kept.value.isNotEmpty()) {
                delay(30_000)
                val now = SystemClock.elapsedRealtime()
                // Nobody misses a device that has been gone for minutes, or that nobody has touched for hours.
                for (one in kept.value) if (one.control.lostAt?.let { now - it > GONE } == true || now - one.control.usedAt > FORGOTTEN) letGo(one.appliance.id, isFelt = false)
            }
        }
    }

    /** @param isFelt whether a person has asked for it */
    fun letGo(id: String, isFelt: Boolean = true) {
        if (isFelt) tie { it.released(id) }
        val one = kept.value.firstOrNull { it.appliance.id == id } ?: return
        kept.update { all -> all.filterNot { it.appliance.id == id } }
        one.control.letGo()
        if (isFelt) haptics.play(Buzz.DISCONNECTED)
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
        Way.SOUND -> SoundLine(gadget, context, bluetooth)
        else -> throw CannotDo()
    }

    private val strangers = MutableStateFlow(foundBefore())

    /** What takes orders on this network without belonging to the person yet, as the last search has found it. */
    val found: StateFlow<List<Appliance>> = strangers

    private fun foundBefore(): List<Appliance> = runCatching {
        val json = JSONObject(store.text(FOUND, "{}"))
        val all = json.getJSONArray("all")
        if (System.currentTimeMillis() - json.getLong("time") > FRESH) emptyList() else (0..<all.length()).mapNotNull { index -> all.optJSONObject(index)?.let(Appliance::fromJson) }
    }.getOrDefault(emptyList())

    fun setFound(all: List<Appliance>) {
        val network = all.filter { !it.best.way.isNear }.take(40)
        strangers.value = network
        store.setText(FOUND, JSONObject().put("time", System.currentTimeMillis()).put("all", JSONArray(network.map { it.toJson() })).toString())
    }

    /** Hears of a device whose connection has just ended, with how it was at the end. */
    var onRest: (Control) -> Unit = {}

    /** The work with a device if there is any, without beginning one. */
    fun peek(gadget: Gadget): Control? = controls[gadget.key]

    /** The work with a device, shared by all pages. */
    fun control(gadget: Gadget): Control {
        val before = controls[gadget.key]
        val control = current(gadget)
        // A connection that is kept moves along with its device.
        if (before != null && before !== control) kept.value.firstOrNull { it.control === before }?.let { hold(it.appliance, control, isAsked = false) }
        return control
    }

    private fun current(gadget: Gadget): Control = controls.compute(gadget.key) { _, old ->
        // The device may have got another address since.
        if (old != null && old.gadget == gadget) old else {
            old?.let { scope.launch { it.stop() } }
            Control(gadget, book, scope, { wake(gadget) }, { gadget.line(binder(), { bluetooth.gatt(it.address) }, ::own) }, network::reachesLan) { ended ->
                controls.remove(gadget.key, ended)
                onRest(ended)
            }
        }
    }!!

    /** For a remote whose codes have changed. The next page that wants it starts anew. */
    fun forgetLine(key: String) {
        controls.remove(key)?.stop()
    }

    /** Whether there is somebody to call. TVs with "wake on LAN" listen for that even while they sleep. */
    private fun wake(gadget: Gadget): Boolean {
        val mac = gadget.details["mac"] ?: return false
        if (gadget.way.isNear || !network.reachesLan()) return false
        scope.launch(Dispatchers.IO) {
            val lan = runCatching { network.lanTarget() }.getOrNull()
            Journal.sent(gadget.place, "UDP 9", "Wake-on-LAN for $mac") { "FF FF FF FF FF FF, then 16 times ${mac.replace(':', ' ')}" }
            for (address in listOfNotNull("255.255.255.255", lan?.target?.subnet?.let { Ip.format(it.broadcast) }, gadget.address)) runCatching { WakeOnLan.send(mac, address, binder = lan?.binder ?: NetBinder.Default) }
        }
        return true
    }

    private companion object {
        const val USED = "devices.used"
        const val FOUND = "devices.found"

        /** What was found on the network longer ago may not be there any more. In milliseconds. */
        const val FRESH = 35 * 60_000L
        const val GONE = 60_000L
        const val TIES = "devices.ties"

        /** How long the phone may be without its network before the devices there count as disconnected. */
        const val GRACE = 45_000L
        const val FORGOTTEN = 3 * 3_600_000L
    }
}
