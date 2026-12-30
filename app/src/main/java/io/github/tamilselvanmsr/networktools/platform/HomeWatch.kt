package io.github.tamilselvanmsr.networktools.platform

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.tamilselvanmsr.networktools.R
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.control.Sighting
import io.github.tamilselvanmsr.networktools.core.lan.DeviceBook
import io.github.tamilselvanmsr.networktools.core.lan.DeviceKind
import io.github.tamilselvanmsr.networktools.core.lan.Passage
import io.github.tamilselvanmsr.networktools.core.lan.PresenceBook
import io.github.tamilselvanmsr.networktools.core.lan.Present
import io.github.tamilselvanmsr.networktools.core.lan.Pulse
import io.github.tamilselvanmsr.networktools.core.lan.Resident
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.howLong
import io.github.tamilselvanmsr.networktools.ui.components.timeOfDay
import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** How soon the app notices who comes and leaves. */
enum class HomePace(val label: String) { INSTANT("Instant"), SPARING("Every 5 minutes") }

/**
 * Keeps who is on the home network, and tells when somebody connects or loses the connection. It looks by itself and does not need the search for
 * new devices. Nothing of it leaves the phone.
 */
class HomeWatch(private val context: Context, private val services: Services) {
    private val store = services.store
    private val wanted = MutableStateFlow(store.flag(ON, false))
    private val loud = MutableStateFlow(store.flag(TELLS, true))
    private val chosen = MutableStateFlow(HomePace.entries.firstOrNull { it.name == store.text(PACE) } ?: HomePace.SPARING)
    private val written = MutableStateFlow(PresenceBook.parse(store.text(BOOK, "{}")))
    private val alarms = context.getSystemService(AlarmManager::class.java)

    val book: StateFlow<PresenceBook> = written
    val wants: StateFlow<Boolean> = wanted
    val pace: StateFlow<HomePace> = chosen
    val isOn: Boolean get() = wanted.value
    val isInstant: Boolean get() = wanted.value && chosen.value == HomePace.INSTANT

    /** Whether there are notifications at all. Each device can be kept quiet as well. */
    val tells: StateFlow<Boolean> = loud

    /** Begins with the network that the phone is on. */
    fun begin(home: String, name: String) {
        write { it.at(home, name) }
        wanted.value = true
        store.setFlag(ON, true)
        openChannel()
        resume()
    }

    fun choose(pace: HomePace) {
        chosen.value = pace
        store.setText(PACE, pace.name)
        resume()
    }

    /** Goes on after a restart of the phone, an update, or a change of the settings. */
    fun resume() {
        val order = order()
        alarms.cancel(order)
        if (!isOn) return
        // The service ends by itself once nobody wants it to look all the time.
        if (isInstant) HomeService.start(context) else setAlarm(3_000)
    }

    /** What is written down stays until somebody clears it. */
    fun end() {
        wanted.value = false
        store.setFlag(ON, false)
        alarms.cancel(order())
    }

    private fun order(): PendingIntent = PendingIntent.getBroadcast(context, 0, Intent(context, HomeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun setAlarm(pause: Long) {
        val at = SystemClock.elapsedRealtime() + pause
        attempt { if (services.scenes.isExact) alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, order()) else alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, order()) }
    }

    fun tell(on: Boolean) {
        loud.value = on
        store.setFlag(TELLS, on)
    }

    fun edit(key: String, edit: (Resident) -> Resident) = write { it.edited(key, edit) }
    fun forget(key: String) = write { it.without(key) }
    fun clear() = write { it.cleared() }

    /** Forgets everything, the home included. */
    fun reset() {
        end()
        write { PresenceBook() }
    }

    private fun write(edit: (PresenceBook) -> PresenceBook) {
        written.update(edit)
        save()
    }

    @Volatile
    private var savedAt = 0L

    private fun save() {
        savedAt = SystemClock.elapsedRealtime()
        store.setText(BOOK, written.value.toJson())
    }

