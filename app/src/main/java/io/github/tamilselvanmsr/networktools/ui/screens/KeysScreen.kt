package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.remote.KeyKind
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import io.github.tamilselvanmsr.networktools.core.remote.RemoteKind
import io.github.tamilselvanmsr.networktools.core.remote.SshKey
import io.github.tamilselvanmsr.networktools.core.remote.SshLogin
import io.github.tamilselvanmsr.networktools.core.remote.UntrustedServer
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Fingerprint
import io.github.tamilselvanmsr.networktools.ui.components.Hairline
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.PlainField
import io.github.tamilselvanmsr.networktools.ui.components.SecretField
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.copies
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.dateTime
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class KeysModel(application: Application) : ToolModel(application) {
    val hub = services.remotes

    /** What is being done, or "". */
    var work by mutableStateOf("")
        private set

    /** What came of it. */
    var outcome by mutableStateOf<Outcome?>(null)

    class Outcome(val title: String, val text: String, /** A server that could log in with this key from now on. */ val offer: Pair<Remote, SshKey>? = null)

    init {
        viewModelScope.launch(Problems.handler) {
            hub.keys.load()
            hub.book.load()
        }
    }

    private fun act(label: String, block: suspend () -> Unit) {
        if (work.isNotEmpty()) return
        work = label
        viewModelScope.launch(Problems.handler) {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: UntrustedServer) {
                outcome = Outcome("Not connected", "Connect to ${error.host} once first and agree to its key. After that this works.")
            } catch (error: Exception) {
                outcome = Outcome("That did not work", error.friendly())
            } finally {
                work = ""
            }
        }
    }

    fun make(kind: KeyKind, name: String, passphrase: String, onMade: (SshKey) -> Unit) = act("Making the key") { onMade(hub.keys.add(withContext(Dispatchers.Default) { SshKey.make(kind, name, passphrase) })) }

    fun import(source: Uri, onMade: (SshKey) -> Unit) = act("Reading the key") {
        onMade(hub.keys.add(withContext(Dispatchers.IO) { hub.storage.describe(source).let { (name, _) -> SshKey.read(hub.storage.readText(source), name.removeSuffix(".pem").removeSuffix(".key")) } }))
    }

    fun rename(key: SshKey, name: String) = act("Renaming") { hub.keys.rename(key.id, name) }
    fun forget(key: SshKey) = act("Deleting") { hub.keys.forget(key.id) }

    /** Lets the key log in on a server from now on. */
    fun admit(key: SshKey, remote: Remote) = act("Logging in to ${remote.title}") {
        val server = hub.book.find(remote.id) ?: remote
        withContext(Dispatchers.IO) { SshLogin(server).use { it.admit(key.publicKey) } }
        outcome = Outcome("${remote.title} takes this key now", "Do you want to log in there with the key from now on? The password stays saved in case the key ever stops working.", remote to key)
    }

    fun use(key: SshKey, remote: Remote) = act("Saving") { hub.book.update(remote.id) { it.copy(privateKey = key.privateKey) } }

    /** A file with the private half, for other apps. */
    fun file(key: SshKey, onDone: (Uri) -> Unit) = act("Writing the file") { onDone(withContext(Dispatchers.IO) { hub.storage.shareable(hub.storage.temporary(key.fileName).apply { writeText(key.privateKey) }) }) }

    fun write(text: String, target: Uri) = act("Writing the file") {
        withContext(Dispatchers.IO) { hub.storage.writeText(target, text) }
        outcome = Outcome("Saved", "The key is where you have put it.")
    }
}

