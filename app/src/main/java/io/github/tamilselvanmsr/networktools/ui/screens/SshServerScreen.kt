package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.remote.ServerEvent
import io.github.tamilselvanmsr.networktools.core.remote.SshKey
import io.github.tamilselvanmsr.networktools.platform.SshSettings
import io.github.tamilselvanmsr.networktools.platform.newPassword
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Fingerprint
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PlainField
import io.github.tamilselvanmsr.networktools.ui.components.RunButton
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.StatRow
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.breakable
import io.github.tamilselvanmsr.networktools.ui.components.clock
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.rememberRights
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SshServerModel(application: Application) : ToolModel(application) {
    val hub = services.remotes
    val server = hub.ssh
    val guard = services.guard

    /** Null until they have been read. */
    var settings by mutableStateOf<SshSettings?>(null)
        private set
    var guests by mutableStateOf<List<String>>(emptyList())
        private set
    var addresses by mutableStateOf<List<String>>(emptyList())
        private set
    var clients by mutableIntStateOf(0)
        private set
    var mayUseEverything by mutableStateOf(hub.server.mayUseEverything)
        private set
    private val drafts = Channel<SshSettings>(Channel.CONFLATED)

    init {
        viewModelScope.launch(Problems.handler) {
            hub.keys.load()
            settings = withContext(Dispatchers.IO) { server.settings() }
            for (draft in drafts) withContext(Dispatchers.IO) { server.save(draft) }
        }
    }

    fun change(edit: (SshSettings) -> SshSettings) {
        val next = edit(settings ?: return)
        settings = next
        drafts.trySend(next)
    }

    /** @param edit gets those who may log in at the moment */
    fun changeGuests(edit: (List<String>) -> List<String>) {
        viewModelScope.launch(Problems.handler) {
            guests = withContext(Dispatchers.IO) {
                server.guests.set(edit(server.guests.list()).distinct())
                server.guests.list()
            }
        }
    }

    fun refresh() {
        mayUseEverything = hub.server.mayUseEverything
        viewModelScope.launch(Problems.handler) { guests = withContext(Dispatchers.IO) { server.guests.list() } }
    }

    fun start() {
        val chosen = settings ?: return
        viewModelScope.launch(Problems.handler) { server.start(chosen) }
    }

    fun halt() {
        viewModelScope.launch(Dispatchers.IO + Problems.handler) { server.stop() }
    }

    suspend fun watch() {
        while (true) {
            addresses = withContext(Dispatchers.IO) { hub.addresses.list() }
            clients = server.clients
            guests = withContext(Dispatchers.IO) { server.guests.list() }
            delay(1500)
        }
    }
}