    /** @param here who has answered at home, each with the hardware address where it is known @return who has come or left */
    fun look(here: Map<String, String?>, known: DeviceBook, fresh: List<Sighting>): List<Passage> = note(
        here.map { (ip, mac) ->
            val sighting = fresh.firstOrNull { it.address == ip }
            present(ip, mac, known, sighting?.title?.takeIf { it != ip }.orEmpty())
        },
    )

    private fun present(ip: String, mac: String?, known: DeviceBook, otherwise: String): Present {
        val device = known.find(ip, mac)?.toDevice()
        return Present(ip, mac, device?.name?.takeIf { it != ip } ?: otherwise.ifEmpty { device?.vendor?.let { "$it device" }.orEmpty() }, device?.kind ?: DeviceKind.UNKNOWN)
    }

    private fun note(present: List<Present>, isInstant: Boolean = false): List<Passage> {
        var news = emptyList<Passage>()
        val before = written.value
        written.update { book -> book.look(present, System.currentTimeMillis(), isInstant).also { news = it.second }.first }
        val after = written.value
        // Every few seconds the times change, and nothing else. That is not worth writing down each time.
        if (!isInstant || after.passages.size != before.passages.size || after.residents.size != before.residents.size || news.isNotEmpty() || SystemClock.elapsedRealtime() - savedAt > 120_000) save()
        return news
    }

    /** The network of the phone, if it is the home. */
    private suspend fun home(): Lan? {
        val home = written.value.home.ifEmpty { return null }
        return if (services.scenes.whereabouts(setOf(home)) == home) withContext(Dispatchers.IO) { attempt { services.network.lanTarget() } } else null
    }

    /** One look, for those who do not want an instant watch. Whoever does not answer is asked several times before that counts. */
    suspend fun glance() {
        // The next look is safe before anything can go wrong with this one.
        if (!isOn || isInstant) return
        setAlarm(PAUSE)
        val lan = home() ?: return
        val here = HashMap(services.nearby.present(lan))
        val book = written.value
        repeat(4) {
            val missing = book.residents.filter { one -> one.isHere && one.ip !in here && here.values.none { it == one.key } }.mapNotNull { Ip.parseV4(it.ip) }.ifEmpty { return@repeat }
            lan.link.sweep(missing, 1_500) { address, _, _ -> Ip.format(address).let { ip -> here[ip] = book.residents.firstOrNull { it.ip == ip }?.key?.takeIf { ':' in it } } }
        }
        notify(name(here, store.book(lan.place)))
    }

    private suspend fun name(here: Map<String, String?>, known: DeviceBook, isInstant: Boolean = false): List<Passage> {
        val book = written.value
        return note(here.map { (ip, mac) ->
            val isKnown = book.residents.any { (it.key == mac || it.ip == ip) && it.name.isNotEmpty() }
            present(ip, mac, known, if (isKnown || mac == null) "" else services.vendors().lookup(mac)?.let { "$it device" }.orEmpty())
        }, isInstant)
    }

    /** For as long as somebody has the page open, it looks all the time, whatever the pace. Runs until it is cancelled. */
    suspend fun attendTo() {
        // Android may have ended the instant watch, which begins again here.
        if (isInstant) resume()
        if (isOn && !isInstant) watch()
    }

    /** Looks all the time while the phone is at home, and rests while it is elsewhere. Runs until it is cancelled. */
    suspend fun watch() {
        val links = services.network.changes().map { all -> all.firstOrNull { it.isLocal }?.let { it.handle to it.ipv4 } }.distinctUntilChanged()
        combine(links, written.map { it.home }.distinctUntilChanged()) { link, home -> link to home }.collectLatest { (link, _) ->
            if (link == null) return@collectLatest
            while (true) {
                val lan = home()
                // The phone may only not know yet where it is.
                if (lan != null) attempt { stay(lan) }
                delay(30_000)
            }
        }
    }

