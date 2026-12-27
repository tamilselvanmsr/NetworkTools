package io.github.tamilselvanmsr.networktools.platform

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.Os
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import io.github.tamilselvanmsr.networktools.core.remote.Paths
import io.github.tamilselvanmsr.networktools.core.remote.RemoteFile
import io.github.tamilselvanmsr.networktools.core.remote.SharedFiles
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap

/** Where downloads go and uploads come from. */
class PhoneStorage(private val context: Context) {
    private val resolver = context.contentResolver

    /** A download that nobody sees until it is complete. */
    interface Target {
        val stream: OutputStream
        fun finish(modified: Long?): Uri
        fun discard()
    }

    /** Characters that a phone's storage does not take. */
    private fun clean(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimEnd('.').ifEmpty { "file" }.take(200)

    /**
     * Creates a file, with a number behind the name if there is one already.
     *
     * @param folder below the place, "" for none
     * @param into a folder that somebody has picked, "" for the usual one
     */
    fun create(name: String, folder: String, into: String): Target {
        val parts = folder.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }.map(::clean)
        if (into.isNotEmpty()) return createPicked(clean(name), parts, into)
        val place = (listOf(FOLDER) + parts).joinToString("/")
        return if (Build.VERSION.SDK_INT >= 29) createShared(clean(name), place) else createPlain(clean(name), place)
    }

    @Volatile
    private var lastPicked: Pair<String, PickedFiles>? = null

    private fun createPicked(name: String, parts: List<String>, into: String): Target {
        val files = lastPicked?.takeIf { it.first == into }?.second ?: PickedFiles(context, into.toUri()).also { lastPicked = into to it }
        var place = "/"
        for (part in parts) {
            place = Paths.join(place, part)
            if (files.find(place) == null) files.makeFolder(place)
        }
        // Android adds the number itself.
        val address = files.add(Paths.join(place, name), typeOf(name))
        return object : Target {
            override val stream: OutputStream = resolver.openOutputStream(address, "w") ?: throw IOException("The phone does not let this app store the file")
            override fun finish(modified: Long?): Uri = address
            override fun discard() {
                runCatching { DocumentsContract.deleteDocument(resolver, address) }
            }
        }
    }

    /** What to call the place where downloads go. */
    fun nameOf(into: String): String = if (into.isEmpty()) "Download/$FOLDER" else nameOfFolder(into)

    /** Whether files can still be stored in a folder that was picked before. */
    fun isUsable(into: String): Boolean = into.isEmpty() || resolver.persistedUriPermissions.any { it.isWritePermission && it.uri.toString() == into }

    @RequiresApi(29)
    private fun createShared(name: String, place: String): Target {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, typeOf(name))
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$place")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val address = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("The phone does not let this app store the file")
        return object : Target {
            override val stream: OutputStream = resolver.openOutputStream(address, "w") ?: throw IOException("The phone does not let this app store the file")
            override fun finish(modified: Long?): Uri = address.also { resolver.update(it, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) }
            override fun discard() {
                runCatching { resolver.delete(address, null, null) }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun createPlain(name: String, place: String): Target {
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), place)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Allow access to the storage first, in Android's settings for this app")
        val (stem, extension) = name.substringBeforeLast('.', name) to name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        val file = generateSequence(1) { it + 1 }.map { File(folder, if (it == 1) name else "$stem ($it)$extension") }.first { !it.exists() }
        return object : Target {
            override val stream: OutputStream = file.outputStream()
            override fun finish(modified: Long?): Uri {
                if (modified != null) file.setLastModified(modified)
                android.media.MediaScannerConnection.scanFile(context, arrayOf(file.path), null, null)
                return shareable(file)
            }

            override fun discard() {
                file.delete()
            }
        }
    }

    private val corner by lazy { File(context.cacheDir, "opened") }

    /** A place for a file that is only looked at. Older ones make way. */
    fun temporary(name: String): File {
        val folders = corner.listFiles().orEmpty().sortedByDescending { it.lastModified() }
        folders.drop(9).forEach { it.deleteRecursively() }
        val folder = File(corner, "${System.nanoTime()}")
        if (!folder.mkdirs()) throw IOException("The phone's storage is full")
        return File(folder, clean(name))
    }

