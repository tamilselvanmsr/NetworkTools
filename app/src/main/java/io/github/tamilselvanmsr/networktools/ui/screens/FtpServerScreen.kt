package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import io.github.tamilselvanmsr.networktools.platform.PhoneServer
import io.github.tamilselvanmsr.networktools.platform.ServerSettings
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Fingerprint
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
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
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.clock
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.rememberRights
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FtpServerModel(application: Application) : ToolModel(application) {
    val server = services.remotes.server
    val guard = services.guard

    /** Null until they have been read. */
    var settings by mutableStateOf<ServerSettings?>(null)
        private set
    var addresses by mutableStateOf<List<String>>(emptyList())
        private set

    /** Clients, bytes sent, bytes received. */
    var counts by mutableStateOf(Triple(0, 0L, 0L))
        private set
    var mayUseEverything by mutableStateOf(server.mayUseEverything)
        private set
    private val drafts = Channel<ServerSettings>(Channel.CONFLATED)

    init {
        viewModelScope.launch {
            settings = withContext(Dispatchers.IO) { server.settings() }
            for (draft in drafts) withContext(Dispatchers.IO) { server.save(draft) }
        }
    }

    fun change(edit: (ServerSettings) -> ServerSettings) {
        val next = edit(settings ?: return)
        settings = next
        drafts.trySend(next)
    }

    fun adopt(folder: Uri) = change { it.copy(folder = server.adopt(folder)) }

    fun checkRights() {
        mayUseEverything = server.mayUseEverything
    }

    fun start() {
        val chosen = settings ?: return
        viewModelScope.launch(Dispatchers.IO) { server.start(chosen) }
    }

    fun halt() {
        viewModelScope.launch(Dispatchers.IO) { server.stop() }
    }

    suspend fun watch() {
        while (true) {
            addresses = withContext(Dispatchers.IO) { server.addresses() }
            counts = Triple(server.clients, server.sent, server.received)
            delay(1500)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FtpServerScreen(onBack: () -> Unit, model: FtpServerModel = viewModel()) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val state by model.server.state.collectAsState()
    val events by model.server.events.collectAsState()
    val rights = rememberRights(model.guard)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder -> folder?.let(model::adopt) }
    val settings = model.settings
    LaunchedEffect(state.isOn) { if (state.isOn) model.watch() }
    LifecycleResumeEffect(Unit) {
        model.checkRights()
        onPauseOrDispose { }
    }
    ToolScreen(Tool.FTP_SERVER.title, onBack) {
        if (settings == null) return@ToolScreen
        item(key = "control") {
            Panel {
                Text(
                    if (state.isOn) "Programs on your computer can reach the files on this phone at:" else "Lets computers on the same network fetch files from this phone, and send some if you like. Nothing goes over mobile data.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (state.isOn) {
                    if (model.addresses.isEmpty()) Text("Join a Wi-Fi network or turn on the hotspot. The address appears here.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    model.addresses.forEach { address ->
                        val full = "${if (settings.encrypts) "ftpes" else "ftp"}://${if (address.contains(':')) "[$address]" else address}:${settings.port}"
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(full.breakable(), Modifier.weight(1f), style = AppTheme.mono.merge(MaterialTheme.typography.titleMedium.copy(fontFamily = AppTheme.mono.fontFamily)))
                            IconButton(onClick = { context.copyText("Address", full) }) { Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy $full", Modifier.size(20.dp)) }
                        }
                    }
                    Text("User ${settings.user}, password ${settings.password}", Modifier.padding(top = 4.dp), style = AppTheme.mono)
                    Text(if (settings.encrypts) "Use a program such as FileZilla or WinSCP and choose \"explicit FTP over TLS\". Windows Explorer cannot encrypt." else "On Windows, type the address into the address bar of Explorer. On a Mac: Finder, Go, Connect to Server.", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RunButton(state.isOn, "Start the server", {
                    focus.clearFocus()
                    rights(model::start)
                }, model::halt, Modifier.padding(top = 14.dp), enabled = settings.folder.isNotEmpty() && settings.user.isNotBlank() && settings.password.isNotEmpty() && settings.port in 1024..65535)
            }
        }
        if (state.error.isNotEmpty()) item(key = "error") { Notice(state.error, Tone.WARNING) }
        if (state.isOn) item(key = "counts") { Panel { StatRow(Triple("Connected", "${model.counts.first}", ""), Triple("Sent", bytesText(model.counts.second), ""), Triple("Received", bytesText(model.counts.third), "")) } }
        if (state.fingerprint.isNotEmpty()) item(key = "certificate") {
            Panel {
                Fingerprint("SHA-256 of the certificate", state.fingerprint)
                Text("The other program asks once whether to trust it. It is the right phone if this is what it shows.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(key = "folder") {
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Icons.Rounded.Folder, active = settings.folder.isNotEmpty())
                    Column(Modifier.weight(1f)) {
                        Text("What to share", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(model.server.nameOf(settings.folder).ifEmpty { "Choose a folder first" }, style = MaterialTheme.typography.titleSmall)
                    }
                }
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { runCatching { picker.launch(null) } }, enabled = !state.isOn, shape = MaterialTheme.shapes.medium) { Text("Choose a folder") }
                    if (model.server.canOfferEverything && settings.folder != PhoneServer.EVERYTHING) OutlinedButton(onClick = {
                        model.change { it.copy(folder = PhoneServer.EVERYTHING) }
                        if (!model.mayUseEverything) runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null))) }
                    }, enabled = !state.isOn, shape = MaterialTheme.shapes.medium) { Text("Whole storage") }
                }
                if (settings.folder == PhoneServer.EVERYTHING && !model.mayUseEverything) Text("Android has not given access to all files yet. Press \"Allow\" and turn it on for this app.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                if (settings.folder == PhoneServer.EVERYTHING && !model.mayUseEverything && android.os.Build.VERSION.SDK_INT >= 30) OutlinedButton(onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null))) } }, shape = MaterialTheme.shapes.medium) { Text("Allow") }
            }
        }
        item(key = "login") {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlainField(settings.user, { text -> model.change { it.copy(user = text.filterNot(Char::isWhitespace).take(40)) } }, "User", enabled = !state.isOn)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PlainField(settings.password, { text -> model.change { it.copy(password = text.take(60)) } }, "Password", Modifier.weight(1f), enabled = !state.isOn)
                        OutlinedButton(onClick = { model.change { it.copy(password = model.server.newPassword()) } }, enabled = !state.isOn, shape = MaterialTheme.shapes.medium) { Text("New") }
                    }
                    PlainField(if (settings.port == 0) "" else "${settings.port}", { text -> model.change { it.copy(port = text.filter(Char::isDigit).take(5).toIntOrNull() ?: 0) } }, "Port", keyboard = KeyboardType.Number, enabled = !state.isOn, note = if (settings.port in 1024..65535) "" else "Android allows 1024 to 65535", isWrong = settings.port !in 1024..65535)
                    Toggle("Allow changes", if (settings.canWrite) "Others can add, change and delete files" else "Others can only look and fetch", settings.canWrite, enabled = !state.isOn) { value -> model.change { it.copy(canWrite = value) } }
                    Toggle("Insist on encryption", if (settings.encrypts) "Only programs that know FTP over TLS get in" else "The password and the files can be read on the way", settings.encrypts, enabled = !state.isOn) { value -> model.change { it.copy(encrypts = value) } }
                    if (state.isOn) Text("Stop the server to change these.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (events.isNotEmpty()) {
            item(key = "log") { SectionTitle("What happened") }
            itemsIndexed(events) { index, event ->
                ListRow(index == 0, index == events.lastIndex, isDense = true) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(clock(event.time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Label(event.client, if (event.isProblem) Tint.RED else Tint.SLATE)
                        }
                        Text(event.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
