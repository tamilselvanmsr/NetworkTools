package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.remote.Discovery
import io.github.tamilselvanmsr.networktools.core.remote.NearbyServer
import io.github.tamilselvanmsr.networktools.core.remote.Protection
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import io.github.tamilselvanmsr.networktools.core.remote.RemoteKind
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.LinkState
import io.github.tamilselvanmsr.networktools.platform.TerminalSession
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.NetworkPicker
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.RunButton
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.icon
import io.github.tamilselvanmsr.networktools.ui.components.rememberRights
import io.github.tamilselvanmsr.networktools.ui.components.tint
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The servers that somebody has added, and how to get to them. */
class RemotesModel(application: Application) : ToolModel(application) {
    val hub = services.remotes
    val guard = services.guard

    /** Name and password that new servers begin with. Null until they have been read. */
    var usual by mutableStateOf<Pair<String, String>?>(null)
        private set

    init {
        viewModelScope.launch(Problems.handler) {
            hub.book.load()
            usual = hub.book.usualLogin()
        }
    }

    fun setUsual(user: String, password: String) {
        usual = user to password
        viewModelScope.launch(Problems.handler) { hub.book.setUsualLogin(user, password) }
    }

    fun forget(remote: Remote) {
        viewModelScope.launch(Problems.handler) { hub.book.forget(remote.id) }
    }

    /** The same login for what else the server can do: files for a terminal, a terminal for files. */
    fun turnInto(remote: Remote, kind: RemoteKind): Remote = remote.copy(id = "passing-${UUID.randomUUID()}", kind = kind, path = "").also(hub.book::keepForNow)
}

/** File servers and terminals on this network. The form that adds a server offers them, too. */
class NearbyModel(application: Application) : ToolModel(application) {
    var servers by mutableStateOf<List<NearbyServer>>(emptyList())
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var isDone by mutableStateOf(false)
        private set
    private var place: String? = null
    private var searchedAt = 0L

    /** @param everyone also tries addresses where nobody has answered so far, since some computers do not answer to greetings */
    fun search(lan: LanModel, everyone: Boolean) = begin {
        val chosen = lan.chosen?.id
        if (chosen != place || everyone) servers = emptyList()
        place = chosen
        isDone = false
        progress = 0f
        val network = withContext(Dispatchers.IO) { services.network.lanTarget(chosen) } ?: throw java.io.IOException("This phone is not connected to anything. Connect it, or turn on your hotspot, then search again.")
        if (network.target.isShared) throw java.io.IOException("Only your provider and its other customers are on this network. Choose another one to search.")
        val own = network.target.selfIp
        val known = lan.online.map { it.device.ip }.filter { it in network && it != own }.mapNotNull(Ip::parseV4)
        val rest = if (everyone) network.target.subnet.limitedTo(1024).hosts().filter { it !in known && Ip.format(it) != own }.toList() else emptyList()
        val all = known + rest
        val checked = AtomicInteger()
        services.withMulticast {
            Discovery.search(all.map(Ip::toInet), network.binder, { checked.incrementAndGet().let { if (it % 32 == 0) progress = it.toFloat() / (all.size * Discovery.portCount) } }) { found ->
                viewModelScope.launch(Problems.handler) { servers = (servers.filterNot { it.key == found.key } + found).sortedWith(compareBy(Ip.comparator) { server: NearbyServer -> server.host }.thenBy { it.kind }.thenBy { it.port }) }
            }
        }
        searchedAt = System.currentTimeMillis()
        isDone = everyone
    }

    /** What another network had to offer is no use on this one. */
    private fun settle(lan: LanModel) {
        val chosen = lan.chosen?.id ?: return
        if (place == null || place == chosen) return
        stop()
        place = null
        servers = emptyList()
        isDone = false
    }

    /** For suggestions. Whoever is known to be here is asked at most every few minutes. */
    fun refresh(lan: LanModel) {
        settle(lan)
        if (running || lan.online.isEmpty() || lan.chosen?.isShared == true || place == lan.chosen?.id && System.currentTimeMillis() - searchedAt < 300_000) return
        search(lan, everyone = false)
    }
}

/** A saved server that fits an address. */
fun List<Remote>?.matching(kind: RemoteKind, host: String, port: Int): Remote? = this?.firstOrNull { it.kind == kind && it.host.equals(host, ignoreCase = true) && it.port == port }

/** What opens a server that somebody has come across on the network: all its shared folders, not only the one that it is saved with. */
val Remote.entrance: String get() = if (kind == RemoteKind.SMB) "$id /" else id

fun NearbyServer.toRemote(): Remote = Remote("", kind, host, port, path = path.takeIf { it != "/" }.orEmpty(), protection = protection)

