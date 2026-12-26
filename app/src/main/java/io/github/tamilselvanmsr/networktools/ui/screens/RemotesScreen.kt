package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.remote.AddressHint
import io.github.tamilselvanmsr.networktools.core.remote.AddressHints
import io.github.tamilselvanmsr.networktools.core.remote.Discovery
import io.github.tamilselvanmsr.networktools.core.remote.KeyFile
import io.github.tamilselvanmsr.networktools.core.remote.NearbyServer
import io.github.tamilselvanmsr.networktools.core.remote.Protection
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import io.github.tamilselvanmsr.networktools.core.remote.RemoteKind
import io.github.tamilselvanmsr.networktools.platform.LinkState
import io.github.tamilselvanmsr.networktools.platform.TerminalSession
import io.github.tamilselvanmsr.networktools.ui.Arrive
import io.github.tamilselvanmsr.networktools.ui.Entry
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Hairline
import io.github.tamilselvanmsr.networktools.ui.components.HostField
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.NetworkPicker
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PlainField
import io.github.tamilselvanmsr.networktools.ui.components.RunButton
import io.github.tamilselvanmsr.networktools.ui.components.SecretField
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.icon
import io.github.tamilselvanmsr.networktools.ui.components.rememberRights
import io.github.tamilselvanmsr.networktools.ui.components.tint
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The servers that somebody has added, and how to get to them. */
class RemotesModel(application: Application) : ToolModel(application) {
    val hub = services.remotes
    val guard = services.guard

    init {
        viewModelScope.launch { hub.book.load() }
    }

