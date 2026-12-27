package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.remote.AskPerson
import io.github.tamilselvanmsr.networktools.core.remote.FileSpace
import io.github.tamilselvanmsr.networktools.core.remote.Paths
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import io.github.tamilselvanmsr.networktools.core.remote.RemoteFile
import io.github.tamilselvanmsr.networktools.core.remote.RemoteKind
import io.github.tamilselvanmsr.networktools.core.remote.SharesHidden
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.FileLink
import io.github.tamilselvanmsr.networktools.platform.LinkState
import io.github.tamilselvanmsr.networktools.platform.Question
import io.github.tamilselvanmsr.networktools.platform.RemoteHub
import io.github.tamilselvanmsr.networktools.platform.Transfer
import io.github.tamilselvanmsr.networktools.platform.TransferState
import io.github.tamilselvanmsr.networktools.platform.stateOf
import io.github.tamilselvanmsr.networktools.ui.Entry
import io.github.tamilselvanmsr.networktools.ui.Open
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.ToolModel
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.Fact
import io.github.tamilselvanmsr.networktools.ui.components.HostField
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.LinkDialogs
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.Panel
import io.github.tamilselvanmsr.networktools.ui.components.PlainField
import io.github.tamilselvanmsr.networktools.ui.components.Tone
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.byteRateText
import io.github.tamilselvanmsr.networktools.ui.components.bytesText
import io.github.tamilselvanmsr.networktools.ui.components.copyText
import io.github.tamilselvanmsr.networktools.ui.components.count
import io.github.tamilselvanmsr.networktools.ui.components.dateTime
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import io.github.tamilselvanmsr.networktools.ui.components.leftText
import io.github.tamilselvanmsr.networktools.ui.components.partOf
import io.github.tamilselvanmsr.networktools.ui.components.progressText
import io.github.tamilselvanmsr.networktools.ui.components.rememberRights
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class FileOrder(val label: String) { NAME("Sort by name"), SIZE("Sort by size"), TIME("Sort by date") }

/** Files that are to be sent. */
class Outgoing(val source: Uri, val name: String, val size: Long?)

/** One login on one server, and the folder of it that is on screen. */
class FilesModel(application: Application) : ToolModel(application) {
    val hub = services.remotes
    val guard = services.guard
    private var shownEntry = -1
    private var id = ""
    var remote by mutableStateOf<Remote?>(null)
        private set
    val state = MutableStateFlow<LinkState>(LinkState.Connecting)
    var path by mutableStateOf("/")
        private set
    private var start = "/"

    /** Where to begin, when that is not where the server is set to begin. */
    private var wanted = ""
    private var content by mutableStateOf<List<RemoteFile>?>(null)
    var isLoading by mutableStateOf(false)
        private set

    /** Why the folder cannot be shown. */
    var problem by mutableStateOf("")
        private set

    /** Whether the server only opens shared folders to those who know their names. */
    var hidesShares by mutableStateOf(false)
        private set

    /** Why something that somebody wanted did not work. */
    var failure by mutableStateOf("")
    var work by mutableStateOf("")
        private set
    var marked by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Files whose names are taken in the folder that they are to go to. */
    var clash by mutableStateOf<Pair<List<Outgoing>, Set<String>>?>(null)
        private set
    var order by mutableStateOf(FileOrder.entries.firstOrNull { it.name == services.store.text("files.order") } ?: FileOrder.NAME)
        private set
    var isBackwards by mutableStateOf(services.store.flag("files.backwards", false))
        private set
    var showsHidden by mutableStateOf(services.store.flag("files.hidden", false))
        private set

    val files: List<RemoteFile>? by derivedStateOf {
        val compare = when (order) {
            FileOrder.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            FileOrder.SIZE -> compareBy<RemoteFile> { it.size ?: -1 }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            FileOrder.TIME -> compareBy<RemoteFile> { it.modified ?: 0 }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }.let { if (isBackwards) it.reversed() else it }
        content?.filter { showsHidden || !it.isHidden || it.path in marked }?.sortedWith(compareByDescending<RemoteFile> { it.isFolder }.then(compare))
    }
    val hiddenCount: Int by derivedStateOf { if (showsHidden) 0 else content.orEmpty().count { it.isHidden } }

