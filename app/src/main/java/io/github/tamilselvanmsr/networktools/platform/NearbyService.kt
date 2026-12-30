package io.github.tamilselvanmsr.networktools.platform

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import io.github.tamilselvanmsr.networktools.R
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.Beacon
import io.github.tamilselvanmsr.networktools.core.control.Buzz
import io.github.tamilselvanmsr.networktools.core.control.Doing
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.Pace
import io.github.tamilselvanmsr.networktools.core.control.Sighting
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.Ties
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.clock
import io.github.tamilselvanmsr.networktools.ui.screens.HomeTab
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Looks around for new devices while other apps are in front, tells about newcomers, and stands for the devices that stay connected.
 * A touch on one of their notifications leads right to the page of that device.
 */
class NearbyService : Service() {
    private val services by lazy { (application as NetworkToolsApp).services }
    private val watch get() = services.nearby
    private val hub get() = services.controls
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + Problems.handler)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    /** Held while the phone looks around with its screen off, and never longer than one look takes. */
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "networktools:nearby").apply { setReferenceCounted(false) } }
    private var searching: Job? = null
    private var following: Job? = null
    private var lastStart = 0

    /** What each notification stands for now, so that those that are gone can be taken away, and only those that say something new are sent again. */
    private var shown = mapOf<String, Live>()

    /** The device whose notification stands for the service itself, and what it says. */
    private var anchor: String? = null
    private var said: Live? = null

    /** Whose notification somebody has swiped away. It does not come back until the device has been disconnected in between. */
    private val hidden = ConcurrentHashMap.newKeySet<String>()

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            watch.stir()
            setAlarm()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(NotificationChannel(SEARCH, "Looking around", NotificationManager.IMPORTANCE_LOW).apply { description = "Shown while the phone looks for new devices in the background" })
        notifications.createNotificationChannel(NotificationChannel(CONNECTED, "Connected devices", NotificationManager.IMPORTANCE_LOW).apply { description = "One for each device that stays connected, with a way back to its page" })
        notifications.createNotificationChannel(NotificationChannel(FOUND, "New devices", NotificationManager.IMPORTANCE_HIGH).apply { description = "When somebody new turns up on the network or over Bluetooth" })
        val first = if (watch.isOn.value) null else hub.held.value.firstOrNull()?.let { live(it.appliance, it.control.state.value, it.control.doing.value, it.control.skills.value) }
        anchor = first?.id
        if (!stand(first?.let(::liveNotification) ?: searchNotification(watch.look.value, watch.pace.value))) return
        ContextCompat.registerReceiver(this, screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            watch.isOn.collect { isOn ->
                searching?.cancel()
                searching = if (!isOn) null else launch { watch.run(::tell) }
                setAlarm()
            }
        }
        scope.launch {
            combine(watch.isOn, hub.showsSound) { isOn, showsSound -> isOn || showsSound }.distinctUntilChanged().collect { isNeeded ->
                following?.cancel()
                following = if (!isNeeded) null else launch { hub.bluetooth.follow() }
            }
        }
        scope.launch { watch.look.map { it.isGoing }.distinctUntilChanged().collect { isGoing -> if (isGoing) awake.acquire(60_000) else if (awake.isHeld) awake.release() } }
        scope.launch {
            // That a look has begun is no news for the notification.
            combine(watch.isOn, watch.pace, watch.look.map { it.copy(isGoing = false) }.distinctUntilChanged(), connected()) { isOn, pace, look, all -> Scene(isOn, pace, look, all) }.distinctUntilChanged().conflate().collect { scene ->
                if (!scene.isOn && scene.connected.isEmpty()) {
                    // If somebody has just asked for the service again, this does nothing.
                    stopSelf(lastStart)
                    return@collect
                }
                show(scene)
                // Android drops notifications that change too often.
                delay(900)
            }
        }
    }

    /** @return whether Android lets the service go on. After it has ended the app, it may not, and then the app starts the service again as it opens */
    private fun stand(notification: Notification): Boolean = runCatching { ServiceCompat.startForeground(this, NUMBER, notification, if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0) }.isSuccess || false.also { stopSelf() }

    private data class Scene(val isOn: Boolean, val pace: Pace, val look: Look, val connected: List<Live>)

    /** A connected device and how it is. */
    private data class Live(val id: String, val title: String, val kind: GadgetKind, val state: String, val actions: List<Pair<String, String>>)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun connected(): Flow<List<Live>> {
        val held = hub.held.flatMapLatest { all -> if (all.isEmpty()) flowOf(emptyList()) else combine(all.map { one -> combine(one.control.state, one.control.doing, one.control.skills) { state, doing, skills -> live(one.appliance, state, doing, skills) } }) { it.toList() } }
        // Android itself connects headphones, but only this app has a page for them.
        val sound = combine(watch.isOn, hub.showsSound, hub.bluetooth.beacons) { isOn, shows, beacons -> if (isOn || shows) beacons.filter { it.isConnected && it.kind.isSound }.map(::live) else emptyList() }.distinctUntilChanged()
        // A TV that is held over the network may be connected over Bluetooth as well. One notification is enough for it.
        return combine(held, sound) { a, b -> a + b.filter { one -> a.none { it.title.equals(one.title, ignoreCase = true) } } }
    }

    private fun live(appliance: Appliance, state: ControlState, doing: Doing, skills: Skills): Live {
        val isOn = doing.on ?: doing.climate?.on
        val parts = listOfNotNull(
            when (state) {
                ControlState.Connecting -> "Connecting…"
                is ControlState.Failed -> "Connection lost, trying again"
                ControlState.Unpaired -> "Has to be paired again"
                ControlState.Offline -> "Waits for the Wi-Fi"
                ControlState.Ready -> null
            },
            isOn?.let { if (it) "On" else "Off" }, doing.climate?.takeIf { it.on }?.let { "${it.mode.label} ${it.temperature}°" }, doing.title.ifEmpty { null } ?: doing.source.ifEmpty { null }, doing.volume?.let { "Volume $it" }, doing.brightness?.let { "Brightness $it %" }, doing.speed?.let { "Speed $it" },
        )
        val canSwitch = skills.keys.any { it == Key.POWER || it == Key.POWER_ON || it == Key.POWER_OFF }
        val actions = if (state !is ControlState.Ready) emptyList() else if (skills.volume || Key.VOLUME_UP in skills.keys) listOf("Vol −" to Key.VOLUME_DOWN.name, "Vol +" to Key.VOLUME_UP.name) else if (canSwitch) listOf((if (isOn == null) "On or off" else if (isOn) "Turn off" else "Turn on") to SWITCH) else emptyList()
        return Live(appliance.id, appliance.title, appliance.kind, parts.joinToString(" · ").ifEmpty { "Connected over ${appliance.best.way.medium}" }, actions)
    }

    private fun live(beacon: Beacon): Live {
        hub.book.keepForNow(Appliance("sound:${beacon.address}", listOf(beacon.toSound())))
        val purpose = beacon.links.filter { it != "Data" }.joinToString(" and ") { it.lowercase() }
        return Live("sound:${beacon.address}", beacon.title, beacon.kind, listOfNotNull("Connected" + if (purpose.isEmpty()) "" else " for $purpose", beacon.battery?.let { "Battery $it %" }).joinToString(" · "), emptyList())
    }

    private fun show(scene: Scene) {
        hidden.retainAll(scene.connected.mapTo(HashSet()) { it.id })
        // One of them has to stand for the service itself. That is the search, or else a device, which stays the same when others come.
        val first = if (scene.isOn) null else Ties.anchor(anchor, scene.connected.map { it.id })
        val base = scene.connected.firstOrNull { it.id == first }
        if (base == null) {
            if (!stand(searchNotification(scene.look, scene.pace))) return
        } else if (base != said || first != anchor) {
            if (base.id !in hidden || first != anchor) if (!stand(liveNotification(base))) return
        }
        anchor = first
        said = base
        val others = scene.connected.filter { it.id != first }
        for (live in others) if (live.id !in hidden && shown[live.id] != live) notifications.notify(live.id, NUMBER, liveNotification(live))
        for (gone in shown.keys - others.mapTo(HashSet()) { it.id }) notifications.cancel(gone, NUMBER)
        shown = others.associateBy { it.id }
    }

    private fun page(tool: String, argument: String): PendingIntent = pageOf(tool, argument)

    private fun order(action: String, argument: String = "", extra: String = ""): PendingIntent {
        val intent = Intent(this, NearbyService::class.java).setAction(action).setData(Uri.fromParts("order", "$argument $extra", null)).putExtra(ARGUMENT, argument).putExtra(EXTRA, extra)
        return PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun searchNotification(look: Look, pace: Pace): Notification {
        val counts = listOf(look.networkCount, look.bluetoothCount).filter { it.isNotEmpty() }.joinToString(" · ")
        val time = if (look.at == 0L) "The first look is on its way" else "Last look at ${clock(look.at)}"
        return NotificationCompat.Builder(this, SEARCH).setSmallIcon(R.drawable.ic_monitor).setContentTitle(if (pace == Pace.AUTO) "Looking for new devices" else "Looking for new devices every ${pace.label}").setContentText(listOf(counts, time).filter { it.isNotEmpty() }.joinToString(" · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOf(listOf(look.networkCount, look.networkNames).filter { it.isNotEmpty() }.joinToString(": "), listOf(look.bluetoothCount, look.bluetoothNames).filter { it.isNotEmpty() }.joinToString(": "), time, look.note).filter { it.isNotEmpty() }.joinToString("\n"))).setContentIntent(page(HomeTab.CONTROL.name, "")).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).addAction(0, "Look now", order(LOOK)).addAction(0, "Stop", order(STOP)).build()
    }

    private val portraits = HashMap<GadgetKind, Bitmap>()

    /** The picture of a kind of device on a disc. Some phones show the app's own icon in place of the small one. */
    private fun portrait(kind: GadgetKind): Bitmap = synchronized(portraits) {
        portraits.getOrPut(kind) {
            val size = (48 * resources.displayMetrics.density).toInt()
            val bitmap = createBitmap(size, size)
            val canvas = Canvas(bitmap)
            canvas.drawCircle(size / 2f, size / 2f, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = DISC })
            ContextCompat.getDrawable(this, kind.picture)?.mutate()?.run {
                setTint(Color.WHITE)
                setBounds(size / 4, size / 4, size * 3 / 4, size * 3 / 4)
                draw(canvas)
            }
            bitmap
        }
    }

    private fun liveNotification(live: Live): Notification {
        val builder = NotificationCompat.Builder(this, CONNECTED).setSmallIcon(live.kind.picture).setContentTitle(live.title).setContentText(live.state).setStyle(NotificationCompat.BigTextStyle().bigText(live.state)).setContentIntent(page(Tool.GADGET.name, live.id))
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setCategory(NotificationCompat.CATEGORY_STATUS).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            // No live update, which would take up the island around the camera all the time.
            .setRequestPromotedOngoing(false)
            // Android folds the notifications of an app into one, and then nobody sees which devices they are. Each in a group of its own stays apart.
            .setGroup("device ${live.id}").setLargeIcon(portrait(live.kind)).setDeleteIntent(order(HIDE, live.id))
        for ((label, key) in live.actions) builder.addAction(0, label, order(PRESS, live.id, key))
        return builder.addAction(0, "Disconnect", order(LET_GO, live.id)).build()
    }

    /** Tells the person who has turned up. */
    private fun tell(newcomers: Newcomers) {
        services.home.notify(newcomers.moves)
        if (newcomers.greeting.isNotEmpty()) notifications.notify(
            GREETING,
            NotificationCompat.Builder(this, SEARCH).setSmallIcon(R.drawable.ic_monitor).setContentTitle("Found ${newcomers.greeting}").setContentText("These are known now. From here on, you hear about newcomers.").setContentIntent(page(HomeTab.CONTROL.name, "")).setAutoCancel(true).setSilent(true).setTimeoutAfter(20 * 60_000).build(),
        )
        val few = newcomers.all.take(MOST)
        few.forEachIndexed { index, sighting -> notifications.notify(sighting.key, FOUND_NUMBER, foundNotification(sighting, isLoud = index == 0 && !(newcomers.isAtHome && services.home.isInstant && !sighting.isBluetooth), isAtHome = newcomers.isAtHome && services.home.tells.value && !sighting.isBluetooth)) }
        val rest = newcomers.all.drop(MOST)
        if (few.isNotEmpty()) bundle()
        if (rest.isNotEmpty()) notifications.notify(
            GREETING + 1,
            NotificationCompat.Builder(this, FOUND).setSmallIcon(R.drawable.ic_monitor).setContentTitle("${rest.size} more new devices").setContentText(rest.joinToString { it.title }).setContentIntent(page(HomeTab.CONTROL.name, "")).setAutoCancel(true).setSilent(true).build(),
        )
    }

    private fun foundNotification(sighting: Sighting, isLoud: Boolean, isAtHome: Boolean): Notification {
        val appliance = sighting.appliance
        val details = if (sighting.isBluetooth) page(Tool.BLUETOOTH.name, sighting.address) else page(Tool.DEVICE.name, sighting.address)
        val builder = NotificationCompat.Builder(this, if (isAtHome) HomeWatch.CHANNEL else FOUND).setSmallIcon(sighting.kind.picture).setContentTitle("New: ${sighting.title}").setContentText(sighting.summary).setStyle(NotificationCompat.BigTextStyle().bigText(sighting.lines.joinToString("\n")).setSummaryText(if (sighting.isBluetooth) "Bluetooth" else sighting.place))
            .setContentIntent(if (appliance != null) page(Tool.GADGET.name, appliance.id) else details).setAutoCancel(true).setGroup(FOUND).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN).setSilent(!isLoud).setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_STATUS).setTimeoutAfter(6 * 3_600_000)
        if (appliance != null) builder.addAction(0, "Connect", page(Tool.GADGET.name, appliance.id)) else if (sighting.isBluetooth && !sighting.isPaired) builder.addAction(0, "Pair", page(Tool.BLUETOOTH.name, "${sighting.address} pair"))
        return builder.addAction(0, "Details", details).addAction(0, "Dismiss", order(DISMISS, sighting.key)).build()
    }

    /** Puts several newcomers under one heading, which leads to the list of them. Without it, Android makes up one that leads nowhere. */
    private fun bundle(without: String = "") {
        val left = runCatching { notifications.activeNotifications.filter { it.id == FOUND_NUMBER && it.tag != without } }.getOrDefault(emptyList())
        if (left.isEmpty()) return notifications.cancel(GREETING + 3)
        val titles = left.mapNotNull { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.removePrefix("New: ") }
        val style = NotificationCompat.InboxStyle().also { style -> titles.forEach(style::addLine) }
        notifications.notify(
            GREETING + 3,
            NotificationCompat.Builder(this, FOUND).setSmallIcon(R.drawable.ic_monitor).setContentTitle(if (left.size == 1) "A new device" else "${left.size} new devices").setContentText(titles.joinToString()).setStyle(style).setContentIntent(page(HomeTab.CONTROL.name, "")).setAutoCancel(true)
                .setGroup(FOUND).setGroupSummary(true).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN).build(),
        )
    }

    /** With the screen off, the phone falls asleep between two looks, and only an alarm wakes it. */
    private fun setAlarm() {
        val alarms = getSystemService(AlarmManager::class.java)
        val intent = order(WAKE)
        alarms.cancel(intent)
        if (watch.isOn.value && !getSystemService(PowerManager::class.java).isInteractive) attempt { alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, maxOf(watch.dueAt, SystemClock.elapsedRealtime() + 5_000), intent) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val argument = intent?.getStringExtra(ARGUMENT).orEmpty()
        when (intent?.action) {
            STOP -> watch.turn(false)
            LOOK -> watch.lookNow()
            WAKE -> {
                // Long enough to get going. The look itself keeps the phone awake after that.
                awake.acquire(5_000)
                watch.stir()
                scope.launch {
                    delay(3_000)
                    setAlarm()
                }
            }
            HIDE -> hidden += argument
            LET_GO -> if (argument.startsWith("sound:")) disconnect(argument) else hub.letGo(argument)
            PRESS -> hub.held.value.firstOrNull { it.appliance.id == argument }?.control?.let { control ->
                val key = intent?.getStringExtra(EXTRA)
                hub.haptics.play(if (key == SWITCH) Buzz.STRONG else Buzz.KEY)
                if (key == SWITCH) control.switch() else Key.entries.firstOrNull { it.name == key }?.let(control::press)
            }
            DISMISS -> {
                notifications.cancel(argument, FOUND_NUMBER)
                bundle(without = argument)
                watch.dismiss(argument)
            }
        }
        if (!watch.isOn.value && hub.held.value.isEmpty() && !hub.showsSound.value) stopSelf(startId)
        return if (watch.isOn.value) START_STICKY else START_NOT_STICKY
    }

    /** Headphones belong to Android. Where it does not let go of them for other apps, its own settings do. */
    private fun disconnect(id: String) {
        scope.launch {
            val address = id.removePrefix("sound:")
            if (hub.bluetooth.disconnect(address) == Outcome.DONE) return@launch hub.haptics.play(Buzz.DISCONNECTED)
            val page = bluetoothDevicePage(address).takeIf { it.resolveActivity(packageManager) != null } ?: Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
            val settings = PendingIntent.getActivity(this@NearbyService, 1, page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            notifications.notify(
                GREETING + 2,
                NotificationCompat.Builder(this@NearbyService, FOUND).setSmallIcon(R.drawable.ic_monitor).setContentTitle("Disconnect it in Android's settings").setContentText("This version of Android does not let other apps do it. Touch here to get there.").setContentIntent(settings).setAutoCancel(true).setTimeoutAfter(60_000).build(),
            )
        }
    }

    override fun onDestroy() {
        hub.showsSound.value = false
        runCatching { unregisterReceiver(screen) }
        runCatching { getSystemService(AlarmManager::class.java).cancel(order(WAKE)) }
        scope.cancel()
        for (one in shown.keys) notifications.cancel(one, NUMBER)
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    companion object {
        private const val SEARCH = "nearby"
        private const val CONNECTED = "connected"
        private const val FOUND = "found"
        private const val NUMBER = 60

        /** The blue of the app. */
        private const val DISC = 0xFF1F6FD6.toInt()
        private const val FOUND_NUMBER = 61
        private const val GREETING = 62
        private const val MOST = 4
        private const val STOP = "stop"
        private const val LOOK = "look"
        private const val WAKE = "wake"
        private const val LET_GO = "let go"
        private const val HIDE = "hide"
        private const val PRESS = "press"
        private const val DISMISS = "dismiss"
        private const val SWITCH = "SWITCH"
        private const val ARGUMENT = "argument"
        private const val EXTRA = "extra"

        /** Does what is wanted now, or ends when nothing is. */
        fun start(context: Context) {
            val intent = Intent(context, NearbyService::class.java)
            // Android turns this down while the app is in the background, and then there is nobody to show anything to either.
            attempt { ContextCompat.startForegroundService(context, intent) }
        }
    }
}

