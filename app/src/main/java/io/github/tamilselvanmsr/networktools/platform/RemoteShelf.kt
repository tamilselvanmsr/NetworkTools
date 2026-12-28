package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import io.github.tamilselvanmsr.networktools.core.control.CountingStream
import io.github.tamilselvanmsr.networktools.core.control.IrCollection
import io.github.tamilselvanmsr.networktools.core.control.IrLibrary
import io.github.tamilselvanmsr.networktools.core.control.IrOnline
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * The infrared codes that the phone has: those that come with the app, and a copy of the collection on the web once somebody has asked for
 * it. The copy lies among the app's own files, where Android does not clear it away, and is only renewed when somebody wants that.
 */
class RemoteShelf(private val context: Context, private val store: Store) {
    /** @param fromWeb how many remotes are from the collection @param checkedAt when the app has last compared it with the web, or 0 */
    class Stock(val library: IrLibrary, val fromWeb: Int, val checkedAt: Long)

    /** What a look at the web has brought. */
    class News(val added: List<IrOnline.Entry>, val changed: Int, val gone: Int)

    private val file = File(context.filesDir, "library/infrared.gz")
    private val lock = Mutex()
    private var own: IrLibrary? = null
    private var copy: IrCollection? = null
    private var stock: Stock? = null

    suspend fun stock(): Stock = lock.withLock { read() }

    private suspend fun read(): Stock = stock ?: withContext(Dispatchers.IO) {
        val built = own ?: runCatching { context.assets.open("remotes.dat").use(IrLibrary::load) }.getOrDefault(IrLibrary.Empty).also { own = it }
        val saved = copy ?: if (file.exists()) runCatching { file.inputStream().use(IrCollection::read) }.getOrNull().also { copy = it } else null
        Stock(if (saved == null) built else built + saved.library, saved?.library?.entries?.size ?: 0, store.text(CHECKED).toLongOrNull() ?: 0)
    }.also { stock = it }

    /**
     * Fetches the collection, or only what is new in it if it is here already.
     *
     * @param onBytes hears how much has come of the whole collection, which has about [SIZE] bytes
     * @return null after the first time, when everything is new
     */
    suspend fun renew(onBytes: (Long) -> Unit): News? = lock.withLock {
        read()
        val before = copy
        withContext(Dispatchers.IO) {
            if (before == null) {
                keep(archive(onBytes))
                return@withContext null
            }
            val (version, index) = get(IrOnline.INDEX, before.version) { connection, stream -> connection.getHeaderField("ETag").orEmpty() to IrOnline.parseIndex(stream.text()) } ?: run {
                keep(before)
                return@withContext News(emptyList(), 0, 0)
            }
            if (index.isEmpty()) throw IOException("The collection does not look the way the app knows it")
            val changes = before.changes(index)
            keep(if (changes.wanted.size > MANY) archive(onBytes) else before.updated(changes, files(changes.wanted), version))
            News(changes.added.mapNotNull(IrOnline::entry), changes.changed.size, changes.gone.size)
        }
    }

    private fun archive(onBytes: (Long) -> Unit): IrCollection = get(IrOnline.ARCHIVE) { _, stream -> IrCollection.unpack(BufferedInputStream(CountingStream(stream, onBytes), 64 * 1024)) }!!

    private suspend fun files(paths: List<String>): List<IrCollection.Item> = coroutineScope {
        val few = Semaphore(6)
        paths.map { path -> async { few.withPermit { get(IrOnline.url(path)) { _, stream -> IrCollection.item(path, stream.bytes()) }!! } } }.awaitAll()
    }

    /** The old copy stays until the new one is complete. */
    private fun keep(fresh: IrCollection) {
        if (fresh !== copy) {
            file.parentFile?.mkdirs()
            val draft = File(file.path + ".new")
            draft.outputStream().use(fresh::write)
            if (!draft.renameTo(file)) throw IOException("The phone did not save the collection")
            // Where earlier versions of the app had a part of it.
            File(context.cacheDir, "remotes-index.txt").delete()
            File(context.cacheDir, "remotes").deleteRecursively()
        }
        store.setText(CHECKED, "${System.currentTimeMillis()}")
        copy = fresh
        stock = null
    }

    /** @param version of what is here already @return null if the web has nothing newer than that */
    private fun <T> get(address: String, version: String = "", read: (HttpURLConnection, InputStream) -> T): T? {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("User-Agent", "NetworkTools")
            if (version.isNotEmpty()) connection.setRequestProperty("If-None-Match", version)
            return when (val code = connection.responseCode) {
                200 -> connection.inputStream.use { read(connection, it) }
                304 -> null
                403, 429 -> throw IOException("GitHub takes no more questions from this address for now. Try again in an hour.")
                else -> throw IOException("The collection could not be read ($code)")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun InputStream.text(): String = bytes().decodeToString()

    private fun InputStream.bytes(): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = read(buffer)
            if (count < 0) return out.toByteArray()
            out.write(buffer, 0, count)
            if (out.size() > MOST) throw IOException("The answer is too long")
        }
    }

    companion object {
        /** How much has to be fetched the first time. */
        const val SIZE = 13_000_000L
        private const val CHECKED = "remotes.checked"
        private const val MOST = 24 * 1024 * 1024

        /** Above this number of files, it is quicker to fetch everything again. */
        private const val MANY = 120
    }
}