    /** Where the lists of the folders were left. */
    val places = HashMap<String, LazyListState>()
    private val seen = HashMap<String, List<RemoteFile>>()
    private var link: FileLink? = null
    private val turn = Mutex()
    private var connecting: Job? = null
    private var loading: Job? = null
    private var action: Job? = null

    /** The names of the shared folders cannot be changed from here. */
    val canChange: Boolean get() = !(remote?.kind == RemoteKind.SMB && path == "/")

    /** Where going back leaves the server. From a shared folder of SMB, it leads to the others first. */
    val isAtStart: Boolean get() = path == "/" || path == start && remote?.kind != RemoteKind.SMB

    /** Every visit has a login of its own. */
    fun visit(entry: Entry) {
        if (entry.id == shownEntry) return
        leave()
        shownEntry = entry.id
        id = entry.argument.substringBefore(' ')
        wanted = entry.argument.substringAfter(' ', "")
        connect()
    }

    fun connect() {
        connecting?.cancel()
        state.value = LinkState.Connecting
        connecting = viewModelScope.launch(Problems.handler) {
            val server = hub.book.find(id)
            if (server == null) {
                state.value = LinkState.Failed("This server was not saved, so the app no longer knows how to reach it.")
                return@launch
            }
            remote = server
            val ask: AskPerson = { title, questions -> Question(title, questions).let { state.value = LinkState.Asking(it); it.await().also { state.value = LinkState.Connecting } } }
            try {
                val made = hub.openFiles(server, ask)
                link?.release()
                link = made
                start = when (server.kind) {
                    RemoteKind.SMB, RemoteKind.WEBDAV -> made.space.home
                    else -> if (server.path.isBlank()) made.space.home else Paths.resolve(made.space.home, server.path)
                }.let { Paths.resolve("/", it) }
                state.value = LinkState.Ready("")
                go(wanted.ifEmpty { start })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state.value = stateOf(error)
            }
        }
    }

    fun leave() {
        for (job in listOf(connecting, loading, action)) job?.cancel()
        (state.value as? LinkState.Asking)?.question?.answer(null)
        state.value = LinkState.Connecting
        link?.release()
        link = null
        shownEntry = -1
        remote = null
        path = "/"
        start = "/"
        content = null
        problem = ""
        hidesShares = false
        work = ""
        marked = emptySet()
        clash = null
        seen.clear()
        places.clear()
    }

    override fun onCleared() = leave()

    /** Servers hang up when nothing has happened for a while. Then this logs in again. */
    private suspend fun space(): FileSpace {
        val current = link ?: throw IOException("Not connected")
        if (current.space.isAlive) return current.space
        val made = hub.openFiles(hub.book.find(id) ?: current.remote) { _, _ -> null }
        current.release()
        link = made
        return made.space
    }

    /** What is in a folder now. Whether a connection still works shows only when it is used, so this is tried twice. */
    private suspend fun look(folder: String): List<RemoteFile> = withContext(Dispatchers.IO) {
        val first = space()
        try {
            first.list(folder)
        } catch (error: IOException) {
            if (first.isAlive) throw error
            space().list(folder)
        }
    }.also { seen[folder] = it }

    fun go(folder: String) {
        if (folder != path) marked = emptySet()
        path = folder
        content = seen[folder]
        problem = ""
        hidesShares = false
        isLoading = true
        loading?.cancel()
        loading = viewModelScope.launch(Problems.handler) {
            try {
                val found = turn.withLock { look(folder) }
                if (path == folder) content = found
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                content = null
                problem = error.friendly()
                hidesShares = error is SharesHidden
            }
            isLoading = false
        }
    }

    fun refresh() = go(path)
    fun up() = go(Paths.parent(path))

    fun sort(by: FileOrder) {
        isBackwards = if (by == order) !isBackwards else by != FileOrder.NAME
        order = by
        services.store.setText("files.order", by.name)
        services.store.setFlag("files.backwards", isBackwards)
    }

    fun toggleHidden() {
        showsHidden = !showsHidden
        services.store.setFlag("files.hidden", showsHidden)
    }

