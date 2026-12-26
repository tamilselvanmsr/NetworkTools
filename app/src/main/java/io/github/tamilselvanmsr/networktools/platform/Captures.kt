package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import io.github.tamilselvanmsr.networktools.core.capture.CaptureFormat
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The capture files in the app's own storage. They leave it only when somebody shares or saves them. */
class Captures(private val context: Context) {
    private val folder by lazy { File(context.filesDir, "captures") }

    fun list(): List<File> = folder.listFiles { file -> file.extension.lowercase() in extensions }.orEmpty().sortedByDescending { it.lastModified() }

    fun find(name: String): File? = File(folder, name).takeIf { it.parentFile == folder && it.isFile }

    /** A new file named after the time, with a number behind it if there is one already. */
    fun create(format: CaptureFormat, now: Long = System.currentTimeMillis()): File = free(SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date(now)), format.extension)

    private fun free(name: String, extension: String): File {
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("The folder for captures could not be created.")
        return generateSequence(1) { it + 1 }.map { File(folder, if (it == 1) "$name.$extension" else "$name ($it).$extension") }.first { !it.exists() }
    }

    fun delete(file: File) {
        file.delete()
    }

    /** Hands a file to another app, which may read this one file and nothing else. */
    fun share(file: File): Intent {
        val address = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND).setType(TYPE).putExtra(Intent.EXTRA_STREAM, address).putExtra(Intent.EXTRA_SUBJECT, file.name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = android.content.ClipData.newRawUri(file.name, address)
        return Intent.createChooser(intent, "Share ${file.name}")
    }

    /** Copies a file to a place that somebody has picked. */
    fun save(file: File, target: Uri) {
        val output = context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("That place cannot be written to.")
        output.use { stream -> file.inputStream().use { it.copyTo(stream, 256 * 1024) } }
    }

    /** Copies a capture of another program into the app. */
    fun bring(source: Uri): File {
        val given = runCatching { context.contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull().orEmpty()
        val plain = File(given.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")).name
        val extension = plain.substringAfterLast('.', "").lowercase().takeIf { it in extensions } ?: "pcap"
        val file = free(plain.substringBeforeLast('.').ifBlank { "Imported" }.take(80), extension)
        try {
            val input = context.contentResolver.openInputStream(source) ?: throw IOException("That file cannot be read.")
            input.use { stream -> file.outputStream().use { stream.copyTo(it, 256 * 1024) } }
        } catch (error: Exception) {
            file.delete()
            throw error
        }
        return file
    }

    companion object {
        const val TYPE = "application/vnd.tcpdump.pcap"
        private val extensions = setOf("pcap", "pcapng", "cap")
    }
}