    fun shareable(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    fun typeOf(name: String): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    /** Lets another app show a file, and nothing else. */
    fun view(address: Uri, name: String): Intent = Intent(Intent.ACTION_VIEW).setDataAndType(address, typeOf(name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    fun share(address: Uri, name: String): Intent {
        val intent = Intent(Intent.ACTION_SEND).setType(typeOf(name)).putExtra(Intent.EXTRA_STREAM, address).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = android.content.ClipData.newRawUri(name, address)
        return Intent.createChooser(intent, "Share $name").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun open(source: Uri): InputStream = resolver.openInputStream(source) ?: throw IOException("That file cannot be read")

    /** A small file as text. Larger ones are not what somebody has meant to pick. */
    fun readText(source: Uri): String = open(source).use { input ->
        val bytes = ByteArray(MOST_TEXT)
        var length = 0
        while (length < bytes.size) input.read(bytes, length, bytes.size - length).let { if (it < 0) return@use String(bytes, 0, length) else length += it }
        ""
    }

    fun writeText(target: Uri, text: String) = (resolver.openOutputStream(target, "wt") ?: throw IOException("The phone does not let this app store the file")).use { it.write(text.toByteArray()) }

    /** Private keys that were handed to another app do not stay behind. */
    fun forgetKeys() {
        for (folder in corner.listFiles().orEmpty()) if (folder.list().orEmpty().any { it.startsWith("id_") }) folder.deleteRecursively()
    }

    /** Name and size of a file that somebody has picked. */
    fun describe(source: Uri): Pair<String, Long?> {
        val found = runCatching {
            resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) it.getString(0).orEmpty() to (if (it.isNull(1)) null else it.getLong(1).takeIf { size -> size >= 0 }) else null }
        }.getOrNull()
        return clean(found?.first?.ifEmpty { null } ?: source.lastPathSegment.orEmpty().substringAfterLast('/')) to found?.second
    }

    companion object {
        const val FOLDER = "Network Tools"
        private const val MOST_TEXT = 64 * 1024
    }
}

/** Keeps the right to use a picked folder after a restart. */
fun Context.adoptFolder(folder: Uri): String {
    val rights = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    runCatching { contentResolver.takePersistableUriPermission(folder, rights) }.onFailure { runCatching { contentResolver.takePersistableUriPermission(folder, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
    return folder.toString()
}

fun nameOfFolder(folder: String): String = runCatching { DocumentsContract.getTreeDocumentId(folder.toUri()) }.getOrDefault("").let { id -> id.substringAfter(':').ifEmpty { if (id.startsWith("primary")) "The phone's storage" else "Memory card" } }

/** A folder that somebody has picked with Android's own file chooser, for others to use. */
class PickedFiles(context: Context, private val tree: Uri) : SharedFiles {
    private val resolver = context.contentResolver
    private val rootId = DocumentsContract.getTreeDocumentId(tree)

    /** For files on the phone and its memory card, the identifier is the path. Elsewhere every folder has to be looked through. */
    private val isPlain = tree.authority == "com.android.externalstorage.documents"
    private val ids = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun address(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private fun idOf(path: String): String? {
        val clean = Paths.resolve("/", path)
        if (clean == "/") return rootId
        if (isPlain) return if (rootId.endsWith(":")) rootId + clean.drop(1) else rootId + clean
        ids[clean]?.let { return it }
        val parent = idOf(Paths.parent(clean)) ?: return null
        children(parent, Paths.parent(clean))
        return ids[clean]
    }

    private val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)

    private fun android.database.Cursor.file(path: (String) -> String): RemoteFile {
        val name = getString(1).orEmpty()
        val isFolder = getString(2) == Document.MIME_TYPE_DIR
        return RemoteFile(name, path(name), isFolder, if (isFolder || isNull(3)) null else getLong(3), if (isNull(4)) null else getLong(4))
    }

    private fun children(id: String, folder: String): List<RemoteFile> = guarded {
        val found = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null) ?: throw IOException("This folder cannot be read")
        found.use {
            buildList {
                while (it.moveToNext()) {
                    val file = it.file { name -> Paths.join(folder, name) }
                    if (!isPlain) ids[file.path] = it.getString(0)
                    add(file)
                }
            }
        }
    }

    /** Android reports missing and forbidden files in several ways. */
    private fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (error: IllegalArgumentException) {
        throw FileNotFoundException("Not found").apply { initCause(error) }
    } catch (error: SecurityException) {
        throw IOException("Android no longer lets this app use the folder. Pick it again.", error)
    } catch (error: IllegalStateException) {
        throw IOException("The phone does not allow that", error)
    }

    override fun find(path: String): RemoteFile? = try {
        idOf(path)?.let { id -> guarded { resolver.query(address(id), columns, null, null, null)?.use { if (it.moveToFirst()) it.file { Paths.resolve("/", path) } else null } } }
    } catch (_: FileNotFoundException) {
        null
    }

    private fun need(path: String): Uri = address(idOf(path) ?: throw FileNotFoundException("Not found"))
    override fun list(path: String): List<RemoteFile> = children(idOf(path) ?: throw FileNotFoundException("Not found"), Paths.resolve("/", path)).filter { Paths.isName(it.name) }.sortedBy { it.name.lowercase() }

    override fun read(path: String, offset: Long): InputStream = guarded {
        val file = resolver.openFileDescriptor(need(path), "r") ?: throw IOException("That file cannot be read")
        val stream = FileInputStream(file.fileDescriptor)
        if (offset > 0) stream.channel.position(offset)
        object : java.io.FilterInputStream(stream) {
            override fun close() {
                stream.close()
                file.close()
            }
        }
    }

    override fun write(path: String, offset: Long): OutputStream = guarded {
        val target = if (find(path) == null) create(path, "application/octet-stream") else need(path)
        val file = resolver.openFileDescriptor(target, "rw") ?: throw IOException("The phone does not allow that")
        try {
            Os.ftruncate(file.fileDescriptor, offset)
        } catch (error: ErrnoException) {
            file.close()
            throw IOException("The phone does not allow that", error)
        }
        val stream = FileOutputStream(file.fileDescriptor)
        stream.channel.position(offset)
        object : OutputStream() {
            override fun write(value: Int) = stream.write(value)
            override fun write(source: ByteArray, start: Int, length: Int) = stream.write(source, start, length)
            override fun close() {
                stream.close()
                file.close()
            }
        }
    }

    /** @return where the new file is. Its name may have been changed, if there was one already. */
    fun add(path: String, type: String): Uri = guarded { create(path, type) }

    private fun create(path: String, type: String): Uri {
        val made = DocumentsContract.createDocument(resolver, need(Paths.parent(path)), type, Paths.name(path)) ?: throw IOException("The phone does not allow that")
        if (!isPlain) ids[path] = DocumentsContract.getDocumentId(made)
        return made
    }

    override fun makeFolder(path: String) {
        guarded { create(path, Document.MIME_TYPE_DIR) }
    }

    override fun delete(path: String) = guarded {
        if (!DocumentsContract.deleteDocument(resolver, need(path))) throw IOException("The phone does not allow that")
        ids.keys.removeAll { it == path || it.startsWith("$path/") }
        Unit
    }

    override fun rename(from: String, to: String) = guarded {
        var moved = need(from)
        if (Paths.parent(from) != Paths.parent(to)) moved = DocumentsContract.moveDocument(resolver, moved, need(Paths.parent(from)), need(Paths.parent(to))) ?: throw IOException("The phone does not allow that")
        if (Paths.name(from) != Paths.name(to)) DocumentsContract.renameDocument(resolver, moved, Paths.name(to)) ?: throw IOException("The phone does not allow that")
        ids.keys.removeAll { it == from || it.startsWith("$from/") }
        Unit
    }
}