    private suspend fun stay(lan: Lan) = coroutineScope {
        val power = context.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "networktools:home")
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        @Suppress("DEPRECATION")
        val radio = wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "networktools:home")
        val many = wifi?.createMulticastLock("networktools:home")
        try {
            // It ends with this function, and at the latest when Android ends the service.
            @Suppress("WakelockTimeout")
            runCatching { power?.acquire() }
            runCatching { radio?.acquire() }
            runCatching { many?.acquire() }
            attend(lan)
        } finally {
            for (lock in listOf<() -> Unit>({ power?.release() }, { radio?.release() }, { many?.release() })) runCatching(lock)
            save()
        }
    }

    private suspend fun attend(lan: Lan) = coroutineScope {
        val heard = ConcurrentHashMap.newKeySet<String>()
        val wake = Channel<Unit>(Channel.CONFLATED)
        val own = withContext(Dispatchers.IO) { attempt { services.network.connections() }.orEmpty().mapTo(HashSet()) { it.ipv4 } } + lan.target.selfIp
        val router = lan.target.gateway
        fun hear(ip: String) {
            if (ip in own || ip == router || ip !in lan) return
            heard += ip
            // Somebody who was not here a moment ago does not wait for the next round.
            if (written.value.residents.none { it.ip == ip && it.isHere }) wake.trySend(Unit)
        }
        // Most devices announce themselves as soon as they have joined.
        launch(Dispatchers.IO) { listen(lan, "224.0.0.251", 5353, ::hear) }
        launch(Dispatchers.IO) { listen(lan, "239.255.255.250", 1900, ::hear) }
        launch {
            while (true) {
                attempt { lan.link.sweep(lan.target.subnet.limitedTo(1024).hosts().toList(), 900) { address, _, _ -> hear(Ip.format(address)) } }
                delay(20_000)
            }
        }
        val pulse = Pulse()
        var known = withContext(Dispatchers.IO) { store.book(lan.place) }
        var macs = emptyMap<String, String>()
        var turn = 0
        while (true) {
            val begin = SystemClock.elapsedRealtime()
            val residents = written.value.residents
            val here = residents.filter { it.isHere }.map { it.ip }
            // Asking for somebody who is away takes a call to everybody on the network, so that happens less often.
            val away = if (turn % 2 == 0) residents.filter { !it.isHere && System.currentTimeMillis() - it.seen < 7 * 86_400_000L }.take(24).map { it.ip } else emptyList()
            val said = heard.toSet()
            heard.removeAll(said)
            val answered = ConcurrentHashMap.newKeySet<String>()
            lan.link.sweep((here + away + said + listOfNotNull(router)).distinct().filter { it in lan }.mapNotNull(Ip::parseV4), 1_500) { address, _, _ -> answered += Ip.format(address) }
            if (!pulse.isCutOff(router, answered)) {
                val isNew = (answered + said).any { ip -> ip != router && residents.none { it.ip == ip && it.isHere } }
                val confirmed = if (turn % 3 != 0 && !isNew) null else withContext(Dispatchers.IO) {
                    val all = lan.link.neighbours().filter { it.ip in lan && Mac.isUsable(it.mac) }
                    macs = all.mapNotNull { one -> Mac.normalize(one.mac)?.let { one.ip to it } }.toMap()
                    all.filter { it.confirmed }.mapTo(HashSet()) { it.ip }
                }
                if (turn % 30 == 29) known = withContext(Dispatchers.IO) { store.book(lan.place) }
                val present = (pulse.round(answered, confirmed, said) - own - setOfNotNull(router)).filter { it in lan }
                notify(name(present.associateWith { macs[it] }, known, isInstant = true))
            }
            turn++
            val left = ROUND - (SystemClock.elapsedRealtime() - begin)
            delay(150)
            if (left > 150) withTimeoutOrNull(left - 150) { wake.receive() }
        }
    }

    /** Hears what devices tell everybody on the network. It asks nothing, and does not look into what they say. */
    private suspend fun listen(lan: Lan, group: String, port: Int, onHeard: (String) -> Unit) {
        val socket = attempt {
            MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(port))
                soTimeout = 1_000
                lan.network?.bindSocket(this)
                joinGroup(InetSocketAddress(InetAddress.getByName(group), port), NetworkInterface.getByName(lan.interfaceName))
            }
        } ?: return
        socket.use {
            val packet = DatagramPacket(ByteArray(2_048), 2_048)
            while (coroutineContext.isActive) try {
                it.receive(packet)
                packet.address?.hostAddress?.let(onHeard)
            } catch (_: SocketTimeoutException) {
                // Time to see whether anybody still wants to know.
            } catch (_: IOException) {
                delay(5_000)
            }
        }
    }

    private fun openChannel() = context.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL, "Who's home", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When a device connects to your home network or loses the connection"
            enableVibration(true)
            vibrationPattern = PATTERN
        },
    )

    /** One loud notification for each device, and a single one when many come or go at once. */
    fun notify(moves: List<Passage>) {
        if (moves.isEmpty() || !loud.value) return
        openChannel()
        val notifications = context.getSystemService(NotificationManager::class.java)
        val name = written.value.homeName
        for ((title, text) in PresenceBook.tell(moves)) {
            val one = moves.singleOrNull { title.startsWith("${it.title} has ") }
            val time = one?.time ?: System.currentTimeMillis()
            val lasted = one?.let(written.value::lasted)?.let { " It was ${if (one.isHere) "away" else "here"} for ${howLong(it)}." }.orEmpty()
            val notification = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_do_home).setContentTitle(title).setContentText(if (lasted.isEmpty()) "$text $name".trim() else lasted.trim())
                .setStyle(NotificationCompat.BigTextStyle().bigText(text + lasted + if (one?.isHere == false) " Last heard at ${timeOfDay(time)}." else "")).setWhen(time).setShowWhen(true).setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_STATUS).setVibrate(PATTERN).setContentIntent(context.pageOf(Tool.PRESENCE.name)).build()
            // The next word about the same device takes the place of this one.
            attempt { notifications.notify(one?.key ?: title, NUMBER, notification) }
        }
    }

    companion object {
        const val CHANNEL = "home"
        private const val NUMBER = 65
        private const val ON = "home.on"
        private const val TELLS = "home.tells"
        private const val BOOK = "home.book"
        private const val PACE = "home.pace"
        private const val PAUSE = 5 * 60_000L

        /** How often an instant watch asks everybody, in milliseconds. */
        private const val ROUND = 2_000L
        private val PATTERN = longArrayOf(0, 250, 150, 250)
    }
}

