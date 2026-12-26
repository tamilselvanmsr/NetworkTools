package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.remote.AskPerson
import io.github.tamilselvanmsr.networktools.core.remote.Connector
import io.github.tamilselvanmsr.networktools.core.remote.FileSpace
import io.github.tamilselvanmsr.networktools.core.remote.LoginRefused
import io.github.tamilselvanmsr.networktools.core.remote.Paths
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import io.github.tamilselvanmsr.networktools.core.remote.RemoteFile
import io.github.tamilselvanmsr.networktools.core.remote.Shell
import io.github.tamilselvanmsr.networktools.core.remote.UntrustedServer
import io.github.tamilselvanmsr.networktools.core.terminal.Terminal
import io.github.tamilselvanmsr.networktools.ui.components.friendly
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Something that a server wants to know from the person, such as a one-time code. */
class Question(val title: String, val items: List<Pair<String, Boolean>>) {
    private val answer = CompletableFuture<List<String>?>()

    /** Null gives up. */
    fun answer(values: List<String>?) {
        answer.complete(values)
    }

    fun await(): List<String>? = answer.get()
}

/** How far a connection has got. */
sealed interface LinkState {
    data object Connecting : LinkState
    data class Asking(val question: Question) : LinkState

    /** Waits for somebody to agree to the server's key. */
    data class Unknown(val server: UntrustedServer) : LinkState
    data class Refused(val message: String) : LinkState
    data class Failed(val message: String) : LinkState
    data class Ready(val software: String) : LinkState
    data class Ended(val message: String) : LinkState
}

fun stateOf(error: Exception): LinkState = when (error) {
    is UntrustedServer -> LinkState.Unknown(error)
    is LoginRefused -> LinkState.Refused(error.message.orEmpty())
    else -> LinkState.Failed(error.friendly())
}

/** A command line on another machine. It goes on while other pages or apps are in front. */
class TerminalSession(val id: Int, first: Remote, private val book: RemoteBook, private val scope: CoroutineScope) {
    var remote = first
        private set
    val state = MutableStateFlow<LinkState>(LinkState.Connecting)

    /** Every use locks it. */
    val terminal = Terminal(80, 24) { say(it) }

    /** Tells a view that there is something new to draw. */
    @Volatile
    var onChange: (() -> Unit)? = null
    private sealed interface Order {
        class Say(val bytes: ByteArray) : Order
        class Resize(val columns: Int, val rows: Int) : Order
    }

    private var orders = Channel<Order>(Channel.UNLIMITED)
    private var shell: Shell? = null
    private var job: Job? = null

    fun say(bytes: ByteArray) {
        orders.trySend(Order.Say(bytes))
    }

    fun resize(columns: Int, rows: Int) {
        synchronized(terminal) {
            if (terminal.columns == columns && terminal.rows == rows) return
            terminal.resize(columns, rows)
        }
        orders.trySend(Order.Resize(columns, rows))
    }

    fun connect() {
        hangUp()
        state.value = LinkState.Connecting
        synchronized(terminal) { terminal.tidy() }
        orders = Channel(Channel.UNLIMITED)
        val mine = orders
        job = scope.launch(Dispatchers.IO) {
            var opened: Shell? = null
            try {
                remote = book.find(remote.id) ?: remote
                val (columns, rows) = synchronized(terminal) { terminal.columns to terminal.rows }
                val ask: AskPerson = { title, questions -> Question(title, questions).let { state.value = LinkState.Asking(it); it.await().also { state.value = LinkState.Connecting } } }
                val (shell, software) = Connector.shell(remote, columns, rows, ask)
                opened = shell
                ensureActive()
                this@TerminalSession.shell = shell
                state.value = LinkState.Ready(software)
                book.touch(remote.id)
                // The window may have changed while the connection was being made.
                synchronized(terminal) { terminal.columns to terminal.rows }.let { if (it != columns to rows) mine.trySend(Order.Resize(it.first, it.second)) }
                val writer = launch {
                    for (order in mine) runCatching {
                        when (order) {
                            is Order.Say -> shell.send(order.bytes)
                            is Order.Resize -> shell.resize(order.columns, order.rows)
                        }
                    }
                }
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = shell.input.read(buffer)
                    if (count < 0) break
                    synchronized(terminal) { terminal.write(buffer, 0, count) }
                    onChange?.invoke()
                }
                writer.cancel()
                ensureActive()
                state.value = LinkState.Ended("The server has closed the connection.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ensureActive()
                state.value = if (opened == null) stateOf(error) else LinkState.Ended("The connection was lost: ${error.friendly()}")
            } finally {
                opened?.closeQuietly()
                onChange?.invoke()
            }
        }
    }

