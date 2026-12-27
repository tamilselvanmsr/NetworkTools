package io.github.tamilselvanmsr.networktools.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.Beacon
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.Bluetooth
import io.github.tamilselvanmsr.networktools.platform.BluetoothState
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.KindTile
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import io.github.tamilselvanmsr.networktools.ui.components.rememberPermissions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** Offers the phone as a keyboard to TVs and computers. They need no app and no network for that. */
class KeyboardModel(application: Application) : ToolModel(application) {
    val hub = services.controls
    var bluetooth by mutableStateOf(hub.bluetooth.state)
        private set
    var paired by mutableStateOf<List<Beacon>>(emptyList())
        private set

    /** Others can find the phone now. */
    var isWaiting by mutableStateOf(false)
        private set
    private var waiting: Job? = null

    fun look() {
        bluetooth = hub.bluetooth.state
        // Headphones have no use for a keyboard.
        viewModelScope.launch(Problems.handler) { paired = hub.bluetooth.paired().filter { !it.kind.isSound }.sortedBy { if (it.kind == GadgetKind.TV || it.kind == GadgetKind.BOX || it.kind == GadgetKind.COMPUTER) 0 else 1 } }
    }

    private fun gadget(address: String, name: String, maker: String, kind: GadgetKind) = Gadget("keyboard:$address", Way.KEYBOARD, kind, address, 0, maker, "", name)

    /** @return where the device's page finds it */
    fun choose(beacon: Beacon): String {
        val gadget = gadget(beacon.address, beacon.title, beacon.maker, beacon.kind)
        hub.book.keepForNow(Appliance(gadget.key, listOf(gadget)))
        return gadget.key
    }

    /** Becomes a keyboard, and waits for somebody who wants one. Android has to know that before the other side looks. */
    fun prepare(then: () -> Unit) {
        error = null
        viewModelScope.launch(Problems.handler) {
            try {
                if (Build.VERSION.SDK_INT >= 28) hub.bluetooth.keyboard()
                then()
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                error = failure.friendly()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun wait(seconds: Int, then: (String) -> Unit) {
        waiting?.cancel()
        if (Build.VERSION.SDK_INT < 28) return
        isWaiting = true
        waiting = viewModelScope.launch(Problems.handler) {
            val clock = launch {
                delay(seconds * 1000L)
                isWaiting = false
                waiting?.cancel()
            }
            try {
                hub.bluetooth.keyboard().listener.filterNotNull().collect { device ->
                    // The names come a moment after the connection.
                    delay(600)
                    val known = hub.bluetooth.paired().firstOrNull { it.address == device.address }
                    val id = if (known != null) choose(known) else gadget(device.address, runCatching { device.name }.getOrNull() ?: "Bluetooth device", "", GadgetKind.OTHER).let {
                        hub.book.keepForNow(Appliance(it.key, listOf(it)))
                        it.key
                    }
                    clock.cancel()
                    isWaiting = false
                    waiting?.cancel()
                    then(id)
                }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                isWaiting = false
                error = failure.friendly()
            }
        }
    }

    fun rest() {
        waiting?.cancel()
        isWaiting = false
    }

    override fun onCleared() = rest()
}

@Composable
fun KeyboardScreen(onBack: () -> Unit, open: Open, model: KeyboardModel = viewModel()) {
    val access = rememberPermissions(Bluetooth.permissions)
    val turnOn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { model.look() }
    val showUp = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result -> if (result.resultCode != Activity.RESULT_CANCELED) model.wait(result.resultCode) { open(Tool.GADGET, it) } }
    LaunchedEffect(access.granted) { model.look() }
    LifecycleResumeEffect(Unit) {
        model.look()
        onPauseOrDispose { }
    }
    KeepAwake(model.isWaiting)
    ToolScreen(Tool.KEYBOARD.title, {
        model.rest()
        onBack()
    }) {
        when {
            !model.hub.bluetooth.canType -> {
                item(key = "old") { Notice(if (Build.VERSION.SDK_INT < 28) "Being a Bluetooth keyboard takes Android 9 or newer." else "This phone has no Bluetooth.", Tone.WARNING) }
                return@ToolScreen
            }
            !access.granted -> item(key = "allow") { Notice("The app may not use Bluetooth yet.", action = "Allow") { access.request() } }
            model.bluetooth == BluetoothState.OFF -> item(key = "off") { Notice("Bluetooth is off.", action = "Turn on") { turnOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } }
        }
        model.error?.let { item(key = "error") { Notice(it, Tone.WARNING) } }
        item(key = "new") {
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (model.isWaiting) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp) } else IconTile(Icons.Rounded.Keyboard, size = 44.dp)
                    Column(Modifier.weight(1f)) {
                        Text(if (model.isWaiting) "Waiting for the other device" else "Connect a new device", style = MaterialTheme.typography.titleMedium)
                        Text("TVs, TV boxes, computers, tablets and consoles", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((index, step) in listOf("Touch the button below and agree to be visible.", "On the TV or computer, open the Bluetooth settings and add a device: “Remotes and accessories” on Android TV, “Add device” on Windows.", "Choose this phone there and confirm on both sides. Its remote opens by itself.").withIndex()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("${index + 1}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text(step, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Button(onClick = { model.prepare { showUp.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180)) } }, Modifier.fillMaxWidth().padding(top = 16.dp).height(48.dp), enabled = !model.isWaiting && model.bluetooth == BluetoothState.READY, shape = MaterialTheme.shapes.medium) { Text(if (model.isWaiting) "This phone is visible" else "Make this phone a keyboard") }
            }
        }
        if (model.paired.isNotEmpty()) {
            item(key = "paired") { SectionTitle("Paired with this phone") }
            itemsIndexed(model.paired, key = uniqueKeys(model.paired) { beacon -> beacon.address }) { index, beacon ->
                ListRow(index == 0, index == model.paired.lastIndex) {
                    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Control") { open(Tool.GADGET, model.choose(beacon)) }.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        KindTile(beacon.kind)
                        Column(Modifier.weight(1f)) {
                            Text(beacon.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(beacon.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            item(key = "note") { Text("Devices that were paired before the app was a keyboard may refuse at first. Remove the phone there, then connect it as above.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
