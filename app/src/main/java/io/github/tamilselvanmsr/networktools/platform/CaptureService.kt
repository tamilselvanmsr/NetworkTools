package io.github.tamilselvanmsr.networktools.platform

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import io.github.tamilselvanmsr.networktools.BuildConfig
import io.github.tamilselvanmsr.networktools.MainActivity
import io.github.tamilselvanmsr.networktools.R
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.capture.CaptureWriter
import io.github.tamilselvanmsr.networktools.core.capture.Flow
import io.github.tamilselvanmsr.networktools.core.capture.FlowApp
import io.github.tamilselvanmsr.networktools.core.capture.PacketSink
import io.github.tamilselvanmsr.networktools.core.capture.Proto
import io.github.tamilselvanmsr.networktools.core.capture.SocketTable
import io.github.tamilselvanmsr.networktools.core.capture.Tun
import io.github.tamilselvanmsr.networktools.core.capture.Tunnel
import io.github.tamilselvanmsr.networktools.core.capture.TunnelHost
import io.github.tamilselvanmsr.networktools.core.capture.Verdict
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import java.io.File
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The traffic monitor. It uses Android's VPN interface to stand between the apps and the internet, which needs no root. There is
 * no VPN server: from here everything goes straight to where the apps wanted it to go.
 */
class CaptureService : VpnService(), TunnelHost {
    /** What can only be changed by setting up the tunnel again. */
    private data class Shape(val app: String, val ipv6: Boolean, val servers: Int)

    private class Line(val tunnel: Tunnel, val shape: Shape, val worker: Thread)

