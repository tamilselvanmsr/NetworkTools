package io.github.tamilselvanmsr.networktools.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.lan.DeviceService
import io.github.tamilselvanmsr.networktools.core.net.AddressClass
import io.github.tamilselvanmsr.networktools.core.net.AddressRange
import io.github.tamilselvanmsr.networktools.core.net.AddressRanges
import io.github.tamilselvanmsr.networktools.core.net.AddressScope
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import io.github.tamilselvanmsr.networktools.core.remote.RemoteKind
import io.github.tamilselvanmsr.networktools.core.scan.PortState
import io.github.tamilselvanmsr.networktools.core.scan.ServiceLink
import io.github.tamilselvanmsr.networktools.core.scan.ServiceNames
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.screens.entrance
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import java.math.BigInteger
import kotlinx.coroutines.launch

/** The colour of an address: public ones are blue, the ones that a provider shares yellow, and each of the three private blocks has its own. */
fun addressTint(address: String): Tint? = AddressRanges.scopeOf(address)?.let { scope ->
    when (if (scope == AddressScope.PRIVATE) AddressRanges.classOf(address) else null) {
        AddressClass.A -> Tint.PINK
        AddressClass.B -> Tint.TEAL
        else -> scope.tint
    }
}

/** "Public", "CGNAT" or "Private C", where the letter says which of the three private blocks it is. */
fun addressWord(address: String): String? = AddressRanges.scopeOf(address)?.let { scope -> if (scope == AddressScope.PRIVATE) "${scope.label} ${AddressRanges.classOf(address)}" else scope.label }

val AddressScope.tint: Tint
    get() = when (this) {
        AddressScope.PUBLIC -> Tint.BLUE
        AddressScope.CGNAT -> Tint.YELLOW
        AddressScope.PRIVATE, AddressScope.UNIQUE_LOCAL -> Tint.GREEN
        else -> Tint.SLATE
    }

