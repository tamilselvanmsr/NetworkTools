package io.github.tamilselvanmsr.networktools.platform

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.RemoteViews
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.Beacons
import io.github.tamilselvanmsr.networktools.core.control.Buzz
import io.github.tamilselvanmsr.networktools.core.control.Doing
import io.github.tamilselvanmsr.networktools.core.control.Finder
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.Journal
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.LastState
import io.github.tamilselvanmsr.networktools.core.control.Quick
import io.github.tamilselvanmsr.networktools.core.control.Roster
import io.github.tamilselvanmsr.networktools.core.control.Tile
import io.github.tamilselvanmsr.networktools.core.control.Tiles
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.brief
import io.github.tamilselvanmsr.networktools.core.control.isNear
import io.github.tamilselvanmsr.networktools.core.control.place
import io.github.tamilselvanmsr.networktools.core.control.tells
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.openTcp
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** The widgets for the home screen. */
enum class WidgetKind(val receiver: Class<out AppWidgetProvider>, val title: String, val summary: String) {
    DEVICES(DevicesWidget::class.java, "My devices", "Who is connected, who is available, and the buttons that each of them needs most. The last used ones come first."),
    REMOTE(RemoteWidget::class.java, "Remote", "The remote control of one device. The arrow goes on to the next one."),
    SCENES(ScenesWidget::class.java, "Scenes", "One large button for each scene. It shows how many of the devices have followed."),
    NETWORK(NetworkWidget::class.java, "Network", "Where the phone is connected, how fast the router and the internet answer, and how many devices are online."),
    ;

    val showsDevices: Boolean get() = this == DEVICES || this == REMOTE
}

/** Android calls it when somebody adds, resizes or removes a widget, and every half an hour. */
abstract class HomeWidget : AppWidgetProvider() {
    private val kind get() = WidgetKind.entries.first { it.receiver == javaClass }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = later(context) { widgets ->
        widgets.count()
        widgets.paint(kind)
        widgets.renew(kind, isAsked = false)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) = later(context) { it.paint(kind) }

    override fun onDeleted(context: Context, ids: IntArray) = later(context) { widgets ->
        ids.forEach { widgets.choose(it, "") }
        widgets.count()
    }
}

class DevicesWidget : HomeWidget()
class RemoteWidget : HomeWidget()
class NetworkWidget : HomeWidget()
class ScenesWidget : HomeWidget()

/** Hears the buttons of the widgets. */
class WidgetOrders : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val argument = intent.getStringExtra(ARGUMENT).orEmpty()
        when (intent.action) {
            PRESS -> Quick.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA) }?.let { quick -> later(context) { it.press(argument, quick) } }
            RENEW -> WidgetKind.entries.firstOrNull { it.name == argument }?.let { kind -> later(context) { it.renew(kind, isAsked = true) } }
            NEXT -> argument.toIntOrNull()?.let { id -> later(context) { it.goOn(id) } }
            SCENE -> later(context) { it.begin(argument) }
        }
    }

    companion object {
        const val PRESS = "press"
        const val RENEW = "renew"
        const val NEXT = "next"
        const val SCENE = "scene"
        const val ARGUMENT = "argument"
        const val EXTRA = "extra"
    }
}

/** Hears from Android when something connects or leaves over Bluetooth, also while the app is not running. It is only awake as long as there are widgets. */
class LinkReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED && intent.action != BluetoothDevice.ACTION_ACL_DISCONNECTED) return
        later(context) { widgets ->
            // What the connection is for only turns out a moment later.
            delay(2_000)
            widgets.lookAtBluetooth()
            widgets.paint(WidgetKind.DEVICES)
            widgets.paint(WidgetKind.REMOTE)
        }
    }
}

/** Android ends an app that keeps it waiting for ten seconds. */
private const val LIMIT = 8_500L

private fun BroadcastReceiver.later(context: Context, work: suspend (Widgets) -> Unit) = later(context, LIMIT) { work(it.widgets) }