    fun forget(remote: Remote) {
        viewModelScope.launch { hub.book.forget(remote.id) }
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
        val network = withContext(Dispatchers.IO) { services.network.lanTarget(chosen) } ?: throw java.io.IOException("Connect to Wi-Fi or Ethernet, or turn on your hotspot, then search again.")
        val own = network.target.selfIp
        val known = lan.online.map { it.device.ip }.filter { it in network && it != own }.mapNotNull(Ip::parseV4)
        val rest = if (everyone) network.target.subnet.limitedTo(1024).hosts().filter { it !in known && Ip.format(it) != own }.toList() else emptyList()
        val all = known + rest
        val checked = AtomicInteger()
        services.withMulticast {
            Discovery.search(all.map(Ip::toInet), network.binder, { checked.incrementAndGet().let { if (it % 32 == 0) progress = it.toFloat() / (all.size * Discovery.portCount) } }) { found ->
                viewModelScope.launch { servers = (servers.filterNot { it.key == found.key } + found).sortedWith(compareBy(Ip.comparator) { server: NearbyServer -> server.host }.thenBy { it.kind }.thenBy { it.port }) }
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
        if (running || lan.online.isEmpty() || place == lan.chosen?.id && System.currentTimeMillis() - searchedAt < 300_000) return
        search(lan, everyone = false)
    }
}

/** A saved server that fits an address. */
fun List<Remote>?.matching(kind: RemoteKind, host: String, port: Int): Remote? = this?.firstOrNull { it.kind == kind && it.host.equals(host, ignoreCase = true) && it.port == port }

private fun NearbyServer.toRemote(): Remote = Remote("", kind, host, port, path = path.takeIf { it != "/" }.orEmpty(), protection = protection)

@Composable
fun RemotesScreen(onBack: () -> Unit, open: Open, model: RemotesModel = viewModel(), nearby: NearbyModel = viewModel()) {
    val transfers by model.hub.transfers.collectAsState()
    ToolScreen(Tool.REMOTES.title, onBack) {
        remotes(model, nearby, hasFiles = true, onNew = { open(Tool.SERVER, "new SMB") }, onNearby = { open(Tool.NEARBY, "") }, onAdd = { open(Tool.SERVER, "new ${it.toRemote().address}") }, onEdit = { open(Tool.SERVER, "edit ${it.id}") }, onOpen = { open(Tool.FILES, it.id) }, extra = { remote ->
            if (remote.kind == RemoteKind.SFTP) listOf("Open terminal" to { open(Tool.SHELL, "${model.hub.openTerminal(model.turnInto(remote, RemoteKind.SSH)).id}") }) else emptyList()
        })
        if (transfers.isNotEmpty()) {
            item(key = "transfers") { SectionTitle("Transfers", trailing = "Kept in Download/Network Tools") }
            transferItems(transfers, model.hub)
        }
    }
}

@Composable
fun TerminalsScreen(onBack: () -> Unit, open: Open, model: RemotesModel = viewModel(), nearby: NearbyModel = viewModel()) {
    val sessions by model.hub.sessions.collectAsState()
    val rights = rememberRights(model.guard)
    ToolScreen(Tool.TERMINALS.title, onBack) {
        if (sessions.isNotEmpty()) {
            item(key = "open") { SectionTitle("Open now") }
            itemsIndexed(sessions, key = { _, session -> "session-${session.id}" }) { index, session -> ListRow(index == 0, index == sessions.lastIndex) { SessionRow(session, { model.hub.closeTerminal(session) }) { open(Tool.SHELL, "${session.id}") } } }
        }
        remotes(model, nearby, hasFiles = false, onNew = { open(Tool.SERVER, "new SSH") }, onNearby = { open(Tool.NEARBY, "") }, onAdd = { open(Tool.SERVER, "new ${it.toRemote().address}") }, onEdit = { open(Tool.SERVER, "edit ${it.id}") }, onOpen = { rights { open(Tool.SHELL, "${model.hub.openTerminal(it).id}") } }, extra = { remote ->
            if (remote.kind == RemoteKind.SSH) listOf("Browse its files" to { open(Tool.FILES, model.turnInto(remote, RemoteKind.SFTP).id) }) else emptyList()
        })
    }
}

@Composable
private fun SessionRow(session: TerminalSession, onClose: () -> Unit, onOpen: () -> Unit) {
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

/** What both lists have in common: adding, what is saved, and what this network has to offer. */
private fun LazyListScope.remotes(
    model: RemotesModel, nearby: NearbyModel, hasFiles: Boolean, onNew: () -> Unit, onNearby: () -> Unit, onAdd: (NearbyServer) -> Unit, onEdit: (Remote) -> Unit, onOpen: (Remote) -> Unit, extra: (Remote) -> List<Pair<String, () -> Unit>>,
) {
    item(key = "add") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onNew, Modifier.weight(1f).height(50.dp), shape = MaterialTheme.shapes.medium) {
                Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(20.dp))
                Text("Add server", Modifier.padding(start = 8.dp), maxLines = 1)
            }
            OutlinedButton(onClick = onNearby, Modifier.weight(1f).height(50.dp), shape = MaterialTheme.shapes.medium) {
                Icon(Icons.Rounded.Radar, contentDescription = null, Modifier.size(20.dp))
                Text("Find servers", Modifier.padding(start = 8.dp), maxLines = 1)
            }
        }
    }
    item(key = "saved") {
        val all by model.hub.book.all.collectAsState()
        val shown = all?.filter { it.kind.hasFiles == hasFiles } ?: return@item
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (shown.isEmpty()) {
                EmptyState(if (hasFiles) Icons.Rounded.Storage else Icons.Rounded.Terminal, if (hasFiles) "Your files on other machines" else "A command line on other machines", if (hasFiles) "Shared folders of Windows and NAS boxes (SMB), FTP, SFTP and WebDAV. Browse, open, fetch and send files." else "Log in to servers, routers and small computers with SSH or Telnet. Several terminals can be open at once.")
            } else {
                SectionTitle("Saved")
                Panel(padding = PaddingValues(0.dp)) {
                    shown.forEachIndexed { index, remote ->
                        RemoteRow(remote, { onOpen(remote) }, extra(remote) + listOf("Edit" to { onEdit(remote) }), { model.forget(remote) })
                        if (index < shown.lastIndex) Box(Modifier.padding(start = 16.dp)) { Hairline() }
                    }
                }
            }
            val fresh = nearby.servers.filter { it.kind.hasFiles == hasFiles && all.matching(it.kind, it.host, it.port) == null }
            if (fresh.isNotEmpty()) {
                SectionTitle("Found on this network", Modifier.padding(top = 4.dp))
                Panel(padding = PaddingValues(0.dp)) { fresh.forEach { NearbyRow(it, it.name.ifEmpty { it.host }, "Add") { onAdd(it) } } }
            }
        }
    }
}