/** Android wakes the app for one look every few minutes. This works without a notification that stays. */
class HomeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = later(context, 45_000) { it.home.glance() }
}

/**
 * Keeps the app awake for an instant watch. Android only allows that with a notification, which is as quiet as it can be and which people may hide:
 * the watch goes on without it.
 */
class HomeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + Problems.handler)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val home = (application as NetworkToolsApp).services.home
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(QUIET, "Instant watch", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Android wants this line while the app watches all the time. You can turn it off: the watch goes on"
            setShowBadge(false)
        })
        val hide = PendingIntent.getActivity(this, 0, settings(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, QUIET).setSmallIcon(R.drawable.ic_do_home).setContentTitle("Watching who is home").setContentIntent(pageOf(Tool.PRESENCE.name)).setPriority(NotificationCompat.PRIORITY_MIN)
            .setShowWhen(false).setSilent(true).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED).addAction(0, "Hide this line", hide).build()
        val isAllowed = runCatching { ServiceCompat.startForeground(this, NUMBER, notification, if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0) }.isSuccess
        if (!isAllowed) return stopSelf()
        scope.launch { home.watch() }
        scope.launch {
            combine(home.wants, home.pace) { _, _ -> home.isInstant }.first { !it }
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val QUIET = "home watch"
        private const val NUMBER = 66

        fun start(context: Context) {
            // Android turns this down while the app is in the background. It starts again with the app.
            attempt { ContextCompat.startForegroundService(context, Intent(context, HomeService::class.java)) }
        }

        /** Android's own page for the notification that stays, where people turn it off. */
        fun settings(context: Context): Intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, QUIET)

        fun isHidden(context: Context): Boolean = context.getSystemService(NotificationManager::class.java).getNotificationChannel(QUIET)?.importance == NotificationManager.IMPORTANCE_NONE
    }
}