/** Goes on after the receiver has returned. @param limit how long at most, in milliseconds */
internal fun BroadcastReceiver.later(context: Context, limit: Long, work: suspend (Services) -> Unit) {
    val pending = goAsync()
    val services = (context.applicationContext as NetworkToolsApp).services
    services.widgets.scope.launch(Problems.handler) {
        try {
            withTimeoutOrNull(limit) { work(services) }
        } finally {
            pending?.finish()
        }
    }
}

/** How the phone's own connection is, as the widget shows it. @param router and [internet] are delays in milliseconds. Null when nobody has answered */
data class NetworkLook(val name: String, val kind: LinkKind, val address: String, val router: Double?, val internet: Double?, val online: Int, val time: Long) {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("kind", kind.name).put("address", address).put("router", router).put("internet", internet).put("online", online).put("time", time)

    companion object {
        fun parse(text: String): NetworkLook? = runCatching {
            val json = JSONObject(text)
            fun number(name: String) = json.optDouble(name).takeIf { !it.isNaN() }
            NetworkLook(json.getString("name"), LinkKind.entries.first { it.name == json.getString("kind") }, json.optString("address"), number("router"), number("internet"), json.optInt("online"), json.optLong("time"))
        }.getOrNull()
    }
}

/** Fills the widgets, does what their buttons say, and keeps them right while the app is running. */
class Widgets(private val context: Context, private val services: Services) {
    private val manager: AppWidgetManager? = runCatching { AppWidgetManager.getInstance(context) }.getOrNull()
    private val hub get() = services.controls
    private val store get() = services.store
    private val views = WidgetViews(context)
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + Problems.handler)

    /** Whether there are any on the home screen. */
    private val present = MutableStateFlow(false)

    /** Which of them are looking for news right now. */
    private val busy = MutableStateFlow(emptySet<WidgetKind>())
    private val states: ConcurrentHashMap<String, LastState> by lazy {
        val json = runCatching { JSONObject(store.text(STATES, "{}")) }.getOrDefault(JSONObject())
        ConcurrentHashMap(json.keys().asSequence().mapNotNull { id -> json.optJSONObject(id)?.let { id to LastState.fromJson(it) } }.toMap())
    }

    fun ids(kind: WidgetKind): List<Int> = runCatching { manager?.getAppWidgetIds(ComponentName(context, kind.receiver))?.toList() }.getOrNull().orEmpty()

    /** Whether this home screen lets an app offer its widgets. */
    val canOffer: Boolean get() = runCatching { manager?.isRequestPinAppWidgetSupported }.getOrNull() == true

    fun offer(kind: WidgetKind): Boolean = runCatching { manager?.requestPinAppWidget(ComponentName(context, kind.receiver), null, null) }.getOrNull() == true

    /** Looks how many widgets there are. Without any, nothing of this costs anything. */
    fun count() {
        present.value = WidgetKind.entries.any { ids(it).isNotEmpty() }
        val state = if (present.value) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        runCatching { context.packageManager.setComponentEnabledSetting(ComponentName(context, LinkReceiver::class.java), state, PackageManager.DONT_KILL_APP) }
    }

    /** Runs as long as the app. */
    suspend fun keep() {
        count()
        // What the app has just learned about a device is newer than anything a widget has asked for.
        hub.onRest = { control -> if (present.value) scope.launch { rest(control) } }
        present.collectLatest { isPresent ->
            if (!isPresent) return@collectLatest
            coroutineScope {
                launch {
                    changes().conflate().collect {
                        paint(WidgetKind.DEVICES)
                        paint(WidgetKind.REMOTE)
                        // Android slows down whoever repaints all the time.
                        delay(1_200)
                    }
                }
                launch { combine(services.scenes.all, services.scenes.progress, services.scenes.active) { all, progress, active -> Triple(all, progress, active.keys) }.conflate().collect { paint(WidgetKind.SCENES).also { delay(300) } } }
                launch {
                    services.network.changes().map { all -> all.firstOrNull { it.isActive }?.let { Triple(it.kind, it.ipv4, it.validated) } }.distinctUntilChanged().collectLatest {
                        // A connection changes many times while it comes up.
                        delay(3_000)
                        renew(WidgetKind.NETWORK, isAsked = false)
                    }
                }
            }
        }
    }

    /** Emits whenever a device has changed in a way that a widget would show. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun changes(): Flow<Any> {
        val held = hub.held.flatMapLatest { all -> if (all.isEmpty()) flowOf(emptyList()) else combine(all.map { one -> one.control.doing.map { one.appliance.id to it.brief() } }) { it.toList() } }
        val linked = hub.bluetooth.beacons.map { all -> all.filter { it.isPaired || it.isConnected || it.isHere && it.name.isNotEmpty() }.map { listOf(it.address, it.title, it.isConnected, it.isHere, it.battery, it.kind) }.toSet() }
        return combine(held, hub.book.all, linked, hub.used, hub.found) { a, b, c, d, e -> listOf(a, b, c, d, e) }.distinctUntilChanged()
    }

    suspend fun lookAtBluetooth() {
        if (hub.bluetooth.state == BluetoothState.READY) attempt { hub.bluetooth.lookAtPaired() }
    }

    /** Every device that a widget could show, in the order of the list. */
    suspend fun tiles(): List<Tile> {
        val mine = hub.book.load().map(hub.book::arranged).filter { it.best.way != Way.SOUND }
        if (hub.bluetooth.beacons.value.isEmpty()) lookAtBluetooth()
        val beacons = hub.bluetooth.beacons.value
        val held = hub.held.value.map { it.appliance to it.control.doing.value }
        val roster = Roster.of(beacons, emptyList(), System.currentTimeMillis()) { beacon -> held.any { Beacons.isSame(beacon, it.first) } || !beacon.isConnected && mine.any { Beacons.isSame(beacon, it) } }
        for (beacon in roster.connected) if (beacon.kind.isSound) hub.book.keepForNow(Appliance("sound:${beacon.address}", listOf(beacon.toSound())))
        val now = System.currentTimeMillis()
        val known = HashMap(states)
        for (one in mine) {
            // Whoever is connected at this moment knows best, and a lamp with Bluetooth is there when it can be heard.
            val control = hub.peek(one.best)
            if (control?.state?.value == ControlState.Ready) known[one.id] = control.doing.value.let { LastState(it.brief(), it.on ?: it.climate?.on, now) }
            else if (one.best.way == Way.BLUETOOTH && beacons.any { it.isHere && Beacons.isSame(it, one) }) known[one.id] = LastState("In range", null, now)
        }
        val heard = if (beacons.any { it.isHere && !it.isConnected }) emptyList() else attempt { hub.bluetooth.readBook() }?.devices.orEmpty()
        return Tiles.of(held, roster, mine, known, hub.used.value, now, hub.found.value, heard)
    }

    /** Makes the widget with this number the remote control for one device. @param device its id, or "" for whichever was used last */
    fun choose(id: Int, device: String) = store.setText(DEVICE + id, device)

    /** The device of one remote control, and what the app knows about it. */
    private suspend fun chosen(id: Int, tiles: List<Tile>): Pair<Appliance, Tile>? {
        val wanted = store.text(DEVICE + id)
        val tile = tiles.firstOrNull { it.id == wanted && wanted.isNotEmpty() } ?: tiles.firstOrNull { it.quick.isNotEmpty() && wanted.isEmpty() }
        if (tile != null) return hub.book.find(tile.id)?.let { hub.book.arranged(it) to tile }
        // Headphones that are switched off are not in the list, but they are still what this widget is for.
        return hub.book.find(wanted)?.let(hub.book::arranged)?.let { it to Tile(it.id, it.title, it.kind, "Not connected", isOn = false, isConnected = false, quick = Quick.few(it.best)) } ?: tiles.firstOrNull { it.quick.isNotEmpty() }?.let { other -> hub.book.find(other.id)?.let { hub.book.arranged(it) to other } }
    }

    /** Goes on to the next device that can be controlled. */
    suspend fun goOn(id: Int) {
        val tiles = tiles()
        val all = tiles.filter { it.quick.isNotEmpty() && it.id.isNotEmpty() }
        if (all.isEmpty()) return
        val now = chosen(id, tiles)?.second?.id
        choose(id, all[(all.indexOfFirst { it.id == now } + 1) % all.size].id)
        paint(WidgetKind.REMOTE)
    }

    /** Draws all widgets of one kind anew, from what is known. */
    suspend fun paint(kind: WidgetKind) {
        val ids = ids(kind)
        if (ids.isEmpty()) return
        val tiles = if (kind.showsDevices) tiles() else emptyList()
        for (id in ids) {
            val options = runCatching { manager?.getAppWidgetOptions(id) }.getOrNull() ?: Bundle()
            fun size(name: String, usual: Int) = options.getInt(name).takeIf { it > 0 } ?: usual
            val chosen = if (kind == WidgetKind.REMOTE) chosen(id, tiles) else null
            // Turned on its side, the home screen gives a widget another shape.
            val upright = views(kind, id, tiles, chosen, size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300), size(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180))
            val sideways = views(kind, id, tiles, chosen, size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 400), size(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 120))
            attempt { manager?.updateAppWidget(id, RemoteViews(sideways, upright)) }
        }
    }

    private fun views(kind: WidgetKind, id: Int, tiles: List<Tile>, chosen: Pair<Appliance, Tile>?, width: Int, height: Int): RemoteViews = when (kind) {
        WidgetKind.DEVICES -> views.devices(tiles, width, height, kind in busy.value)
        WidgetKind.REMOTE -> views.remote(id, chosen?.first, chosen?.second, height)
        WidgetKind.SCENES -> views.scenes(services.scenes.all.value, services.scenes.progress.value, services.scenes.active.value.keys, width, height)
        WidgetKind.NETWORK -> views.network(NetworkLook.parse(store.text(NETWORK)), store.speedHistory().firstOrNull(), height, kind in busy.value)
    }

    /** The same picture for the app's own page. */
    suspend fun sample(kind: WidgetKind): RemoteViews {
        val tiles = if (kind.showsDevices) tiles() else emptyList()
        return views(kind, 0, tiles, if (kind == WidgetKind.REMOTE) chosen(0, tiles) else null, 330, if (kind.showsDevices) 220 else 170)
    }

    /** Asks around for news, and shows that it does. @param isAsked whether a person wants it right now, so that it may take more effort */
    suspend fun renew(kind: WidgetKind, isAsked: Boolean) {
        if (kind in busy.value) return
        busy.update { it + kind }
        try {
            if (isAsked) paint(kind)
            withTimeoutOrNull(LIMIT - 2_000) {
                when (kind) {
                    WidgetKind.DEVICES -> coroutineScope {
                        launch {
                            lookAtBluetooth()
                            if (hub.bluetooth.state == BluetoothState.READY) attempt { hub.bluetooth.scan(if (isAsked) 4_000 else 3_000, if (isAsked) Effort.STEADY else Effort.LIGHT) }
                        }
                        launch { attempt { lookOnNetwork(isAsked) } }
                    }
                    WidgetKind.REMOTE -> {
                        lookAtBluetooth()
                        val tiles = tiles()
                        coroutineScope { for (id in ids(kind)) chosen(id, tiles)?.first?.takeIf { it.best.way.tells && !it.best.way.isNear }?.let { launch { ask(it) } } }
                    }
                    WidgetKind.SCENES -> Unit
                    WidgetKind.NETWORK -> measure()
                }
            }
        } finally {
            busy.update { it - kind }
        }
        paint(kind)
    }

    /** Finds out which of the devices on the network can be used right now. @param isAsked also looks for others */
    private suspend fun lookOnNetwork(isAsked: Boolean) = coroutineScope {
        val held = hub.held.value.mapTo(HashSet()) { it.appliance.id }
        val mine = hub.book.load().map(hub.book::arranged).filter { !it.best.way.isNear && it.id !in held }
        val lan = withContext(Dispatchers.IO) { attempt { services.network.lanTarget() } }?.takeIf { !it.target.isShared }
        val now = System.currentTimeMillis()
        if (lan == null) {
            // Elsewhere, nothing of what is at home can be reached.
            note(mine.associate { it.id to LastState("Does not answer", null, now, isTrouble = true) })
            return@coroutineScope hub.setFound(emptyList())
        }
        val answered = ConcurrentHashMap.newKeySet<String>()
        val before = hub.found.value
        val pings = launch { attempt { lan.link.sweep((mine + before).mapNotNull { Ip.parseV4(it.address) }.filter { it in lan.target }.distinct(), 1_500) { address, _, _ -> answered += Ip.format(address) } } }
        // The others would show a question on their screen, so a sign of life has to do.
        val (telling, quiet) = mine.partition { it.best.way.tells }
        for (appliance in telling.sortedByDescending { hub.used.value[it.id] ?: 0 }.take(MOST)) launch { ask(appliance) }
        val seen = ConcurrentHashMap<String, Gadget>()
        val search = if (!isAsked) null else launch {
            val broadcasts = listOf(InetAddress.getByName("255.255.255.255"), Ip.toInet(lan.target.subnet.broadcast))
            withTimeoutOrNull(5_500) { services.withMulticast { Finder.search(broadcasts, emptyList(), lan.binder, 4_500) { gadget -> if (gadget.address != lan.target.selfIp) seen[gadget.key] = gadget } } }
        }
        pings.join()
        for (appliance in quiet) launch {
            val isThere = appliance.address in answered || withContext(Dispatchers.IO) { opens(lan, appliance.best) }
            note(mapOf(appliance.id to if (isThere) LastState("Available", null, System.currentTimeMillis()) else LastState("Does not answer", null, System.currentTimeMillis(), isTrouble = true)))
        }
        search?.join()
        val fresh = Appliance.of(seen.values)
        // Whoever has moved to another address is still the same device.
        if (fresh.isNotEmpty()) hub.book.meet(fresh)
        hub.setFound(fresh + before.filter { old -> old.address in answered && fresh.none { it.meets(old) } })
    }

    /** Whether somebody takes connections there. Many TVs do not answer a ping. */
    private fun opens(lan: Lan, gadget: Gadget): Boolean {
        if (gadget.port <= 0) return false
        return runCatching { lan.binder.openTcp(gadget.address, gadget.port, 1_200).close() }.isSuccess
    }

    /** Keeps how a device was when its connection has ended, so that the widgets still know it later. */
    private suspend fun rest(control: Control) {
        val appliance = hub.book.load().firstOrNull { hub.book.arranged(it).best.key == control.gadget.key } ?: return
        val now = System.currentTimeMillis()
        when (control.state.value) {
            ControlState.Ready -> note(mapOf(appliance.id to control.doing.value.let { LastState(it.brief(), it.on ?: it.climate?.on, now) }))
            is ControlState.Failed -> note(mapOf(appliance.id to LastState("Does not answer", null, now, isTrouble = true)))
            ControlState.Connecting, ControlState.Unpaired -> return
            ControlState.Offline -> note(mapOf(appliance.id to LastState("Not on your Wi-Fi", null, now, isTrouble = true)))
        }
        paint(WidgetKind.DEVICES)
        paint(WidgetKind.REMOTE)
    }

    /** Has a device say how it is. */
    private suspend fun ask(appliance: Appliance) {
        val control = hub.control(appliance.best)
        control.begin(quiet = true)
        try {
            if (control.state.value is ControlState.Failed || control.state.value == ControlState.Offline) control.retry()
            val state = withTimeoutOrNull(4_500) { control.state.first { it !is ControlState.Connecting } }
            if (state != ControlState.Ready) return note(appliance.id, LastState("Does not answer", null, System.currentTimeMillis(), isTrouble = true))
            withTimeoutOrNull(1_500) { control.doing.first { it != Doing() } }
            note(appliance.id, control.doing.value.let { LastState(it.brief(), it.on ?: it.climate?.on, System.currentTimeMillis()) })
        } finally {
            control.end(quiet = true)
        }
    }

    private fun note(id: String, state: LastState) = note(mapOf(id to state))

    private fun note(news: Map<String, LastState>) {
        states += news
        store.setText(STATES, JSONObject(states.entries.sortedByDescending { it.value.time }.take(60).associate { it.key to it.value.toJson() }).toString())
    }

    /** Starts a scene. What takes longer than Android waits for a widget goes on for as long as it lets the app. */
    suspend fun begin(id: String) {
        val scene = services.scenes.find(id) ?: return paint(WidgetKind.SCENES)
        val job = services.scenes.touch(scene)
        paint(WidgetKind.SCENES)
        withTimeoutOrNull(LIMIT - 1_000) { job.join() }
        paint(WidgetKind.SCENES)
    }

    /** Does what a button says. */
    suspend fun press(id: String, quick: Quick) {
        val appliance = (hub.book.find(id) ?: id.takeIf { it.startsWith("sound:") }?.let {
            // After the app has been closed, only Android knows the headphones.
            lookAtBluetooth()
            tiles()
            hub.book.find(id)
        } ?: return).let(hub.book::arranged)
        hub.haptics.play(if (quick == Quick.POWER) Buzz.STRONG else Buzz.KEY)
        hub.use(id)
        val control = hub.control(appliance.best)
        Journal.step(control.gadget.place, "Widget", "Somebody has touched “${quick.label}”")
        control.begin(quiet = true)
        try {
            if (control.state.value is ControlState.Failed || control.state.value == ControlState.Offline) control.retry()
            val state = withTimeoutOrNull(5_500) { control.state.first { it !is ControlState.Connecting } }
            if (state == ControlState.Offline) note(id, LastState("Not on your Wi-Fi", null, System.currentTimeMillis(), isTrouble = true))
            else if (state == ControlState.Unpaired) note(id, LastState("Has to be paired first", null, System.currentTimeMillis(), isTrouble = true))
            else if (state != ControlState.Ready) {
                // A TV that sleeps hears nothing but its own name.
                val canWake = quick == Quick.POWER && "mac" in control.gadget.details
                if (canWake) control.press(Key.POWER)
                note(id, LastState(if (canWake) "Waking it up" else "Does not answer", null, System.currentTimeMillis(), isTrouble = true))
            } else {
                control.problem.value = null
                val done = CompletableDeferred<Unit>()
                control.run { quick.perform(it) }
                control.run { done.complete(Unit) }
                val isDone = withTimeoutOrNull(2_200) { done.await() } != null
                // The device answers a moment later.
                if (control.gadget.way.tells) delay(300)
                val now = System.currentTimeMillis()
                val trouble = control.problem.value ?: if (isDone) null else "Does not answer"
                note(id, if (trouble != null) LastState(trouble, null, now, isTrouble = true) else control.doing.value.let { LastState(it.brief().ifEmpty { "Sent “${quick.label}”" }, it.on ?: it.climate?.on, now) })
            }
        } finally {
            control.end(quiet = true)
        }
        paint(WidgetKind.DEVICES)
        paint(WidgetKind.REMOTE)
    }

    /** Looks at the phone's own connection. */
    private suspend fun measure() = withContext(Dispatchers.IO) {
        val monitor = services.network
        val now = monitor.active()
        val name = services.networks.current.value.takeIf { it.isNotEmpty() && now.kind == LinkKind.WIFI } ?: now.title
        val router = Ip.parseV4(now.gateway)?.takeIf { now.kind != LinkKind.VPN && now.kind != LinkKind.NONE }
        val anchors = ANCHORS.mapNotNull(Ip::parseV4)
        val times = ConcurrentHashMap<Int, Double>()
        if (now.kind != LinkKind.NONE) attempt { AndroidLinkLayer(monitor.defaultNetwork()).sweep(listOfNotNull(router) + anchors, 1_200) { address, rtt, _ -> times[address] = rtt } }
        val lan = attempt { monitor.lanTarget() }?.takeIf { !it.target.isShared }
        // Together with this phone and the router, as everywhere else in the app.
        val online = lan?.let { attempt { services.nearby.present(it).size + 1 + if (router != null && times.containsKey(router)) 1 else 0 } } ?: 0
        store.setText(NETWORK, NetworkLook(name, now.kind, now.ipv4, router?.let(times::get), anchors.firstNotNullOfOrNull(times::get), online, System.currentTimeMillis()).toJson().toString())
    }

    private companion object {
        const val STATES = "widget.states"
        const val DEVICE = "widget.device."
        const val NETWORK = "widget.network"

        /** So many devices are asked at once, the last used ones first. */
        const val MOST = 16
    }
}
