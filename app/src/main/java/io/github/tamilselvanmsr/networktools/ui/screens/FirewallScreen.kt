package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.SignalCellularOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.capture.Rule
import io.github.tamilselvanmsr.networktools.core.capture.RuleKind
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.Guard
import io.github.tamilselvanmsr.networktools.platform.InstalledApp
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.AppIcon
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.HostField
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Segments
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.breakable
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.scrollsSideways
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class FirewallTab(val title: String) { APPS("Apps"), RULES("Hosts and ports"), BLOCKED("Blocked") }

private enum class AppGroup(val label: String) { ALL("All apps"), BLOCKED("Blocked"), SYSTEM("System") }

class FirewallModel(application: Application) : ToolModel(application) {
    val guard: Guard = services.guard
    val unlocker = services.unlocker
    var apps by mutableStateOf<List<InstalledApp>?>(null)
        private set

    /** The installed apps, and whatever else has a rule: parts of Android, and apps that are gone. */
    val listed: List<InstalledApp>? by derivedStateOf {
        val known = apps?.mapTo(HashSet()) { it.packageName } ?: return@derivedStateOf null
        apps.orEmpty() + guard.rules.filter { it.kind == RuleKind.APP && it.value !in known }.map { InstalledApp(-1, services.apps.nameOf(it.value), it.value, isSystem = true) }
    }

    fun load() = begin { apps = withContext(Dispatchers.IO) { services.apps.installed() } }
}

@Composable
fun FirewallScreen(onBack: () -> Unit, open: Open, model: FirewallModel = viewModel(), capture: CaptureModel = viewModel()) {
    val guard = model.guard
    if (!model.unlocker.isUnlocked) return ToolScreen(Tool.FIREWALL.title, onBack) { item { LockedPanel(Icons.Rounded.Shield, "A firewall without root", "Decide which apps may use Wi-Fi and which mobile data, and keep hosts, addresses and ports out of reach of all of them.", open) } }
    var tab by rememberSaveable { mutableStateOf(FirewallTab.APPS) }
    var search by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf(AppGroup.ALL) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val consent = rememberConsent(guard)
    val context = LocalContext.current
    val blocked by rememberPage(capture.live.takeIf { tab == FirewallTab.BLOCKED }, remember { FlowFilter(group = FlowGroup.BLOCKED) }, newestFirst = true, withPackets = false)
    LaunchedEffect(Unit) { if (model.apps == null) model.load() }
    ToolScreen(Tool.FIREWALL.title, onBack, onRefresh = model::load, refreshing = model.running) {
        item(key = "switch") {
            Panel {
                val apps = guard.rules.count { it.kind == RuleKind.APP }
                val others = guard.rules.size - apps
                val sum = if (guard.rules.isEmpty()) "There are no rules yet, so nothing is blocked" else "Rules for ${listOfNotNull(count(apps, "app").takeIf { apps > 0 }, count(others, "host or port", "hosts and ports").takeIf { others > 0 }).joinToString(" and ")}"
                Toggle("Firewall", if (guard.firewallOn) sum else "Off. $sum", guard.firewallOn) { on -> if (on) consent { guard.turnFirewall(true) } else guard.turnFirewall(false) }
            }
        }
        guard.problem?.let { item(key = "problem") { Notice(it, Tone.CRITICAL) } }
        item(key = "tabs") { Segments(FirewallTab.entries, tab, { tab = it }) { it.title } }
        when (tab) {
            FirewallTab.APPS -> {
                val apps = model.listed
                item(key = "search") {
                    Column {
                        HostField(search, { search = it }, "Search apps", keyboard = KeyboardType.Text)
                        Choices(AppGroup.entries, group, { group = it }) { it.label }
                    }
                }
                if (apps == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) } else appRules(apps, guard, search, group)
            }
            FirewallTab.RULES -> {
                if (guard.privateDns.isNotEmpty()) item(key = "private dns") { PrivateDnsNotice(guard.privateDns) }
                otherRules(guard) { adding = true }
            }
            FirewallTab.BLOCKED -> {
                val lines = blocked?.flows.orEmpty()
                if (lines.isEmpty()) item { EmptyState(Icons.Rounded.Block, "Nothing blocked", if (guard.firewallOn) "What the firewall keeps back is listed here, until the app is closed." else "Turn the firewall on to keep connections back.") }
                else {
                    item(key = "count") { SectionTitle(count(lines.size, "connection")) }
                    flowItems(lines, isLive = true) { open(Tool.CONNECTION, "${it.id}|") }
                }
            }
        }
        item(key = "note") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "The firewall uses Android's VPN interface, so no other VPN can run at the same time. It starts again with the phone. To cover the first moments as well, choose Network Tools as \"Always-on VPN\" in Android's settings.",
                    Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) } }, shape = MaterialTheme.shapes.medium) { Text("VPN settings") }
            }
        }
    }
    if (adding) AddRuleDialog({ adding = false }) { rule ->
        adding = false
        guard.setRule(rule)
    }
}

