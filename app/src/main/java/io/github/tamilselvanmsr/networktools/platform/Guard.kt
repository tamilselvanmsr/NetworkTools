package io.github.tamilselvanmsr.networktools.platform

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import io.github.tamilselvanmsr.networktools.core.capture.CaptureFormat
import io.github.tamilselvanmsr.networktools.core.capture.CaptureWriter
import io.github.tamilselvanmsr.networktools.core.capture.Firewall
import io.github.tamilselvanmsr.networktools.core.capture.Flow
import io.github.tamilselvanmsr.networktools.core.capture.FlowLog
import io.github.tamilselvanmsr.networktools.core.capture.NameCache
import io.github.tamilselvanmsr.networktools.core.capture.Rule
import io.github.tamilselvanmsr.networktools.core.capture.RuleKind
import io.github.tamilselvanmsr.networktools.core.capture.Verdict

/** What to keep of the packets that pass. */
data class CaptureOrder(val format: CaptureFormat, /** The package of the only app to look at. Empty for all of them. */ val app: String, /** How many bytes to keep of each packet. */ val most: Int, /** The size at which the file is full. */ val limit: Long)

/** What the monitor has seen since it was turned on. The last session stays to look at after it has been turned off. */
class Session(val started: Long = System.currentTimeMillis()) {
    val log = FlowLog()
    val names = NameCache()

    /** 0 while it goes on. */
    var ended by mutableStateOf(0L)
        internal set
}

/** The packets that are being kept, or were until a moment ago. */
class Recording(val order: CaptureOrder, val writer: CaptureWriter, val started: Long = System.currentTimeMillis())

/** A harmful host that an app wanted to reach. */
data class Discovery(val time: Long, val app: String, val packageName: String, val host: String, val feed: String, val blocked: Boolean) {
    fun toLine(): String = listOf(time, app, packageName, host, feed, blocked).joinToString("\t") { it.toString().replace(Regex("[\t\n]"), " ") }

    companion object {
        fun parse(line: String): Discovery? = line.split('\t').takeIf { it.size == 6 }?.let { Discovery(it[0].toLongOrNull() ?: return null, it[1], it[2], it[3], it[4], it[5] == "true") }
    }
}

/**
 * What the traffic monitor is wanted for, and what it reports. The screens and the monitor's service share it: a screen says what
 * should happen, and the service sees to it.
 */
class Guard(private val context: Context, private val store: Store, private val unlocker: Unlocker, val lists: ThreatLists) {
    /** The capture that somebody has asked for. */
    var order by mutableStateOf<CaptureOrder?>(null)
        private set
    var firewallOn by mutableStateOf(unlocker.isUnlocked && store.flag("firewall", false))
        private set
    var detectionOn by mutableStateOf(unlocker.isUnlocked && store.flag("detection", false))
        private set

    /** Whether harmful hosts are kept away as well as reported. */
    var blocksThreats by mutableStateOf(store.flag("threats.block", true))
        private set
    var rules by mutableStateOf(store.lines("rules").mapNotNull(Rule::parse))
        private set

    /** Hosts and addresses that somebody trusts although a list names them. */
    var trusted by mutableStateOf(store.lines("threats.trusted").toSet())
        private set
    var discoveries by mutableStateOf(store.lines("threats.found").mapNotNull(Discovery::parse))
        private set

    var isRunning by mutableStateOf(false)
        internal set
    var session by mutableStateOf<Session?>(null)
        internal set
    var recording by mutableStateOf<Recording?>(null)
        internal set

    /** Why the monitor stopped by itself or could not start. */
    var problem by mutableStateOf<String?>(null)
        internal set

    /** The DNS servers that questions really go to. */
    var dnsServers by mutableStateOf<List<String>>(emptyList())
        internal set

    /** The provider that answers all DNS questions over an encrypted connection. The monitor cannot read those. Empty if Android uses the network's servers. */
    var privateDns by mutableStateOf("")
        internal set

    @Volatile private var firewall = Firewall(rules)

    /** Starts counting anew. The numbers of the connections do so as well, so packets that were kept before would seem to belong to the wrong ones. */
    internal fun begin(): Session {
        recording = null
        return Session().also { session = it }
    }

    val isCapturing: Boolean get() = order != null
    val isWanted: Boolean get() = order != null || firewallOn || detectionOn

    /** The question that Android asks before an app may see the traffic. Null once it has been answered with yes. */
    fun consent(): Intent? = VpnService.prepare(context)

