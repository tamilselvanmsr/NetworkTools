package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.remote.LocalShell
import io.github.tamilselvanmsr.networktools.core.remote.LocalShells
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread

/** See pty.c. */
private object Pty {
    init {
        System.loadLibrary("pty")
    }

    external fun start(command: Array<String>, environment: Array<String>, folder: String, columns: Int, rows: Int): Long
    external fun resize(terminal: Int, columns: Int, rows: Int)
    external fun await(process: Int): Int
}

/** Android's own command line, with the rights of this app. */
class PhoneShells(private val context: Context) : LocalShells {
    private val folder = File(context.filesDir, "home")
    override val home: Path get() = prepared().toPath()

    /** Made on the first visit, with a way to the files that people know. */
    private fun prepared(): File {
        if (!folder.isDirectory) folder.mkdirs()
        val storage = File(folder, "storage")
        try {
            Os.symlink(Environment.getExternalStorageDirectory().path, storage.path)
        } catch (_: ErrnoException) {
            // It is there already.
        }
        val settings = File(folder, SETTINGS)
        if (!settings.exists()) runCatching { settings.writeText(FIRST_SETTINGS) }
        return folder
    }

    private fun environment(): Map<String, String> = System.getenv() + mapOf("HOME" to folder.path, "TMPDIR" to context.cacheDir.path, "TERM" to "xterm-256color", "LANG" to "en_US.UTF-8", "SHELL" to SHELL, "USER" to "phone", "ENV" to File(folder, SETTINGS).path)

    override fun open(command: String?, columns: Int, rows: Int): LocalShell {
        prepared()
        return PhoneShell(if (command == null) arrayOf(SHELL) else arrayOf(SHELL, "-c", command), environment().map { "${it.key}=${it.value}" }.toTypedArray(), folder.path, columns, rows)
    }

    override fun run(command: String): Process = ProcessBuilder(SHELL, "-c", command).directory(prepared()).apply { environment().putAll(this@PhoneShells.environment()) }.start()

    private companion object {
        const val SHELL = "/system/bin/sh"
        const val SETTINGS = ".mkshrc"

        /** Android's usual settings, with a prompt that leaves room for something else on a narrow screen. */
        val FIRST_SETTINGS = """
            # Read by every terminal. Change it as you like, or delete it to get this one back.
            [ -r /system/etc/mkshrc ] && . /system/etc/mkshrc
            place=${'$'}(cd "${'$'}HOME" 2>/dev/null && pwd -P)
            PS1='${'$'}{|
                local e=${'$'}?
                (( e )) && REPLY+="${'$'}e|"
                case ${'$'}PWD in
                    "${'$'}place"*) REPLY+="~${'$'}{PWD#"${'$'}place"}" ;;
                    "${'$'}HOME"*) REPLY+="~${'$'}{PWD#"${'$'}HOME"}" ;;
                    *) REPLY+="${'$'}PWD" ;;
                esac
                return ${'$'}e
            } ${'$'} '
            alias ls='ls --color=auto'
            alias ll='ls -l'
        """.trimIndent() + "\n"
    }
}

private class PhoneShell(command: Array<String>, environment: Array<String>, folder: String, columns: Int, rows: Int) : LocalShell {
    private val process: Int
    private val terminal: ParcelFileDescriptor
    private val end = CompletableFuture<Int>()
    private val output: FileOutputStream

    init {
        val made = Pty.start(command, environment, folder, columns, rows)
        if (made < 0) throw IOException("Android did not start the command line: ${Os.strerror((-made).toInt())}")
        process = (made shr 32).toInt()
        terminal = ParcelFileDescriptor.adoptFd(made.toInt())
        output = FileOutputStream(terminal.fileDescriptor)
        thread(name = "shell-end", isDaemon = true) { end.complete(Pty.await(process)) }
    }

    override val input: InputStream = object : InputStream() {
        private val source = FileInputStream(terminal.fileDescriptor)
        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }

        /** Looks up now and then, since a program left behind can hold the terminal open after the shell has ended. */
        override fun read(target: ByteArray, start: Int, length: Int): Int {
            try {
                while (true) {
                    val isOver = end.isDone
                    val wait = StructPollfd().apply {
                        fd = terminal.fileDescriptor
                        events = OsConstants.POLLIN.toShort()
                    }
                    if (Os.poll(arrayOf(wait), if (isOver) 50 else 500) > 0) return source.read(target, start, length)
                    if (isOver) return -1
                }
            } catch (error: ErrnoException) {
                if (error.errno == OsConstants.EINTR) return read(target, start, length)
                return -1
            } catch (_: IOException) {
                // Reading from a terminal that nobody uses any more is an error, not an end.
                return -1
            } catch (_: IllegalStateException) {
                return -1
            }
        }
    }

    override fun send(bytes: ByteArray) = output.write(bytes)
    override fun resize(columns: Int, rows: Int) {
        if (!end.isDone) runCatching { Pty.resize(terminal.fd, columns, rows) }
    }

    override fun await(): Int = end.get()

    override fun close() {
        // The number may belong to somebody else once the shell has ended.
        if (!end.isDone) {
            for (signal in listOf(OsConstants.SIGHUP, OsConstants.SIGKILL)) runCatching { Os.kill(-process, signal) }
        }
        terminal.closeQuietly()
    }
}