/** Says whether an address is private, CGNAT, public or something else. Tap it to read what that means. */
@Composable
fun ScopeTag(address: String, modifier: Modifier = Modifier, subnet: Subnet? = null) {
    val scope = remember(address) { AddressRanges.scopeOf(address) } ?: return
    var open by remember { mutableStateOf(false) }
    val word = remember(address) { addressWord(address) } ?: scope.label
    Label(word, addressTint(address) ?: scope.tint, modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "What does $word mean?") { open = true })
    if (open) ScopeSheet(address, scope, subnet) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScopeSheet(address: String, scope: AddressScope, subnet: Subnet?, onClose: () -> Unit) {
    val plain = address.substringBefore('/')
    val range = remember(address) { AddressRanges.of(address) }
    val family = remember(address) { AddressRanges.classOf(address) }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(plain, style = AppTheme.mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (scope == AddressScope.CGNAT) "CGNAT address" else "${scope.label} address", style = MaterialTheme.typography.headlineSmall)
                Text(scope.summary, style = MaterialTheme.typography.bodyMedium)
                if (family != null) Text("Class $family: ${family.summary}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (range != null) {
                Column {
                    Text("Its range", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Fact("Block", range.block, mono = true)
                    Fact("Goes from", range.first, mono = true)
                    Fact("Goes to", range.last, mono = true)
                    Fact("Size", addressCount(range.size))
                    family?.let { Fact("Class", "$it, first number ${it.numbers.first} to ${it.numbers.last}") }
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
            Label(addressWord(range.first) ?: range.scope.label, addressTint(range.first) ?: range.scope.tint)
        }
        Text(range.use, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "65,536 addresses", or a power of two once there are more than anyone can picture. */
fun addressCount(size: BigInteger): String = if (size == BigInteger.ONE) "1 address" else if (size.bitLength() <= 40) "%,d addresses".format(size) else "2^${size.bitLength() - 1} addresses"

/** The face of an address that a page is about, a little larger than in running text. */
val addressStyle: TextStyle
    @Composable get() = AppTheme.mono.copy(fontSize = 16.sp, lineHeight = 22.sp)

/** The face of a MAC address. It is longer than an IPv4 address and leaves room for the maker behind it. */
val macStyle: TextStyle
    @Composable get() = AppTheme.mono.copy(fontSize = 14.sp, lineHeight = 20.sp)

/** A fact that is worth a line of its own, with something about it at the right or something small [beside] its name. Press and hold copies it. */
@Composable
fun WideFact(label: String, value: String, modifier: Modifier = Modifier, beside: @Composable () -> Unit = {}, trailing: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Row(modifier.copies(label, value).padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        FactIcon(label)
        Column(Modifier.weight(1f)) {
            if (label.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                beside()
            }
            content()
        }
        trailing()
    }
}

/** An address with its scope beside it. */
@Composable
fun AddressFact(label: String, address: String?, subnet: Subnet? = null) {
    if (address.isNullOrBlank()) return
    WideFact(label, address, trailing = { ScopeTag(address, subnet = subnet) }) { AddressText(address, subnet = subnet, style = addressStyle) }
}

@Composable
fun MacFact(mac: String?, owner: String, random: Boolean, label: String = "MAC address") {
    if (mac != null) WideFact(label, mac) { MacText(mac, owner, random, style = macStyle) }
}

/** A network block with how many devices fit in and the mask that some settings pages ask for. */
@Composable
fun SubnetFact(subnet: Subnet?) {
    if (subnet == null) return
    WideFact("Subnet", "$subnet", trailing = { Label(count(subnet.hostCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), "address", "addresses"), Tint.SLATE) }) {
        AddressText("$subnet", subnet = subnet, style = addressStyle)
        Text("Mask ${Ip.format(subnet.mask)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

/** The app of somebody else that opens a link, or null. */
private fun Context.appFor(address: String): String? {
    val found = packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, address.toUri()), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return null
    // "android" is the list to choose from, when there are several.
    return if (found.packageName == "android") "another app" else runCatching { found.applicationInfo.loadLabel(packageManager).toString() }.getOrDefault(found.packageName)
}

/** Opens terminals and files in this app, unless another app is there for them and somebody prefers it. Everything else goes to whichever app understands the link, and if there is none, this helps to find one. */
@Composable
fun rememberServiceOpener(open: Open): (ServiceLink) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val services = (context.applicationContext as NetworkToolsApp).services
    val rights = rememberRights(services.guard)
    var missing by remember { mutableStateOf<ServiceLink?>(null) }
    var choice by remember { mutableStateOf<Triple<ServiceLink, Remote, String>?>(null) }
    fun openHere(remote: Remote) {
        scope.launch(Problems.handler) {
            val known = services.remotes.book.load().firstOrNull { it.kind == remote.kind && it.host.equals(remote.host, ignoreCase = true) && it.port == remote.port }
            when {
                known == null -> open(Tool.SERVER, "new ${remote.address}")
                known.kind.hasFiles -> open(Tool.FILES, known.entrance)
                else -> rights { open(Tool.SHELL, "${services.remotes.openTerminal(known).id}") }
            }
        }
    }
    choice?.let { (link, remote, app) ->
        AlertDialog(
            onDismissRequest = { choice = null },
            title = { Text(if (remote.kind.hasFiles) "Browse the files with" else "Open the terminal with") },
            text = { Text("Both this app and $app can do that.") },
            confirmButton = {
                TextButton(onClick = {
                    choice = null
                    openHere(remote)
                }) { Text("This app") }
            },
            dismissButton = {
                TextButton(onClick = {
                    choice = null
                    if (!context.view(link.uri)) openHere(remote)
                }) { Text(app.replaceFirstChar(Char::uppercase)) }
            },
        )
    }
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
    return { link ->
        val remote = if (link.uri.startsWith("http")) null else Remote.parse(link.uri, RemoteKind.SSH)
        val other = if (remote == null) null else context.appFor(link.uri)
        when {
            remote == null -> if (!context.view(link.uri)) missing = link
            other == null -> openHere(remote)
            else -> choice = Triple(link, remote, other)
        }
    }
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
        PortBadge(service.port, service.protocol.name, service.name)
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