    fun close() = hangUp()

    private fun hangUp() {
        job?.cancel()
        (state.value as? LinkState.Asking)?.question?.answer(null)
        val open = shell ?: return
        shell = null
        // Closing says goodbye over the network.
        scope.launch(Dispatchers.IO) { open.closeQuietly() }
    }
}

/** A login on a file server, shared by a page and the transfers it has started. The last one closes it. */
class FileLink(val remote: Remote, val space: FileSpace, private val scope: CoroutineScope) {
    private val users = AtomicInteger(1)
    fun take(): FileLink = apply { users.incrementAndGet() }
    fun release() {
        if (users.decrementAndGet() == 0) scope.launch(Dispatchers.IO) { space.closeQuietly() }
    }
}

enum class TransferState { WAITING, RUNNING, DONE, FAILED, STOPPED }

data class Transfer(
    val id: Int, val name: String, val server: String, val isUpload: Boolean, val state: TransferState = TransferState.WAITING, val done: Long = 0, val total: Long? = null, val error: String = "",
    /** Of a folder, how many files have come over. */
    val files: Int = 0,
    /** Where a finished download can be opened, unless it was a folder. */
    val place: Uri? = null, /** Bytes per second, over the last moments. */ val speed: Double = 0.0,
) {
    val isActive: Boolean get() = state == TransferState.WAITING || state == TransferState.RUNNING
}

