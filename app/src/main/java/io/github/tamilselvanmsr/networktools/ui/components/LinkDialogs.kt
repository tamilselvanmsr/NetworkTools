package io.github.tamilselvanmsr.networktools.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DriveFolderUpload
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import io.github.tamilselvanmsr.networktools.core.remote.RemoteKind
import io.github.tamilselvanmsr.networktools.core.remote.UntrustedServer
import io.github.tamilselvanmsr.networktools.platform.Guard
import io.github.tamilselvanmsr.networktools.platform.LinkState
import io.github.tamilselvanmsr.networktools.platform.Question
import io.github.tamilselvanmsr.networktools.platform.RemoteBook
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlinx.coroutines.launch

val RemoteKind.icon: ImageVector
    get() = when (this) {
        RemoteKind.SMB -> Icons.Rounded.FolderShared
        RemoteKind.FTP -> Icons.Rounded.DriveFolderUpload
        RemoteKind.SFTP -> Icons.Rounded.EnhancedEncryption
        RemoteKind.WEBDAV -> Icons.Rounded.Cloud
        RemoteKind.SSH -> Icons.Rounded.Terminal
        RemoteKind.TELNET -> Icons.Rounded.Keyboard
    }

/** The colours that these services have in the list of devices, too. */
val RemoteKind.tint: Tint get() = if (hasFiles) Tint.ORANGE else Tint.VIOLET

/** Whatever a server wants to have settled before it lets somebody in. */
@Composable
fun LinkDialogs(state: LinkState, remote: Remote, book: RemoteBook, onRetry: () -> Unit, onCancel: () -> Unit) {
    val scope = rememberCoroutineScope()
    when (state) {
        is LinkState.Asking -> QuestionDialog(state.question, onCancel)
        is LinkState.Unknown -> TrustDialog(state.server, onCancel) {
            scope.launch(Problems.handler) {
                book.update(remote.id) { it.copy(trusted = state.server.fingerprint) }
                onRetry()
            }
        }
        is LinkState.Refused -> LoginDialog(state.message, remote, book.isSaved(remote.id), onCancel) { next, isRemembered ->
            scope.launch(Problems.handler) {
                if (isRemembered) book.update(remote.id) { it.copy(user = next.user, password = next.password, passphrase = next.passphrase) } else book.lend(next)
                onRetry()
            }
        }
        else -> Unit
    }
}

@Composable
private fun TrustDialog(server: UntrustedServer, onCancel: () -> Unit, onTrust: () -> Unit) {
    val isChanged = server.before.isNotEmpty()
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (isChanged) "The server has another key" else "Is this the right server?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (isChanged) "${server.host} identifies itself differently than before. It may have been set up anew. It may also be somebody in between who wants to read along. Ask whoever runs the server if you do not know why."
                    else "${server.reason}. Compare the fingerprint with the one that the server's owner gives you, if you can. The app remembers it and warns you if it ever changes.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (isChanged) Fingerprint("Before", server.before)
                Fingerprint(if (isChanged) "Now (${server.what})" else server.what.replaceFirstChar { it.uppercase() }, server.fingerprint)
            }
        },
        confirmButton = { TextButton(onClick = onTrust) { Text(if (isChanged) "Trust the new key" else "Trust", color = if (isChanged) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
fun Fingerprint(label: String, value: String) {
    Column(Modifier.copies("Fingerprint", value)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value.breakable(), style = AppTheme.mono)
    }
}

@Composable
private fun QuestionDialog(question: Question, onCancel: () -> Unit) {
    val answers = remember(question) { mutableStateListOf(*Array(question.items.size) { "" }) }
    AlertDialog(
        onDismissRequest = {
            question.answer(null)
            onCancel()
        },
        title = { Text("The server asks") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (question.title.isNotBlank()) Text(question.title, style = MaterialTheme.typography.bodyMedium)
                question.items.forEachIndexed { index, (text, isShown) ->
                    val label = text.trimEnd(':', ' ').ifEmpty { "Answer" }
                    if (isShown) PlainField(answers[index], { answers[index] = it }, label) else SecretField(answers[index], { answers[index] = it }, label)
                }
            }
        },
        confirmButton = { TextButton(onClick = { question.answer(answers.toList()) }) { Text("Answer") } },
        dismissButton = {
            TextButton(onClick = {
                question.answer(null)
                onCancel()
            }) { Text("Cancel") }
        },
    )
}

@Composable
private fun LoginDialog(message: String, remote: Remote, isSaved: Boolean, onCancel: () -> Unit, onLogin: (Remote, Boolean) -> Unit) {
    var user by remember(remote) { mutableStateOf(remote.user) }
    var password by remember(remote) { mutableStateOf("") }
    var passphrase by remember(remote) { mutableStateOf(remote.passphrase) }
    // Whoever has left the password out before probably did so on purpose.
    var isRemembered by remember(remote) { mutableStateOf(!isSaved || remote.password.isNotEmpty()) }
    fun go() = onLogin(remote.copy(user = user.trim(), password = password.ifEmpty { if (user.trim() == remote.user) remote.password else "" }, passphrase = passphrase), isRemembered)
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Log in to ${remote.title}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(message, style = MaterialTheme.typography.bodyMedium)
                PlainField(user, { user = it }, "User")
                SecretField(password, { password = it }, "Password", onGo = { go() })
                if (remote.privateKey.isNotEmpty()) SecretField(passphrase, { passphrase = it }, "Passphrase of the private key")
                if (isSaved) Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).toggleable(isRemembered, role = Role.Checkbox) { isRemembered = it }.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(isRemembered, null)
                    Text("Remember it", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = { go() }) { Text("Log in") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/** One line of text that no keyboard should change. */
@Composable
fun PlainField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, keyboard: KeyboardType = KeyboardType.Text, enabled: Boolean = true, note: String = "", isWrong: Boolean = false) {
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.medium, isError = isWrong,
        supportingText = if (note.isEmpty()) null else ({ Text(note) }), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = keyboard, imeAction = ImeAction.Next),
    )
}

@Composable
fun SecretField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, note: String = "", onGo: (() -> Unit)? = null) {
    var isShown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.medium,
        supportingText = if (note.isEmpty()) null else ({ Text(note) }), visualTransformation = if (isShown) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = { IconButton(onClick = { isShown = !isShown }) { Icon(if (isShown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, contentDescription = if (isShown) "Hide" else "Show") } },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = if (onGo != null) ImeAction.Go else ImeAction.Done), keyboardActions = if (onGo != null) KeyboardActions(onGo = { onGo() }) else KeyboardActions.Default,
    )
}

/** Before something goes on in the background, Android wants to be asked for its notification, and older versions for the storage too. */
@Composable
fun rememberRights(guard: Guard, needsStorage: Boolean = false): (then: () -> Unit) -> Unit {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    // Whatever the answer is, the work begins. Without the storage it fails with a message that says why.
    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        waiting?.invoke()
        waiting = null
    }
    return { then ->
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33 && guard.shouldAskForNotifications()) add(Manifest.permission.POST_NOTIFICATIONS)
            if (needsStorage && Build.VERSION.SDK_INT < 29 && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (wanted.isEmpty()) {
            then()
        } else {
            waiting = then
            question.launch(wanted.toTypedArray())
        }
    }
}