    fun mark(file: RemoteFile) {
        marked = if (file.path in marked) marked - file.path else marked + file.path
    }

    fun markAll() {
        marked = files.orEmpty().map { it.path }.toSet()
    }

    fun unmark() {
        marked = emptySet()
    }

    val chosen: List<RemoteFile> get() = files.orEmpty().filter { it.path in marked }

    /** Changes something, one thing at a time, and shows the folder as it is afterwards. */
    private fun act(label: String, block: suspend (FileSpace, List<RemoteFile>) -> Unit) {
        if (work.isNotEmpty()) return
        val folder = path
        work = label
        action = viewModelScope.launch(Problems.handler) {
            try {
                turn.withLock {
                    // Looking first makes sure that the connection works and that names are up to date.
                    val there = look(folder)
                    withContext(Dispatchers.IO) { block(space(), there) }
                }
                marked = emptySet()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error.friendly()
            } finally {
                work = ""
                if (link != null && path == folder) refresh()
            }
        }
    }

    fun stopWork() {
        action?.cancel()
    }

    private fun List<RemoteFile>.has(name: String) = any { it.name.equals(name, ignoreCase = remote?.kind == RemoteKind.SMB) }

    fun makeFolder(name: String) = path.let { folder ->
        act("Creating $name") { space, there ->
            if (there.has(name)) throw IOException("There is something with this name already.")
            space.makeFolder(Paths.join(folder, name))
        }
    }

    fun rename(file: RemoteFile, name: String) = act("Renaming ${file.name}") { space, there ->
        if (there.has(name) && !name.equals(file.name, ignoreCase = true)) throw IOException("There is something with this name already.")
        space.rename(file.path, Paths.join(Paths.parent(file.path), name))
    }

    fun delete(files: List<RemoteFile>) = act("Deleting") { space, _ ->
        var gone = 0
        suspend fun remove(file: RemoteFile, depth: Int) {
            kotlin.coroutines.coroutineContext.ensureActive()
            if (depth > 60) throw IOException("The folders are nested too deeply")
            // What a link leads to belongs somewhere else.
            if (file.isFolder && !file.isLink) space.list(file.path).forEach { remove(it, depth + 1) }
            space.delete(file)
            gone++
            withContext(Dispatchers.Main) { work = "Deleted ${count(gone, "item")}" }
        }
        files.forEach { remove(it, 0) }
    }

    /** @param into a folder that somebody has picked, "" for the usual one */
    fun download(files: List<RemoteFile>, into: String) {
        val current = link ?: return
        files.forEach { hub.download(current, it, into) }
        unmark()
    }

    fun offer(sources: List<Uri>) {
        if (sources.isEmpty()) return
        val folder = path
        viewModelScope.launch(Problems.handler) {
            try {
                val outgoing = withContext(Dispatchers.IO) { sources.map { source -> hub.storage.describe(source).let { Outgoing(source, it.first, it.second) } } }
                val there = turn.withLock { look(folder) }.map { it.name.lowercase() }.toSet()
                val taken = outgoing.map { it.name.lowercase() }.let { names -> names.filterIndexed { index, name -> name in there || names.indexOf(name) != index } }.toSet()
                if (taken.isEmpty()) send(outgoing, folder) else clash = outgoing to taken
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error.friendly()
            }
        }
    }

