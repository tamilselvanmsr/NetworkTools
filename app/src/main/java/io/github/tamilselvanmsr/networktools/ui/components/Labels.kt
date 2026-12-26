package io.github.tamilselvanmsr.networktools.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tamilselvanmsr.networktools.core.lan.DeviceService
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.scan.ServiceFamily
import io.github.tamilselvanmsr.networktools.core.scan.ServiceNames
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import io.github.tamilselvanmsr.networktools.ui.theme.Tint

/** A word or two on a quiet background of their own colour. */
@Composable
fun Label(text: String, tint: Tint, modifier: Modifier = Modifier, icon: ImageVector? = null, style: TextStyle = MaterialTheme.typography.labelMedium) {
    Row(modifier.clip(RoundedCornerShape(6.dp)).background(tint.background).padding(horizontal = 7.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, contentDescription = null, tint = tint.content, modifier = Modifier.size(13.dp))
        Text(text, style = style, color = tint.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

val ServiceFamily.tint: Tint
    get() = when (this) {
        ServiceFamily.SECURE_WEB -> Tint.GREEN
        ServiceFamily.WEB -> Tint.BLUE
        ServiceFamily.SHELL -> Tint.VIOLET
        ServiceFamily.FILES -> Tint.ORANGE
        ServiceFamily.SCREEN -> Tint.PINK
        ServiceFamily.MEDIA -> Tint.RED
        ServiceFamily.HOME -> Tint.LIME
        ServiceFamily.PRINT -> Tint.YELLOW
        ServiceFamily.DATA -> Tint.OLIVE
        ServiceFamily.MAIL -> Tint.INDIGO
        ServiceFamily.NETWORK -> Tint.TEAL
        ServiceFamily.OTHER -> Tint.SLATE
    }

val ServiceFamily.icon: ImageVector
    get() = when (this) {
        ServiceFamily.SECURE_WEB -> Icons.Rounded.Lock
        ServiceFamily.WEB -> Icons.Rounded.Language
        ServiceFamily.SHELL -> Icons.Rounded.Terminal
        ServiceFamily.FILES -> Icons.Rounded.Folder
        ServiceFamily.SCREEN -> Icons.Rounded.MonitorHeart
        ServiceFamily.MEDIA -> Icons.Rounded.CastConnected
        ServiceFamily.HOME -> Icons.Rounded.Home
        ServiceFamily.PRINT -> Icons.Rounded.Print
        ServiceFamily.DATA -> Icons.Rounded.Storage
        ServiceFamily.MAIL -> Icons.Rounded.Email
        ServiceFamily.NETWORK -> Icons.Rounded.Dns
        ServiceFamily.OTHER -> Icons.Rounded.Cable
    }

/** The services of a device as coloured labels, the ones people use most first. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServiceLabels(services: List<DeviceService>, modifier: Modifier = Modifier, most: Int = 7) {
    val labels = remember(services) { services.sortedWith(compareBy({ ServiceFamily.of(it.name) }, { it.port })).map { ServiceNames.labelOf(it.name, it.port, it.protocol) to ServiceFamily.of(it.name) }.distinctBy { it.first } }
    if (labels.isEmpty()) return
    // One more label takes no more room than saying that there is one more.
    val shown = if (labels.size == most + 1) labels else labels.take(most)
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        shown.forEach { (text, family) -> Label(text, family.tint) }
        if (labels.size > shown.size) Label("+${labels.size - shown.size}", Tint.SLATE)
    }
}

/** How an answer time feels: at once, soon enough, or slow. Devices on the same network answer faster than ones far away. */
fun delayTint(ms: Double, far: Boolean = false): Tint = if (ms <= (if (far) 80 else 30)) Tint.GREEN else if (ms <= (if (far) 200 else 100)) Tint.YELLOW else Tint.RED

@Composable
fun DelayLabel(ms: Double?, modifier: Modifier = Modifier, far: Boolean = false) {
    if (ms != null) Label(millisText(ms), delayTint(ms, far), modifier, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold))
}

/** A MAC address with who it belongs to in brackets behind it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MacText(mac: String, owner: String, random: Boolean, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodySmall) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(mac, style = style.copy(fontFamily = AppTheme.mono.fontFamily, letterSpacing = AppTheme.mono.letterSpacing), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val text = if (random) "Random address" else owner
        if (text.isNotEmpty()) Label("($text)", if (random) Tint.YELLOW else Tint.SLATE, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp))
    }
}

/** An address whose last part, which tells the devices of a network apart, stands out from the part they share. */
@Composable
fun AddressText(address: String, modifier: Modifier = Modifier, subnet: Subnet? = null, style: TextStyle = AppTheme.mono, maxLines: Int = Int.MAX_VALUE, textAlign: TextAlign? = null) {
    val shared = remember(address, subnet) { sharedPart(address, subnet) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val text = remember(address, shared, quiet) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = quiet)) { append(address.take(shared).breakable()) }
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(address.drop(shared).breakable()) }
        }
    }
    Text(text, modifier, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = textAlign)
}

/** How many characters of an address all devices of its [subnet] have in common. */
private fun sharedPart(address: String, subnet: Subnet?): Int {
    val value = Ip.parseV4(address.substringBefore('/')) ?: return 0
    if (subnet == null || value !in subnet) return 0
    val whole = subnet.prefix / 8
    return if (whole == 0 || whole == 4) 0 else address.split('.').take(whole).sumOf { it.length + 1 }
}

/** A port, coloured by what usually runs on it. */
@Composable
fun PortBadge(port: Int, protocol: String, service: String, modifier: Modifier = Modifier) {
    val tint = ServiceFamily.of(service).tint
    Column(modifier.widthIn(min = 54.dp).clip(RoundedCornerShape(8.dp)).background(tint.background).padding(horizontal = 6.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$port", style = AppTheme.mono.copy(fontWeight = FontWeight.Bold), color = tint.content, maxLines = 1)
        Text(protocol, style = MaterialTheme.typography.labelSmall, color = tint.content, maxLines = 1)
    }
}
