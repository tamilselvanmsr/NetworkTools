package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.Amount
import io.github.tamilselvanmsr.networktools.platform.AppUsage
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.AppIcon
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Fact
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.unbroken
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class UsagePeriod(val label: String, val days: Int) { TODAY("Today", 0), WEEK("7 days", 6), MONTH("30 days", 29) }

enum class UsageNetwork(val label: String) { ALL("All networks"), WIFI("Wi-Fi"), MOBILE("Mobile data") }

enum class Direction { DOWN, UP }

class UsageModel(application: Application) : ToolModel(application) {
    var period by mutableStateOf(UsagePeriod.TODAY)
        private set
    var network by mutableStateOf(UsageNetwork.ALL)
    /** What the list is limited to. Null shows both directions. */
    var direction by mutableStateOf<Direction?>(null)
    var apps by mutableStateOf<List<AppUsage>?>(null)
        private set
    var allowed by mutableStateOf(services.usage.isAllowed)
        private set

    fun choose(period: UsagePeriod) {
        this.period = period
        load()
    }

    fun load() {
        allowed = services.usage.isAllowed
        if (!allowed) return
        begin {
            val start = Calendar.getInstance().apply {
                for (field in listOf(Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND, Calendar.MILLISECOND)) set(field, 0)
                add(Calendar.DAY_OF_YEAR, -period.days)
            }.timeInMillis
            apps = withContext(Dispatchers.IO) { services.usage.read(start, System.currentTimeMillis()) }
        }
    }

    fun askForAccess() = services.usage.askForAccess()

    fun openSettings(app: AppUsage) = services.apps.settingsOf(app.packageName)

    fun amountOf(app: AppUsage): Amount = when (network) {
        UsageNetwork.ALL -> app.total
        UsageNetwork.WIFI -> app.wifi
        UsageNetwork.MOBILE -> app.mobile
    }

    fun measure(amount: Amount): Long = when (direction) {
        null -> amount.total
        Direction.DOWN -> amount.received
        Direction.UP -> amount.sent
    }
}

@Composable
fun UsageScreen(onBack: () -> Unit, model: UsageModel = viewModel()) {
    // Comes back here from the settings page as well, where access may have been given.
    LifecycleResumeEffect(Unit) {
        model.load()
        onPauseOrDispose { }
    }
    var chosen by remember { mutableStateOf<AppUsage?>(null) }
    ToolScreen(Tool.USAGE.title, onBack, onRefresh = model::load, refreshing = model.running) {
        if (!model.allowed) {
            item {
                Notice(
                    "Android keeps count of the data each app uses, and shows it only to apps with \"usage access\". Turn it on for Network Tools in the page that opens. The numbers stay on this phone.",
                    action = "Give access", onAction = model::askForAccess,
                )
            }
            return@ToolScreen
        }
        val all = model.apps
        val shown = all.orEmpty().map { it to model.amountOf(it) }.filter { model.measure(it.second) > 0 }.sortedByDescending { model.measure(it.second) }
        val sum = all.orEmpty().fold(Amount()) { sum, app -> sum + model.amountOf(app) }
        item(key = "totals") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DirectionTile("Download", sum.received, Icons.Rounded.ArrowDownward, AppTheme.signals.series1, model.direction == Direction.DOWN, Modifier.weight(1f)) { model.direction = if (model.direction == Direction.DOWN) null else Direction.DOWN }
                DirectionTile("Upload", sum.sent, Icons.Rounded.ArrowUpward, AppTheme.signals.series2, model.direction == Direction.UP, Modifier.weight(1f)) { model.direction = if (model.direction == Direction.UP) null else Direction.UP }
            }
        }
        item(key = "filters") {
            Column {
                Choices(UsagePeriod.entries, model.period, model::choose) { it.label }
                Choices(UsageNetwork.entries, model.network, { model.network = it }) { it.label }
            }
        }
        if (all == null) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            return@ToolScreen
        }
        if (shown.isEmpty()) {
            item { EmptyState(Icons.Rounded.DataUsage, "Nothing yet", "No app has used this network in that time. Android writes new numbers down with some delay.") }
            return@ToolScreen
        }
        item(key = "count") {
            val order = when (model.direction) {
                null -> "Download and upload"
                Direction.DOWN -> "Download only"
                Direction.UP -> "Upload only"
            }
            SectionTitle(count(shown.size, "app"), trailing = order)
        }
        val largest = model.measure(shown.first().second).coerceAtLeast(1)
        itemsIndexed(shown, key = uniqueKeys(shown) { (app, _) -> app.uid }) { index, (app, amount) -> ListRow(index == 0, index == shown.lastIndex) { UsageRow(app, amount, model.direction, largest) { chosen = app } } }
        item(key = "note") { Text("From Android's own statistics, which cover whole blocks of two hours and may lag behind a little.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    chosen?.let { UsageSheet(it, model) { chosen = null } }
}

/** One direction's total. Tapping it limits the list to that direction, and tapping it again shows both. */
@Composable
private fun DirectionTile(title: String, bytes: Long, icon: ImageVector, color: Color, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        modifier.clip(MaterialTheme.shapes.large).semantics { selected = active }.clickable(onClickLabel = if (active) "Show both directions" else "Show only $title", onClick = onClick)
            .then(if (active) Modifier.border(2.dp, color, MaterialTheme.shapes.large) else Modifier),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).background(color.copy(alpha = if (active) 1f else 0.16f), CircleShape), contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, tint = if (active) Color.White else color, modifier = Modifier.size(20.dp)) }
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(bytesText(bytes).unbroken(), style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"), maxLines = 1)
        }
    }
}

