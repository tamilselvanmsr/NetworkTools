package io.github.tamilselvanmsr.networktools.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import io.github.tamilselvanmsr.networktools.MainActivity
import io.github.tamilselvanmsr.networktools.R
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.ui.components.partOf
import io.github.tamilselvanmsr.networktools.ui.components.progressText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** Keeps terminals, transfers and this phone's own servers going while the app is not in front. */
class RemoteService : Service() {
    private val hub by lazy { (application as NetworkToolsApp).services.remotes }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + Problems.handler)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    /** Terminals can sleep between two lines, but files cannot. */
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "networktools:remote").apply { setReferenceCounted(false) } }

    @Suppress("DEPRECATION")
    private val wifi by lazy { applicationContext.getSystemService(WifiManager::class.java)?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "networktools:remote")?.apply { setReferenceCounted(false) } }
    private var shown = ""
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Remote servers", NotificationManager.IMPORTANCE_LOW).apply { description = "Shown while a terminal is open, files are on their way or one of this phone's servers is on" })
        ServiceCompat.startForeground(this, NUMBER, notification("Starting", "REMOTES"), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0)
        scope.launch {
            combine(hub.sessions, hub.transfers, hub.server.state, hub.ssh.state) { sessions, transfers, ftp, ssh -> Busy(sessions, transfers.filter { it.isActive }, ftp.isOn, ssh.isOn) }.conflate().collect { now ->
                if (now.sessions.isEmpty() && now.moving.isEmpty() && !now.hasFtp && !now.hasSsh) {
                    // If somebody has just asked for the service again, this does nothing.
                    stopSelf(lastStart)
                    return@collect
                }
                val works = now.moving.isNotEmpty() || now.hasFtp || now.hasSsh
                if (works != awake.isHeld) if (works) awake.acquire(HOURS) else awake.release()
                wifi?.let { if (works != it.isHeld) if (works) it.acquire() else it.release() }
                val lines = listOfNotNull(
                    if (now.moving.isEmpty()) null else now.moving.last().let { first -> (if (first.isUpload) "Uploading " else "Downloading ") + (if (now.moving.size == 1) first.name else "${now.moving.size} items") },
                    progressText(now.moving).ifEmpty { null },
                    if (now.sessions.isEmpty()) null else if (now.sessions.size == 1) "Terminal on ${now.sessions[0].remote.title}" else "${now.sessions.size} terminals",
                    if (now.hasFtp) "FTP server is on" else null,
                    if (now.hasSsh) "SSH server is on" else null,
                )
                val text = lines.joinToString("\n")
                val isIdle = now.sessions.isEmpty() && now.moving.isEmpty()
                if (text != shown) notifications.notify(NUMBER, notification(text, if (isIdle && !now.hasSsh) "FTP_SERVER" else if (isIdle && !now.hasFtp) "SSH_SERVER" else "REMOTES", now.moving))
                shown = text
                // Android drops notifications that change too often.
                delay(1000)
            }
        }
    }

    private class Busy(val sessions: List<TerminalSession>, val moving: List<Transfer>, val hasFtp: Boolean, val hasSsh: Boolean)

    /** @param moving what a bar shows the progress of */
    private fun notification(text: String, page: String, moving: List<Transfer> = emptyList()): Notification {
        val open = PendingIntent.getActivity(this, 20, Intent(this, MainActivity::class.java).putExtra(MainActivity.PAGE, page).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 21, Intent(this, RemoteService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val part = partOf(moving)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_monitor).setContentTitle(text.substringBefore('\n')).setContentText(text.substringAfter('\n', "").replace("\n", " · ").ifEmpty { "Tap to open" }).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(if (moving.isEmpty()) Notification.CATEGORY_SERVICE else Notification.CATEGORY_PROGRESS).apply { if (moving.isNotEmpty()) setProgress(1000, ((part ?: 0f) * 1000).toInt(), part == null) }
            .addAction(Notification.Action.Builder(null, "Disconnect", stop).build()).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        if (intent?.action == STOP) hub.stopEverything()
        if (!hub.isBusy) stopSelf(startId)
        // Nothing could be picked up again after Android has ended the app.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (awake.isHeld) awake.release()
        wifi?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "remote"
        const val NUMBER = 40
        const val STOP = "stop"
        const val HOURS = 12 * 3_600_000L
    }
}
