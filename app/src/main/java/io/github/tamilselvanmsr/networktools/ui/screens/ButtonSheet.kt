package io.github.tamilselvanmsr.networktools.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.core.control.IrCode
import io.github.tamilselvanmsr.networktools.core.control.IrFile
import io.github.tamilselvanmsr.networktools.core.control.IrRemote
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.ui.components.PlainField
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.felt
import io.github.tamilselvanmsr.networktools.ui.components.icon
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme

/** The button that somebody changes. @param index its place in the remote, or -1 for one that is not there yet @param name what it means so far, or "" */
data class Touched(val index: Int, val name: String)

/** What a button of this name looks like, also when the name is one of its own. */
private fun pictureOf(name: String): ImageVector? = (Key.named(name) ?: Key.like(name))?.icon

/** Everything that can be done with one button of an infrared remote: try it, copy its code, give it another meaning or another code, or delete it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ButtonSheet(touched: Touched, remote: IrRemote, onTry: (IrCode) -> Unit, /** Tries codes until this button is found. */ onFind: (name: String) -> Unit, onSave: (IrRemote) -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        ButtonEditor(touched, remote, onTry, onFind, onSave)
    }
}

@Composable
internal fun ButtonEditor(touched: Touched, remote: IrRemote, onTry: (IrCode) -> Unit, onFind: (name: String) -> Unit, onSave: (IrRemote) -> Unit) {
    val context = LocalContext.current
    val before = remote.buttons.getOrNull(touched.index)
    var name by remember(touched) { mutableStateOf(before?.name ?: touched.name) }
    var text by remember(touched) { mutableStateOf(before?.code?.write().orEmpty()) }
    var isPicking by remember(touched) { mutableStateOf(touched.name.isEmpty() && before == null) }
    if (isPicking) return KeyPicker(remote, name, { isPicking = false }) {
        name = it
        isPicking = false
    }
    val code = remember(text, touched) { if (before != null && text == before.code.write()) before.code else IrFile.code(text.trim().replace(Regex("\\s+"), " ")) }
    val label = Key.named(name)?.label ?: name.replace('_', ' ').trim().ifEmpty { "New button" }
    val holder = remote.buttons.getOrNull(remote.find(name).takeIf { it != touched.index } ?: -1)
    val isChanged = before == null || name != before.name || code != before.code
    val colors = MaterialTheme.colorScheme
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Picture(name)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (code == null) "No code yet" else "${code.summary} · ${frequency(code.carrier)}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        if (code != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = felt { onTry(code) }, Modifier.weight(1f).height(48.dp), shape = MaterialTheme.shapes.medium) {
                Icon(Icons.Rounded.SettingsRemote, contentDescription = null, Modifier.size(18.dp))
                Text("Try it", Modifier.padding(start = 8.dp), maxLines = 1)
            }
            OutlinedButton(onClick = { context.copyText("$label: code", code.write()) }, Modifier.weight(1f).height(48.dp), shape = MaterialTheme.shapes.medium) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, Modifier.size(18.dp))
                Text("Copy code", Modifier.padding(start = 8.dp), maxLines = 1)
            }
        }
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surfaceContainerHigh).clickable(onClickLabel = "Change what it does") { isPicking = true }.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("What it does", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(if (name.isEmpty()) "Choose" else label, style = MaterialTheme.typography.titleSmall)
            }
            Text("Change", style = MaterialTheme.typography.labelLarge, color = colors.primary)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = colors.primary)
        }
        if (holder != null) Text(if (before != null) "“$label” is taken. The two buttons change places, so no code is lost." else "“$label” has a code already. It gets this one instead.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Its code") }, maxLines = 3, shape = MaterialTheme.shapes.medium, isError = text.isNotBlank() && code == null, textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = AppTheme.mono.fontFamily),
            supportingText = { Text(if (text.isNotBlank() && code == null) "The app cannot read this" else "Like NEC 4 8, or paste a Pronto or Broadlink code") },
        )
        if (before == null) {
            val others = remote.buttons.distinctBy { it.code }
            if (others.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Same code as another button", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (other in others) AssistChip(onClick = { text = other.code.write() }, label = { Text(other.key?.label ?: other.label) }, leadingIcon = pictureOf(other.name)?.let { picture -> ({ Icon(picture, contentDescription = null, Modifier.size(18.dp)) }) })
                }
            }
            if (remember(remote) { remote.free().isNotEmpty() }) OutlinedButton(onClick = { onFind(name) }, Modifier.fillMaxWidth().height(48.dp), shape = MaterialTheme.shapes.medium) {
                Icon(Icons.Rounded.Search, contentDescription = null, Modifier.size(18.dp))
                Text("Find it by trying codes", Modifier.padding(start = 8.dp), maxLines = 1)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (before != null) TextButton(onClick = { onSave(remote.without(touched.index)) }, Modifier.height(50.dp)) {
                Icon(Icons.Rounded.Delete, contentDescription = null, Modifier.size(18.dp), tint = colors.error)
                Text("Delete", Modifier.padding(start = 6.dp), color = colors.error)
            }
            Button(onClick = {
                if (code != null) onSave(if (before == null) remote.with(name, code) else (if (name != before.name) remote.renamed(touched.index, name) else remote).let { it.copy(buttons = it.buttons.mapIndexed { place, button -> if (place == touched.index) button.copy(code = code) else button }) })
            }, Modifier.weight(1f).height(50.dp), enabled = code != null && name.isNotBlank() && isChanged, shape = MaterialTheme.shapes.medium) { Text(if (holder != null && before != null) "Save and swap" else "Save") }
        }
    }
}

@Composable
private fun Picture(name: String) {
    Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
        val picture = pictureOf(name)
        val ink = MaterialTheme.colorScheme.onPrimaryContainer
        if (picture != null) Icon(picture, contentDescription = null, Modifier.size(26.dp), tint = ink)
        else Text(Key.named(name)?.digit?.toString() ?: name.trim().take(1).uppercase().ifEmpty { "?" }, style = MaterialTheme.typography.titleLarge, color = ink)
    }
}

/** All that a button can mean, with a field that searches and takes any other name as well. */
@Composable
private fun KeyPicker(remote: IrRemote, before: String, onBack: () -> Unit, onPick: (String) -> Unit) {
    var search by remember { mutableStateOf("") }
    val wanted = search.trim()
    val shown = remember(wanted) { if (wanted.isEmpty()) likely(remote.kind) else Key.entries.filter { it.label.contains(wanted, ignoreCase = true) || it == Key.named(wanted) }.distinctBy { it.label } }
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (before.isNotEmpty()) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Text("What does it do?", style = MaterialTheme.typography.titleLarge)
        }
        PlainField(search, { search = it }, "Search, or a name of your own")
        if (wanted.isNotEmpty() && Key.named(wanted) == null) OutlinedButton(onClick = { onPick(wanted) }, Modifier.fillMaxWidth().height(48.dp), shape = MaterialTheme.shapes.medium) { Text("Call it “$wanted”", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in shown.chunked(4)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (key in row) KeyTile(key, key in remote.keys, Modifier.weight(1f)) { onPick(key.plain) }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
