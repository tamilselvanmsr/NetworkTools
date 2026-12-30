package io.github.tamilselvanmsr.networktools.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.control.DeepSearch
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Halving
import io.github.tamilselvanmsr.networktools.core.control.IrLibrary
import io.github.tamilselvanmsr.networktools.core.control.IrRemote
import io.github.tamilselvanmsr.networktools.core.control.IrSignal
import io.github.tamilselvanmsr.networktools.core.control.KnownIr
import io.github.tamilselvanmsr.networktools.platform.Store
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The search for a device whose remote control is in no list. @param send puts a signal on its way, and waits until it is out */
@Stable
class DeepHunt(private val scope: CoroutineScope, private val store: Store, private val send: suspend (IrSignal) -> Unit) {
    var kind by mutableStateOf(GadgetKind.TV)
        private set
    var codes by mutableStateOf<List<KnownIr>>(emptyList())
        private set

    /** The block that comes next. */
    var at by mutableIntStateOf(0)
        private set
    var isGoing by mutableStateOf(false)
        private set
    var halving by mutableStateOf<Halving?>(null)
        private set

    /** The remotes for what was found. The last one has nothing but the power button. */
    var remotes by mutableStateOf<List<IrRemote>>(emptyList())
        private set
    var trouble by mutableStateOf<String?>(null)
        private set
    private var library = IrLibrary.Empty
    private var brand = ""
    private var work: Job? = null
    private val place get() = "deep.$kind"

    fun prepare(library: IrLibrary, kind: GadgetKind, brand: String) {
        halt()
        this.library = library
        this.kind = kind
        this.brand = brand
        halving = null
        remotes = emptyList()
        trouble = null
        codes = emptyList()
        scope.launch(Problems.handler) {
            codes = withContext(Dispatchers.Default) { DeepSearch.plan(library, kind) }
            // Goes on where it was the last time.
            at = store.text(place).toIntOrNull()?.coerceIn(0, (DeepSearch.blocks(codes) - 1).coerceAtLeast(0)) ?: 0
        }
    }

    private fun act(action: suspend () -> Unit) {
        work?.cancel()
        trouble = null
        work = scope.launch(Problems.handler) {
            isGoing = true
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                trouble = error.friendly()
            } finally {
                isGoing = false
            }
        }
    }

    fun begin() = act {
        while (at < DeepSearch.blocks(codes)) {
            send(DeepSearch.signal(codes.drop(at * DeepSearch.BLOCK).take(DeepSearch.BLOCK)))
            at++
            store.setText(place, "$at")
        }
    }

    fun halt() {
        work?.cancel()
        isGoing = false
    }

    fun restart() {
        halt()
        at = 0
        store.setText(place, "0")
    }

    /** Somebody has seen the device react. */
    fun react() {
        halt()
        // The block that is on its way counts as well, since nothing stops it any more.
        halving = Halving(DeepSearch.suspects(codes, at.coerceAtMost(DeepSearch.blocks(codes) - 1)))
        ask()
    }

    /** Sends the half that the next question is about. */
    fun ask() = act {
        // Whoever has just answered needs a moment to look at the device again.
        delay(1_200)
        for (part in halving?.half.orEmpty().chunked(DeepSearch.BLOCK)) send(DeepSearch.signal(part))
    }

    fun answer(hasReacted: Boolean) {
        val next = halving?.answer(hasReacted)
        halving = next
        if (next == null) {
            trouble = "None of them was it, so something else may have turned it off. The search can go on."
            return
        }
        val found = next.found ?: return ask()
        halt()
        scope.launch(Problems.handler) { remotes = withContext(Dispatchers.Default) { DeepSearch.remotes(library, kind, found, brand) } }
    }

    fun giveUp() {
        halt()
        halving = null
    }
}

