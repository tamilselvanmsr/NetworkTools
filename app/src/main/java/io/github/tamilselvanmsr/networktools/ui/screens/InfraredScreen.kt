package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.control.AcScheme
import io.github.tamilselvanmsr.networktools.core.control.AcState
import io.github.tamilselvanmsr.networktools.core.control.Beam
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.IrCode
import io.github.tamilselvanmsr.networktools.core.control.IrLibrary
import io.github.tamilselvanmsr.networktools.core.control.IrRemote
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.RadioCode
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.Quiet
import io.github.tamilselvanmsr.networktools.platform.RemoteShelf
import io.github.tamilselvanmsr.networktools.ui.Arrive
import io.github.tamilselvanmsr.networktools.ui.Entry
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.Choices
import io.github.tamilselvanmsr.networktools.ui.components.CollectionPanel
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.KindTile
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.SectionTitle
import io.github.tamilselvanmsr.networktools.ui.components.Toggle
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.ago
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import io.github.tamilselvanmsr.networktools.ui.components.holdable
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Something to try on a device: if it reacts, the remotes behind it fit. */
sealed interface Candidate {
    val title: String
    val detail: String

    class Known(val guess: IrLibrary.Guess) : Candidate {
        override val title: String get() = if (guess.button.key == Key.POWER) "Power code" else "“${guess.button.label}” code"
        override val detail: String get() = guess.code.summary
    }

    class Climate(val scheme: AcScheme) : Candidate {
        override val title: String get() = "${scheme.label} scheme"
        override val detail: String get() = scheme.brands.take(5).joinToString()
    }
}

/** Finds the right codes for a device: by its brand, and then by trying which of them it obeys. */
class InfraredModel(application: Application) : ToolModel(application) {
    val hub = services.controls
    var library by mutableStateOf(IrLibrary.Empty)
        private set

    /** Whether the remotes on this phone have been read. */
    var isReady by mutableStateOf(false)
        private set

    /** How many remotes of the collection on the web are saved on this phone. */
    var fromWeb by mutableIntStateOf(0)
        private set

    /** When they were last compared with the web, or 0. */
    var checkedAt by mutableLongStateOf(0L)
        private set
    var isLoading by mutableStateOf(false)
        private set

    /** How much of the collection has come so far, in bytes. */
    var loaded by mutableLongStateOf(0L)
        private set

    /** What the last look at the web has brought. */
    var news by mutableStateOf("")
        private set

    /** Whether the codes to try are still being put in order. */
    var isSorting by mutableStateOf(false)
        private set
    var kind by mutableStateOf<GadgetKind?>(null)
        private set

    /** "" stands for all brands at once. */
    var brand by mutableStateOf<String?>(null)
        private set
    /** How many of the [candidates] belong to the brand itself. The others follow in case none of them works. */
    var ownCount by mutableStateOf(0)
        private set
    var candidates by mutableStateOf<List<Candidate>>(emptyList())
        private set
    var at by mutableIntStateOf(0)
        private set
    var goesOn by mutableStateOf(false)

    /** Counts what has been sent, for the picture. */
    var sent by mutableIntStateOf(0)
        private set
    var hasReacted by mutableStateOf(false)
        private set

    /** The key of the hub that sends, or "" for this phone. */
    var sender by mutableStateOf("")
        private set

    /** The device that the remote is for, or "" for a new one. */
    private var target = ""
    private var turn = 0
    private var beam: Beam? = null
    private var work: Job? = null
    private var sorting: Job? = null
    private val brandsOf = HashMap<GadgetKind, List<Pair<String, Int>>>()
    val current: Candidate? get() = candidates.getOrNull(at)

    init {
        viewModelScope.launch(Problems.handler) { look() }
    }

    private suspend fun look() {
        val stock = hub.shelf.stock()
        if (stock.library !== library) {
            brandsOf.clear()
            library = stock.library
        }
        fromWeb = stock.fromWeb
        checkedAt = stock.checkedAt
        isReady = true
    }