/** With an encrypted DNS service in use, names have to be found out in other ways, and not every connection gives them away. */
@Composable
fun PrivateDnsNotice(provider: String) {
    val context = LocalContext.current
    Notice(
        "Private DNS sends all lookups encrypted to $provider. Hosts are then recognized only when a connection names them, which most web connections do. Set Private DNS to \"Automatic\" to recognize them all.",
        Tone.WARNING, action = "Network settings", onAction = { runCatching { context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } },
    )
}

/** What a page shows instead of a feature that has not been unlocked. */
@Composable
fun LockedPanel(icon: ImageVector, title: String, text: String, open: Open) {
    Panel {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(icon, size = 64.dp)
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Button(onClick = { open(Tool.UNLOCK, "") }, shape = MaterialTheme.shapes.medium) {
                Icon(Icons.Rounded.Lock, contentDescription = null, Modifier.size(18.dp))
                Text("Unlock", Modifier.padding(start = 8.dp))
            }
        }
    }
}

private fun LazyListScope.appRules(apps: List<InstalledApp>, guard: Guard, search: String, group: AppGroup) {
    val rules = guard.rules.filter { it.kind == RuleKind.APP }.associateBy { it.value }
    val wanted = search.trim()
    val fitting = apps.filter { app ->
        (wanted.isEmpty() || app.label.contains(wanted, ignoreCase = true) || app.packageName.contains(wanted, ignoreCase = true)) && when (group) {
            // Parts of the system stay out of the way, until somebody looks for them.
            AppGroup.ALL -> !app.isSystem || app.packageName in rules || wanted.isNotEmpty()
            AppGroup.BLOCKED -> app.packageName in rules
            AppGroup.SYSTEM -> app.isSystem
        }
    }
    if (fitting.isEmpty()) return item { EmptyState(Icons.Rounded.Apps, if (group == AppGroup.BLOCKED && wanted.isEmpty()) "No app is blocked" else "Nothing fits", if (group == AppGroup.BLOCKED && wanted.isEmpty()) "Tap the Wi-Fi or mobile sign beside an app to keep it offline there." else "No app matches this search.") }
    item(key = "count") { SectionTitle(count(fitting.size, "app"), trailing = "Tap a sign to block") }
    itemsIndexed(fitting, key = uniqueKeys(fitting) { app -> app.packageName }, contentType = { _, _ -> "app" }) { index, app ->
        val rule = rules[app.packageName]
        ListRow(index == 0, index == fitting.lastIndex) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.packageName, size = 38.dp)
                Column(Modifier.weight(1f)) {
                    Text(app.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                fun set(onWifi: Boolean, onMobile: Boolean) = guard.setRule(Rule(RuleKind.APP, app.packageName, onWifi, onMobile))
                Gate("${app.label} on Wi-Fi", Icons.Rounded.Wifi, Icons.Rounded.WifiOff, rule?.onWifi == true) { set(it, rule?.onMobile == true) }
                Gate("${app.label} on mobile data", Icons.Rounded.SignalCellularAlt, Icons.Rounded.SignalCellularOff, rule?.onMobile == true) { set(rule?.onWifi == true, it) }
            }
        }
    }
}