/** @param onFound what happens with the remote that somebody chooses */
fun LazyListScope.deepSearch(hunt: DeepHunt, onFound: (IrRemote) -> Unit) {
    val halving = hunt.halving
    val name = if (hunt.kind == GadgetKind.TV) "TV" else "device"
    hunt.trouble?.let { item(key = "deep-trouble") { Notice(it, Tone.WARNING) } }
    if (hunt.remotes.isNotEmpty()) {
        item(key = "deep-found") {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Found it", style = MaterialTheme.typography.titleLarge, color = AppTheme.signals.good)
                    Text(halving?.found?.summary.orEmpty(), style = AppTheme.mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (hunt.remotes.size > 1) "These remotes speak to the same address, so their other buttons most likely work too. Try the first one, and come back for the next if they do not."
                        else "No known remote has this address. Take it with its power button, and then use “Find missing buttons” on its page for the volume and the rest.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        itemsIndexed(hunt.remotes, key = { index, _ -> "deep-remote-$index" }) { index, remote ->
            ListRow(index == 0, index == hunt.remotes.lastIndex) {
                Row(Modifier.fillMaxWidth().clickable { onFound(remote) }.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (index == hunt.remotes.lastIndex) "Only the power button" else remote.title, style = MaterialTheme.typography.titleSmall)
                        Text(count(remote.buttons.size, "button"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("Use it", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        return
    }
    if (halving != null) {
        item(key = "deep-half") {
            Panel {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (hunt.isGoing) "Sending…" else "Did the $name react?", style = MaterialTheme.typography.titleLarge)
                    Text(if (halving.pool.size == 1) "The last one, to be sure" else "${count(halving.pool.size, "code")} left, about ${count(halving.left, "more question")}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("On or off, both count. A $name that turns on may need a few seconds, so wait before you say no.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { hunt.answer(false) }, Modifier.weight(1f).height(56.dp), enabled = !hunt.isGoing, shape = MaterialTheme.shapes.medium) { Text("No") }
                        Button(onClick = { hunt.answer(true) }, Modifier.weight(1f).height(56.dp), shape = MaterialTheme.shapes.medium) { Text("Yes") }
                    }
                    Row {
                        TextButton(onClick = hunt::ask, enabled = !hunt.isGoing) { Text("Send again") }
                        TextButton(onClick = hunt::giveUp) { Text("Back to the search") }
                    }
                }
            }
        }
        return
    }
    val blocks = DeepSearch.blocks(hunt.codes)
    item(key = "deep-run") {
        Panel {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("For a $name that no list knows", style = MaterialTheme.typography.titleLarge)
                Text("The app makes up power codes and sends about nine of them a second, the likeliest first.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (hunt.codes.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
                else {
                    LinearProgressIndicator(progress = { hunt.at.toFloat() / blocks }, Modifier.fillMaxWidth())
                    val left = DeepSearch.seconds(hunt.codes, hunt.at)
                    Text(if (hunt.at >= blocks) "All ${"%,d".format(hunt.codes.size)} were sent" else "${"%,d".format((hunt.at * DeepSearch.BLOCK).coerceAtMost(hunt.codes.size))} of ${"%,d".format(hunt.codes.size)} · ${if (left < 90) "about a minute" else "about ${left / 60 + 1} minutes"} left", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (hunt.isGoing || hunt.at > 0) Button(onClick = hunt::react, Modifier.fillMaxWidth().height(72.dp), shape = MaterialTheme.shapes.medium) { Text("The $name has reacted!", style = MaterialTheme.typography.titleMedium) }
                    if (hunt.at < blocks) OutlinedButton(onClick = { if (hunt.isGoing) hunt.halt() else hunt.begin() }, Modifier.fillMaxWidth().height(50.dp), shape = MaterialTheme.shapes.medium) { Text(if (hunt.isGoing) "Pause" else if (hunt.at > 0) "Go on" else "Begin") }
                    if (!hunt.isGoing && hunt.at > 0) TextButton(onClick = hunt::restart) { Text("From the beginning") }
                }
            }
        }
    }
    item(key = "deep-how") { SectionTitle("How to do it") }
    item(key = "deep-steps") {
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((number, text) in listOf(
                    "Turn the $name on with the button on the $name itself. It goes off much faster than it comes on, so you see at once when a code fits.",
                    "Lay the phone down one to three metres away, with its upper edge towards the $name, and nothing in between.",
                    "Touch “The $name has reacted!” as soon as it goes off. A few questions then find the right code.",
                ).withIndex()) Text("${number + 1}.  $text", style = MaterialTheme.typography.bodyMedium)
                Text("Other devices in the room may react as well. You can pause at any time: the app remembers the place.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
