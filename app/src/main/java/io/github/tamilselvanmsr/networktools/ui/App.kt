package io.github.tamilselvanmsr.networktools.ui

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.DriveFolderUpload
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import io.github.tamilselvanmsr.networktools.ui.screens.AccessPointScreen
import io.github.tamilselvanmsr.networktools.ui.screens.BluetoothScreen
import io.github.tamilselvanmsr.networktools.ui.screens.CaptureScreen
import io.github.tamilselvanmsr.networktools.ui.screens.CellScreen
import io.github.tamilselvanmsr.networktools.ui.screens.ConnectionScreen
import io.github.tamilselvanmsr.networktools.ui.screens.DeviceScreen
import io.github.tamilselvanmsr.networktools.ui.screens.DnsScreen
import io.github.tamilselvanmsr.networktools.ui.screens.FilesScreen
import io.github.tamilselvanmsr.networktools.ui.screens.FindScreen
import io.github.tamilselvanmsr.networktools.ui.screens.FirewallScreen
import io.github.tamilselvanmsr.networktools.ui.screens.FtpServerScreen
import io.github.tamilselvanmsr.networktools.ui.screens.GadgetScreen
import io.github.tamilselvanmsr.networktools.ui.screens.HomeScreen
import io.github.tamilselvanmsr.networktools.ui.screens.HomeTab
import io.github.tamilselvanmsr.networktools.ui.screens.InfoScreen
import io.github.tamilselvanmsr.networktools.ui.screens.InfraredScreen
import io.github.tamilselvanmsr.networktools.ui.screens.IperfScreen
import io.github.tamilselvanmsr.networktools.ui.screens.JournalScreen
import io.github.tamilselvanmsr.networktools.ui.screens.KeyboardScreen
import io.github.tamilselvanmsr.networktools.ui.screens.KeysScreen
import io.github.tamilselvanmsr.networktools.ui.screens.LanModel
import io.github.tamilselvanmsr.networktools.ui.screens.LanScreen
import io.github.tamilselvanmsr.networktools.ui.screens.LearnScreen
import io.github.tamilselvanmsr.networktools.ui.screens.MalwareScreen
import io.github.tamilselvanmsr.networktools.ui.screens.NearbyScreen
import io.github.tamilselvanmsr.networktools.ui.screens.PacketScreen
import io.github.tamilselvanmsr.networktools.ui.screens.PingScreen
import io.github.tamilselvanmsr.networktools.ui.screens.PortsScreen
import io.github.tamilselvanmsr.networktools.ui.screens.PresenceScreen
import io.github.tamilselvanmsr.networktools.ui.screens.ProblemsScreen
import io.github.tamilselvanmsr.networktools.ui.screens.SavedWifiScreen
import io.github.tamilselvanmsr.networktools.ui.screens.SceneScreen
import io.github.tamilselvanmsr.networktools.ui.screens.ServerScreen
import io.github.tamilselvanmsr.networktools.ui.screens.SimScreen
import io.github.tamilselvanmsr.networktools.ui.screens.SpeedScreen
import io.github.tamilselvanmsr.networktools.ui.screens.SshServerScreen
import io.github.tamilselvanmsr.networktools.ui.screens.StoredScreen
import io.github.tamilselvanmsr.networktools.ui.screens.SubnetScreen
import io.github.tamilselvanmsr.networktools.ui.screens.TerminalScreen
import io.github.tamilselvanmsr.networktools.ui.screens.TowerScreen
import io.github.tamilselvanmsr.networktools.ui.screens.TraceScreen
import io.github.tamilselvanmsr.networktools.ui.screens.UnlockScreen
import io.github.tamilselvanmsr.networktools.ui.screens.UsageScreen
import io.github.tamilselvanmsr.networktools.ui.screens.WakeScreen
import io.github.tamilselvanmsr.networktools.ui.screens.WebScreen
import io.github.tamilselvanmsr.networktools.ui.screens.WhoisScreen
import io.github.tamilselvanmsr.networktools.ui.screens.WidgetsScreen
import io.github.tamilselvanmsr.networktools.ui.screens.WifiMapScreen
import io.github.tamilselvanmsr.networktools.ui.screens.WifiScreen
import io.github.tamilselvanmsr.networktools.ui.screens.WishScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

