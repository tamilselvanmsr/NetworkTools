package io.github.tamilselvanmsr.networktools.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import io.github.tamilselvanmsr.networktools.core.remote.RemoteKind
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.DownloadPlace
import io.github.tamilselvanmsr.networktools.platform.RemoteHub
import io.github.tamilselvanmsr.networktools.platform.TerminalSession
import io.github.tamilselvanmsr.networktools.platform.adoptFolder
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.PlainField
import io.github.tamilselvanmsr.networktools.ui.components.Refreshable
import io.github.tamilselvanmsr.networktools.ui.components.SecretField
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.itemGap
import io.github.tamilselvanmsr.networktools.ui.components.rememberRights
import kotlinx.coroutines.launch

/** Everything about other machines, and about this phone as one of them. */
@Composable
fun ServersPage(open: Open, lan: LanModel, model: RemotesModel = viewModel(), nearby: NearbyModel = viewModel()) {
    val online = lan.online.size
    LaunchedEffect(online, lan.chosen?.id) { nearby.refresh(lan) }
    val all by model.hub.book.all.collectAsState()
    val sessions by model.hub.sessions.collectAsState()
    val transfers by model.hub.transfers.collectAsState()
    val place by model.hub.downloadPlace.collectAsState()
    val ftp by model.hub.server.state.collectAsState()
    val ssh by model.hub.ssh.state.collectAsState()
    val keys by model.hub.keys.all.collectAsState()
    val rights = rememberRights(model.guard)
    var isChoosingPlace by remember { mutableStateOf(false) }
    var isEditingLogin by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { model.hub.keys.load() }
    fun openShell(session: TerminalSession) = open(Tool.SHELL, "${session.id}")
    fun connect(remote: Remote) = if (remote.kind.hasFiles) open(Tool.FILES, remote.id) else rights { openShell(model.hub.openTerminal(remote)) }
    Refreshable({ if (!nearby.running) nearby.search(lan, everyone = false) }, Modifier.fillMaxSize(), nearby.running) {
        LazyColumn(Modifier.fillMaxSize().widthIn(max = 720.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(itemGap)) {
            item(key = "add") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { open(Tool.SERVER, "new SMB") }, Modifier.weight(1f).height(50.dp), shape = MaterialTheme.shapes.medium) {
                        Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(20.dp))
                        Text("Add server", Modifier.padding(start = 8.dp), maxLines = 1)
                    }
                    OutlinedButton(onClick = { open(Tool.NEARBY, "") }, Modifier.weight(1f).height(50.dp), shape = MaterialTheme.shapes.medium) {
                        Icon(Icons.Rounded.Radar, contentDescription = null, Modifier.size(20.dp))
                        Text("Find servers", Modifier.padding(start = 8.dp), maxLines = 1)
                    }
                }
            }
            if (sessions.isNotEmpty()) {
                item(key = "open") { SectionTitle("Open terminals") }
                itemsIndexed(sessions, key = uniqueKeys(sessions) { session -> "session-${session.id}" }) { index, session -> ListRow(index == 0, index == sessions.lastIndex) { SessionRow(session, { model.hub.closeTerminal(session) }) { openShell(session) } } }
            }
            if (transfers.isNotEmpty()) {
                item(key = "transfers") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("Transfers", Modifier.weight(1f))
                        if (transfers.any { !it.isActive }) TextButton(onClick = model.hub::clearFinished) { Text("Clear finished") }
                    }
                }
                transferItems(transfers.take(8), model.hub)
            }
            val saved = all ?: return@LazyColumn
            if (saved.isEmpty()) {
                item(key = "none") { EmptyState(Icons.Rounded.Storage, "Your other machines", "Browse shared folders and file servers (SMB, FTP, SFTP, WebDAV), or log in to a command line (SSH, Telnet).") }
            } else {
                item(key = "saved") { SectionTitle("Saved servers") }
                itemsIndexed(saved, key = uniqueKeys(saved) { remote -> "saved-${remote.id}" }) { index, remote ->
                    val more = when (remote.kind) {
                        RemoteKind.SFTP -> listOf("Open terminal" to { connect(model.turnInto(remote, RemoteKind.SSH)) })
                        RemoteKind.SSH -> listOf("Browse its files" to { connect(model.turnInto(remote, RemoteKind.SFTP)) })
                        else -> emptyList()
                    }
                    ListRow(index == 0, index == saved.lastIndex) { RemoteRow(remote, { connect(remote) }, more + listOf("Edit" to { open(Tool.SERVER, "edit ${remote.id}") }), { model.forget(remote) }) }
                }
            }
            val fresh = nearby.servers.filter { saved.matching(it.kind, it.host, it.port) == null }
            if (fresh.isNotEmpty()) {
                item(key = "found") { SectionTitle("Found on this network") }
                itemsIndexed(fresh, key = uniqueKeys(fresh) { server -> "found-${server.key}" }) { index, server -> ListRow(index == 0, index == fresh.lastIndex) { NearbyRow(server, server.name.ifEmpty { lan.find(server.host)?.device?.name ?: server.host }, "Add") { open(Tool.SERVER, "new ${server.toRemote().address}") } } }
            }
            item(key = "phone") { SectionTitle("This phone") }
            item(key = "phone-1") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionCard(Icons.Rounded.Terminal, "Local terminal", "The command line of this phone", Modifier.weight(1f)) { rights { openShell(model.hub.openPhone()) } }
                    ActionCard(Tool.SSH_SERVER.icon, Tool.SSH_SERVER.title, if (ssh.isOn) "On, waiting for logins" else Tool.SSH_SERVER.summary, Modifier.weight(1f), ssh.isOn) { open(Tool.SSH_SERVER, "") }
                }
            }
            item(key = "phone-2") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionCard(Tool.FTP_SERVER.icon, Tool.FTP_SERVER.title, if (ftp.isOn) "On, sharing files" else Tool.FTP_SERVER.summary, Modifier.weight(1f), ftp.isOn) { open(Tool.FTP_SERVER, "") }
                    ActionCard(Tool.KEYS.icon, Tool.KEYS.title, keys?.size?.takeIf { it > 0 }?.let { "${count(it, "key")} on this phone" } ?: Tool.KEYS.summary, Modifier.weight(1f)) { open(Tool.KEYS, "") }
                }
            }
            item(key = "settings") { SectionTitle("Settings") }
            item(key = "place") { ListRow(first = true, last = false) { SettingRow(Icons.Rounded.Download, "Downloads go to", model.hub.storage.nameOf(place.folder) + if (place.asks) ", asks every time" else "") { isChoosingPlace = true } } }
            item(key = "login") { ListRow(first = false, last = true) { SettingRow(Icons.Rounded.Person, "Default login", model.usual?.first?.ifEmpty { null }?.let { "New servers begin with \"$it\"" } ?: "None. New servers begin empty.") { isEditingLogin = true } } }
        }
    }
    if (isChoosingPlace) PlaceDialog(model.hub, null, { isChoosingPlace = false }) { }
    if (isEditingLogin) UsualLoginDialog(model.usual ?: ("" to ""), { isEditingLogin = false }, model::setUsual)
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Change", onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun UsualLoginDialog(before: Pair<String, String>, onClose: () -> Unit, onSave: (String, String) -> Unit) {
    var user by remember { mutableStateOf(before.first) }
    var password by remember { mutableStateOf(before.second) }
    fun save() {
        onSave(user.trim(), password)
        onClose()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Default login") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("New servers begin with this name and password. The password is encrypted with a key that never leaves this phone.", style = MaterialTheme.typography.bodyMedium)
                PlainField(user, { user = it }, "User")
                SecretField(password, { password = it }, "Password", onGo = { save() })
            }
        },
        confirmButton = { TextButton(onClick = { save() }) { Text("Save") } },
        dismissButton = {
            Row {
                if (before.first.isNotEmpty() || before.second.isNotEmpty()) TextButton(onClick = {
                    onSave("", "")
                    onClose()
                }) { Text("Remove") }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
}

/**
 * Where downloads go.
 *
 * @param what is about to be downloaded. Null when this is only about the setting
 * @param onChosen gets the folder, "" for the usual one
 */
@Composable
fun PlaceDialog(hub: RemoteHub, what: String?, onClose: () -> Unit, onChosen: (String) -> Unit) {
    val context = LocalContext.current
    val before = remember { hub.downloadPlace.value }
    var chosen by remember { mutableStateOf(before.folder.takeIf(hub.storage::isUsable).orEmpty()) }
    var picked by remember { mutableStateOf(chosen) }
    var asks by remember { mutableStateOf(before.asks) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        if (folder != null) context.adoptFolder(folder).let {
            picked = it
            chosen = it
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (what == null) "Where do downloads go?" else "Save where?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (what != null) Text(what, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                for (folder in listOf("", picked).distinct()) Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).selectable(folder == chosen, role = Role.RadioButton) { chosen = folder }.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(folder == chosen, null)
                    Text(hub.storage.nameOf(folder), style = MaterialTheme.typography.bodyLarge)
                }
                OutlinedButton(onClick = { runCatching { picker.launch(null) } }, Modifier.padding(top = 4.dp), shape = MaterialTheme.shapes.medium) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, Modifier.size(18.dp))
                    Text("Choose a folder", Modifier.padding(start = 8.dp))
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(MaterialTheme.shapes.small).toggleable(!asks, role = Role.Checkbox) { asks = !it }.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(!asks, null)
                    Text("Always save here, without asking", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                hub.setDownloadPlace(DownloadPlace(chosen, asks))
                onClose()
                onChosen(chosen)
            }) { Text(if (what == null) "Save" else "Download") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