    /** @param argument "for" a device that gets a remote, or "via" a hub that sends */
    override fun accept(argument: String) {
        reset()
        if (argument.startsWith("via ")) chooseSender(argument.removePrefix("via "))
        target = argument.removePrefix("for ").takeIf { argument.startsWith("for ") }.orEmpty()
        viewModelScope.launch(Problems.handler) {
            look()
            hub.book.load()
            val hubs = hubs()
            if (!hub.infrared.isThere && sender.isEmpty()) hubs.firstOrNull()?.let { chooseSender(it.first) }
            if (target.isNotEmpty()) hub.book.find(target)?.let { appliance ->
                kind = appliance.kind.takeIf { it != GadgetKind.OTHER }
                val made = appliance.maker
                if (kind != null && brands(kind!!).any { it.first.equals(made, ignoreCase = true) }) choose(brands(kind!!).first { it.first.equals(made, ignoreCase = true) }.first)
            }
        }
    }

    override fun welcome() {
        reset()
        viewModelScope.launch(Problems.handler) {
            hub.book.load()
            if (!hub.infrared.isThere && sender.isEmpty()) hubs().firstOrNull()?.let { chooseSender(it.first) }
        }
    }

    private fun reset() {
        halt()
        deep.halt()
        isDeep = false
        error = null
        sent = 0
        hasReacted = false
        sorting?.cancel()
        isSorting = false
        candidates = emptyList()
        news = ""
        kind = null
        brand = null
        target = ""
    }

    fun hubs(): List<Pair<String, String>> = hub.book.all.value.orEmpty().flatMap { appliance -> appliance.ways.filter { it.way == Way.BROADLINK && it.kind == GadgetKind.HUB }.map { it.key to appliance.title } }

    fun chooseSender(key: String) {
        sender = key
        close()
    }

    fun choose(kind: GadgetKind) {
        this.kind = kind
    }

    /** The brands for a kind of device with the number of remotes, the most common ones first. */
    fun brands(kind: GadgetKind): List<Pair<String, Int>> {
        // Read every time, so that the page notices when there are more.
        val entries = library.entries
        return brandsOf.getOrPut(kind) { (if (kind == GadgetKind.BOX) boxesWithout.filter { name -> entries.none { it.brand.equals(name, ignoreCase = true) } }.map { it to 0 } else emptyList()) + tally(entries.filter { it.kind == kind }.map { it.brand } + if (kind == GadgetKind.AIR) AcScheme.entries.flatMap { it.brands } else emptyList()) }.let { all -> all.sortedBy { it.first.lowercase() } }
    }

    private fun tally(brands: List<String>): List<Pair<String, Int>> {
        // People write "LG", "Lg" and "lg". The first way counts.
        val names = HashMap<String, String>()
        val counts = HashMap<String, Int>()
        fun add(name: String) {
            val known = names.getOrPut(name.lowercase()) { name }
            counts[known] = (counts[known] ?: 0) + 1
        }
        brands.forEach(::add)
        return counts.toList().sortedBy { it.first.lowercase() }
    }

    fun choose(brand: String) {
        this.brand = brand
        val kind = kind ?: return
        fun fits(name: String) = brand.isEmpty() || name.equals(brand, ignoreCase = true)
        val schemes = if (kind == GadgetKind.AIR) AcScheme.entries.filter { scheme -> scheme.brands.any(::fits) }.map(Candidate::Climate) else emptyList()
        candidates = emptyList()
        at = 0
        hasReacted = false
        isSorting = true
        sorting?.cancel()
        sorting = viewModelScope.launch(Problems.handler) {
            val known = withContext(Dispatchers.Default) { library.guesses(kind, brand.ifEmpty { null }).map(Candidate::Known) }
            // A scheme sets every temperature, while a recorded code knows only the one it was recorded with.
            val own = schemes + known
            val others = if (brand.isEmpty() || kind == GadgetKind.AIR) emptyList() else withContext(Dispatchers.Default) { library.others(kind, brand).map(Candidate::Known) }
            ownCount = own.size
            candidates = own + others
            isSorting = false
        }
    }

    fun back() {
        halt()
        if (isDeep) {
            deep.halt()
            isDeep = false
        } else if (hasReacted) hasReacted = false else if (brand != null) {
            sorting?.cancel()
            isSorting = false
            brand = null
            candidates = emptyList()
        } else kind = null
    }

