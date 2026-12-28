package io.github.tamilselvanmsr.networktools.ui

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import io.github.tamilselvanmsr.networktools.MainActivity
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.control.Tile
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp
import io.github.tamilselvanmsr.networktools.platform.WidgetKind
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.KindTile
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.screens.HomeTab
import io.github.tamilselvanmsr.networktools.ui.theme.NetworkToolsTheme
import kotlinx.coroutines.launch

/** Asks which device a remote on the home screen is for. The home screen opens it when somebody adds one, or sets it up anew. */
class WidgetSetupActivity : ComponentActivity() {
    private val widgets by lazy { (application as NetworkToolsApp).services.widgets }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Without an answer, the home screen takes the widget away again.
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        // Any app can open this page, but it only ever touches this app's own widgets.
        if (id !in widgets.ids(WidgetKind.REMOTE)) return finish()
        setContent {
            NetworkToolsTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                    val all by produceState<List<Tile>?>(null) { value = widgets.tiles().filter { it.quick.isNotEmpty() && it.id.isNotEmpty() } }
                    ToolScreen("Which device?", ::finish) {
                        item(key = "last") {
                            ListRow(first = true, last = true) {
                                Row(Modifier.fillMaxWidth().clickable { choose(id, "") }.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    IconTile(Icons.Rounded.History)
                                    Column(Modifier.weight(1f)) {
                                        Text("Whichever I use", style = MaterialTheme.typography.titleSmall)
                                        Text("The one that is connected, or else the one used last", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        val tiles = all.orEmpty()
                        itemsIndexed(tiles, key = uniqueKeys(tiles) { it.id }) { index, tile ->
                            ListRow(index == 0, index == tiles.lastIndex) {
                                Row(Modifier.fillMaxWidth().clickable { choose(id, tile.id) }.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    KindTile(tile.kind)
                                    Column(Modifier.weight(1f)) {
                                        Text(tile.title, style = MaterialTheme.typography.titleSmall)
                                        Text(tile.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        if (all?.isEmpty() == true) item(key = "none") {
                            Notice("The app has no devices yet. Connect a TV, a light or a speaker on its Control page first. The widget then takes the one you use.", action = "Look for devices") {
                                startActivity(Intent(this@WidgetSetupActivity, MainActivity::class.java).putExtra(MainActivity.PAGE, HomeTab.CONTROL.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                choose(id, "")
                            }
                        }
                        item(key = "note") { ArrowNote() }
                    }
                }
            }
        }
    }

    @Composable
    private fun ArrowNote() = Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.SettingsRemote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("The arrow on the widget goes on to the next device at any time.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    private fun choose(id: Int, device: String) {
        widgets.choose(id, device)
        lifecycleScope.launch(Problems.handler) {
            widgets.count()
            widgets.paint(WidgetKind.REMOTE)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
            finish()
        }
    }
}