/** What of the remote servers goes on in the background: terminals, transfers and this phone's own server. */
class RemoteHub(private val context: Context, val book: RemoteBook, val server: PhoneServer) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val storage = PhoneStorage(context)
    private val numbers = AtomicInteger()

    private val terminals = MutableStateFlow<List<TerminalSession>>(emptyList())
    val sessions: StateFlow<List<TerminalSession>> = terminals
    private val moving = MutableStateFlow<List<Transfer>>(emptyList())
    val transfers: StateFlow<List<Transfer>> = moving
    private val jobs = java.util.concurrent.ConcurrentHashMap<Int, Job>()

    /** More at once would only slow each other down. */
    private val lanes = Semaphore(2)

    init {
        scope.launch {
            combine(terminals, moving, server.state) { _, _, _ -> isBusy }.distinctUntilChanged().collect { isBusy ->
                // The service stops by itself.
                if (isBusy) runCatching { ContextCompat.startForegroundService(context, Intent(context, RemoteService::class.java)) }
            }
        }
    }

    /** Whether there is a reason to keep going while the app is not in front. */
    val isBusy: Boolean get() = terminals.value.isNotEmpty() || moving.value.any { it.isActive } || server.state.value.isOn

    // Terminals

    fun openTerminal(remote: Remote): TerminalSession = TerminalSession(numbers.incrementAndGet(), remote, book, scope).also { session ->
        terminals.update { it + session }
        session.connect()
    }

    fun closeTerminal(session: TerminalSession) {
        session.close()
        terminals.update { it - session }
    }

    fun terminal(id: Int): TerminalSession? = terminals.value.firstOrNull { it.id == id }

    // Files

    /** Connecting cannot be interrupted, so if nobody waits for the outcome any more, it is thrown away. */
    suspend fun openFiles(remote: Remote, ask: AskPerson): FileLink {
        val made = scope.async(Dispatchers.IO) { runCatching { FileLink(remote, Connector.files(remote, ask), scope) } }
        try {
            return made.await().getOrThrow().also { book.touch(remote.id) }
        } catch (cancelled: CancellationException) {
            scope.launch { made.await().getOrNull()?.release() }
            throw cancelled
        }
    }

    private fun change(id: Int, edit: (Transfer) -> Transfer) = moving.update { all -> all.map { if (it.id == id) edit(it) else it } }

    /** Runs [work] with a way to the files of its own, beside whatever else is going on. */
    private fun start(link: FileLink, name: String, isUpload: Boolean, total: Long?, work: suspend (FileSpace, Meter) -> Uri?): Int {
        val id = numbers.incrementAndGet()
        moving.update { listOf(Transfer(id, name, link.remote.title, isUpload, total = total)) + it.filter { old -> old.isActive || old.id > id - 200 } }
        link.take()
        jobs[id] = scope.launch(Dispatchers.IO) {
            var space: FileSpace? = null
            try {
                lanes.withPermit {
                    change(id) { it.copy(state = TransferState.RUNNING) }
                    val own = link.space.another().also { space = it }
                    val meter = Meter(id, coroutineContext[Job]!!)
                    val watcher = launch {
                        try {
                            awaitCancellation()
                        } finally {
                            meter.interrupt()
                        }
                    }
                    val place = work(own, meter)
                    watcher.cancel()
                    meter.show()
                    change(id) { it.copy(state = TransferState.DONE, place = place, speed = 0.0) }
                }
            } catch (cancelled: CancellationException) {
                change(id) { it.copy(state = TransferState.STOPPED, speed = 0.0) }
                throw cancelled
            } catch (error: Exception) {
                val isStopped = coroutineContext[Job]?.isCancelled == true
                change(id) { it.copy(state = if (isStopped) TransferState.STOPPED else TransferState.FAILED, error = if (isStopped) "" else error.friendly(), speed = 0.0) }
            } finally {
                space?.closeQuietly()
                link.release()
                jobs.remove(id)
            }
        }
        return id
    }

    /** Counts what has gone over and shows it now and then. */
    private inner class Meter(private val id: Int, private val job: Job) {
        private var done = 0L
        private var files = 0
        private var shownAt = System.nanoTime()
        private var shownDone = 0L

        /** The stream that is being waited on. Closing it is the only way to interrupt that. */
        @Volatile
        private var open: AutoCloseable? = null

        fun interrupt() {
            open?.closeQuietly()
        }

        fun copy(source: InputStream, target: OutputStream) {
            open = source
            try {
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    job.ensureActive()
                    val count = source.read(buffer)
                    if (count < 0) break
                    target.write(buffer, 0, count)
                    done += count
                    if (System.nanoTime() - shownAt > 300_000_000) show()
                }
            } finally {
                open = null
            }
        }

        fun countFile() {
            files++
        }

        fun show() {
            val now = System.nanoTime()
            val speed = (done - shownDone) / ((now - shownAt) / 1e9).coerceAtLeast(0.001)
            shownAt = now
            shownDone = done
            change(id) { it.copy(done = done, files = files, speed = if (it.speed == 0.0) speed else it.speed * 0.7 + speed * 0.3) }
        }
    }

    fun download(link: FileLink, file: RemoteFile): Int = start(link, file.name, isUpload = false, total = if (file.isFolder) null else file.size) { space, meter -> if (file.isFolder) fetchFolder(space, file, "", 0, meter).let { null } else fetch(space, file, "", meter) }

    private suspend fun fetch(space: FileSpace, file: RemoteFile, folder: String, meter: Meter): Uri {
        val target = storage.create(file.name, folder)
        try {
            target.stream.use { output -> space.read(file.path).use { input -> meter.copy(input, output) } }
        } catch (error: Exception) {
            target.discard()
            throw error
        }
        meter.countFile()
        return target.finish(file.modified)
    }

    private suspend fun fetchFolder(space: FileSpace, folder: RemoteFile, parent: String, depth: Int, meter: Meter) {
        if (depth > 24) throw IOException("The folders are nested too deeply")
        val here = "$parent/${folder.name}".trim('/')
        for (file in space.list(folder.path)) {
            coroutineScope().ensureActive()
            // A link could lead back up, and the same files would come again and again.
            if (file.isFolder && !file.isLink) fetchFolder(space, file, here, depth + 1, meter) else if (!file.isFolder) fetch(space, file, here, meter)
        }
    }

    private suspend fun coroutineScope(): Job = kotlin.coroutines.coroutineContext[Job]!!

    fun upload(link: FileLink, source: Uri, name: String, size: Long?, folder: String, onDone: () -> Unit): Int = start(link, name, isUpload = true, total = size) { space, meter ->
        val path = Paths.join(folder, name)
        var isBegun = false
        try {
            storage.open(source).use { input ->
                space.write(path, size).use { output ->
                    isBegun = true
                    meter.copy(input, output)
                }
            }
        } catch (error: Exception) {
            // Half a file is worse than none.
            if (isBegun) runCatching { space.delete(RemoteFile(name, path, false)) }
            throw error
        }
        withContext(Dispatchers.Main) { onDone() }
        null
    }

    /** Fetches a file to look at, into a corner that Android may clear. */
    fun fetchToOpen(link: FileLink, file: RemoteFile, onDone: (File) -> Unit): Int = start(link, file.name, isUpload = false, total = file.size) { space, meter ->
        val target = storage.temporary(file.name)
        try {
            target.outputStream().use { output -> space.read(file.path).use { input -> meter.copy(input, output) } }
        } catch (error: Exception) {
            target.delete()
            throw error
        }
        withContext(Dispatchers.Main) { onDone(target) }
        storage.shareable(target)
    }

    fun stop(id: Int) {
        jobs[id]?.cancel()
    }

    fun clearFinished() = moving.update { all -> all.filter { it.isActive } }

    fun stopEverything() {
        terminals.value.forEach(::closeTerminal)
        jobs.values.forEach { it.cancel() }
        server.stop()
    }
}