    /** Fetches the collection for the first time, or what is new in it. */
    fun renew() {
        if (isLoading) return
        isLoading = true
        loaded = 0
        error = null
        news = ""
        viewModelScope.launch(Problems.handler) {
            try {
                val brought = hub.shelf.renew { loaded = it }
                look()
                news = when {
                    brought == null -> "All of it is on this phone now, and works without the internet."
                    brought.added.isEmpty() && brought.changed == 0 && brought.gone == 0 -> "Nothing new. You have the latest list."
                    else -> listOfNotNull(
                        if (brought.added.isEmpty()) null else "${count(brought.added.size, "new remote")}: ${brought.added.take(4).joinToString { it.title }}${if (brought.added.size > 4) " and ${brought.added.size - 4} more" else ""}",
                        if (brought.changed == 0) null else "${brought.changed} improved", if (brought.gone == 0) null else "${brought.gone} removed",
                    ).joinToString(". ") + "."
                }
                // Whoever is trying codes keeps the place.
                if (candidates.isEmpty()) brand?.let { choose(it) }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                error = failure.friendly()
            } finally {
                isLoading = false
            }
        }
    }

    private fun codeOf(candidate: Candidate): IrCode? = when (candidate) {
        is Candidate.Known -> candidate.guess.code
        is Candidate.Climate -> null
    }

    /** For devices whose remote is in no list. */
    val deep = DeepHunt(viewModelScope, services.store) { signal -> withContext(Dispatchers.IO) { ready().send(signal) } }
    var isDeep by mutableStateOf(false)
        private set

    fun goDeep() {
        halt()
        deep.prepare(library, kind ?: return, brand.orEmpty())
        isDeep = true
    }

    /** @param then gets the device's place in the book */
    fun keep(remote: IrRemote, then: (String) -> Unit) {
        val to = target
        viewModelScope.launch(Problems.handler) {
            val id = hub.book.add(remote, sender, to)
            close()
            then(id)
        }
    }

    private fun ready(): Beam = beam ?: hub.beam(sender).also {
        it.open(Quiet)
        beam = it
    }

    private suspend fun transmit(candidate: Candidate) {
        val code = codeOf(candidate)
        withContext(Dispatchers.IO) {
            val beam = ready()
            turn++
            when {
                candidate is Candidate.Climate -> beam.send(candidate.scheme.signal(AcState(on = true, temperature = 24)))
                code is RadioCode -> beam.send(code)
                else -> beam.send(code!!.press(turn))
            }
        }
        sent++
    }

