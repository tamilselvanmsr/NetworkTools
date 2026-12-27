package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.remote.AddressHint
import io.github.tamilselvanmsr.networktools.core.remote.AddressHints
import io.github.tamilselvanmsr.networktools.core.remote.KeyFile
import io.github.tamilselvanmsr.networktools.core.remote.NearbyServer
import io.github.tamilselvanmsr.networktools.core.remote.Protection
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import io.github.tamilselvanmsr.networktools.core.remote.RemoteKind
import io.github.tamilselvanmsr.networktools.core.remote.SshKey
import io.github.tamilselvanmsr.networktools.ui.Arrive
import io.github.tamilselvanmsr.networktools.ui.Entry
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.HostField
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PlainField
import io.github.tamilselvanmsr.networktools.ui.components.SecretField
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.rememberRights
import io.github.tamilselvanmsr.networktools.ui.components.tint
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    /** Name and password that new servers begin with. */
    var usual by mutableStateOf("" to "")
        private set

    /** What is missing, once somebody has tried to go on. */
    var fault by mutableStateOf("")
        private set
    val recents: List<String> get() = services.store.recents("remote")

    /** "edit ID", "new KIND" or "new ADDRESS". */
    override fun accept(argument: String) {
        val value = argument.substringAfter(' ')
        fault = ""
        if (argument.startsWith("edit ")) {
            viewModelScope.launch(Problems.handler) { hub.book.find(value)?.let { fill(it, isKnown = true) } }
        } else {
            fill(Remote.parse(value, RemoteKind.SSH)?.takeIf { value.contains("://") } ?: Remote("", RemoteKind.entries.firstOrNull { it.name == value } ?: RemoteKind.SMB, ""), isKnown = false)
        }
        val mine = id
        viewModelScope.launch(Problems.handler) {
            hub.keys.load()
            usual = hub.book.usualLogin()
            // Whoever has begun to type in the meantime goes first.
            if (!isEditing && mine == id && before == null && user.isEmpty() && password.isEmpty() && !argument.startsWith("edit ")) {
                user = usual.first
                password = usual.second
            }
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
        viewModelScope.launch(Problems.handler) {
            val (name, text) = withContext(Dispatchers.IO) { hub.storage.describe(source).first to runCatching { hub.storage.readText(source) }.getOrDefault("") }
            fault = ""
            useKey(text.ifEmpty { "nothing" })
            // Into the list of keys, too, so that the next server can have it. Those that hide even their public half stay with this server.
            if (key.isNotEmpty()) runCatching { withContext(Dispatchers.Default) { SshKey.read(key, name) } }.onSuccess { hub.keys.add(it) }
        }
    }

    fun take(own: SshKey) {
        fault = ""
        passphrase = ""
        useKey(own.privateKey)
    }

    fun makeUsual() {
        usual = user.trim() to password
        viewModelScope.launch(Problems.handler) { hub.book.setUsualLogin(user.trim(), password) }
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
        val hasUser = kind != RemoteKind.TELNET
        return Remote(
            id, kind, host, number, name.trim(), if (hasUser) user.trim() else "", if (hasUser) password else "", if (kind == RemoteKind.SMB) domain.trim() else "", if (kind.hasFiles && path.isNotBlank()) (if (kind == RemoteKind.SMB || kind == RemoteKind.WEBDAV) "/" else "") + path.trim().replace('\\', '/').let { if (kind == RemoteKind.SMB || kind == RemoteKind.WEBDAV) it.trimStart('/') else it } else "",
            protection, if (hasLogin) key else "", if (hasLogin) passphrase else "",
            // Another machine or service has another key.
            if (old != null && old.host == host && old.port == number) old.trusted else "",
        )
    }

    /** Keeps the server, for good or until the app is closed. */
    fun keep(then: (Remote) -> Unit) {
        val remote = read() ?: return
        services.store.remember("remote", remote.host)
        viewModelScope.launch(Problems.handler) {
            if (isKept) hub.book.save(remote) else hub.book.keepForNow(remote)
            then(remote)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServerScreen(entry: Entry, onBack: () -> Unit, /** Opens a page in place of this one. */ swap: Open, lan: LanModel, model: ServerModel = viewModel(), nearby: NearbyModel = viewModel(), keyMaker: KeysModel = viewModel()) {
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
                    Choices(RemoteKind.entries, model.kind, { model.choose(it) }, title = model.kind.summary, wraps = true) { it.label }
                    HostField(model.address, { model.address = it }, "Name or address", Modifier.onFocusChanged { if (!it.hasFocus) model.absorb() })
                    HintList(model.hints(model.address, nearby.servers, lan.entries), nearby.running && model.address.isBlank(), model::take)
                    if (model.kind.protections.isNotEmpty()) Choices(model.kind.protections, model.protection, { model.choose(model.kind, it) }, title = "Encryption", wraps = true) { it.label }
                    PlainField(model.port, { text -> model.port = text.filter(Char::isDigit).take(5) }, "Port", keyboard = KeyboardType.Number)
                }
            }
        }
        if (model.kind == RemoteKind.TELNET) item(key = "clear") { Notice("Telnet sends everything as it is, passwords included. Anybody on the way can read along. Use SSH where the server has it.", Tone.WARNING) }
        else if (model.kind == RemoteKind.FTP && model.protection == Protection.NONE) item(key = "clear") { Notice("Without encryption, the password and the files can be read on the way. That is fine at home, and not on the internet.") }
        if (model.kind != RemoteKind.TELNET) item(key = "login") { LoginPanel(model, keyMaker) }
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
private fun LoginPanel(model: ServerModel, keyMaker: KeysModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source -> source?.let(model::importKey) }
    val takesKeys = model.kind == RemoteKind.SSH || model.kind == RemoteKind.SFTP
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PlainField(model.user, { model.user = it }, if (takesKeys) "User" else "User (empty for guests)")
            SecretField(model.password, { model.password = it }, "Password", note = if (takesKeys && model.key.isEmpty() && model.password.isEmpty()) "Leave it empty to be asked every time" else "")
            if (model.user.isNotBlank() && !model.isEditing) {
                if (model.user.trim() == model.usual.first && model.password == model.usual.second) Text("This is your default login.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else TextButton(onClick = model::makeUsual) { Text("Use as default login for new servers") }
            }
            if (model.kind == RemoteKind.SMB) PlainField(model.domain, { model.domain = it }, "Windows domain (optional)")
            if (takesKeys) {
                val file = model.keyFile
                val keys by model.hub.keys.all.collectAsState()
                val own = keys.orEmpty()
                val current = own.firstOrNull { it.privateKey.trim() == model.key.trim() }
                var isMaking by remember { mutableStateOf(false) }
                Column {
                    Text("Private key", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = file == null, onClick = { model.useKey("") }, label = { Text("None") })
                        for (key in own) FilterChip(selected = key == current, onClick = { model.take(key) }, label = { Text(key.name, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                        if (file != null && current == null) FilterChip(selected = true, onClick = {}, label = { Text(listOf(file.kind, if (file.bits > 0) "${file.bits} bit" else "").filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { "Imported key" }) })
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { isMaking = true }, enabled = keyMaker.work.isEmpty(), shape = MaterialTheme.shapes.medium) {
                            Icon(Icons.Rounded.Key, contentDescription = null, Modifier.size(18.dp))
                            Text(keyMaker.work.ifEmpty { "Create key" }, Modifier.padding(start = 8.dp))
                        }
                        OutlinedButton(onClick = { runCatching { picker.launch(arrayOf("*/*")) } }, shape = MaterialTheme.shapes.medium) { Text("Import key") }
                    }
                    if (current != null) Text("The server has to know the public half first. \"SSH keys\" on the Servers page can put it there.", Modifier.padding(start = 4.dp, top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (isMaking) NewKeyDialog(android.os.Build.MODEL.orEmpty(), { isMaking = false }) { kind, name, passphrase ->
                    keyMaker.make(kind, name, passphrase) {
                        model.take(it)
                        model.passphrase = passphrase
                    }
                }
                if (file?.isLocked == true) SecretField(model.passphrase, { model.passphrase = it }, "Passphrase of the key")
            }
        }
    }
}
