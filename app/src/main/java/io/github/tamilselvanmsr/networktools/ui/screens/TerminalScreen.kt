package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Activity
import android.app.Application
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import io.github.tamilselvanmsr.networktools.core.terminal.TerminalKey
import io.github.tamilselvanmsr.networktools.platform.LinkState
import io.github.tamilselvanmsr.networktools.platform.TerminalSession
import io.github.tamilselvanmsr.networktools.ui.KeepAwake
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.LinkDialogs
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.terminal.HeldKeys
import io.github.tamilselvanmsr.networktools.ui.terminal.TerminalView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class TerminalModel(application: Application) : ToolModel(application) {
    val hub = services.remotes
    var textSize = services.store.text("terminal.size").toFloatOrNull() ?: 13f
        private set
    var staysAwake by mutableStateOf(services.store.flag("terminal.awake", true))
        private set
    var hasFunctionKeys by mutableStateOf(services.store.flag("terminal.function", false))
        private set

    fun keepSize(size: Float) {
        textSize = size
        services.store.setText("terminal.size", "$size")
    }

    fun toggleAwake() {
        staysAwake = !staysAwake
        services.store.setFlag("terminal.awake", staysAwake)
    }

    fun toggleFunctionKeys() {
        hasFunctionKeys = !hasFunctionKeys
        services.store.setFlag("terminal.function", hasFunctionKeys)
    }
}

/** White icons in the status bar and below, for as long as the page is there. The keyboard goes with it. */
@Composable
private fun LightIcons() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? Activity }?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        val before = bars?.run { isAppearanceLightStatusBars to isAppearanceLightNavigationBars }
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            bars?.hide(WindowInsetsCompat.Type.ime())
            if (before != null) {
                bars.isAppearanceLightStatusBars = before.first
                bars.isAppearanceLightNavigationBars = before.second
            }
        }
    }
}