@Composable
private fun RemoteRow(remote: Remote, onOpen: () -> Unit, actions: List<Pair<String, () -> Unit>>, onForget: () -> Unit) {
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
private fun NearbyRow(server: NearbyServer, title: String, action: String?, onClick: () -> Unit) {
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
            known.kind.hasFiles -> open(Tool.FILES, known.id)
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
            itemsIndexed(servers, key = { _, server -> server.key }) { index, server ->
                val known = saved.matching(server.kind, server.host, server.port)
                ListRow(index == 0, index == servers.lastIndex) { NearbyRow(server, known?.title ?: server.kind.summary, if (known != null) "Open" else null) { connect(server) } }
            }
        }
    }
}

/** The form for one server. Passwords stay in here and never go into the saved state of the page. */
class ServerModel(application: Application) : ToolModel(application) {
    val hub = services.remotes
    val guard = services.guard
    private var id = ""
    private var before: Remote? = null
    var isEditing by mutableStateOf(false)
        private set
    var kind by mutableStateOf(RemoteKind.SMB)
        private set
    var address by mutableStateOf("")
    var port by mutableStateOf("")
    var protection by mutableStateOf(Protection.NONE)
        private set
    var user by mutableStateOf("")
    var password by mutableStateOf("")
    var domain by mutableStateOf("")
    var path by mutableStateOf("")
    var name by mutableStateOf("")
    var key by mutableStateOf("")
        private set
    var keyFile by mutableStateOf<KeyFile?>(null)
        private set
    var passphrase by mutableStateOf("")
    var isKept by mutableStateOf(true)

    /** What is missing, once somebody has tried to go on. */
    var fault by mutableStateOf("")
        private set
    val recents: List<String> get() = services.store.recents("remote")

    /** "edit ID", "new KIND" or "new ADDRESS". */
    override fun accept(argument: String) {
        val value = argument.substringAfter(' ')
        fault = ""
        if (argument.startsWith("edit ")) {
            viewModelScope.launch { hub.book.find(value)?.let { fill(it, isKnown = true) } }
        } else {
            fill(Remote.parse(value, RemoteKind.SSH)?.takeIf { value.contains("://") } ?: Remote("", RemoteKind.entries.firstOrNull { it.name == value } ?: RemoteKind.SMB, ""), isKnown = false)
        }
    }

    private fun fill(remote: Remote, isKnown: Boolean) {
        before = remote.takeIf { isKnown }
        isEditing = isKnown
        id = remote.id.takeIf { isKnown }.orEmpty().ifEmpty { UUID.randomUUID().toString() }
        kind = remote.kind
        address = remote.host
        port = "${remote.port}"
        protection = remote.protection
        user = remote.user
        password = remote.password
        domain = remote.domain
        path = remote.path.trimStart('/').takeIf { remote.kind == RemoteKind.SMB } ?: remote.path
        name = remote.name
        useKey(remote.privateKey)
        passphrase = remote.passphrase
        isKept = !isKnown || hub.book.isSaved(remote.id)
    }

    /** The port follows along as long as it is the usual one. */
    fun choose(next: RemoteKind, guard: Protection = next.protections.firstOrNull() ?: Protection.NONE) {
        if (port.isBlank() || port == "${kind.portFor(protection)}") port = "${next.portFor(guard)}"
        kind = next
        protection = guard
        fault = ""
    }

    fun take(hint: AddressHint) {
        hint.server?.let { server ->
            choose(server.kind, server.protection.takeIf { it in server.kind.protections } ?: server.kind.protections.firstOrNull() ?: Protection.NONE)
            if (path.isBlank()) path = server.path.takeIf { it != "/" }.orEmpty()
        }
        hint.port?.let { port = "$it" }
        address = hint.host
        if (name.isBlank() && hint.title != hint.host) name = hint.title
        fault = ""
    }

    /** Takes a pasted link apart, such as "sftp://me@nas:2222/media". */
    fun absorb() {
        val text = address.trim()
        if (text.isEmpty() || !text.contains("://") && !text.startsWith("\\\\") && text.none { it == '/' || it == ':' || it == '@' || it == '\\' }) return
        val found = Remote.parse(text, kind) ?: return
        val hasPort = Regex(""":\d+(?:[/\\]|$)""").containsMatchIn(text.substringAfter("://"))
        choose(found.kind, if (text.contains("://") || found.kind != kind) found.protection else protection)
        address = found.host
        if (hasPort) port = "${found.port}"
        if (found.user.isNotEmpty()) user = found.user
        if (found.password.isNotEmpty()) password = found.password
        if (found.path.isNotEmpty()) path = if (kind == RemoteKind.SMB) found.path.trimStart('/') else found.path
    }