enum class ToolGroup(val title: String) { DISCOVER("Discover"), PROTECT("Watch and protect"), MEASURE("Measure"), LOOK_UP("Look up") }

@Suppress("DEPRECATION")
enum class Tool(val title: String, val summary: String, val icon: ImageVector, val group: ToolGroup?) {
    HOME("Network Tools", "", Icons.Rounded.Lan, null),
    LAN("Local network", "Every device, by name and address", Icons.Rounded.Lan, ToolGroup.DISCOVER),
    PORTS("Port scanner", "Open ports and what runs on them", Icons.Rounded.Radar, ToolGroup.DISCOVER),
    WIFI("Wi-Fi scanner", "Networks in reach, and your saved ones", Icons.Rounded.Wifi, ToolGroup.DISCOVER),
    SAVED_WIFI("Saved networks", "", Icons.Rounded.Password, null),
    PRESENCE("Who's home", "Tells when a device connects or leaves", Icons.Rounded.Home, ToolGroup.DISCOVER),
    FIND("Find my device", "Warmer, colder: earbuds, watch and more", Icons.Rounded.Vibration, ToolGroup.DISCOVER),
    CELLS("Cell towers", "Base stations, bands and signal", Icons.Rounded.CellTower, ToolGroup.DISCOVER),
    CAPTURE("Packet capture", "Every connection and packet of your apps", Icons.Rounded.Sensors, ToolGroup.PROTECT),
    USAGE("App data usage", "Download and upload by app", Icons.Rounded.DataUsage, ToolGroup.PROTECT),
    FIREWALL("Firewall", "Keep apps, hosts and ports offline", Icons.Rounded.Shield, ToolGroup.PROTECT),
    MALWARE("Malware detection", "Warns of harmful hosts and blocks them", Icons.Rounded.GppMaybe, ToolGroup.PROTECT),
    WIFI_MAP("Wi-Fi map of my home", "Where the signal is weak", Icons.Rounded.Map, ToolGroup.MEASURE),
    PING("Ping", "Latency, jitter and loss", Icons.Rounded.NetworkPing, ToolGroup.MEASURE),
    TRACE("Traceroute", "The path to a host, hop by hop", Icons.Rounded.Route, ToolGroup.MEASURE),
    SPEED("Speed test", "Download, upload, latency", Icons.Rounded.Speed, ToolGroup.MEASURE),
    IPERF("iPerf3", "Throughput between two devices", Icons.Rounded.SwapVert, ToolGroup.MEASURE),
    INFO("Connection info", "Addresses, gateway, public IP", Icons.Rounded.Info, ToolGroup.LOOK_UP),
    DNS("DNS lookup", "Records from any server", Icons.Rounded.Dns, ToolGroup.LOOK_UP),
    WHOIS("Whois and IP", "Who owns a domain or address", Icons.Rounded.ManageSearch, ToolGroup.LOOK_UP),
    WEB("Web inspector", "Headers, certificate, TLS", Icons.Rounded.TravelExplore, ToolGroup.LOOK_UP),
    SUBNET("Subnet calculator", "Ranges, masks and splits", Icons.Rounded.Calculate, ToolGroup.LOOK_UP),
    WAKE("Wake-on-LAN", "Switch on a sleeping computer", Icons.Rounded.PowerSettingsNew, ToolGroup.LOOK_UP),
    PROBLEMS("Problem reports", "Why the app has stopped or stumbled", Icons.Rounded.BugReport, ToolGroup.LOOK_UP),
    INFRARED("Infrared remotes", "Find the remote for a device by its brand", Icons.Rounded.SettingsRemote, null),
    LEARN("Own remote", "Teach the app a remote control", Icons.Rounded.Sensors, null),
    BLUETOOTH("Bluetooth device", "", Icons.Rounded.Bluetooth, null),
    KEYBOARD("Phone as keyboard", "Keyboard, mouse and remote over Bluetooth", Icons.Rounded.Keyboard, null),
    GADGET("Device", "", Icons.Rounded.SettingsRemote, null),
    LOG("Developer log", "Every signal, code and port", Icons.Rounded.Terminal, null),
    SCENE("Scene", "", Icons.Rounded.AutoAwesome, null),
    WISH("Device in a scene", "", Icons.Rounded.AutoAwesome, null),
    WIDGETS("Home screen widgets", "Control devices and watch the network from the home screen", Icons.Rounded.Widgets, null),
    NEARBY("Servers nearby", "What this network has to offer", Icons.Rounded.TravelExplore, null),
    SSH_SERVER("SSH server", "Log in to this phone from a PC", Icons.Rounded.SettingsRemote, null),
    FTP_SERVER("FTP server", "Reach this phone's files from a PC", Icons.Rounded.DriveFolderUpload, null),
    KEYS("SSH keys", "Create, keep and share keys", Icons.Rounded.Key, null),
    DEVICE("Device", "", Icons.Rounded.Lan, null),
    CONNECTION("Connection", "", Icons.Rounded.Sensors, null),
    PACKET("Packet", "", Icons.Rounded.Sensors, null),
    STORED("Stored capture", "", Icons.Rounded.Sensors, null),
    ACCESS_POINT("Wi-Fi network", "", Icons.Rounded.Wifi, null),
    TOWER("Cell", "", Icons.Rounded.CellTower, null),
    SIM("SIM", "", Icons.Rounded.CellTower, null),
    UNLOCK("Unlock", "", Icons.Rounded.Key, null),
    SERVER("Server", "", Icons.Rounded.Storage, null),
    FILES("Files", "", Icons.Rounded.Storage, null),
    SHELL("Terminal", "", Icons.Rounded.Terminal, null),
}