/** Terminals are dark in both themes, so the page around them is too. */
private val paper = Color(TerminalView.PAPER)
private val ink = Color(TerminalView.INK)
private val keyColor = Color(0xFF1C2330)
private val keyHeld = Color(0xFF2F5D8F)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(argument: String, onBack: () -> Unit, /** Opens a page in place of this one. */ swap: Open, model: TerminalModel = viewModel()) {
    val sessions by model.hub.sessions.collectAsState()
    var chosen by rememberSaveable { mutableIntStateOf(argument.toIntOrNull() ?: -1) }
    // The last one stays on screen while the page makes way for another.
    val latest = remember { arrayOfNulls<TerminalSession>(1) }
    val session = (sessions.firstOrNull { it.id == chosen } ?: sessions.lastOrNull())?.also { latest[0] = it } ?: latest[0]
    val context = LocalContext.current
    val held = remember { HeldKeys() }
    var view by remember { mutableStateOf<TerminalView?>(null) }
    var isMenuOpen by remember { mutableStateOf(false) }
    // Either somebody has closed them all, or Android has ended the app in the meantime, and the terminals with it.
    LaunchedEffect(sessions.isEmpty()) { if (sessions.isEmpty()) onBack() }
    if (session == null) return
    val state by session.state.collectAsState()
    LightIcons()
    KeepAwake(model.staysAwake && state is LinkState.Ready)
    fun close() {
        val others = sessions - session
        model.hub.closeTerminal(session)
        others.lastOrNull()?.let { chosen = it.id }
    }

    fun edit() {
        swap(Tool.SERVER, "edit ${session.remote.id}")
        model.hub.closeTerminal(session)
    }
    Scaffold(
        containerColor = paper,
        contentColor = ink,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column(Modifier.background(paper)) {
                TopAppBar(
                    title = {
                        Column {
                            Text(session.remote.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (session.isLocal) "With the rights of this app" else statusText(state, session.remote), style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back, the terminal stays open") } },
                    actions = {
                        IconButton(onClick = { chosen = model.hub.openTerminal(session.remote).id }) { Icon(Icons.Rounded.Add, contentDescription = if (session.isLocal) "Another local terminal" else "Another terminal on this server") }
                        IconButton(onClick = { close() }) { Icon(Icons.Rounded.Close, contentDescription = "Close this terminal") }
                        Box {
                            IconButton(onClick = { isMenuOpen = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "More") }
                            DropdownMenu(isMenuOpen, { isMenuOpen = false }) {
                                @Composable
                                fun entry(text: String, onClick: () -> Unit) = DropdownMenuItem({ Text(text) }, {
                                    isMenuOpen = false
                                    onClick()
                                })
                                entry("Paste") { view?.paste() }
                                entry("Copy everything") { view?.wholeText()?.let { context.copyText("Text", it) } }
                                entry("Share the text") { view?.wholeText()?.let { context.shareText("terminal", it) } }
                                entry("Larger text") { view?.let { it.textSize += 1; model.keepSize(it.textSize) } }
                                entry("Smaller text") { view?.let { it.textSize -= 1; model.keepSize(it.textSize) } }
                                entry(if (model.hasFunctionKeys) "Hide F1 to F12" else "Show F1 to F12", model::toggleFunctionKeys)
                                entry(if (model.staysAwake) "Let the screen turn off" else "Keep the screen on", model::toggleAwake)
                                entry("Reset the display") {
                                    synchronized(session.terminal) { session.terminal.tidy() }
                                    view?.invalidate()
                                }
                                entry(if (session.isLocal) "Start again" else "Connect again", session::connect)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = paper, scrolledContainerColor = paper, titleContentColor = ink, navigationIconContentColor = ink, actionIconContentColor = ink),
                )
                if (sessions.size > 1) SessionTabs(sessions, session) { chosen = it.id }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).navigationBarsPadding().imePadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    { TerminalView(it, held, model::keepSize).apply { textSize = model.textSize }.also { made -> view = made } }, Modifier.fillMaxSize(),
                    update = { it.show(session) },
                )
                Overlay(state, session, { edit() }, { close() })
            }
            view?.let { KeyRows(it, held, model.hasFunctionKeys) }
        }
    }
    // The keyboard comes up by itself once there is something to type into.
    LaunchedEffect(session.id, state is LinkState.Ready) {
        if (state is LinkState.Ready) {
            delay(250)
            view?.showKeyboard()
        }
    }
    LinkDialogs(state, session.remote, model.hub.book, onRetry = { session.connect() }, onCancel = { close() })
}

private fun statusText(state: LinkState, remote: Remote): String = when (state) {
    is LinkState.Ready -> listOf(remote.address, state.software).filter { it.isNotEmpty() }.joinToString("  ·  ")
    is LinkState.Ended, is LinkState.Failed, is LinkState.Refused -> "Not connected"
    else -> "Connecting to ${remote.host}"
}

@Composable
private fun SessionTabs(sessions: List<TerminalSession>, current: TerminalSession, onChoose: (TerminalSession) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(34.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        sessions.forEachIndexed { index, session ->
            Box(Modifier.weight(1f).fillMaxSize().clip(MaterialTheme.shapes.small).background(if (session === current) keyHeld else keyColor).pointerInput(session) { awaitEachGesture { awaitFirstDown(); if (waitForUpOrCancellation() != null) onChoose(session) } }.semantics { onClick { onChoose(session); true } }, contentAlignment = Alignment.Center) {
                Text("${index + 1}  ${session.remote.title}", Modifier.padding(horizontal = 6.dp), color = ink, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Overlay(state: LinkState, session: TerminalSession, onEdit: () -> Unit, onClose: () -> Unit) {
    val message = when (state) {
        is LinkState.Failed -> state.message
        is LinkState.Ended -> state.message
        LinkState.Connecting -> ""
        else -> return
    }
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = if (state is LinkState.Ended) Alignment.TopCenter else Alignment.Center) {
        if (message.isEmpty()) {
            CircularProgressIndicator()
        } else {
            Column(Modifier.clip(MaterialTheme.shapes.medium).background(keyColor).padding(horizontal = 16.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(message, color = ink, style = MaterialTheme.typography.bodyMedium)
                Row {
                    TextButton(onClick = session::connect) { Text(if (session.isLocal) "Start again" else "Connect again", color = Color(0xFF79B8FF)) }
                    if (state is LinkState.Failed && !session.isLocal) TextButton(onClick = onEdit) { Text("Edit server", color = Color(0xFF79B8FF)) }
                    TextButton(onClick = onClose) { Text("Close", color = Color(0xFF79B8FF)) }
                }
            }
        }
    }
}

/** Keys that the phone's keyboard does not have. */
@Composable
private fun KeyRows(view: TerminalView, held: HeldKeys, hasFunctionKeys: Boolean) {
    Column(Modifier.background(paper).padding(horizontal = 4.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (hasFunctionKeys) for (part in 0..1) KeyRow { for (number in 1..6) (number + part * 6).let { Key("F$it", Modifier.weight(1f)) { view.press(TerminalKey.entries[TerminalKey.F1.ordinal + it - 1]) } } }
        KeyRow {
            Key("Esc", Modifier.weight(1.2f)) { view.press(TerminalKey.ESCAPE) }
            for (symbol in listOf("/", "|", "-", "~")) Key(symbol, Modifier.weight(1f)) { view.type(symbol) }
            Key("Home", Modifier.weight(1.3f)) { view.press(TerminalKey.HOME) }
            Key("↑", Modifier.weight(1f), "Up", repeats = true) { view.press(TerminalKey.UP) }
            Key("End", Modifier.weight(1.3f)) { view.press(TerminalKey.END) }
            Key("PgUp", Modifier.weight(1.3f), "Page up", repeats = true) { view.press(TerminalKey.PAGE_UP) }
        }
        KeyRow {
            Key("Tab", Modifier.weight(1.2f)) { view.press(TerminalKey.TAB) }
            Key("Ctrl", Modifier.weight(2.05f), state = held.control) { held.control = held.next(held.control) }
            Key("Alt", Modifier.weight(2.05f), state = held.alt) { held.alt = held.next(held.alt) }
            Key("←", Modifier.weight(1.3f), "Left", repeats = true) { view.press(TerminalKey.LEFT) }
            Key("↓", Modifier.weight(1f), "Down", repeats = true) { view.press(TerminalKey.DOWN) }
            Key("→", Modifier.weight(1.3f), "Right", repeats = true) { view.press(TerminalKey.RIGHT) }
            Key("PgDn", Modifier.weight(1.3f), "Page down", repeats = true) { view.press(TerminalKey.PAGE_DOWN) }
        }
    }
}

@Composable
private fun KeyRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)

/** @param repeats goes on while it is held down */
@Composable
private fun Key(label: String, modifier: Modifier, description: String = label, repeats: Boolean = false, state: HeldKeys.State = HeldKeys.State.OFF, onPress: () -> Unit) {
    val scope = rememberCoroutineScope()
    val press by rememberUpdatedState(onPress)
    var isDown by remember { mutableStateOf(false) }
    Box(
        modifier.fillMaxSize().clip(MaterialTheme.shapes.small).background(if (isDown || state != HeldKeys.State.OFF) keyHeld else keyColor)
            .pointerInput(label, state) {
                awaitEachGesture {
                    awaitFirstDown()
                    isDown = true
                    if (repeats) {
                        press()
                        val job = scope.launch(Problems.handler) {
                            delay(400)
                            while (true) {
                                press()
                                delay(60)
                            }
                        }
                        waitForUpOrCancellation()
                        job.cancel()
                    } else if (waitForUpOrCancellation() != null) {
                        press()
                    }
                    isDown = false
                }
            }
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick { press(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(if (state == HeldKeys.State.LOCKED) "$label •" else label, color = ink, fontSize = if (label.length > 2) 12.sp else 16.sp, maxLines = 1)
    }
}