    fun useKey(text: String) {
        key = text
        keyFile = if (text.isEmpty()) null else KeyFile.of(text)
        if (text.isNotEmpty() && keyFile == null) {
            key = ""
            fault = "That file holds no private key that this app can read. It takes keys in OpenSSH, PEM and PuTTY form."
        }
    }

    fun importKey(source: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    hub.storage.open(source).use { input ->
                        val bytes = ByteArray(64 * 1024)
                        var length = 0
                        while (length < bytes.size) input.read(bytes, length, bytes.size - length).let { if (it < 0) return@use String(bytes, 0, length) else length += it }
                        ""
                    }
                }.getOrDefault("")
            }
            fault = ""
            useKey(text.ifEmpty { "nothing" })
        }
    }

    fun hints(typed: String, nearby: List<NearbyServer>, devices: List<LanEntry>): List<AddressHint> =
        AddressHints.of(typed, kind, nearby, devices.filterNot { it.device.isSelf }.map { AddressHints.Device(it.device.ip, it.device.name, it.online) }, (recents + hub.book.all.value.orEmpty().map { it.host }).distinct())
            // The one that has been taken has nothing more to say.
            .filterNot { it.host == typed.trim() && (it.port == null || "${it.port}" == port) }

    private fun read(): Remote? {
        absorb()
        val number = port.trim().ifEmpty { "${kind.portFor(protection)}" }.toIntOrNull()
        val host = address.trim()
        fault = when {
            host.isEmpty() -> "Enter the name or address of the server."
            Remote.parse(host, kind) == null -> "That is no address."
            number == null || number !in 1..65535 -> "The port is a number from 1 to 65535."
            (kind == RemoteKind.SSH || kind == RemoteKind.SFTP) && user.isBlank() -> "Enter the user to log in as."
            else -> ""
        }
        if (fault.isNotEmpty() || number == null) return null
        val old = before
        val hasLogin = kind == RemoteKind.SSH || kind == RemoteKind.SFTP
        return Remote(
            id, kind, host, number, name.trim(), user.trim(), password, if (kind == RemoteKind.SMB) domain.trim() else "", if (kind.hasFiles && path.isNotBlank()) (if (kind == RemoteKind.SMB || kind == RemoteKind.WEBDAV) "/" else "") + path.trim().replace('\\', '/').let { if (kind == RemoteKind.SMB || kind == RemoteKind.WEBDAV) it.trimStart('/') else it } else "",
            protection, if (hasLogin) key else "", if (hasLogin) passphrase else "",
            // Another machine or service has another key.
            if (old != null && old.host == host && old.port == number) old.trusted else "",
        )
    }

    /** Keeps the server, for good or until the app is closed. */
    fun keep(then: (Remote) -> Unit) {
        val remote = read() ?: return
        services.store.remember("remote", remote.host)
        viewModelScope.launch {
            if (isKept) hub.book.save(remote) else hub.book.keepForNow(remote)
            then(remote)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServerScreen(entry: Entry, onBack: () -> Unit, /** Opens a page in place of this one. */ swap: Open, lan: LanModel, model: ServerModel = viewModel(), nearby: NearbyModel = viewModel()) {
    Arrive(model, entry)
    val focus = LocalFocusManager.current
    val rights = rememberRights(model.guard)
    val online = lan.online.size
    LaunchedEffect(online, lan.chosen?.id) { nearby.refresh(lan) }
    fun connect() {
        focus.clearFocus()
        model.keep { remote -> if (remote.kind.hasFiles) swap(Tool.FILES, remote.id) else rights { swap(Tool.SHELL, "${model.hub.openTerminal(remote).id}") } }
    }
    ToolScreen(if (model.isEditing) "Edit server" else "Add server", onBack) {
        item(key = "address") {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Choices(RemoteKind.entries, model.kind, { model.choose(it) }, title = model.kind.summary) { it.label }
                    HostField(model.address, { model.address = it }, "Name or address", Modifier.onFocusChanged { if (!it.hasFocus) model.absorb() })
                    HintList(model.hints(model.address, nearby.servers, lan.entries), nearby.running && model.address.isBlank(), model::take)
                    if (model.kind.protections.isNotEmpty()) Choices(model.kind.protections, model.protection, { model.choose(model.kind, it) }, title = "Encryption") { it.label }
                    PlainField(model.port, { text -> model.port = text.filter(Char::isDigit).take(5) }, "Port", keyboard = KeyboardType.Number)
                }
            }
        }
        if (model.kind == RemoteKind.TELNET) item(key = "clear") { Notice("Telnet sends everything as it is, passwords included. Anybody on the way can read along. Use SSH where the server has it.", Tone.WARNING) }
        else if (model.kind == RemoteKind.FTP && model.protection == Protection.NONE) item(key = "clear") { Notice("Without encryption, the password and the files can be read on the way. That is fine at home, and not on the internet.") }
        if (model.kind != RemoteKind.TELNET) item(key = "login") { LoginPanel(model) }
        item(key = "more") {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (model.kind.hasFiles) PlainField(model.path, { model.path = it }, if (model.kind == RemoteKind.SMB) "Shared folder (optional), such as media" else if (model.kind == RemoteKind.WEBDAV) "Path (optional), such as /dav" else "Folder to begin in (optional)")
                    OutlinedTextField(model.name, { model.name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Name of your choice (optional)") }, singleLine = true, shape = MaterialTheme.shapes.medium)
                    Toggle("Save this server", if (!model.isKept) "Forgotten once the app is closed" else if (model.kind == RemoteKind.TELNET) "Kept on this phone" else "The password is encrypted with a key that never leaves this phone", model.isKept) { model.isKept = it }
                }
            }
        }
        if (model.fault.isNotEmpty()) item(key = "fault") { Notice(model.fault, Tone.WARNING) }
        item(key = "go") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (model.isEditing) OutlinedButton(onClick = {
                    focus.clearFocus()
                    model.keep { onBack() }
                }, Modifier.weight(1f).height(50.dp), shape = MaterialTheme.shapes.medium) { Text("Save") }
                Button(onClick = { connect() }, Modifier.weight(1f).height(50.dp), shape = MaterialTheme.shapes.medium) { Text(if (model.kind.hasFiles) "Connect" else "Open terminal") }
            }
        }
    }
}