/** One visited page. The id tells a new visit with new input from coming back to an old one. */
data class Entry(val id: Int, val tool: Tool, val argument: String)

typealias Open = (tool: Tool, argument: String) -> Unit

private val stackSaver = listSaver<List<Entry>, String>(
    save = { stack -> stack.map { "${it.id}|${it.tool.name}|${it.argument}" } },
    // After an update there may be a page less.
    restore = { saved -> saved.mapNotNull { text -> text.split('|', limit = 3).let { (id, name, argument) -> Tool.entries.firstOrNull { it.name == name }?.let { Entry(id.toInt(), it, argument) } } }.ifEmpty { listOf(Entry(0, Tool.HOME, "")) } },
)

/** Where a notification leads to: the name of a page, or of a tab of the front page, and what to show there. */
data class Destination(val page: String, val argument: String = "")

/** @param asked where to go first, until [onShown] */
@Composable
fun App(asked: Destination? = null, onShown: () -> Unit = {}) {
    var stack by rememberSaveable(stateSaver = stackSaver) { mutableStateOf(listOf(Entry(0, Tool.HOME, ""))) }
    // Every visit has a number of its own, also after going back. Pages tell by it whether they have been given something new.
    var visits by rememberSaveable { mutableIntStateOf(0) }
    var tab by rememberSaveable { mutableStateOf(HomeTab.OVERVIEW) }
    val holder = rememberSaveableStateHolder()
    val open: Open = { tool, argument -> stack = stack + Entry(++visits, tool, argument) }
    /** For a form that has done its work: coming back leads to where it was opened. */
    val swap: Open = { tool, argument ->
        holder.removeState(stack.last().id)
        stack = stack.dropLast(1) + Entry(++visits, tool, argument)
    }
    val goBack = {
        if (stack.size > 1) {
            holder.removeState(stack.last().id)
            stack = stack.dropLast(1)
        }
    }
    // In a list of files, back leads to the folder above first. Two handlers at once would compete after a visit to another app.
    BackHandler(enabled = stack.size > 1 && stack.last().tool != Tool.FILES, onBack = goBack)
    LaunchedEffect(asked) {
        if (asked == null) return@LaunchedEffect
        val page = Tool.entries.firstOrNull { it.name == asked.page }
        if (page != null) {
            if (stack.last().tool != page || stack.last().argument != asked.argument && asked.argument.isNotEmpty()) open(page, asked.argument)
        } else if (asked.page != HomeTab.SERVERS.name && HomeTab.entries.any { it.name == asked.page }) {
            stack.drop(1).forEach { holder.removeState(it.id) }
            stack = stack.take(1)
            tab = HomeTab.valueOf(asked.page)
        } else if (stack.none { it.tool == Tool.FILES || it.tool == Tool.SHELL }) {
            // Whoever has files or a terminal open is where the notification leads to anyway.
            stack.drop(1).forEach { holder.removeState(it.id) }
            stack = stack.take(1)
            tab = HomeTab.SERVERS
        }
        onShown()
    }
    val overview: OverviewModel = viewModel()
    val lan: LanModel = viewModel()
    val shown = stack.last().tool
    val problems = (LocalContext.current.applicationContext as NetworkToolsApp).problems
    SideEffect { problems.page = if (shown == Tool.HOME) "HOME ${tab.name}" else shown.name }
    // Both only work while a page that shows them is in front, and stop with the app.
    LifecycleStartEffect(shown, overview) {
        val job = if (shown == Tool.HOME || shown == Tool.DEVICE || shown == Tool.INFO) lifecycleScope.launch(Problems.handler) { overview.watch(dashboard = shown == Tool.HOME) } else null
        onStopOrDispose { job?.cancel() }
    }
    val local = shown == Tool.HOME || shown == Tool.LAN || shown == Tool.DEVICE || shown == Tool.NEARBY || shown == Tool.SERVER || shown == Tool.WIFI || shown == Tool.ACCESS_POINT
    LifecycleStartEffect(local, lan) {
        val job = if (local) lifecycleScope.launch(Problems.handler) { lan.watch() } else null
        onStopOrDispose { job?.cancel() }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            targetState = stack.last(),
            contentKey = { it.id },
            transitionSpec = {
                val forward = targetState.id > initialState.id
                (fadeIn() + slideInHorizontally { if (forward) it / 10 else -it / 10 }) togetherWith (fadeOut() + slideOutHorizontally { if (forward) -it / 10 else it / 10 })
            },
            label = "page",
        ) { entry ->
            // A page that is already on its way out has no say any more.
            val back = { if (stack.last().id == entry.id) goBack() }
            holder.SaveableStateProvider(entry.id) {
                when (entry.tool) {
                    Tool.HOME -> HomeScreen(open, overview, lan, tab) { tab = it }
                    Tool.LAN -> LanScreen(back, open, lan)
                    Tool.DEVICE -> DeviceScreen(entry.argument, back, open, lan, overview)
                    Tool.PORTS -> PortsScreen(entry, back, open)
                    Tool.WIFI -> WifiScreen(back, open, lan)
                    Tool.ACCESS_POINT -> AccessPointScreen(entry.argument, back, open, lan)
                    Tool.CELLS -> CellScreen(back, open)
                    Tool.PROBLEMS -> ProblemsScreen(back)
                    Tool.SAVED_WIFI -> SavedWifiScreen(entry.argument, back, open)
                    Tool.TOWER -> TowerScreen(entry.argument, back)
                    Tool.SIM -> SimScreen(entry.argument.toInt(), back, open)
                    Tool.INFRARED -> InfraredScreen(entry, back, swap)
                    Tool.LEARN -> LearnScreen(entry, back, swap)
                    Tool.KEYBOARD -> KeyboardScreen(back, open)
                    Tool.GADGET -> GadgetScreen(entry.argument, back, open)
                    Tool.BLUETOOTH -> BluetoothScreen(entry.argument, back, open)
                    Tool.LOG -> JournalScreen(entry.argument, back)
                    Tool.WIDGETS -> WidgetsScreen(back)
                    Tool.SCENE -> SceneScreen(entry, back, open)
                    Tool.WISH -> WishScreen(entry.argument, back)
                    Tool.PRESENCE -> PresenceScreen(entry.argument, back, open)
                    Tool.FIND -> FindScreen(entry.argument, back, open)
                    Tool.WIFI_MAP -> WifiMapScreen(back)
                    Tool.NEARBY -> NearbyScreen(back, open, lan)
                    Tool.FTP_SERVER -> FtpServerScreen(back)
                    Tool.SSH_SERVER -> SshServerScreen(back, open)
                    Tool.KEYS -> KeysScreen(back)
                    Tool.SERVER -> ServerScreen(entry, back, swap, lan)
                    Tool.FILES -> FilesScreen(entry, back, open, swap)
                    Tool.SHELL -> TerminalScreen(entry.argument, back, swap)
                    Tool.CAPTURE -> CaptureScreen(back, open)
                    Tool.CONNECTION -> ConnectionScreen(entry.argument, back, open)
                    Tool.PACKET -> PacketScreen(entry.argument, back, open)
                    Tool.STORED -> StoredScreen(entry.argument, back, open)
                    Tool.USAGE -> UsageScreen(back)
                    Tool.FIREWALL -> FirewallScreen(back, open)
                    Tool.MALWARE -> MalwareScreen(back, open)
                    Tool.UNLOCK -> UnlockScreen(back)
                    Tool.PING -> PingScreen(entry, back)
                    Tool.TRACE -> TraceScreen(entry, back, open)
                    Tool.SPEED -> SpeedScreen(back)
                    Tool.IPERF -> IperfScreen(back)
                    Tool.INFO -> InfoScreen(back, open, overview)
                    Tool.DNS -> DnsScreen(entry, back)
                    Tool.WHOIS -> WhoisScreen(entry, back)
                    Tool.WEB -> WebScreen(entry, back)
                    Tool.SUBNET -> SubnetScreen(back)
                    Tool.WAKE -> WakeScreen(entry, back)
                }
            }
        }
    }
}