    /** Whether to ask for the permission to show the monitor's notification. Comes up only once: without it, everything works all the same. */
    fun shouldAskForNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < 33 || context.applicationInfo.targetSdkVersion < 33 || store.flag("asked.notifications", false)) return false
        store.setFlag("asked.notifications", true)
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    }

    /** Needs [consent], like everything else that turns the monitor on. */
    fun capture(order: CaptureOrder) {
        this.order = order
        follow()
    }

    fun endCapture() {
        order = null
        follow()
    }

    fun turnFirewall(on: Boolean) {
        if (on && !unlocker.isUnlocked) return
        firewallOn = on
        store.setFlag("firewall", on)
        follow()
    }

    fun turnDetection(on: Boolean) {
        if (on && !unlocker.isUnlocked) return
        detectionOn = on
        store.setFlag("detection", on)
        follow()
    }

    /** Ends everything that the monitor is wanted for. */
    fun turnOff() {
        clear()
        follow()
    }

    private fun clear() {
        order = null
        firewallOn = false
        detectionOn = false
        store.setFlag("firewall", false)
        store.setFlag("detection", false)
    }

    fun blockThreats(on: Boolean) {
        blocksThreats = on
        store.setFlag("threats.block", on)
        follow()
    }

    /** Whether somebody trusts this host, or a domain that it belongs to. */
    fun isTrusted(host: String): Boolean = Firewall.parentsOf(host).any { it in trusted }

    /** Goes for everything below [host] as well. */
    fun trust(host: String) {
        trusted = trusted + host
        store.setLines("threats.trusted", trusted.toList())
        follow()
    }

    fun distrust(host: String) {
        trusted = trusted - Firewall.parentsOf(host).toSet()
        store.setLines("threats.trusted", trusted.toList())
        follow()
    }

    /** Takes the place of any other rule about the same thing. A rule that applies nowhere is a rule less. */
    fun setRule(rule: Rule) = changeRules(rules.filterNot { it.kind == rule.kind && it.value == rule.value } + listOf(rule).filter { it.onWifi || it.onMobile })

    fun removeRule(rule: Rule) = changeRules(rules - rule)

    fun ruleFor(kind: RuleKind, value: String): Rule? = rules.firstOrNull { it.kind == kind && it.value == value }

    private fun changeRules(changed: List<Rule>) {
        rules = changed
        firewall = Firewall(changed)
        store.setLines("rules", changed.map { it.toLine() })
        if (firewallOn) follow()
    }

    fun clearDiscoveries() {
        discoveries = emptyList()
        store.setLines("threats.found", emptyList())
    }

    /** Starts the monitor where it was left on, for instance after the phone has restarted. */
    fun resume() {
        if (isWanted && !isRunning && runCatching { consent() }.getOrNull() == null) follow()
    }

    /** Tells the service to look at what is wanted now. */
    private fun follow() {
        problem = null
        val service = Intent(context, CaptureService::class.java)
        runCatching { if (isRunning) context.startService(service) else if (isWanted) ContextCompat.startForegroundService(context, service) }.onFailure { problem = "Android did not let the monitor start. Try again with the app open." }
    }

    /** What the rules say about a connection. */
    internal fun judge(flow: Flow, onMobile: Boolean): Verdict? {
        if (firewallOn) firewall.match(flow, onMobile)?.let { return Verdict(it.reason, blocks = true) }
        if (!detectionOn || isTrusted(flow.host) || flow.address in trusted) return null
        val feed = lists.match(flow.host, flow.remote) ?: return null
        return Verdict("Known for harm: ${feed.title.lowercase()}", blocksThreats, isThreat = true)
    }

    /** Writes a discovery down. False if the same one was made within the last hour. */
    internal fun report(discovery: Discovery): Boolean {
        // Nobody can tell whose pings are whose. If an app has just asked for the same host, they are hardly somebody else's.
        if (discoveries.any { it.host == discovery.host && (it.packageName == discovery.packageName || discovery.packageName.isEmpty()) && discovery.time - it.time < 60 * 60 * 1000 }) return false
        discoveries = (listOf(discovery) + discoveries).take(200)
        store.setLines("threats.found", discoveries.map { it.toLine() })
        return true
    }

    /** The service cannot go on. Switches that stay on without anything behind them would be a lie. */
    internal fun drop(reason: String) {
        clear()
        problem = reason
    }
}