    private val services by lazy { (application as NetworkToolsApp).services }
    private val guard get() = services.guard
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + Problems.handler)
    private val orders = Channel<Unit>(Channel.CONFLATED)
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    @Volatile private var line: Line? = null
    @Volatile private var onMobile = false
    @Volatile private var hasIpv6 = false
    @Volatile override var dnsServers: List<InetSocketAddress> = emptyList()
        private set

    /** Android itself has started the monitor, as its settings say, and wants it to stay. */
    @Volatile private var isPermanent = false
    @Volatile private var lastStart = 0
    private var shownText = ""

    /** Keeps an eye on the network below, which changes when the phone leaves its Wi-Fi. */
    private inner class Watcher : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = glance()
        override fun onLost(network: Network) = glance()
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = glance()
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = glance()

        private fun glance() {
            changes.trySend(Unit)
        }
    }

    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val watchers = listOf(Watcher(), Watcher())

    /**
     * Finds out what the network below is like. The callbacks cannot say: to an app with a VPN of its own, Android presents that one
     * as the network in use, although this app does not go through it.
     */
    private fun look() {
        val network = connectivity.activeNetwork ?: return
        val link = connectivity.getLinkProperties(network) ?: return
        val capabilities = connectivity.getNetworkCapabilities(network)?.takeUnless { it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) } ?: return
        guard.privateDns = if (Build.VERSION.SDK_INT >= 28) link.privateDnsServerName.orEmpty() else ""
        val servers = link.dnsServers.map { InetSocketAddress(it, 53) }.ifEmpty { fallback }
        val ipv6 = link.linkAddresses.any { item -> item.address.let { it is Inet6Address && !it.isLinkLocalAddress && !it.isSiteLocalAddress } } && link.routes.any { it.isDefaultRoute && it.destination.address is Inet6Address }
        val mobile = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        if (servers == dnsServers && ipv6 == hasIpv6 && mobile == onMobile) return
        dnsServers = servers
        hasIpv6 = ipv6
        onMobile = mobile
        guard.dnsServers = servers.mapNotNull { it.address?.hostAddress?.substringBefore('%') }
        orders.trySend(Unit)
    }

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(NotificationChannel(MONITOR, "Traffic monitor", NotificationManager.IMPORTANCE_LOW).apply { description = "Shown while packets are captured or the firewall is on" })
        notifications.createNotificationChannel(NotificationChannel(WARNINGS, "Warnings", NotificationManager.IMPORTANCE_HIGH).apply { description = "Apps that contact harmful hosts, and a firewall that had to stop" })
        dnsServers = fallback
        attempt { look() }
        attempt { connectivity.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), watchers[0]) }
        attempt { connectivity.registerDefaultNetworkCallback(watchers[1]) }
        scope.launch {
            for (change in changes) {
                attempt { look() }
                // Android may still have been in the middle of it.
                delay(1000)
                attempt { look() }
            }
        }
        scope.launch(Dispatchers.IO) {
            for (order in orders) {
                try {
                    follow()
                } catch (problem: Exception) {
                    Log.e(TAG, "The monitor could not be set up", problem)
                    guard.drop(problem.message ?: "The monitor could not be set up.")
                    finish()
                }
            }
        }
        scope.launch(Dispatchers.IO) {
            var seconds = 0
            while (true) {
                delay(1000)
                attempt {
                    guard.recording?.writer?.flush()
                    if (++seconds % 3 == 0) show()
                }
            }
        }
        scope.launch(Dispatchers.IO) {
            while (true) {
                delay(30 * 60 * 1000L)
                if (guard.detectionOn) attempt { refreshLists() }
            }
        }
    }

    /** Harmful hosts come and go by the hour. Apart from the first time, updates wait for a network without a data limit. */
    private suspend fun refreshLists() {
        val lists = guard.lists
        lists.load()
        if (!lists.needsUpdate || !lists.isEmpty && connectivity.isActiveNetworkMetered) return
        lists.update(force = false)
        line?.tunnel?.reconsider()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        // Android wants to see the notification at once, whatever comes next.
        // Without the permission for VPNs, which another VPN app may have taken, it may not come back in the background.
        if (attempt { startForeground(MONITOR_ID, notification()) } == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        when (intent?.action) {
            END_CAPTURE -> guard.endCapture()
            TURN_OFF -> guard.turnOff()
            SERVICE_INTERFACE -> isPermanent = true
        }
        orders.trySend(Unit)
        return START_STICKY
    }

    /** Brings what is running in line with what is wanted. */
    private suspend fun follow() {
        if (Build.VERSION.SDK_INT >= 29) isPermanent = isAlwaysOn
        if (!guard.isWanted && !isPermanent) return finish()
        if (guard.detectionOn) {
            guard.lists.load()
            scope.launch(Dispatchers.IO) { refreshLists() }
        }
        val order = guard.order
        val shape = Shape(if (guard.firewallOn || guard.detectionOn || isPermanent) "" else order?.app.orEmpty(), hasIpv6, dnsServers.size.coerceIn(1, NAME_SERVERS.size))
        if (line?.shape != shape || line?.worker?.isAlive != true) connect(shape)
        val recording = guard.recording
        if (recording != null && recording.order !== order) recording.writer.finish(guard.session?.names?.all().orEmpty())
        if (order != null && recording?.order !== order) {
            val writer = CaptureWriter(services.captures.create(order.format), order.format, order.most, "Network Tools ${BuildConfig.VERSION_NAME}", "Android ${Build.VERSION.RELEASE}, ${Build.MODEL}", order.limit)
            guard.recording = Recording(order, writer)
        }
        line?.tunnel?.apply {
            sink = if (order == null) null else sinkFor(guard.recording)
            reconsider()
        }
        show()
    }

    /** With a firewall on, all apps come through here, also while only one of them is being captured. */
    private fun sinkFor(recording: Recording?): PacketSink? {
        val writer = recording?.writer ?: return null
        val app = recording.order.app
        return if (app.isEmpty() || line?.shape?.app == app) writer else PacketSink { data, size, flow, outgoing, micros -> if (flow?.app?.packageName == app) writer.packet(data, size, flow, outgoing, micros) }
    }

    /** Sets up the tunnel. An old one makes way only when the new one stands, so that nothing gets past in between. */
    private fun connect(shape: Shape) {
        val session = guard.session?.takeIf { guard.isRunning } ?: guard.begin()
        val builder = Builder().setSession("Network Tools").setMtu(MTU).addAddress(NetworkMonitor.OWN_TUNNEL, 29).addRoute("0.0.0.0", 0).setConfigureIntent(openApp())
        for (server in NAME_SERVERS.take(shape.servers)) builder.addDnsServer(server)
        // Without IPv6 on the network below, apps that tried it would only lose time.
        if (shape.ipv6) builder.addAddress("fd00:6e74::1", 126).addRoute("::", 0)
        if (shape.app.isEmpty()) builder.addDisallowedApplication(packageName) else builder.addAllowedApplication(shape.app)
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)
        val descriptor = builder.establish() ?: throw IOException("Android did not allow the monitor. Start it once more and confirm the question that appears.")
        val before = line
        val tunnel = Tunnel(DescriptorTun(descriptor), this, session.log, session.names, NAME_SERVERS.map(InetAddress::getByName), MTU)
        before?.let(::disconnect)
        val worker = thread(name = "tunnel", isDaemon = true) {
            try {
                tunnel.run()
            } catch (problem: Throwable) {
                Log.e(TAG, "The tunnel broke down", problem)
            }
            // Ended by itself: Android took the interface away, or something is wrong with it.
            if (line?.tunnel === tunnel) orders.trySend(Unit)
        }
        line = Line(tunnel, shape, worker)
        guard.isRunning = true
    }

    private fun disconnect(line: Line) {
        line.tunnel.stop()
        line.worker.join(3_000)
    }

    private fun finish() {
        val last = line
        line = null
        last?.let(::disconnect)
        guard.recording?.writer?.finish(guard.session?.names?.all().orEmpty())
        guard.session?.let { if (it.ended == 0L) it.ended = System.currentTimeMillis() }
        guard.isRunning = false
        guard.privateDns = ""
        stopForeground(STOP_FOREGROUND_REMOVE)
        // Does nothing if somebody has asked for the monitor again in the meantime.
        stopSelf(lastStart)
    }

    override fun onRevoke() {
        val wasGuarding = guard.firewallOn || guard.detectionOn
        isPermanent = false
        guard.drop("Android ended the monitor. Another VPN app took over, or it was turned off in the settings.")
        if (wasGuarding) warn(REVOKED_ID, "The firewall is off", "Another VPN app took over, or it was turned off in the settings. Open Network Tools to turn it on again.", "FIREWALL")
        orders.trySend(Unit)
    }

    override fun onDestroy() {
        watchers.forEach { runCatching { connectivity.unregisterNetworkCallback(it) } }
        scope.cancel()
        // Android has ended the service without asking. What there is of the capture is worth keeping.
        if (line != null) thread { attempt { finish() } }
        super.onDestroy()
    }

    override fun appOf(flow: Flow): FlowApp? {
        if (!flow.hasPorts) return null
        val owner = if (Build.VERSION.SDK_INT >= 29) {
            connectivity.getConnectionOwnerUid(flow.protocol, InetSocketAddress(flow.local, flow.localPort), InetSocketAddress(flow.remote, flow.remotePort))
        } else {
            val table = if (flow.protocol == Proto.TCP) "tcp" else "udp"
            // Apps like to use IPv6 sockets for both versions.
            listOf("${table}6", table).firstNotNullOfOrNull { name -> runCatching { File("/proc/net/$name").useLines { SocketTable.ownerOf(it, flow.localPort, flow.remote.address, flow.remotePort) } }.getOrDefault(-1).takeIf { it >= 0 } } ?: -1
        }
        return services.apps.of(owner)
    }

    override fun judge(flow: Flow): Verdict? {
        val verdict = guard.judge(flow, onMobile)
        if (verdict?.isThreat == true) {
            val app = flow.app
            val name = flow.host.ifEmpty { flow.address }
            val isNew = guard.report(Discovery(System.currentTimeMillis(), app?.label ?: "Unknown app", app?.packageName.orEmpty(), name, verdict.reason, verdict.blocks))
            // The host comes first, because several warnings in a row show little more than their beginnings.
            if (isNew) warn(name.hashCode(), if (verdict.blocks) "Blocked: $name" else "Harmful host: $name", "${app?.label ?: "An unknown app"} ${if (verdict.blocks) "wanted to reach" else "has contacted"} it. ${verdict.reason}.", "MALWARE")
        }
        return verdict
    }

    override fun ping(target: InetAddress, sequence: Int, payload: ByteArray): ByteArray? = echo(target, sequence, payload, 5_000)

    private fun openApp(page: String = if (guard.isCapturing) "CAPTURE" else if (guard.firewallOn) "FIREWALL" else if (guard.detectionOn) "MALWARE" else "CAPTURE"): PendingIntent =
        PendingIntent.getActivity(this, page.hashCode(), Intent(this, MainActivity::class.java).putExtra(MainActivity.PAGE, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun command(action: String): PendingIntent = PendingIntent.getService(this, 0, Intent(this, CaptureService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    /** Nobody wants anything from the monitor at the moment. It only passes everything on, because Android's settings keep it there. */
    private val isIdle: Boolean get() = isPermanent && !guard.isWanted

    private fun title(): String {
        val guards = listOfNotNull("firewall".takeIf { guard.firewallOn }, "malware detection".takeIf { guard.detectionOn }).joinToString(" and ")
        return when {
            guard.isCapturing -> "Capturing packets"
            guards.isEmpty() -> "Traffic monitor"
            else -> guards.replaceFirstChar(Char::uppercase) + if (guard.firewallOn && guard.detectionOn) " are on" else " is on"
        }
    }

    private fun summary(): String {
        if (isIdle) return "Nothing is blocked or captured. Android keeps it running as Always-on VPN."
        val log = guard.session?.log ?: return "Starting"
        // What is cut off on a narrow screen should be what matters least.
        return listOfNotNull("${log.blocked} blocked".takeIf { log.blocked > 0 }, "↓ ${bytesText(log.receivedBytes)}  ↑ ${bytesText(log.sentBytes)}", "${log.total} connections").joinToString("  ·  ")
    }

    private fun notification(): Notification {
        val builder = Notification.Builder(this, MONITOR).setSmallIcon(R.drawable.ic_monitor).setContentTitle(title()).setContentText(summary()).setContentIntent(openApp()).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setCategory(Notification.CATEGORY_SERVICE)
        val (label, action) = if (guard.isCapturing) "Stop capture" to END_CAPTURE else "Turn off" to TURN_OFF
        if (!isIdle) builder.addAction(Notification.Action.Builder(null, label, command(action)).build())
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return builder.build()
    }

    /** Brings the notification up to date, if there is anything new to say. */
    private fun show() {
        val text = title() + summary()
        if (text == shownText) return
        shownText = text
        if (line != null) notifications.notify(MONITOR_ID, notification())
    }

    private fun warn(id: Int, title: String, text: String, page: String) =
        notifications.notify(id, Notification.Builder(this, WARNINGS).setSmallIcon(R.drawable.ic_monitor).setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(openApp(page)).setAutoCancel(true).build())

    private companion object {
        const val TAG = "NetworkTools"
        const val MONITOR = "monitor"
        const val WARNINGS = "warnings"
        const val MONITOR_ID = 1
        const val REVOKED_ID = 2
        const val END_CAPTURE = "end-capture"
        const val TURN_OFF = "turn-off"

        /** Larger packets mean fewer of them. They never leave the phone in this size. */
        const val MTU = 10_000

        /** The addresses that apps send their DNS questions to. They stand for the network's own servers. */
        val NAME_SERVERS = listOf("10.111.222.2", "10.111.222.3")
        val fallback = listOf(InetSocketAddress("1.1.1.1", 53), InetSocketAddress("8.8.8.8", 53))
    }
}

/** The file through which Android passes the packets of other apps. */
@SuppressLint("Recycle")
private class DescriptorTun(private val descriptor: ParcelFileDescriptor) : Tun {
    private val file = descriptor.fileDescriptor
    private val alarm = Os.pipe()
    private val waiting = arrayOf(pollFor(file), pollFor(alarm[0]))
    private val closed = AtomicBoolean()

    private fun pollFor(file: java.io.FileDescriptor) = StructPollfd().apply {
        fd = file
        events = OsConstants.POLLIN.toShort()
    }

    override fun read(into: ByteBuffer): Int {
        while (!closed.get()) {
            try {
                Os.poll(waiting, -1)
                if (waiting[1].revents.toInt() != 0) return -1
                if (waiting[0].revents.toInt() and OsConstants.POLLIN == 0) return -1
                val size = Os.read(file, into)
                if (size > 0) return size
            } catch (problem: ErrnoException) {
                if (problem.errno != OsConstants.EAGAIN && problem.errno != OsConstants.EINTR) return -1
            }
        }
        return -1
    }

    override fun write(packet: ByteBuffer) {
        try {
            Os.write(file, packet)
        } catch (_: ErrnoException) {
            // Lost, as packets may be. If the interface is gone, reading ends as well.
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { Os.write(alarm[1], byteArrayOf(1), 0, 1) }
        // The reader may still be waiting on these for a moment.
        thread(isDaemon = true) {
            Thread.sleep(500)
            alarm.forEach { runCatching { Os.close(it) } }
        }
        runCatching { descriptor.close() }
    }
}

/** Android ends every app when the phone restarts or the app is updated. The firewall and the malware detection come back by themselves. */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val services = (context.applicationContext as NetworkToolsApp).services
        services.guard.resume()
        services.nearby.resume()
        services.home.resume()
        // The clock forgets everything when the phone restarts.
        later(context, 20_000) { it.scenes.arm() }
    }
}