/** The keys on this phone. */
@Composable
fun KeysScreen(onBack: () -> Unit, model: KeysModel = viewModel()) {
    val keys by model.hub.keys.all.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source -> source?.let { model.import(it) { } } }
    var isMaking by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<String?>(null) }
    ToolScreen(Tool.KEYS.title, onBack) {
        item(key = "add") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { isMaking = true }, Modifier.weight(1f).height(50.dp), enabled = model.work.isEmpty(), shape = MaterialTheme.shapes.medium) {
                    Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(20.dp))
                    Text("Create key", Modifier.padding(start = 8.dp), maxLines = 1)
                }
                OutlinedButton(onClick = { runCatching { picker.launch(arrayOf("*/*")) } }, Modifier.weight(1f).height(50.dp), enabled = model.work.isEmpty(), shape = MaterialTheme.shapes.medium) {
                    Icon(Icons.Rounded.FileOpen, contentDescription = null, Modifier.size(20.dp))
                    Text("Import key", Modifier.padding(start = 8.dp), maxLines = 1)
                }
            }
        }
        if (model.work.isNotEmpty()) item(key = "work") { Working(model.work) }
        val all = keys ?: return@ToolScreen
        if (all.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.Key, "Log in without a password", "A key has two halves. The public one goes to the server. The private one stays here and opens the door. Create a pair, or import the one you use on your computer.") }
        itemsIndexed(all, key = uniqueKeys(all) { key -> key.id }) { index, key -> ListRow(index == 0, index == all.lastIndex) { KeyRow(key) { shown = key.id } } }
        if (all.isNotEmpty()) item(key = "about") { Text("The private halves are encrypted with a key that never leaves this phone. Servers that you have set up with a key keep working when you delete it here.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (isMaking) NewKeyDialog(android.os.Build.MODEL.orEmpty(), { isMaking = false }) { kind, name, passphrase -> model.make(kind, name, passphrase) { shown = it.id } }
    keys?.firstOrNull { it.id == shown }?.let { key -> KeySheet(key, model) { shown = null } }
    model.outcome?.let { outcome ->
        AlertDialog(
            onDismissRequest = { model.outcome = null }, title = { Text(outcome.title) }, text = { Text(outcome.text) },
            confirmButton = {
                TextButton(onClick = {
                    outcome.offer?.let { (remote, key) -> model.use(key, remote) }
                    model.outcome = null
                }) { Text(if (outcome.offer != null) "Use the key" else "OK") }
            },
            dismissButton = if (outcome.offer != null) ({ TextButton(onClick = { model.outcome = null }) { Text("Not now") } }) else null,
        )
    }
}

@Composable
private fun Working(text: String) {
    Column(Modifier.padding(horizontal = 4.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
    }
}

@Composable
private fun KeyRow(key: SshKey, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(Icons.Rounded.Key)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(key.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Label(key.kind, Tint.VIOLET)
                if (key.isLocked) Label("Passphrase", Tint.SLATE)
            }
            Text(key.fingerprint, style = MaterialTheme.typography.bodySmall.copy(fontFamily = AppTheme.mono.fontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KeySheet(key: SshKey, model: KeysModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val servers by model.hub.book.all.collectAsState()
    var isShowingSecret by remember { mutableStateOf(false) }
    var isChoosing by remember { mutableStateOf(false) }
    var isNaming by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    val savePublic = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { target -> target?.let { model.write(key.publicKey + "\n", it) } }
    val savePrivate = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { target -> target?.let { model.write(key.privateKey, it) } }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Rounded.Key)
                Column(Modifier.weight(1f)) {
                    Text(key.name, style = MaterialTheme.typography.titleMedium)
                    Text("${key.kind}, from ${dateTime(key.created)}" + if (key.isLocked) ", with passphrase" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Fingerprint("Fingerprint", key.fingerprint)
                Column(Modifier.copies("Public key", key.publicKey)) {
                    Text("Public key", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(key.publicKey, style = AppTheme.mono, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
            if (model.work.isNotEmpty()) Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Working(model.work) }
            Hairline()
            SheetAction(Icons.Rounded.ContentCopy, "Copy public key") { context.copyText("Public key", key.publicKey) }
            SheetAction(Icons.Rounded.Share, "Share public key") { context.shareText("public key", key.publicKey) }
            SheetAction(Icons.Rounded.SaveAlt, "Save public key to a file") { runCatching { savePublic.launch("${key.fileName}.pub") } }
            SheetAction(Icons.Rounded.Dns, "Put it on a server", "So that this phone gets in without a password") { isChoosing = true }
            SheetAction(Icons.Rounded.EnhancedEncryption, "Share or save private key", "To log in to this phone, or to use the key on a computer") { isShowingSecret = true }
            SheetAction(Icons.Rounded.DriveFileRenameOutline, "Rename") { isNaming = true }
            SheetAction(Icons.Rounded.Delete, "Delete", color = MaterialTheme.colorScheme.error) { isDeleting = true }
        }
    }
    if (isNaming) NameDialog("Rename", key.name, "Rename", { isNaming = false }, takesAll = true) { model.rename(key, it) }
    if (isDeleting) AlertDialog(
        onDismissRequest = { isDeleting = false }, title = { Text("Delete ${key.name}?") }, text = { Text("If you have no copy of the private key anywhere else, nobody can log in with it any more.") },
        confirmButton = {
            TextButton(onClick = {
                isDeleting = false
                onClose()
                model.forget(key)
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { isDeleting = false }) { Text("Cancel") } },
    )
    if (isShowingSecret) AlertDialog(
        onDismissRequest = { isShowingSecret = false }, title = { Text("The private key is a secret") },
        text = { Text("Whoever has this file can log in wherever the key is known." + (if (key.isLocked) " It still asks for its passphrase." else " It has no passphrase, so nothing else protects it.") + " Send it only to a device of your own, and not by e-mail or chat.") },
        confirmButton = {
            Row {
                TextButton(onClick = {
                    isShowingSecret = false
                    runCatching { savePrivate.launch(key.fileName) }
                }) { Text("Save") }
                TextButton(onClick = {
                    isShowingSecret = false
                    model.file(key) { context.startActivity(model.hub.storage.share(it, key.fileName)) }
                }) { Text("Share") }
            }
        },
        dismissButton = { TextButton(onClick = { isShowingSecret = false }) { Text("Cancel") } },
    )
    if (isChoosing) AlertDialog(
        onDismissRequest = { isChoosing = false }, title = { Text("On which server?") },
        text = {
            val fitting = servers.orEmpty().filter { it.kind == RemoteKind.SSH || it.kind == RemoteKind.SFTP }.distinctBy { Triple(it.host, it.port, it.user) }
            if (fitting.isEmpty()) Text("Save an SSH or SFTP server first. The app logs in there once, with the password, and adds the public key.")
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (remote in fitting) Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable {
                    isChoosing = false
                    model.admit(key, remote)
                }.padding(vertical = 10.dp, horizontal = 4.dp)) {
                    Text(remote.title, style = MaterialTheme.typography.titleSmall)
                    Text(remote.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = { isChoosing = false }) { Text("Cancel") } },
    )
}

@Composable
private fun SheetAction(icon: ImageVector, text: String, detail: String = "", color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, contentDescription = null, tint = color)
    Column {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun NewKeyDialog(first: String, onClose: () -> Unit, onMake: (KeyKind, String, String) -> Unit) {
    var kind by remember { mutableStateOf(KeyKind.ED25519) }
    var name by remember { mutableStateOf(first) }
    var passphrase by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose, title = { Text("Create a key") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Choices(KeyKind.entries, kind, { kind = it }) { it.label }
                Text(kind.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PlainField(name, { name = it.take(60) }, "Name")
                SecretField(passphrase, { passphrase = it }, "Passphrase (optional)", note = "Asked for whenever the key is used")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onClose()
                onMake(kind, name.trim(), passphrase)
            }, enabled = name.isNotBlank()) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