    /** @param replaces whether files with the same names go. Null sends nothing. */
    fun settle(replaces: Boolean?) {
        val (outgoing, taken) = clash ?: return
        clash = null
        if (replaces == null) return
        if (replaces) return send(outgoing, path)
        val used = content.orEmpty().map { it.name.lowercase() }.toMutableSet()
        send(outgoing.map { item ->
            val free = if (item.name.lowercase() in taken) generateSequence(1) { it + 1 }.map { number -> item.name.substringBeforeLast('.') + " ($number)" + item.name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" } }.first { it.lowercase() !in used } else item.name
            used += free.lowercase()
            Outgoing(item.source, free, item.size)
        }, path)
    }

    private fun send(outgoing: List<Outgoing>, folder: String) {
        val current = link ?: return
        for (item in outgoing) hub.upload(current, item.source, item.name, item.size, folder) { if (link != null && path == folder) refresh() }
    }

    fun fetch(file: RemoteFile, onDone: (File) -> Unit) {
        hub.fetchToOpen(link ?: return, file, onDone)
    }

    /** The same login for a terminal. */
    fun terminal(): Int? = remote?.let { remote -> hub.openTerminal(remote.copy(id = "passing-${UUID.randomUUID()}", kind = RemoteKind.SSH).also(hub.book::keepForNow)).id }
}

private fun iconOf(file: RemoteFile): ImageVector = if (file.isFolder) Icons.Rounded.Folder else when (file.name.substringAfterLast('.', "").lowercase()) {
    "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "svg", "tif", "tiff", "avif", "dng" -> Icons.Rounded.Image
    "mp4", "mkv", "avi", "mov", "webm", "m4v", "ts", "wmv", "flv", "3gp" -> Icons.Rounded.Movie
    "mp3", "flac", "ogg", "opus", "m4a", "wav", "aac", "wma" -> Icons.Rounded.AudioFile
    "zip", "rar", "7z", "tar", "gz", "xz", "bz2", "zst", "tgz", "iso" -> Icons.Rounded.FolderZip
    "pdf" -> Icons.Rounded.PictureAsPdf
    "apk", "apks", "xapk" -> Icons.Rounded.Android
    "txt", "md", "log", "doc", "docx", "odt", "rtf", "csv", "xls", "xlsx", "ods", "ppt", "pptx", "epub" -> Icons.AutoMirrored.Rounded.Article
    "html", "css", "js", "json", "xml", "kt", "java", "py", "c", "cpp", "h", "rs", "go", "sh", "yml", "yaml", "toml", "ini", "conf", "sql" -> Icons.Rounded.Code
    else -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

/** @return false when no app on the phone takes it */
private fun Context.begin(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

private const val NOBODY = "No app on this phone opens files of this kind."

@Composable
fun FilesScreen(entry: Entry, onBack: () -> Unit, open: Open, /** Opens a page in place of this one. */ swap: Open, model: FilesModel = viewModel()) {
    val context = LocalContext.current
    LaunchedEffect(entry.id) { model.visit(entry) }
    val state by model.state.collectAsState()
    val transfers by model.hub.transfers.collectAsState()
    val rights = rememberRights(model.guard, needsStorage = true)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { sources -> rights { model.offer(sources) } }
    var shown by remember { mutableStateOf<RemoteFile?>(null) }
    var renamed by remember { mutableStateOf<RemoteFile?>(null) }
    var doomed by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }
    var isNaming by remember { mutableStateOf(false) }

    /** What waits for an answer to where it should go. */
    var wanted by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }
    val remote = model.remote
    val isReady = state is LinkState.Ready
    val marked = model.marked
    fun leave() {
        model.leave()
        onBack()
    }

    fun download(files: List<RemoteFile>) = rights {
        val place = model.hub.downloadPlace.value
        if (place.asks || !model.hub.storage.isUsable(place.folder)) wanted = files else model.download(files, place.folder)
    }

    fun back() = if (marked.isNotEmpty()) model.unmark() else if (isReady && !model.isAtStart) model.up() else leave()
    // Never as ::back: two of those count as equal, and the first one would stay, with what it knew then.
    BackHandler { back() }
    ToolScreen(
        if (marked.isNotEmpty()) "${marked.size} selected" else remote?.title.orEmpty(), { back() },
        actions = {
            if (marked.isNotEmpty()) {
                IconButton(onClick = { download(model.chosen) }) { Icon(Icons.Rounded.Download, contentDescription = "Download") }
                if (model.canChange) IconButton(onClick = { doomed = model.chosen }) { Icon(Icons.Rounded.Delete, contentDescription = "Delete") }
                IconButton(onClick = model::unmark) { Icon(Icons.Rounded.Close, contentDescription = "Clear the selection") }
            } else if (isReady) {
                if (model.canChange) IconButton(onClick = { runCatching { picker.launch(arrayOf("*/*")) } }) { Icon(Icons.Rounded.Upload, contentDescription = "Upload files") }
                FilesMenu(model, { isNaming = true }, { model.terminal()?.let { open(Tool.SHELL, "$it") } }, { leave() })
            }
        },
        state = model.places.getOrPut(model.path) { LazyListState() },
        onRefresh = { if (isReady) model.refresh() }, refreshing = model.isLoading,
        footer = { TransferBar(transfers, model.hub) },
    ) {
        val current = state
        if (!isReady) {
            if (current is LinkState.Failed) item(key = "failed") {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyState(Icons.Rounded.CloudOff, "Not connected", current.message)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (remote != null) {
                            OutlinedButton(onClick = { swap(Tool.SERVER, "edit ${remote.id}") }, shape = MaterialTheme.shapes.medium) { Text("Edit server") }
                            Button(onClick = model::connect, shape = MaterialTheme.shapes.medium) { Text("Try again") }
                        }
                    }
                }
            } else item(key = "connecting") {
                Column(Modifier.fillMaxWidth().padding(vertical = 60.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator()
                    Text("Connecting to ${remote?.host.orEmpty()}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            return@ToolScreen
        }
        item(key = "path") { Trail(model.path, remote?.kind == RemoteKind.SMB, model::go) }
        if (model.work.isNotEmpty()) item(key = "work") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(model.work, style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                }
                TextButton(onClick = model::stopWork) { Text("Stop") }
            }
        }
        if (model.hidesShares) item(key = "shares") { ShareField(model.problem, model::refresh) { model.go("/$it") } }
        else if (model.problem.isNotEmpty()) item(key = "problem") { Notice(model.problem, Tone.WARNING, action = "Try again", onAction = model::refresh) }
        val files = model.files
        if (files == null) {
            if (model.isLoading) item(key = "loading") { Box(Modifier.fillMaxWidth().padding(vertical = 60.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            return@ToolScreen
        }
        item(key = "count") {
            val folders = files.count { it.isFolder }
            val parts = listOf(if (folders > 0) count(folders, "folder") else "", if (files.size > folders) count(files.size - folders, "file") + ", " + bytesText(files.sumOf { it.size?.takeIf { _ -> !it.isFolder } ?: 0 }) else "", if (model.hiddenCount > 0) "${model.hiddenCount} hidden" else "")
            Text(parts.filter { it.isNotEmpty() }.joinToString("  ·  "), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (files.isEmpty()) item(key = "empty") { EmptyState(Icons.Rounded.FolderOff, "Nothing here", if (model.hiddenCount > 0) "Only hidden files, which the menu can show." else "This folder is empty.") }
        itemsIndexed(files, key = uniqueKeys(files) { file -> file.path }) { index, file ->
            ListRow(index == 0, index == files.lastIndex) {
                FileRow(file, file.path in marked, onMark = { model.mark(file) }, onMore = { shown = file }.takeIf { marked.isEmpty() }) { if (marked.isNotEmpty()) model.mark(file) else if (file.isFolder) model.go(file.path) else shown = file }
            }
        }
    }
    shown?.let { file ->
        FileSheet(file, model.canChange, { shown = null }, onOpen = {
            if (file.isFolder) model.go(file.path) else rights { model.fetch(file) { target -> if (!context.begin(model.hub.storage.view(model.hub.storage.shareable(target), file.name))) model.failure = "$NOBODY You can still download it." } }
        }, onDownload = { download(listOf(file)) }, onShare = { rights { model.fetch(file) { target -> context.begin(model.hub.storage.share(model.hub.storage.shareable(target), file.name)) } } }, onRename = { renamed = file }, onDelete = { doomed = listOf(file) })
    }
    wanted.takeIf { it.isNotEmpty() }?.let { files -> PlaceDialog(model.hub, if (files.size == 1) files[0].name else "${files.size} items", { wanted = emptyList() }) { model.download(files, it) } }
    if (isNaming) NameDialog("New folder", "", "Create", { isNaming = false }) { model.makeFolder(it) }
    renamed?.let { file -> NameDialog("Rename", file.name, "Rename", { renamed = null }) { if (it != file.name) model.rename(file, it) } }
    if (doomed.isNotEmpty()) AlertDialog(
        onDismissRequest = { doomed = emptyList() },
        title = { Text(if (doomed.size == 1) "Delete ${doomed[0].name}?" else "Delete ${doomed.size} items?") },
        text = { Text(if (doomed.any { it.isFolder && !it.isLink }) "Folders go with everything in them. Servers have no recycle bin, so this cannot be undone." else "Servers have no recycle bin, so this cannot be undone.") },
        confirmButton = {
            TextButton(onClick = {
                model.delete(doomed)
                doomed = emptyList()
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { doomed = emptyList() }) { Text("Cancel") } },
    )
    model.clash?.let { (_, taken) ->
        AlertDialog(
            onDismissRequest = { model.settle(null) },
            title = { Text(if (taken.size == 1) "This file is there already" else "${taken.size} files are there already") },
            text = { Text(taken.take(8).joinToString("\n") + if (taken.size > 8) "\nand ${taken.size - 8} more" else "") },
            confirmButton = {
                Row {
                    TextButton(onClick = { model.settle(true) }) { Text("Replace") }
                    TextButton(onClick = { model.settle(false) }) { Text("Keep both") }
                }
            },
            dismissButton = { TextButton(onClick = { model.settle(null) }) { Text("Cancel") } },
        )
    }
    if (model.failure.isNotEmpty()) AlertDialog(onDismissRequest = { model.failure = "" }, title = { Text("That did not work") }, text = { Text(model.failure) }, confirmButton = { TextButton(onClick = { model.failure = "" }) { Text("OK") } })
    remote?.let { LinkDialogs(state, it, model.hub.book, onRetry = model::connect, onCancel = { leave() }) }
}

@Composable
private fun FilesMenu(model: FilesModel, onNewFolder: () -> Unit, onTerminal: () -> Unit, onLeave: () -> Unit) {
    val context = LocalContext.current
    var isOpen by remember { mutableStateOf(false) }
    if (model.canChange) IconButton(onClick = onNewFolder) { Icon(Icons.Rounded.CreateNewFolder, contentDescription = "New folder") }
    Box {
        IconButton(onClick = { isOpen = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "More") }
        DropdownMenu(isOpen, { isOpen = false }) {
            @Composable
            fun entry(text: String, onClick: () -> Unit) = DropdownMenuItem({ Text(text) }, {
                isOpen = false
                onClick()
            })
            for (order in FileOrder.entries) DropdownMenuItem({ Text(order.label) }, { model.sort(order) }, trailingIcon = if (model.order == order) ({ Text(if (model.isBackwards) "↓" else "↑") }) else null)
            HorizontalDivider()
            entry(if (model.showsHidden) "Leave out hidden files" else "Show hidden files", model::toggleHidden)
            entry("Select all", model::markAll)
            entry("Copy address") { model.remote?.let { context.copyText("Address", it.copy(path = if (it.kind == RemoteKind.WEBDAV) Paths.join(it.path.trimEnd('/'), model.path.trimStart('/')) else model.path).address) } }
            if (model.remote?.kind == RemoteKind.SFTP) entry("Open terminal", onTerminal)
            entry("Disconnect", onLeave)
        }
    }
}

/** The folders above this one. Tap one to go there. */
@Composable
private fun Trail(path: String, isShares: Boolean, onGo: (String) -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        val parts = path.split('/').filter { it.isNotEmpty() }
        for (index in 0..parts.size) {
            val isLast = index == parts.size
            if (index > 0) Text("›", Modifier.padding(horizontal = 2.dp), color = MaterialTheme.colorScheme.outline)
            Text(
                if (index == 0) (if (isShares) "Shared folders" else "Top") else parts[index - 1],
                Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = !isLast) { onGo("/" + parts.take(index).joinToString("/")) }.padding(horizontal = 6.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal), color = if (isLast) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary, maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(file: RemoteFile, isMarked: Boolean, onMark: () -> Unit, /** Null while files are being selected. */ onMore: (() -> Unit)?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClickLabel = "Select", onLongClick = onMark, onClick = onClick).padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(if (isMarked) Icons.Rounded.CheckCircle else iconOf(file), active = isMarked, dimmed = file.isHidden && !isMarked)
        Column(Modifier.weight(1f)) {
            Text(file.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val detail = listOfNotNull(file.size?.takeIf { !file.isFolder }?.let(::bytesText), file.modified?.let(::dateTime), if (file.isLink) "Link" else null, file.note.takeIf { file.isFolder && file.modified == null && it.isNotEmpty() }).joinToString("  ·  ")
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onMore != null) IconButton(onClick = onMore) { Icon(Icons.Rounded.MoreVert, contentDescription = "What to do with ${file.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant) } else Box(Modifier.size(48.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FileSheet(file: RemoteFile, canChange: Boolean, onClose: () -> Unit, onOpen: () -> Unit, onDownload: () -> Unit, onShare: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(bottom = 20.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(iconOf(file))
                Text(file.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                Fact("Size", file.size?.takeIf { !file.isFolder }?.let { "${bytesText(it)} (${"%,d".format(it)} bytes)" }, pictured = false)
                Fact("Changed", file.modified?.let(::dateTime), pictured = false)
                Fact("Rights", file.note, pictured = false)
                Fact("Path", file.path, mono = true, pictured = false)
            }
            HorizontalDivider()
            @Composable
            fun action(icon: ImageVector, text: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable {
                onClose()
                onClick()
            }.padding(horizontal = 24.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = color)
                Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
            }
            action(Icons.AutoMirrored.Rounded.OpenInNew, if (file.isFolder) "Open" else "Open with an app", onClick = onOpen)
            action(Icons.Rounded.Download, if (file.isFolder) "Download with everything in it" else "Download", onClick = onDownload)
            if (!file.isFolder) action(Icons.Rounded.Share, "Share", onClick = onShare)
            if (canChange) {
                action(Icons.Rounded.DriveFileRenameOutline, "Rename", onClick = onRename)
                action(Icons.Rounded.Delete, "Delete", MaterialTheme.colorScheme.error, onDelete)
            }
        }
    }
}

/** Some servers keep the names of their shared folders to themselves. */
@Composable
private fun ShareField(reason: String, onRetry: () -> Unit, onOpen: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val clean = name.trim().trim('/', '\\')
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("$reason If you know the name of one, you can open it.", style = MaterialTheme.typography.bodyMedium)
            HostField(name, { name = it }, "Shared folder, such as Public", keyboard = KeyboardType.Text) { if (Paths.isName(clean)) onOpen(clean) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { onOpen(clean) }, enabled = Paths.isName(clean), shape = MaterialTheme.shapes.medium) { Text("Open") }
                OutlinedButton(onClick = onRetry, shape = MaterialTheme.shapes.medium) { Text("Try again") }
            }
        }
    }
}

/** @param takesAll whether this is no file, so that every name will do */
@Composable
fun NameDialog(title: String, first: String, action: String, onClose: () -> Unit, takesAll: Boolean = false, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(first) }
    val isFine = if (takesAll) name.isNotBlank() else Paths.isName(name.trim())
    AlertDialog(
        onDismissRequest = onClose, title = { Text(title) },
        text = { PlainField(name, { name = it }, "Name", note = if (name.isNotBlank() && !isFine) "A name cannot contain / or \\" else "", isWrong = name.isNotBlank() && !isFine) },
        confirmButton = {
            TextButton(onClick = {
                onClose()
                onDone(name.trim())
            }, enabled = isFine) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/** "12.3 MB of 80 MB  ·  5.2 MB/s  ·  13 s left". */
private fun Transfer.pace(): String = listOfNotNull(
    if (total == null) bytesText(done) else bytesText(total).let { all -> bytesText(done).let { if (it.substringAfter(' ') == all.substringAfter(' ')) it.substringBefore(' ') else it } + " of $all" },
    allFiles?.let { "$files of ${count(it, "file")}" },
    byteRateText(speed),
    left?.let(::leftText),
).joinToString("  ·  ")

private val Transfer.verb get() = if (isUpload) "Uploading" else "Downloading"

/** What is on its way, at the bottom of the page. Tap it for the whole list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransferBar(transfers: List<Transfer>, hub: RemoteHub) {
    var isOpen by remember { mutableStateOf(false) }
    if (transfers.isEmpty()) return
    val active = transfers.filter { it.isActive }
    val failed = transfers.count { it.state == TransferState.FAILED }
    // The oldest one is the one that is moving.
    val first = active.lastOrNull()
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Show all transfers") { isOpen = true }.navigationBarsPadding().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (first != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${first.verb} " + if (active.size == 1) first.name else count(active.size, "item"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        partOf(active)?.let { Text("${(it * 100).toInt()}%", style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum")) }
                    }
                    Progress(partOf(active))
                    Text(if (active.size == 1) (if (first.state == TransferState.WAITING) "Waiting" else first.pace()) else progressText(active).ifEmpty { "Starting" }, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    val last = transfers.first()
                    Text(if (failed > 0) "${count(failed, "transfer")} failed" else if (transfers.size == 1) last.name else "${count(transfers.size, "transfer")} done", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (failed > 0) "Tap to see why" else last.outcome(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (first == null) IconButton(onClick = hub::clearFinished) { Icon(Icons.Rounded.Close, contentDescription = "Clear the list") }
            else if (active.size == 1) IconButton(onClick = { hub.stop(first.id) }) { Icon(Icons.Rounded.Close, contentDescription = "Stop ${first.name}") }
            else Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = null, Modifier.padding(12.dp))
        }
    }
    if (isOpen) ModalBottomSheet(onDismissRequest = { isOpen = false }, containerColor = MaterialTheme.colorScheme.background) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Transfers", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = {
                hub.clearFinished()
                if (active.isEmpty()) isOpen = false
            }) { Text("Clear finished") }
        }
        LazyColumn(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { itemsIndexed(transfers, key = uniqueKeys(transfers) { transfer -> transfer.id }) { index, transfer -> Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.padding(bottom = if (index == transfers.lastIndex) 24.dp else 6.dp)) { TransferRow(transfer, hub) } } }
    }
}

/** @param part from 0 to 1, or null while nobody knows */
@Composable
private fun Progress(part: Float?) {
    if (part != null) LinearProgressIndicator(progress = { part }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {}) else LinearProgressIndicator(Modifier.fillMaxWidth())
}

fun LazyListScope.transferItems(transfers: List<Transfer>, hub: RemoteHub) = itemsIndexed(transfers, key = uniqueKeys(transfers) { transfer -> "transfer-${transfer.id}" }) { index, transfer -> ListRow(index == 0, index == transfers.lastIndex) { TransferRow(transfer, hub) } }

/** What has become of it. */
private fun Transfer.outcome(): String = when (state) {
    TransferState.WAITING -> "Waiting"
    TransferState.RUNNING -> pace()
    TransferState.DONE -> listOf(if (isUpload) "Sent to $server" else if (target.isEmpty()) "Opened from $server" else "Saved in $target", bytesText(done), if (files > 1) count(files, "file") else "").filter { it.isNotEmpty() }.joinToString("  ·  ")
    TransferState.FAILED -> error
    TransferState.STOPPED -> "Stopped"
}

@Composable
private fun TransferRow(transfer: Transfer, hub: RemoteHub) {
    val context = LocalContext.current
    var isStuck by remember { mutableStateOf(false) }
    val place = transfer.place?.takeIf { transfer.state == TransferState.DONE }
    Row(Modifier.fillMaxWidth().clickable(enabled = place != null, onClickLabel = "Open") { place?.let { if (!context.begin(hub.storage.view(it, transfer.name))) isStuck = true } }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (transfer.isUpload) Icons.Rounded.Upload else Icons.Rounded.Download, contentDescription = if (transfer.isUpload) "Upload" else "Download", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(transfer.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (transfer.isActive) transfer.part?.let { Text("${(it * 100).toInt()}%", style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum")) }
            }
            if (transfer.isActive) Progress(transfer.part)
            Text(if (isStuck) NOBODY else transfer.outcome(), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = if (transfer.state == TransferState.FAILED || isStuck) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (transfer.isActive) IconButton(onClick = { hub.stop(transfer.id) }) { Icon(Icons.Rounded.Close, contentDescription = "Stop") }
        else if (place != null) IconButton(onClick = { context.begin(hub.storage.share(place, transfer.name)) }) { Icon(Icons.Rounded.Share, contentDescription = "Share") }
        else Box(Modifier.size(48.dp))
    }
}