    /** Sends the current one, and with [goesOn] the ones after it until somebody says stop. */
    fun send() {
        work?.cancel()
        error = null
        work = viewModelScope.launch(Problems.handler) {
            try {
                while (true) {
                    transmit(current ?: break)
                    if (!goesOn || hasReacted) break
                    delay(1500)
                    if (at == candidates.lastIndex) break
                    at++
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.friendly()
            }
        }
    }

    val isBusy: Boolean get() = work?.isActive == true

    fun step(by: Int) {
        halt()
        at = (at + by).coerceIn(0, candidates.lastIndex.coerceAtLeast(0))
        send()
    }

    fun react() {
        halt()
        hasReacted = true
    }

    /** Ends what is going on, but keeps the place. */
    fun halt() {
        work?.cancel()
        goesOn = false
    }

    fun close() {
        halt()
        deep.halt()
        beam?.let { old -> viewModelScope.launch(Dispatchers.IO + Problems.handler) { runCatching { old.close() } } }
        beam = null
    }

    /** @param entry for a code that several remotes share @param then gets the device's place in the book */
    fun keep(entry: IrLibrary.Entry?, then: (String) -> Unit) {
        val candidate = current ?: return
        val to = target
        viewModelScope.launch(Problems.handler) {
            try {
                val id = when (candidate) {
                    is Candidate.Known -> hub.book.add((entry ?: candidate.guess.entries.first()).remote, sender, to)
                    is Candidate.Climate -> hub.book.add(IrRemote(brand.orEmpty().ifEmpty { candidate.scheme.label }, "air conditioner", GadgetKind.AIR, emptyList()), sender, to) { it.copy(scheme = candidate.scheme) }
                }
                close()
                then(id)
            } catch (failure: IOException) {
                error = failure.friendly()
            }
        }
    }

    override fun onCleared() {
        runCatching { beam?.close() }
    }
}

@Composable
fun InfraredScreen(entry: Entry, onBack: () -> Unit, swap: Open, model: InfraredModel = viewModel()) {
    Arrive(model, entry)
    val kind = model.kind
    val brand = model.brand
    val saved by model.hub.book.all.collectAsState()
    val hubs = remember(saved) { model.hubs() }
    val back = { if (kind == null) onBack() else model.back() }
    BackHandler(enabled = kind != null) { model.back() }
    KeepAwake(brand != null || model.isDeep)
    var filter by remember(kind) { mutableStateOf("") }
    ToolScreen(if (kind == null) Tool.INFRARED.title else if (model.isDeep) "Deep search" else if (brand == null) kind.plural else "${brand.ifEmpty { "Any brand," }} ${kind.word}", back) {
        if (!model.hub.infrared.isThere && hubs.isEmpty()) item(key = "none") {
            Notice("This phone has no infrared lamp, so it cannot send these codes itself. A Broadlink hub on your Wi-Fi can do it: scan for it first. TVs and lights on the Wi-Fi need no infrared at all.", Tone.WARNING)
        } else if (hubs.isNotEmpty()) item(key = "sender") {
            Choices((if (model.hub.infrared.isThere) listOf("" to "This phone") else emptyList()) + hubs, (hubs + ("" to "This phone")).firstOrNull { it.first == model.sender } ?: hubs.first(), { model.chooseSender(it.first) }, title = "Send with") { it.second }
        }
        model.error?.let { item(key = "error") { Notice(it, Tone.WARNING) } }
        when {
            kind == null -> kinds(model)
            model.isDeep -> deepSearch(model.deep) { remote -> model.keep(remote) { swap(Tool.GADGET, it) } }
            brand == null -> brands(model, kind, filter) { filter = it }
            else -> trial(model, kind) { chosen -> model.keep(chosen) { swap(Tool.GADGET, it) } }
        }
    }
}

/** What is worth a search beyond all lists. */
private val deepKinds = setOf(GadgetKind.TV, GadgetKind.BOX)

@Composable
private fun DeepRow(model: InfraredModel) = ListRow(first = true, last = true) {
    Row(Modifier.fillMaxWidth().clickable(onClick = model::goDeep).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(Icons.Rounded.Radar)
        Column(Modifier.weight(1f)) {
            Text("Nothing works? Deep search", style = MaterialTheme.typography.titleSmall)
            Text("Makes up thousands of power codes, for devices that no list knows", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

/** Its name in the middle of a sentence. */
private val GadgetKind.word: String get() = if (label.startsWith("TV")) label else label.lowercase()

/** Brands that many people have, so that they need not be looked for. */
private val wellKnown = listOf(
    "Airtel", "Tata Play", "d2h", "Dish TV", "Sun Direct", "Jio", "Samsung", "LG", "Sony", "Panasonic", "TCL", "Philips", "Xiaomi", "OnePlus", "Hisense", "Toshiba", "Vizio", "Sharp", "Voltas", "Daikin", "Blue Star", "Hitachi", "Lloyd", "Carrier", "Mitsubishi", "Whirlpool", "Haier", "Midea", "Gree",
    "Dyson", "Honeywell", "Bose", "JBL", "Yamaha", "Denon", "Pioneer", "Epson", "BenQ", "Apple", "Roku",
)

/** Boxes that many people look for, although nobody has published their codes. */
private val boxesWithout = listOf("Jio")

private val offered = listOf(GadgetKind.TV, GadgetKind.AIR, GadgetKind.FAN, GadgetKind.LIGHT, GadgetKind.SPEAKER, GadgetKind.BOX, GadgetKind.PROJECTOR, GadgetKind.PLAYER, GadgetKind.CLIMATE, GadgetKind.VACUUM, GadgetKind.CAMERA, GadgetKind.OTHER)

private fun androidx.compose.foundation.lazy.LazyListScope.kinds(model: InfraredModel) {
    item(key = "what") { SectionTitle("What do you want to control?") }
    // Tiles that appear one after the other would move away from under the finger.
    if (!model.isReady) {
        item(key = "reading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        return
    }
    val known = offered.filter { kind -> kind == GadgetKind.AIR || model.library.entries.any { it.kind == kind } }
    items(known.chunked(2), key = { it.first().name }) { row ->
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (kind in row) Surface(Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.large).clickable { model.choose(kind) }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    KindTile(kind, size = 44.dp)
                    Column {
                        Text(if (kind == GadgetKind.OTHER) "Something else" else kind.label, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(count(model.brands(kind).size, "brand"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    item(key = "web") { WebRow(model) }
}

/** The way to thousands more, for whoever wants them, and later to those that others have added since. */
@Composable
private fun WebRow(model: InfraredModel) {
    val isHere = model.fromWeb > 0
    CollectionPanel(
        if (isHere) "%,d remotes saved for offline use".format(model.fromWeb) else "Not in the list?",
        if (isHere) "They are part of the lists here, with all their codes. People add new ones to the collection on the web (Flipper-IRDB) all the time. Last checked ${ago(model.checkedAt)}."
        else "A public collection on GitHub (Flipper-IRDB) has about 2,000 more. The app fetches it once, about ${bytesText(RemoteShelf.SIZE)}, and keeps it on this phone, so that it works without the internet afterwards. Nobody learns what you look for.",
        isHere, model.news,
        if (!model.isLoading) (if (isHere) "Check for new remotes" else "Get the collection") else if (model.loaded > 0) "${bytesText(model.loaded)} of about ${bytesText(RemoteShelf.SIZE)}" else if (isHere) "Checking" else "Connecting",
        model.isLoading, model::renew,
    )
}

@OptIn(ExperimentalLayoutApi::class)
private fun androidx.compose.foundation.lazy.LazyListScope.brands(model: InfraredModel, kind: GadgetKind, filter: String, onFilter: (String) -> Unit) {
    item(key = "filter") {
        OutlinedTextField(filter, onFilter, Modifier.fillMaxWidth(), placeholder = { Text("Brand") }, leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) }, singleLine = true, shape = MaterialTheme.shapes.medium)
    }
    val brands = model.brands(kind).filter { it.first.contains(filter.trim(), ignoreCase = true) }
    if (filter.isBlank() && brands.size > 12) item(key = "known") {
        val known = wellKnown.mapNotNull { name -> brands.firstOrNull { it.first.equals(name, ignoreCase = true) }?.first }.take(8)
        if (known.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (name in known) FilterChip(false, { model.choose(name) }, { Text(name) }) }
    }
    if (filter.isBlank()) item(key = "any") {
        ListRow(first = true, last = true) {
            Row(Modifier.fillMaxWidth().clickable { model.choose("") }.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                KindTile(kind)
                Column(Modifier.weight(1f)) {
                    Text("I do not know the brand", style = MaterialTheme.typography.titleSmall)
                    Text("Tries every code, the most common ones first", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
    if (filter.isBlank() && kind in deepKinds) item(key = "deep") { DeepRow(model) }
    if (brands.isNotEmpty()) item(key = "brands") { SectionTitle("By brand", trailing = "known remotes") }
    itemsIndexed(brands, key = uniqueKeys(brands) { brand -> "brand-${brand.first}" }) { index, (name, count) ->
        ListRow(index == 0, index == brands.lastIndex) {
            Row(Modifier.fillMaxWidth().clickable { model.choose(name) }.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text("$count", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp).size(18.dp))
            }
        }
    }
    item(key = "web") { WebRow(model) }
}

private fun androidx.compose.foundation.lazy.LazyListScope.trial(model: InfraredModel, kind: GadgetKind, onChosen: (IrLibrary.Entry?) -> Unit) {
    val candidate = model.current
    if (candidate == null && model.isSorting) {
        item(key = "sorting") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        return
    }
    if (candidate == null) {
        item(key = "empty") { Notice("There are no codes for this brand yet. Look for new ones in the collection on the web, or try all brands.") }
        item(key = "web") { WebRow(model) }
        return
    }
    if (model.hasReacted) {
        item(key = "sure") {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Was it this one?", style = MaterialTheme.typography.titleMedium)
                    Text("Send it once more to be sure. If nothing happens, it was the one before.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(candidate.detail, style = AppTheme.mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { model.step(-1) }, Modifier.weight(1f), enabled = model.at > 0, shape = MaterialTheme.shapes.medium) { Text("One before", maxLines = 1) }
                        OutlinedButton(onClick = model::send, Modifier.weight(1f), shape = MaterialTheme.shapes.medium) { Text("Send again", maxLines = 1) }
                    }
                }
            }
        }
        val entries = (candidate as? Candidate.Known)?.guess?.entries.orEmpty()
        if (entries.size > 1) {
            item(key = "which") { SectionTitle("These remotes have it. Choose one", trailing = count(entries.size, "remote")) }
            itemsIndexed(entries, key = uniqueKeys(entries) { entry -> "entry-${entry.index}" }) { index, entry ->
                ListRow(index == 0, index == entries.lastIndex) {
                    Row(Modifier.fillMaxWidth().clickable { onChosen(entry) }.padding(horizontal = 14.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        KindTile(entry.kind)
                        Column(Modifier.weight(1f)) {
                            Text(entry.title, style = MaterialTheme.typography.titleSmall)
                            Text(count(entry.count, "button"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        } else item(key = "keep") { Button(onClick = { onChosen(entries.firstOrNull()) }, Modifier.fillMaxWidth().height(50.dp), shape = MaterialTheme.shapes.medium) { Text("Yes, use this remote") } }
        return
    }
    if (model.ownCount == 0 && kind == GadgetKind.BOX && boxesWithout.any { it.equals(model.brand, ignoreCase = true) }) item(key = "without") {
        Notice("Nobody has published the infrared codes of ${model.brand} yet, and its remote mostly uses Bluetooth. The app can try those of other boxes. If yours runs Android TV, you do not need infrared: connect both to the same Wi-Fi, and it turns up on the Control page with all buttons.")
    }
    item(key = "try") {
        Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 20.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(if (model.sender.isEmpty()) "Point the phone's upper edge at the device, then press the button" else "The hub sends the code. Watch the device, then press the button", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                BeamButton(model.sent, model::send)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(candidate.title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    Text(candidate.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                LinearProgressIndicator(progress = { (model.at + 1f) / model.candidates.size }, Modifier.fillMaxWidth())
                if (!model.brand.isNullOrEmpty() && model.ownCount < model.candidates.size) Text(
                    if (model.at < model.ownCount) "${count(model.ownCount, "code")} for ${model.brand} first, then those of other brands" else "Now the codes of other brands. Many share the same remote",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center,
                )
                Text("${model.at + 1} of ${model.candidates.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { model.step(1) }, Modifier.weight(1f).height(50.dp), enabled = model.at < model.candidates.lastIndex, shape = MaterialTheme.shapes.medium) { Text("Nothing, next") }
                    Button(onClick = model::react, Modifier.weight(1f).height(50.dp), enabled = model.sent > 0, shape = MaterialTheme.shapes.medium) { Text(if (kind == GadgetKind.AIR) "It beeped" else "It reacted") }
                }
            }
        }
    }
    item(key = "auto") {
        Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            Toggle("Try one after the other", "A new code every second and a half, until you say that it reacted", model.goesOn) { on ->
                model.goesOn = on
                if (on) model.send() else model.halt()
            }
        }
    }
    if (kind in deepKinds) item(key = "deep") { DeepRow(model) }
    if ((candidate as? Candidate.Known)?.guess?.entries?.isNotEmpty() == true) item(key = "for") { Text("This code belongs to ${candidate.guess.entries.take(6).joinToString { it.title }}${if (candidate.guess.entries.size > 6) " and ${candidate.guess.entries.size - 6} more" else ""}.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    if (model.fromWeb == 0) item(key = "web") { WebRow(model) }
}

/** Sends, and shows it with rings that go out from it. @param sent counts */
@Composable
private fun BeamButton(sent: Int, onSend: () -> Unit) {
    var isPressed by remember { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.primary
    var isGlowing by remember { mutableStateOf(false) }
    LaunchedEffect(sent) {
        if (sent == 0) return@LaunchedEffect
        isGlowing = true
        delay(900)
        isGlowing = false
    }
    val wave = if (isGlowing) rememberInfiniteTransition(label = "beam").animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearOutSlowInEasing)), label = "wave").value else 0f
    Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            if (isGlowing) for (ring in 0..1) ((wave + ring * 0.5f) % 1f).let { drawCircle(color.copy(alpha = 0.35f * (1 - it)), size.minDimension / 2 * (0.62f + 0.38f * it)) }
        }
        Box(Modifier.size(118.dp).clip(CircleShape).background(if (isPressed) MaterialTheme.colorScheme.primaryContainer else color).semantics { contentDescription = "Send the code" }.holdable("", true, { isPressed = it }, onDown = onSend, onUp = {}), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.SettingsRemote, contentDescription = null, tint = if (isPressed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(48.dp))
        }
    }
}