/** Runs one job at a time and outlives the page, so a scan carries on while other tools are open. */
abstract class ToolModel(application: Application) : AndroidViewModel(application) {
    protected val services = (application as NetworkToolsApp).services

    var running by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        protected set

    private var job: Job? = null
    private var lastEntry = -1

    fun arrive(entry: Entry) {
        if (entry.id == lastEntry) return
        lastEntry = entry.id
        if (entry.argument.isNotEmpty()) accept(entry.argument) else welcome()
    }

    /** Somebody opens the page without wanting anything in particular. */
    protected open fun welcome() = Unit

    protected open fun accept(argument: String) = Unit

    protected fun begin(block: suspend CoroutineScope.() -> Unit) {
        job?.cancel()
        error = null
        running = true
        job = viewModelScope.launch(Problems.handler) {
            val current = coroutineContext.job
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.friendly()
            } finally {
                if (job === current || job == null) running = false
            }
        }
    }

    fun stop() {
        job?.cancel()
        running = false
    }
}

@Composable
fun Arrive(model: ToolModel, entry: Entry) = LaunchedEffect(entry.id) { model.arrive(entry) }

/** Long scans would otherwise be cut short when the screen turns off. */
@Composable
fun KeepAwake(active: Boolean) {
    val view = LocalView.current
    DisposableEffect(active) {
        view.keepScreenOn = active
        onDispose { view.keepScreenOn = false }
    }
}