/** Open or shut for one kind of network. Shut ones are crossed out as well as red. */
@Composable
private fun Gate(name: String, openIcon: ImageVector, shutIcon: ImageVector, isShut: Boolean, onToggle: (Boolean) -> Unit) {
    val tint = if (isShut) Tint.RED else Tint.GREEN
    Box(
        Modifier.size(44.dp).clip(MaterialTheme.shapes.small).toggleable(isShut, role = Role.Switch, onValueChange = onToggle).semantics { contentDescription = "$name: ${if (isShut) "blocked" else "allowed"}" }.padding(3.dp).clip(MaterialTheme.shapes.small).background(tint.background),
        contentAlignment = Alignment.Center,
    ) { Icon(if (isShut) shutIcon else openIcon, contentDescription = null, tint = tint.content, modifier = Modifier.size(20.dp)) }
}

private val RuleKind.icon: ImageVector
    get() = when (this) {
        RuleKind.APP -> Icons.Rounded.Apps
        RuleKind.HOST -> Icons.Rounded.Language
        RuleKind.ADDRESS -> Icons.Rounded.SettingsEthernet
        RuleKind.PORT -> Icons.Rounded.Numbers
    }

private fun LazyListScope.otherRules(guard: Guard, onAdd: () -> Unit) {
    val rules = guard.rules.filter { it.kind != RuleKind.APP }
    item(key = "add") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("These hold for every app on the phone.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onAdd, shape = MaterialTheme.shapes.medium) {
                Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(18.dp))
                Text("Add a rule", Modifier.padding(start = 6.dp))
            }
        }
    }
    if (rules.isEmpty()) return item { EmptyState(Icons.Rounded.Language, "No rules yet", "Add a host such as ads.example.com, an address block or a port. A connection in the packet capture can be blocked from its page, too.") }
    itemsIndexed(rules, key = uniqueKeys(rules) { rule -> rule.toLine() }) { index, rule ->
        ListRow(index == 0, index == rules.lastIndex) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(rule.kind.icon)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(rule.value.breakable(), style = AppTheme.mono)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Label(rule.kind.label, Tint.SLATE)
                        if (!rule.onMobile) Label("Wi-Fi only", Tint.BLUE) else if (!rule.onWifi) Label("Mobile data only", Tint.ORANGE)
                    }
                }
                IconButton(onClick = { guard.removeRule(rule) }) { Icon(Icons.Rounded.Delete, contentDescription = "Remove the rule for ${rule.value}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun AddRuleDialog(onClose: () -> Unit, onAdd: (Rule) -> Unit) {
    var kind by rememberSaveable { mutableStateOf(RuleKind.HOST) }
    var text by rememberSaveable { mutableStateOf("") }
    var onWifi by rememberSaveable { mutableStateOf(true) }
    var onMobile by rememberSaveable { mutableStateOf(true) }
    val rule = Rule.of(kind, text)?.copy(onWifi = onWifi, onMobile = onMobile)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Block something") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Choices(listOf(RuleKind.HOST, RuleKind.ADDRESS, RuleKind.PORT), kind, { kind = it }) { it.label }
                HostField(text, { text = it }, kind.example, keyboard = if (kind == RuleKind.PORT) KeyboardType.Number else KeyboardType.Uri)
                val note = when {
                    text.isNotBlank() && rule == null -> "This is no ${kind.label.lowercase()}."
                    kind == RuleKind.HOST -> "Includes every host below it, such as www.${rule?.value ?: "example.com"}."
                    kind == RuleKind.ADDRESS -> "One address, or a block with its prefix."
                    else -> "The port on the other side, or a range of them."
                }
                Text(note, style = MaterialTheme.typography.bodySmall, color = if (text.isNotBlank() && rule == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.scrollsSideways(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = onWifi, onClick = { onWifi = !onWifi }, label = { Text("On Wi-Fi") })
                    FilterChip(selected = onMobile, onClick = { onMobile = !onMobile }, label = { Text("On mobile data") })
                }
            }
        },
        confirmButton = { TextButton(onClick = { rule?.let(onAdd) }, enabled = rule != null && (onWifi || onMobile)) { Text("Block") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
