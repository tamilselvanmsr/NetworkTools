package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme

private const val PROJECT = "https://github.com/tamilselvanmsr/NetworkTools"

class UnlockModel(application: Application) : ToolModel(application) {
    val unlocker = services.unlocker
}

@Composable
fun UnlockScreen(onBack: () -> Unit, model: UnlockModel = viewModel()) {
    val unlocker = model.unlocker
    val context = LocalContext.current
    var token by rememberSaveable { mutableStateOf("") }
    var isWrong by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun unlock() {
        isWrong = !unlocker.enter(token)
        focus.clearFocus()
    }
    ToolScreen(Tool.UNLOCK.title, onBack) {
        if (unlocker.isUnlocked) item(key = "done") { Notice("Everything is unlocked on this phone. Thank you for supporting Network Tools.", Tone.GOOD) }
        item(key = "features") {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Feature(Icons.Rounded.Shield, "Firewall", "Keep apps, hosts and ports offline, on Wi-Fi or mobile data")
                    Feature(Icons.Rounded.GppMaybe, "Malware detection", "Be warned of harmful hosts, and have them blocked")
                    Feature(Icons.Rounded.Description, "PCAPNG captures", "Files that also tell which app sent a packet, for Wireshark")
                }
            }
        }
        if (unlocker.isUnlocked) return@ToolScreen
        if (!unlocker.takesTokens) {
            item(key = "store") { Notice("Purchases are not set up in this version of the app yet. The version on GitHub takes unlock tokens.", action = "Open GitHub", onAction = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, PROJECT.toUri())) } }) }
            return@ToolScreen
        }
        item(key = "code") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("1. Your installation code")
                Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(unlocker.code, style = AppTheme.mono.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold))
                        Text("Send it to the developer to get a token. It stands for this phone alone and says nothing about you.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { context.copyText("Installation code", unlocker.code) }, shape = MaterialTheme.shapes.medium) { Text("Copy") }
                            OutlinedButton(onClick = { context.shareText("Network Tools installation code", unlocker.code) }, shape = MaterialTheme.shapes.medium) { Text("Share") }
                            OutlinedButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, PROJECT.toUri())) } }, shape = MaterialTheme.shapes.medium) { Text("Developer") }
                        }
                    }
                }
            }
        }
        item(key = "token") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("2. Your token")
                Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            token,
                            {
                                token = it
                                isWrong = false
                            },
                            label = { Text("Starts with NT1.") }, isError = isWrong, minLines = 3, shape = MaterialTheme.shapes.medium, textStyle = AppTheme.mono, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (token.isNotBlank()) unlock() }),
                            supportingText = if (isWrong) ({ Text("This token was not made for this phone, or a part of it is missing.") }) else null,
                        )
                        Button(onClick = ::unlock, enabled = token.isNotBlank(), shape = MaterialTheme.shapes.medium) { Text("Unlock") }
                    }
                }
            }
        }
        item(key = "note") { Text("The token is checked on the phone. No account and no connection are needed, and it also works after a reinstallation.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon, active = true)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