private val AppUsage.fallbackIcon: ImageVector get() = if (label.startsWith("Hotspot")) Icons.Rounded.WifiTethering else if (label == "Removed apps") Icons.Rounded.DeleteSweep else Icons.Rounded.Android

@Composable
private fun UsageRow(app: AppUsage, amount: Amount, direction: Direction?, largest: Long, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Details", onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(app.packageName, fallback = app.fallbackIcon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(app.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val bytes = when (direction) {
                    null -> amount.total
                    Direction.DOWN -> amount.received
                    Direction.UP -> amount.sent
                }
                Text(bytesText(bytes), style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
            }
            if (app.packageName.isNotEmpty()) Text(app.packageName, style = MaterialTheme.typography.bodySmall.copy(fontFamily = AppTheme.mono.fontFamily, letterSpacing = AppTheme.mono.letterSpacing), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            DirectionBar(amount, direction, largest, Modifier.padding(top = 3.dp))
            Row(Modifier.padding(top = 1.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (direction != Direction.UP) DirectionAmount(amount.received, Icons.Rounded.ArrowDownward, AppTheme.signals.series1, "Download")
                if (direction != Direction.DOWN) DirectionAmount(amount.sent, Icons.Rounded.ArrowUpward, AppTheme.signals.series2, "Upload")
            }
        }
    }
}

@Composable
fun DirectionAmount(bytes: Long, icon: ImageVector, color: Color, name: String) {
    Row(Modifier.semantics { contentDescription = name }, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(bytesText(bytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Download and upload as parts of one bar, whose length compares the apps. */
@Composable
private fun DirectionBar(amount: Amount, direction: Direction?, largest: Long, modifier: Modifier = Modifier) {
    val down = if (direction == Direction.UP) 0f else amount.received.toFloat() / largest
    val up = if (direction == Direction.DOWN) 0f else amount.sent.toFloat() / largest
    val rest = (1f - down - up).coerceAtLeast(0f)
    Row(modifier.fillMaxWidth().height(5.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (down > 0.004f) Box(Modifier.weight(down).height(5.dp).background(AppTheme.signals.series1, RoundedCornerShape(3.dp)))
        if (up > 0.004f) Box(Modifier.weight(up).height(5.dp).background(AppTheme.signals.series2, RoundedCornerShape(3.dp)))
        if (rest > 0.004f) Box(Modifier.weight(rest))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UsageSheet(app: AppUsage, model: UsageModel, onClose: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.packageName, size = 48.dp, fallback = app.fallbackIcon)
                Column(Modifier.weight(1f)) {
                    Text(app.label, style = MaterialTheme.typography.titleLarge)
                    if (app.packageName.isNotEmpty()) Text(app.packageName, style = AppTheme.mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            for ((title, amount) in listOf("Wi-Fi" to app.wifi, "Mobile data" to app.mobile, "While not on screen" to app.hidden)) {
                if (amount.total == 0L) continue
                Column {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Fact("Download", bytesText(amount.received))
                    Fact("Upload", bytesText(amount.sent))
                }
            }
            if (app.packageName.contains('.')) OutlinedButton(onClick = { runCatching { context.startActivity(model.openSettings(app)) } }, shape = MaterialTheme.shapes.medium) { Text("App settings") }
        }
    }
}
