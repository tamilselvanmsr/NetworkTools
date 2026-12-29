package io.github.tamilselvanmsr.networktools.platform

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.core.app.NotificationCompat
import io.github.tamilselvanmsr.networktools.R
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.control.Buzz
import io.github.tamilselvanmsr.networktools.core.control.Scene
import io.github.tamilselvanmsr.networktools.core.control.SceneStep
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.Whereabouts
import io.github.tamilselvanmsr.networktools.core.control.Wish
import io.github.tamilselvanmsr.networktools.core.control.place
import io.github.tamilselvanmsr.networktools.core.control.Journal
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.ui.screens.HomeTab
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Keeps the scenes, puts all their devices into place at once, and starts them by the clock or when the phone comes home. */
class SceneHub(private val context: Context, private val services: Services) {
    private val store = services.store
    private val hub get() = services.controls
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + Problems.handler)
    private val saved = MutableStateFlow(Scene.parse(store.text(SCENES, "[]")))
    private val steps = MutableStateFlow<Map<String, List<SceneStep>>>(emptyMap())
    private val jobs = ConcurrentHashMap<String, Job>()

    val all: StateFlow<List<Scene>> = saved

    /** How far each scene has got since it was last started. */
    val progress: StateFlow<Map<String, List<SceneStep>>> = steps

    fun find(id: String): Scene? = saved.value.firstOrNull { it.id == id }
    fun save(scene: Scene) = change { all -> if (all.any { it.id == scene.id }) all.map { if (it.id == scene.id) scene else it } else (all + scene).take(Scene.MOST) }
    fun delete(id: String) = change { all -> all.filterNot { it.id == id } }

    private fun change(edit: (List<Scene>) -> List<Scene>) {
        saved.update(edit)
        store.setText(SCENES, Scene.write(saved.value))
        steps.update { all -> all.filterKeys { id -> saved.value.any { it.id == id } } }
        scope.launch { arm() }
    }

    /**
     * Begins a scene. It goes on when the page that has started it is closed.
     *
     * @param isTouched whether a person has just asked for it, and so wants to feel it
     */
    fun start(scene: Scene, isTouched: Boolean): Job = jobs.compute(scene.id) { _, old -> old?.takeIf { it.isActive } ?: scope.launch { run(scene, isTouched) } }!!

    /** Waits until every scene that has begun is done. */
    suspend fun finish() = jobs.values.toList().forEach { it.join() }

    private suspend fun run(scene: Scene, isTouched: Boolean) {
        if (isTouched) hub.haptics.play(Buzz.STRONG)
        Journal.step("", "Scene", "“${scene.name}” begins with ${scene.wishes.size} devices")
        fun show(edit: (List<SceneStep>) -> List<SceneStep>) = steps.update { all -> all + (scene.id to edit(all[scene.id].orEmpty())) }
        show { scene.wishes.map { SceneStep(it.device, it.title, SceneStep.State.WAITING) } }
        coroutineScope {
            for (wish in scene.wishes) launch {
                val step = attempt { fulfil(wish) } ?: SceneStep(wish.device, wish.title, SceneStep.State.FAILED, "It did not work")
                show { all -> all.map { if (it.device == step.device) step else it } }
            }
        }
        val end = steps.value[scene.id].orEmpty()
        Journal.step("", "Scene", "“${scene.name}”: ${SceneStep.sum(end)}") { end.joinToString("\n") { "${it.title}: ${it.state.name.lowercase()} ${it.text}" } }
        if (isTouched) hub.haptics.play(if (end.all { it.state == SceneStep.State.DONE }) Buzz.CONNECTED else Buzz.FAILED) else tell(scene, end)
        // After a while, nobody wants to read that everything has worked.
        scope.launch {
            delay(60_000)
            steps.update { all -> if (all[scene.id] === end) all - scene.id else all }
        }
    }

    private suspend fun fulfil(wish: Wish): SceneStep {
        val appliance = hub.book.find(wish.device) ?: return SceneStep(wish.device, wish.title, SceneStep.State.FAILED, "It is not among your devices any more")
        fun step(state: SceneStep.State, text: String = "") = SceneStep(wish.device, appliance.title, state, text)
        val control = hub.control(appliance.best)
        Journal.step(control.gadget.place, "Scene", "Is to be: ${wish.describe()}")
        control.begin(quiet = true)
        try {
            if (control.state.value is ControlState.Failed) control.retry()
            suspend fun settle(limit: Long) = withTimeoutOrNull(limit) { control.state.first { it !is ControlState.Connecting } } == ControlState.Ready
            var isReady = settle(5_500)
            if (!isReady && wish.wantsOn && control.rouse()) isReady = withTimeoutOrNull(24_000) {
                // A TV takes its time from the wake-up call to the first answer.
                while (true) {
                    delay(3_000)
                    control.retry()
                    if (settle(5_000)) break
                }
            } != null
            if (!isReady) return step(SceneStep.State.SILENT, if (wish.on == false) "Does not answer, so it may be off already" else "Does not answer")
            // Many TVs have one button for on and off, so it has to say first which of them it is.
            if (wish.on != null && control.gadget.way != Way.INFRARED) withTimeoutOrNull(1_500) { control.doing.first { (it.on ?: it.climate?.on) != null } }
            control.problem.value = null
            val done = CompletableDeferred<Unit>()
            control.run { line ->
                wish.perform(line)
                done.complete(Unit)
            }
            withTimeoutOrNull(9_000L + wish.keys.size * 1_000) { while (!done.isCompleted && control.problem.value == null && control.state.value !is ControlState.Failed) delay(40) }
            control.problem.value?.let { return step(SceneStep.State.FAILED, it) }
            return if (done.isCompleted) step(SceneStep.State.DONE) else step(SceneStep.State.SILENT, "Does not answer")
        } finally {
            control.end(quiet = true)
        }
    }

    /** Nobody was looking, so a quiet notification says what has happened. */
    private fun tell(scene: Scene, end: List<SceneStep>) {
        val notifications = context.getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Scenes", NotificationManager.IMPORTANCE_LOW).apply { description = "When a scene has started by itself" })
        val notification: Notification = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_monitor).setContentTitle("“${scene.name}” has started").setContentText(SceneStep.sum(end))
            .setContentIntent(context.pageOf(HomeTab.CONTROL.name)).setAutoCancel(true).setShowWhen(true).build()
        attempt { notifications.notify(scene.id, NUMBER, notification) }
    }

    // What starts scenes by itself

    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val looking = Mutex()
    private val ticking = Mutex()

    /** Whether Android starts scenes to the minute. From version 12 on, that is for the person to say. */
    val isExact: Boolean get() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    private fun order(action: String): PendingIntent = PendingIntent.getBroadcast(context, 0, Intent(context, SceneReceiver::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Makes the clock and the Wi-Fi know what they have to start. After every change, and after a restart of the phone. */
    suspend fun arm() {
        strike()
        val places = places()
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (places.isEmpty()) {
            attempt { jobs?.cancel(JOB) }
            for (action in listOf(CAME, LEFT)) runCatching { connectivity.unregisterNetworkCallback(order(action)) }
            return
        }
        if (jobs?.getPendingJob(JOB) == null) attempt { jobs?.schedule(JobInfo.Builder(JOB, ComponentName(context, SceneJob::class.java)).setPeriodic(15 * 60_000L).setPersisted(true).build()) }
        look(isAnew = true)
    }

    /**
     * Starts what is due, and sets the clock for what comes next. The app may have been opened just before the clock has struck, or have been
     * started by it, so whoever comes first does both.
     */
    suspend fun strike() = ticking.withLock {
        val due = store.text(DUE).split(' ')
        val at = due.first().toLongOrNull()
        val now = System.currentTimeMillis()
        if (at != null && at <= now && now - at < LATE) for (id in due.drop(1)) find(id)?.takeIf { it.at != null }?.let { start(it, isTouched = false) }
        setClock()
    }

    private fun setClock() {
        val intent = order(CLOCK)
        alarms.cancel(intent)
        val (time, due) = Scene.next(saved.value, ZonedDateTime.now()) ?: return store.setText(DUE, "")
        val at = time.toInstant().toEpochMilli()
        store.setText(DUE, "$at ${due.joinToString(" ") { it.id }}")
        attempt { if (isExact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent) else alarms.setWindow(AlarmManager.RTC_WAKEUP, at, 10 * 60_000L, intent) }
    }

    private fun places(): Set<String> = saved.value.mapNotNullTo(HashSet()) { it.arrival?.place }

    /**
     * Looks whether the phone is at home now, and starts what belongs to coming home.
     *
     * @param isAnew whether Android has to be asked again to tell of changes
     */
    suspend fun look(isAnew: Boolean = false) = looking.withLock {
        val places = places()
        if (places.isEmpty()) return@withLock
        val here = whereabouts(places) ?: return@withLock
        val before = Whereabouts.parse(store.text(LEFT_AT, "{}"))
        val (arrived, after) = before.moved(places, here, System.currentTimeMillis())
        if (after != before) store.setText(LEFT_AT, after.toJson())
        val isHome = after.left.values.any { it == 0L }
        val wasHome = before.left.values.any { it == 0L }
        // Android answers at once when what is asked for is there already. Asking again each time would go round in circles.
        if (isAnew || isHome != wasHome) if (isHome) await(LEFT, NetworkCapabilities.TRANSPORT_CELLULAR)
        if (!isHome && here.isEmpty() && !isOnWifi()) await(CAME, NetworkCapabilities.TRANSPORT_WIFI)
        if (arrived.isEmpty()) return@withLock
        val now = ZonedDateTime.now()
        for (scene in saved.value) if (scene.arrival?.place == arrived && scene.arrival.isWithin(now.hour * 60 + now.minute)) start(scene, isTouched = false)
    }

    /** Has Android wake the app as soon as there is a network of a kind. This works while the app is closed, but only once each time. */
    private fun await(action: String, transport: Int) {
        val request = NetworkRequest.Builder().addTransportType(transport).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        attempt { connectivity.registerNetworkCallback(request, order(action)) }
    }

    private suspend fun isOnWifi(): Boolean = withContext(Dispatchers.IO) { attempt { services.network.lanConnection() } != null }

    /** Which of the places the phone is at, "" for none of them, or null when that cannot be told right now. */
    private suspend fun whereabouts(places: Set<String>): String? = withContext(Dispatchers.IO) {
        repeat(6) { turn ->
            val lan = attempt { services.network.lanTarget() }
            if (lan?.network == null || lan.target.isShared) return@withContext ""
            if (lan.place in places) return@withContext lan.place
            // Right after joining, the phone does not know the router's hardware address yet. One question to the router is enough to learn it.
            if ('@' !in lan.place || places.all { '@' in it }) return@withContext ""
            if (turn == 5) return@withContext null
            lan.target.gateway?.let(Ip::parseV4)?.let { router -> attempt { lan.link.sweep(listOf(router), 700) { _, _, _ -> } } }
            delay(700)
        }
        null
    }

    /** What the home network is known by, with its name. Null while the phone is on none. */
    suspend fun here(): Pair<String, String>? = withContext(Dispatchers.IO) {
        val lan = attempt { services.network.lanTarget() }?.takeIf { it.network != null && !it.target.isShared } ?: return@withContext null
        lan.target.gateway?.let(Ip::parseV4)?.let { router -> attempt { lan.link.sweep(listOf(router), 700) { _, _, _ -> } } }
        lan.place to services.networks.current.value.ifEmpty { services.network.lanConnection()?.title.orEmpty() }.ifEmpty { "Home" }
    }

    /** Runs as long as the app, so that arriving is noticed at once while it is there. */
    suspend fun keep() {
        arm()
        combine(services.network.changes().map { all -> all.firstOrNull { it.isLocal }?.handle }.distinctUntilChanged(), all.map { places() }.distinctUntilChanged()) { handle, places -> handle to places }.collectLatest { (_, places) ->
            if (places.isEmpty()) return@collectLatest
            // A connection changes many times while it comes up.
            delay(1_500)
            attempt { look() }
        }
    }

    companion object {
        const val CLOCK = "clock"
        const val CAME = "came"
        const val LEFT = "left"
        private const val SCENES = "scenes"
        private const val DUE = "scenes.due"
        private const val LEFT_AT = "scenes.left"
        private const val CHANNEL = "scenes"
        private const val NUMBER = 70
        private const val JOB = 7001

        /** A scene for the evening is no good at midnight, so one that is this late is left out. In milliseconds. */
        private const val LATE = 45 * 60_000L
    }
}

/** Hears the clock, and Android's news about networks. It works while the app is closed. */
class SceneReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        later(context, PATIENT) { services ->
            when (action) {
                SceneHub.CLOCK -> {
                    services.scenes.strike()
                    services.scenes.finish()
                }
                SceneHub.CAME, SceneHub.LEFT -> {
                    delay(1_500)
                    services.scenes.look()
                    // What has just begun ends before Android puts the app to sleep.
                    services.scenes.finish()
                }
                Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> services.scenes.arm()
            }
        }
    }

    private companion object {
        /** Nobody waits for these, so Android gives them up to a minute. */
        const val PATIENT = 45_000L
    }
}

/** Looks every quarter of an hour whether the phone is still at home. Leaving would otherwise go unnoticed on phones that keep mobile data on all the time. */
class SceneJob : JobService() {
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val services = (application as NetworkToolsApp).services
        job = CoroutineScope(Dispatchers.Default + Problems.handler).launch {
            try {
                services.scenes.look(isAnew = true)
                services.scenes.finish()
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return false
    }
}