/** Who could be meant, while somebody types. */
@Composable
private fun HintList(hints: List<AddressHint>, isSearching: Boolean, onTake: (AddressHint) -> Unit) {
    if (hints.isEmpty() && !isSearching) return
    Column {
        Text(if (hints.isEmpty()) "Looking for servers on this network" else "Suggestions", Modifier.padding(start = 4.dp, bottom = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (hint in hints) Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Use this address") { onTake(hint) }.padding(horizontal = 4.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(hint.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (hint.detail.isNotEmpty() && hint.detail != hint.title) Text(hint.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            hint.server?.let { Label(it.kind.label, it.kind.tint) }
            if (hint.fits && hint.server == null) Label("Fits", Tint.GREEN)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoginPanel(model: ServerModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source -> source?.let(model::importKey) }
    val takesKeys = model.kind == RemoteKind.SSH || model.kind == RemoteKind.SFTP
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PlainField(model.user, { model.user = it }, if (takesKeys) "User" else "User (empty for guests)")
            SecretField(model.password, { model.password = it }, "Password", note = if (takesKeys && model.key.isEmpty() && model.password.isEmpty()) "Leave it empty to be asked every time" else "")
            if (model.kind == RemoteKind.SMB) PlainField(model.domain, { model.domain = it }, "Windows domain (optional)")
            if (takesKeys) {
                val file = model.keyFile
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { runCatching { picker.launch(arrayOf("*/*")) } }, shape = MaterialTheme.shapes.medium) {
                        Icon(Icons.Rounded.Key, contentDescription = null, Modifier.size(18.dp))
                        Text(if (file == null) "Import private key" else "Replace key", Modifier.padding(start = 8.dp))
                    }
                    if (file != null) {
                        TextButton(onClick = { model.useKey("") }) { Text("Remove key") }
                        Label(listOf(file.kind, if (file.bits > 0) "${file.bits} bit" else "", if (file.isLocked) "with passphrase" else "").filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "Private key" }, Tint.GREEN)
                    }
                }
                if (file?.isLocked == true) SecretField(model.passphrase, { model.passphrase = it }, "Passphrase of the key")
            }
        }
    }
}
