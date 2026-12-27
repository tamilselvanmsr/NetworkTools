package io.github.tamilselvanmsr.networktools.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.platform.InterfaceKind
import io.github.tamilselvanmsr.networktools.platform.LanOption
import io.github.tamilselvanmsr.networktools.platform.LinkKind
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme

val InterfaceKind.icon: ImageVector
    get() = when (this) {
        InterfaceKind.WIFI -> Icons.Rounded.Wifi
        InterfaceKind.HOTSPOT -> Icons.Rounded.WifiTethering
        InterfaceKind.WIFI_DIRECT -> Icons.Rounded.WifiFind
        InterfaceKind.ETHERNET -> Icons.Rounded.SettingsEthernet
        InterfaceKind.USB -> Icons.Rounded.Usb
        InterfaceKind.BLUETOOTH -> Icons.Rounded.Bluetooth
        InterfaceKind.MOBILE -> Icons.Rounded.CellTower
        InterfaceKind.TRANSLATION -> Icons.Rounded.SyncAlt
        InterfaceKind.VPN -> Icons.Rounded.VpnKey
        InterfaceKind.LOOPBACK -> Icons.Rounded.PhoneAndroid
        InterfaceKind.PROVIDER -> Icons.Rounded.Hub
        InterfaceKind.OTHER -> Icons.Rounded.DeveloperBoard
    }

val LinkKind.icon: ImageVector
    get() = when (this) {
        LinkKind.WIFI -> InterfaceKind.WIFI.icon
        LinkKind.MOBILE -> InterfaceKind.MOBILE.icon
        LinkKind.ETHERNET -> InterfaceKind.ETHERNET.icon
        LinkKind.VPN -> InterfaceKind.VPN.icon
        else -> InterfaceKind.OTHER.icon
    }

private val LanOption.icon: ImageVector get() = if (isCustom) Icons.Rounded.Edit else kind.icon

/** "Home · wlan0" for the phone's own networks, the given name for others. */
private val LanOption.heading: String get() = listOf(title, interfaceName).filter { it.isNotEmpty() }.joinToString(" · ")

/** Its addresses, and how far they reach. */
@Composable
private fun RangeText(option: LanOption) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(option.range, Modifier.weight(1f, fill = false), style = AppTheme.mono, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    option.scope?.let { Label(it.label, it.tint) }
}

/** The most addresses a scan goes through. */
const val LARGEST_NETWORK = 4_096L

/** Which network a scan looks at. The list has every network this phone is on or leads to, and those added by hand. */
@Composable
fun NetworkPicker(options: List<LanOption>, chosen: LanOption?, onChoose: (LanOption) -> Unit, onAdd: (Subnet, String) -> Unit, onRemove: (LanOption) -> Unit, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var width by remember { mutableIntStateOf(0) }
    Box {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().onSizeChanged { width = it.width }.clip(MaterialTheme.shapes.medium).clickable(enabled, onClickLabel = "Choose another network") { open = true }) {
            Row(Modifier.padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(chosen?.icon ?: Icons.Rounded.SettingsEthernet, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text(chosen?.heading ?: "Not connected", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (chosen != null) RangeText(chosen) else Text("Join a network, or add one", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(open, { open = false }, Modifier.width(with(LocalDensity.current) { width.toDp() }), shape = MaterialTheme.shapes.medium, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            for (option in options) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(option.heading, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            RangeText(option)
                        }
                    },
                    onClick = {
                        open = false
                        onChoose(option)
                    },
                    leadingIcon = { Icon(option.icon, contentDescription = null, tint = if (option.id == chosen?.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (option.id == chosen?.id) Icon(Icons.Rounded.Check, contentDescription = "Chosen", tint = MaterialTheme.colorScheme.primary)
                            if (option.isCustom) IconButton(onClick = { onRemove(option) }) { Icon(Icons.Rounded.Delete, contentDescription = "Remove ${option.title}", Modifier.size(20.dp)) }
                        }
                    },
                )
            }
            if (options.isNotEmpty()) HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Add a network", style = MaterialTheme.typography.titleSmall) },
                onClick = {
                    open = false
                    adding = true
                },
                leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            )
        }
    }
    if (adding) AddNetworkDialog({ adding = false }) { subnet, name ->
        adding = false
        onAdd(subnet, name)
    }
}

/** An address alone means the 256 addresses around it, as on most home networks. */
internal fun readNetwork(text: String): Subnet? = text.trim().let { if (it.contains('/')) Subnet.parse(it) else Subnet.parse("$it/24") }?.let { Subnet(it.network, it.prefix) }

@Composable
private fun AddNetworkDialog(onClose: () -> Unit, onAdd: (Subnet, String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    val subnet = readNetwork(text)
    val fits = subnet != null && subnet.size <= LARGEST_NETWORK
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Add a network") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("One that this phone reaches through its router or a VPN, such as the office or another part of your home.", style = MaterialTheme.typography.bodyMedium)
                HostField(text, { text = it }, "Network, such as 192.168.50.0/24", keyboard = KeyboardType.Text)
                val note = when {
                    text.isBlank() -> "An address alone means the 256 addresses around it."
                    subnet == null -> "This is not an address block."
                    !fits -> "That is too large to scan. The largest is /20, with 4,096 addresses."
                    else -> "$subnet: ${"%,d".format(subnet.hostCount)} addresses, ${Ip.format(subnet.firstHost)} to ${Ip.format(subnet.lastHost)}"
                }
                Text(note, style = MaterialTheme.typography.bodySmall, color = if (text.isNotBlank() && !fits) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name (optional)") }, singleLine = true, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
                Text("MAC addresses can only be seen on networks that this phone is on itself.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { if (subnet != null && fits) onAdd(subnet, name.trim()) }, enabled = fits) { Text("Add") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
