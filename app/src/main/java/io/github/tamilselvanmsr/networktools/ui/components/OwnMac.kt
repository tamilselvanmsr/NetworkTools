package io.github.tamilselvanmsr.networktools.ui.components

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint

/** The phone's own MAC address among other facts. Where Android keeps it to itself, somebody has to look it up in the settings once per network. */
@Composable
fun OwnMacFact(mac: String?, canType: Boolean, onSave: (String) -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    if (mac == null && !canType) return
    WideFact("MAC address", mac.orEmpty(), beside = {
        if (canType && mac != null) Icon(Icons.Rounded.Edit, contentDescription = "Change the MAC address", Modifier.clip(CircleShape).clickable { asking = true }.padding(3.dp).size(14.dp), tint = MaterialTheme.colorScheme.primary)
    }, trailing = {
        if (canType && mac == null) TextButton(onClick = { asking = true }) { Text("Add") }
    }) {
        if (mac != null) MacText(mac, "", Mac.isRandomized(mac), style = macStyle) else Text("Android hides it from apps", style = MaterialTheme.typography.bodyMedium)
    }
    if (asking) OwnMacDialog(mac.orEmpty(), onSave) { asking = false }
}

/** Stands where the phone's own MAC address would be, and asks for it. */
@Composable
fun AddOwnMac(onSave: (String) -> Unit, modifier: Modifier = Modifier) {
    var asking by rememberSaveable { mutableStateOf(false) }
    Label("Add MAC address", Tint.SLATE, modifier.clip(RoundedCornerShape(6.dp)).clickable { asking = true }, icon = Icons.Rounded.Edit)
    if (asking) OwnMacDialog("", onSave) { asking = false }
}

@Composable
private fun OwnMacDialog(known: String, onSave: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf(known) }
    val mac = remember(text) { Mac.normalize(text)?.takeIf(Mac::isUsable) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("This phone's MAC address") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Since version 11, Android tells it to no app, but its settings show it. Open your network there, look for \"Randomized MAC address\" or \"MAC address\", and enter it here. The app remembers it for this network.")
                OutlinedButton(onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) } }, shape = MaterialTheme.shapes.medium) { Text("Open Wi-Fi settings") }
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), label = { Text("MAC address") }, placeholder = { Text("A1:B2:C3:D4:E5:F6", style = AppTheme.mono) }, textStyle = AppTheme.mono, singleLine = true,
                    isError = text.count(Char::isLetterOrDigit) >= 12 && mac == null, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                mac?.let(onSave)
                onClose()
            }, enabled = mac != null) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