@Composable
fun SessionRow(session: TerminalSession, onClose: () -> Unit, onOpen: () -> Unit) {
    val state by session.state.collectAsState()
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(session.remote.kind.icon, active = state is LinkState.Ready)
        Column(Modifier.weight(1f)) {
            Text(session.remote.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val text = when (state) {
                is LinkState.Ready -> synchronized(session.terminal) { session.terminal.title }.ifEmpty { session.remote.address }
                is LinkState.Ended, is LinkState.Failed -> "Not connected"
                is LinkState.Asking, is LinkState.Unknown, is LinkState.Refused -> "Waits for an answer"
                LinkState.Connecting -> "Connecting"
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onClose) { Text("Close") }
    }
}

@Composable
fun RemoteRow(remote: Remote, onOpen: () -> Unit, actions: List<Pair<String, () -> Unit>>, onForget: () -> Unit) {
    val context = LocalContext.current
    var isMenuOpen by remember { mutableStateOf(false) }
    var isAsking by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(remote.kind.icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(remote.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Label(remote.kind.label, remote.kind.tint)
            }
            Text(remote.address, style = MaterialTheme.typography.bodySmall.copy(fontFamily = AppTheme.mono.fontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { isMenuOpen = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "More about ${remote.title}") }
            DropdownMenu(isMenuOpen, { isMenuOpen = false }) {
                for ((text, action) in actions + listOf("Copy address" to { context.copyText("Address", remote.address) }, "Remove" to { isAsking = true })) DropdownMenuItem({ Text(text) }, {
                    isMenuOpen = false
                    action()
                })
            }
        }
    }
    if (isAsking) AlertDialog(
        onDismissRequest = { isAsking = false }, title = { Text("Remove ${remote.title}?") }, text = { Text("The app forgets the address and the login. Nothing changes on the server.") },
        confirmButton = {
            TextButton(onClick = {
                isAsking = false
                onForget()
            }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { isAsking = false }) { Text("Cancel") } },
    )
}

/** @param action goes without a word on the screen when there is none, the arrow is enough */
@Composable
fun NearbyRow(server: NearbyServer, title: String, action: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = action ?: "Connect", onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(66.dp)) { Label(server.kind.label, server.kind.tint) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val detail = listOf(if (title == server.host) "Port ${server.port}" else "${server.host}:${server.port}", server.software, if (server.protection == Protection.TLS) "TLS" else "").filter { it.isNotEmpty() }.joinToString("  ·  ")
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (action != null) Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
    }
}

/** File servers and terminals on the local network. */
@Composable
fun NearbyScreen(onBack: () -> Unit, open: Open, lan: LanModel, model: NearbyModel = viewModel(), remotes: RemotesModel = viewModel()) {
    val saved by remotes.hub.book.all.collectAsState()
    val rights = rememberRights(remotes.guard)
    val online = lan.online.size
    LaunchedEffect(online, lan.chosen?.id) { model.refresh(lan) }
    fun connect(server: NearbyServer) {
        val known = saved.matching(server.kind, server.host, server.port)
        when {
            known == null -> open(Tool.SERVER, "new ${server.toRemote().address}")
            known.kind.hasFiles -> open(Tool.FILES, known.entrance)
            else -> rights { open(Tool.SHELL, "${remotes.hub.openTerminal(known).id}") }
        }
    }
    ToolScreen(Tool.NEARBY.title, onBack, onRefresh = { if (!model.running) model.search(lan, everyone = true) }) {
        item(key = "control") {
            Panel {
                NetworkPicker(lan.options, lan.chosen, lan::choose, lan::addNetwork, lan::removeNetwork, enabled = !model.running)
                RunButton(model.running, "Find servers", { model.search(lan, everyone = true) }, model::stop, Modifier.padding(top = 12.dp))
                if (model.running) LinearProgressIndicator(progress = { model.progress }, modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
            }
        }
        model.error?.let { item(key = "error") { Notice(it, Tone.WARNING) } }
        if (model.servers.isEmpty()) {
            if (model.isDone) item(key = "none") { EmptyState(Icons.Rounded.Radar, "No servers found", "Nobody on this network offers files or a terminal on the usual ports. You can still add a server by hand.") }
            else if (!model.running) item(key = "about") { EmptyState(Icons.Rounded.Radar, "What can this network offer?", "Looks for SMB, FTP, SFTP, WebDAV, SSH and Telnet on every device, and listens for servers that announce themselves.") }
            return@ToolScreen
        }
        for ((host, servers) in model.servers.groupBy { it.host }) {
            val device = lan.find(host)?.device
            item(key = "host-$host") { SectionTitle(device?.name?.takeIf { it != host } ?: servers.firstNotNullOfOrNull { it.name.ifEmpty { null } } ?: host, trailing = host) }
            itemsIndexed(servers, key = uniqueKeys(servers) { server -> server.key }) { index, server ->
                val known = saved.matching(server.kind, server.host, server.port)
                ListRow(index == 0, index == servers.lastIndex) { NearbyRow(server, known?.title ?: server.kind.summary, if (known != null) "Open" else null) { connect(server) } }
            }
        }
    }
}

