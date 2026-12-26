package io.github.tamilselvanmsr.networktools.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.tamilselvanmsr.networktools.core.lan.DeviceService
import io.github.tamilselvanmsr.networktools.core.net.AddressRange
import io.github.tamilselvanmsr.networktools.core.net.AddressRanges
import io.github.tamilselvanmsr.networktools.core.net.AddressScope
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.scan.PortState
import io.github.tamilselvanmsr.networktools.core.scan.ServiceLink
import io.github.tamilselvanmsr.networktools.core.scan.ServiceNames
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.math.BigInteger

fun AddressScope.tone(): Tone = when (this) {
    AddressScope.PUBLIC -> Tone.INFO
    AddressScope.CGNAT -> Tone.WARNING
    else -> Tone.NEUTRAL
}

/** Says whether an address is private, CGNAT, public or something else. Tap it to read what that means. */
@Composable
fun ScopeTag(address: String, modifier: Modifier = Modifier, subnet: Subnet? = null) {
    val scope = remember(address) { AddressRanges.scopeOf(address) } ?: return
    var open by remember { mutableStateOf(false) }
    Tag(scope.label, scope.tone(), modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "What does ${scope.label} mean?") { open = true })
    if (open) ScopeSheet(address, scope, subnet) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScopeSheet(address: String, scope: AddressScope, subnet: Subnet?, onClose: () -> Unit) {
    val plain = address.substringBefore('/')
    val range = remember(address) { AddressRanges.of(address) }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(plain, style = AppTheme.mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (scope == AddressScope.CGNAT) "CGNAT address" else "${scope.label} address", style = MaterialTheme.typography.headlineSmall)
                Text(scope.summary, style = MaterialTheme.typography.bodyMedium)
            }
            if (range != null) {
                Column {
                    Text("Its range", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Fact("Block", range.block, mono = true)
                    Fact("Goes from", range.first, mono = true)
                    Fact("Goes to", range.last, mono = true)
                    Fact("Size", addressCount(range.size))
                    Fact("Used for", range.use)
                    Fact("Defined in", range.standard)
                }
            }
            if (subnet != null && Ip.parseV4(plain)?.let { it in subnet } == true) {
                Column {
                    Text("Your network", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Fact("Subnet", subnet.toString(), mono = true)
                    Fact("Mask", Ip.format(subnet.mask), mono = true)
                    Fact("For devices", "${Ip.format(subnet.firstHost)} – ${Ip.format(subnet.lastHost)}", mono = true)
                    Fact("Room for", count(subnet.hostCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), "device"))
                    Text("Devices whose addresses share the first ${subnet.prefix} bits reach each other directly. Everything else goes through the router.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("The ranges people meet most", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val common = if (plain.contains(':')) AddressRanges.v6.take(4) else AddressRanges.v4.take(6)
                common.forEach { RangeRow(it) }
                if (!plain.contains(':')) Text("Nearly every other IPv4 address is public.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun RangeRow(range: AddressRange, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(range.block, Modifier.weight(1f), style = AppTheme.mono)
            Tag(range.scope.label, range.scope.tone())
        }
        Text(range.use, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "65,536 addresses", or a power of two once there are more than anyone can picture. */
fun addressCount(size: BigInteger): String = if (size == BigInteger.ONE) "1 address" else if (size.bitLength() <= 40) "%,d addresses".format(size) else "2^${size.bitLength() - 1} addresses"

/** An address with its scope beside it. Press and hold copies it, as with every [Fact]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddressFact(label: String, address: String?, subnet: Subnet? = null) {
    if (address.isNullOrBlank()) return
    Fact(label, address, mono = true) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(address.breakable(), style = AppTheme.mono, textAlign = TextAlign.End)
            ScopeTag(address, subnet = subnet)
        }
    }
}

private fun Context.view(address: String): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, address.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

/** Hands a service to whichever app on the phone understands its link, and helps to find one when none does. */
@Composable
fun rememberServiceOpener(): (ServiceLink) -> Unit {
    val context = LocalContext.current
    var missing by remember { mutableStateOf<ServiceLink?>(null) }
    missing?.let { link ->
        AlertDialog(
            onDismissRequest = { missing = null },
            title = { Text("No app can open this yet") },
            text = { Text("Nothing on this phone opens ${link.uri}\n\nThis kind of app does: ${link.appKind}.") },
            confirmButton = {
                TextButton(onClick = {
                    missing = null
                    val query = java.net.URLEncoder.encode(link.appKind, "UTF-8")
                    if (!context.view("market://search?q=$query&c=apps")) context.view("https://play.google.com/store/search?q=$query&c=apps")
                }) { Text("Find an app") }
            },
            dismissButton = {
                TextButton(onClick = {
                    missing = null
                    context.copyText("Address", link.uri)
                }) { Text("Copy address") }
            },
        )
    }
    return { link -> if (!context.view(link.uri)) missing = link }
}

/** A service of a device. Tapping it opens the right app, or copies the address where no kind of app exists for it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServiceRow(host: String, service: DeviceService, onOpen: (ServiceLink) -> Unit) {
    val context = LocalContext.current
    val link = service.link
    val action = link?.action ?: "Copy address"
    val name = ServiceNames.of(service.name)
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = action) { if (link != null) onOpen(link) else context.copyText("Address", "$host:${service.port}") }.padding(horizontal = 16.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.widthIn(min = 52.dp)) {
            Text("${service.port}", style = AppTheme.mono.copy(fontWeight = FontWeight.SemiBold))
            Text(service.protocol.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                if (service.remembered) Tag("From an earlier scan") else if (service.result == null) Tag("Announced")
                if (service.result?.state == PortState.OPEN_OR_FILTERED) Tag("Open or filtered")
                service.risk?.let { Tag(it, Tone.WARNING) }
            }
            val tls = service.result?.service?.tls
            val banner = service.result?.service?.banner?.takeIf { service.title.isEmpty() && service.software.isEmpty() }
            for (line in listOfNotNull(service.title, service.software, tls?.let { "${it.protocol} · ${it.commonName}" }, banner).filter { it.isNotBlank() && !name.contains(it, ignoreCase = true) }.distinct()) {
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (link != null) Text(link.action, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Icon(
            if (link != null) Icons.AutoMirrored.Rounded.OpenInNew else Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.padding(top = 2.dp).size(18.dp),
            tint = if (link != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        )
    }
}

/** Services that send passwords in the clear or let anyone in. */
private val DeviceService.risk: String?
    get() {
        val detail = result?.service?.detail.orEmpty()
        return when {
            result?.state != PortState.OPEN -> null
            name == "telnet" || name == "ftp" -> "Not encrypted"
            name == "adb" && detail.startsWith("Open") -> "Open to anyone"
            name == "redis" && detail == "No password set" || name == "mqtt" && detail.startsWith("Accepts") -> "No password"
            else -> null
        }
    }
