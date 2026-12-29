package io.github.tamilselvanmsr.networktools.ui.screens

import android.content.Intent
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp
import io.github.tamilselvanmsr.networktools.platform.WidgetKind
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.Label
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Shows the widgets the way they would look right now, and puts them on the home screen. */
@Composable
fun WidgetsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val widgets = remember { (context.applicationContext as NetworkToolsApp).services.widgets }
    // The home screen may have got another one while this page was away.
    var visit by remember { mutableIntStateOf(0) }
    // Which one has been offered, and how many of it there were before.
    var offered by remember { mutableStateOf<Pair<WidgetKind, Int>?>(null) }
    LifecycleResumeEffect(Unit) {
        visit++
        onPauseOrDispose { }
    }
    // The home screen only finds a place for a new widget once it is in front. With several of them waiting, the one of Android 17 crashes and loses them all.
    LaunchedEffect(visit) {
        val (kind, before) = offered ?: return@LaunchedEffect
        offered = null
        val isAdded = withTimeoutOrNull(2_000) { while (widgets.ids(kind).size <= before) delay(100) } != null
        if (isAdded) attempt { context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    ToolScreen(Tool.WIDGETS.title, onBack) {
        if (!widgets.canOffer) item(key = "how") { Notice("This home screen does not let apps add widgets. Hold a finger on an empty place of it, choose “Widgets”, and look for Network Tools.") }
        for (kind in WidgetKind.entries) item(key = kind.name) {
            val count = remember(visit) { widgets.ids(kind).size }
            var sample by remember { mutableStateOf<RemoteViews?>(null) }
            LaunchedEffect(visit) {
                sample = attempt { widgets.sample(kind) }
                // The network has to be looked at once before there is anything to show.
                if (kind == WidgetKind.NETWORK) {
                    attempt { widgets.renew(kind, isAsked = false) }
                    sample = attempt { widgets.sample(kind) }
                }
            }
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(when (kind) {
                        WidgetKind.DEVICES -> Icons.Rounded.Devices
                        WidgetKind.REMOTE -> Icons.Rounded.SettingsRemote
                        WidgetKind.SCENES -> Icons.Rounded.AutoAwesome
                        WidgetKind.NETWORK -> Icons.Rounded.Lan
                    })
                    Column(Modifier.weight(1f)) { Text(kind.title, style = MaterialTheme.typography.titleMedium) }
                    if (count > 0) Label("On the home screen", Tint.GREEN)
                }
                Text(kind.summary, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                sample?.let { views ->
                    AndroidView({ FrameLayout(it) }, Modifier.padding(top = 12.dp).fillMaxWidth().height(if (kind.showsDevices) 226.dp else 176.dp)) { frame ->
                        frame.removeAllViews()
                        attempt { frame.addView(views.apply(frame.context, frame)) }
                    }
                }
                if (widgets.canOffer) Button(onClick = {
                    offered = kind to count
                    if (!widgets.offer(kind)) Toast.makeText(context, "The home screen did not take it", Toast.LENGTH_SHORT).show()
                }, Modifier.padding(top = 12.dp), shape = MaterialTheme.shapes.medium) { Text(if (count > 0) "Add another one" else "Add to the home screen") }
            }
        }
        item(key = "note") { Text("A button acts within a second or two, also while the app is closed. Android lets widgets look by themselves every half an hour. While the app runs, they are always up to date. The arrow looks right away.", Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