/** This phone as an SSH server. */
@Composable
fun SshServerScreen(onBack: () -> Unit, open: Open, model: SshServerModel = viewModel(), keyMaker: KeysModel = viewModel()) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val state by model.server.state.collectAsState()
    val events by model.server.events.collectAsState()
    val keys by model.hub.keys.all.collectAsState()
    val rights = rememberRights(model.guard)
    var isMaking by remember { mutableStateOf(false) }
    var isPasting by remember { mutableStateOf(false) }
    val settings = model.settings
    LaunchedEffect(state.isOn) { if (state.isOn) model.watch() }
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose { }
    }
    ToolScreen(Tool.SSH_SERVER.title, onBack) {
        if (settings == null) return@ToolScreen
        val port = if (settings.port == 22) "" else "-p ${settings.port} "
        item(key = "control") {
            Panel {
                Text(if (state.isOn) "On your computer, open a terminal and type:" else "Lets a computer on the same network use this phone's command line and fetch files with SFTP. Everything is encrypted, and nothing goes over mobile data.", style = MaterialTheme.typography.bodyMedium)
                if (state.isOn) {
                    if (model.addresses.isEmpty()) Text("Join a Wi-Fi network or turn on the hotspot. The address appears here.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    model.addresses.forEach { address ->
                        val command = "ssh $port${settings.user}@$address"
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(command.breakable(), Modifier.weight(1f), style = AppTheme.mono.merge(MaterialTheme.typography.titleSmall.copy(fontFamily = AppTheme.mono.fontFamily)))
                            IconButton(onClick = { context.copyText("Command", command) }) { Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy $command", Modifier.size(20.dp)) }
                        }
                    }
                    if (settings.takesPassword) Text("Password ${settings.password}", Modifier.padding(top = 4.dp), style = AppTheme.mono)
                    Text("For files: sftp ${port.replace("-p", "-P")}${settings.user}@… or a program such as WinSCP and FileZilla.", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = {
                        val lines = model.addresses.map { "ssh $port${settings.user}@$it" } + listOf("User: ${settings.user}", if (settings.takesPassword) "Password: ${settings.password}" else "", "Port: ${settings.port}", "Fingerprint: ${state.fingerprint}")
                        context.shareText("login", lines.filter { it.isNotEmpty() }.joinToString("\n"))
                    }, Modifier.padding(top = 10.dp), shape = MaterialTheme.shapes.medium) {
                        Icon(Icons.Rounded.Share, contentDescription = null, Modifier.size(18.dp))
                        Text(if (settings.takesPassword) "Share address and password" else "Share address", Modifier.padding(start = 8.dp))
                    }
                }
                RunButton(state.isOn, "Start the server", {
                    focus.clearFocus()
                    rights(model::start)
                }, model::halt, Modifier.padding(top = 14.dp), enabled = settings.user.isNotBlank() && (settings.password.length >= 6 || !settings.takesPassword) && settings.port in 1024..65535)
            }
        }
        if (state.error.isNotEmpty()) item(key = "error") { Notice(state.error, Tone.WARNING) }
        if (state.isOn) item(key = "counts") { Panel { StatRow(Triple("Logged in now", "${model.clients}", "")) } }
        if (state.fingerprint.isNotEmpty()) item(key = "fingerprint") {
            Panel {
                Fingerprint("This phone's key", state.fingerprint)
                Text("The computer shows it at the first login. It is the right phone if the two are the same.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(key = "login") {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlainField(settings.user, { text -> model.change { it.copy(user = text.filterNot { letter -> letter.isWhitespace() || letter == '@' }.take(40)) } }, "User", enabled = !state.isOn)
                    Toggle("Allow the password", if (settings.takesPassword) "Whoever knows it gets in" else "Only the keys below get in", settings.takesPassword, enabled = !state.isOn) { value -> model.change { it.copy(takesPassword = value) } }
                    if (settings.takesPassword) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PlainField(settings.password, { text -> model.change { it.copy(password = text.take(60)) } }, "Password", Modifier.weight(1f), enabled = !state.isOn, note = if (settings.password.length < 6) "At least 6 characters" else "", isWrong = settings.password.length < 6)
                        OutlinedButton(onClick = { model.change { it.copy(password = newPassword(12)) } }, enabled = !state.isOn, shape = MaterialTheme.shapes.medium) { Text("New") }
                    }
                    PlainField(if (settings.port == 0) "" else "${settings.port}", { text -> model.change { it.copy(port = text.filter(Char::isDigit).take(5).toIntOrNull() ?: 0) } }, "Port", keyboard = KeyboardType.Number, enabled = !state.isOn, note = if (settings.port in 1024..65535) "" else "Android allows 1024 to 65535", isWrong = settings.port !in 1024..65535)
                    if (state.isOn) Text("Stop the server to change these.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item(key = "keys") {
            Panel {
                Text("Keys that may log in", style = MaterialTheme.typography.titleSmall)
                Text("Safer than a password. Create a key here, share its private half with your computer, and turn it on.", Modifier.padding(top = 2.dp, bottom = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (key in keys.orEmpty()) Toggle(key.name, "${key.kind}, ${key.fingerprint.take(18)}…", key.id in settings.keys, enabled = !state.isOn) { value -> model.change { it.copy(keys = if (value) it.keys + key.id else it.keys - key.id) } }
                for (line in model.guests) Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(line.split(' ').getOrNull(2)?.ifEmpty { null } ?: "Added key", style = MaterialTheme.typography.bodyLarge)
                        Text(line.substringBefore(' '), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { model.changeGuests { it - line } }) { Icon(Icons.Rounded.Close, contentDescription = "Remove this key") }
                }
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { isMaking = true }, enabled = !state.isOn && keyMaker.work.isEmpty(), shape = MaterialTheme.shapes.medium) { Text(keyMaker.work.ifEmpty { "Create key" }) }
                    OutlinedButton(onClick = { isPasting = true }, shape = MaterialTheme.shapes.medium) { Text("Paste a public key") }
                    if (keys.orEmpty().isNotEmpty()) TextButton(onClick = { open(Tool.KEYS, "") }) { Text("Share a key") }
                }
            }
        }
        item(key = "rights") {
            Panel {
                Text("What people can do", style = MaterialTheme.typography.titleSmall)
                Text("Whoever logs in runs commands with the rights of this app and can read what it keeps. Android's settings and the data of other apps stay out of reach.", Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (model.hub.server.canOfferEverything) {
                    Text(if (model.mayUseEverything) "Your photos, downloads and other files are in the folder \"storage\"." else "Your photos, downloads and other files are out of reach, too, until you allow it.", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!model.mayUseEverything && android.os.Build.VERSION.SDK_INT >= 30) OutlinedButton(onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null))) } }, Modifier.padding(top = 6.dp), shape = MaterialTheme.shapes.medium) { Text("Allow access to files") }
                }
            }
        }
        if (events.isNotEmpty()) {
            item(key = "log") { SectionTitle("What happened") }
            itemsIndexed(events) { index, event -> ListRow(index == 0, index == events.lastIndex, isDense = true) { EventRow(event) } }
        }
    }
    if (isMaking) NewKeyDialog("Login to this phone", { isMaking = false }) { kind, name, passphrase -> keyMaker.make(kind, name, passphrase) { key -> model.change { it.copy(keys = it.keys + key.id) } } }
    if (isPasting) PasteKeyDialog({ isPasting = false }) { line -> model.changeGuests { it + line } }
}

@Composable
private fun PasteKeyDialog(onClose: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val line = text.trim().replace(Regex("\\s+"), " ")
    val isFine = SshKey.isPublic(line)
    AlertDialog(
        onDismissRequest = onClose, title = { Text("Paste a public key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("On your computer it is in a file such as .ssh/id_ed25519.pub, one long line.", style = MaterialTheme.typography.bodyMedium)
                PlainField(text, { text = it }, "ssh-ed25519 AAAA…", note = if (text.isNotBlank() && !isFine) "That is no public key" else "", isWrong = text.isNotBlank() && !isFine)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onClose()
                onDone(line)
            }, enabled = isFine) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/** One line of what has happened on a server. */
@Composable
fun EventRow(event: ServerEvent) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(clock(event.time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Label(event.client, if (event.isProblem) Tint.RED else Tint.SLATE)
        }
        Text(event.text, style = MaterialTheme.typography.bodyMedium)
    }
}
