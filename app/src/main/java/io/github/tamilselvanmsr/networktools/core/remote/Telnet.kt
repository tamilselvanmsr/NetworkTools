package io.github.tamilselvanmsr.networktools.core.remote

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket

/** RFC 854 with the options that a terminal needs: echo, window size and kind of terminal. */
class TelnetClient(remote: Remote, private var columns: Int, private var rows: Int, timeoutMs: Int = 15_000) : Shell {
    private val socket = Socket().apply {
        connect(InetSocketAddress(remote.host, remote.port), timeoutMs)
        tcpNoDelay = true
        keepAlive = true
    }
    private val source = BufferedInputStream(socket.getInputStream())
    private val output = socket.getOutputStream()

    /** Options that this side has switched on. */
    private val mine = mutableSetOf<Int>()
    private val theirs = mutableSetOf<Int>()

    private fun write(vararg bytes: Int) = synchronized(output) {
        output.write(ByteArray(bytes.size) { bytes[it].toByte() })
        output.flush()
    }

    override fun send(bytes: ByteArray) {
        val out = ByteArrayOutputStream(bytes.size + 8)
        for (byte in bytes) {
            out.write(byte.toInt())
            // The byte that starts commands is sent twice, and a bare return needs company.
            if (byte.toInt() and 0xFF == IAC) out.write(IAC) else if (byte == '\r'.code.toByte() && BINARY !in mine) out.write(0)
        }
        synchronized(output) {
            output.write(out.toByteArray())
            output.flush()
        }
    }

    override fun resize(columns: Int, rows: Int) {
        this.columns = columns
        this.rows = rows
        if (SIZE in mine) sendSize()
    }

    private fun sendSize() {
        val body = listOf(columns shr 8, columns and 0xFF, rows shr 8, rows and 0xFF).flatMap { if (it == IAC) listOf(IAC, IAC) else listOf(it) }
        write(IAC, SB, SIZE, *body.toIntArray(), IAC, SE)
    }

    private fun command(code: Int) {
        when (code) {
            WILL, WONT, DO, DONT -> {
                val option = source.read()
                when (code) {
                    WILL -> if (option in setOf(ECHO, QUIET, BINARY)) {
                        if (theirs.add(option)) write(IAC, DO, option)
                    } else {
                        write(IAC, DONT, option)
                    }
                    WONT -> if (theirs.remove(option)) write(IAC, DONT, option)
                    DO -> if (option in setOf(KIND, SIZE, QUIET, BINARY)) {
                        if (mine.add(option)) write(IAC, WILL, option)
                        if (option == SIZE) sendSize()
                    } else {
                        write(IAC, WONT, option)
                    }
                    DONT -> if (mine.remove(option)) write(IAC, WONT, option)
                }
            }
            SB -> {
                val body = ByteArrayOutputStream()
                while (true) {
                    val next = source.read()
                    if (next < 0 || body.size() > 4096) return
                    if (next == IAC) {
                        if (source.read() == SE) break
                        body.write(IAC)
                    } else {
                        body.write(next)
                    }
                }
                val content = body.toByteArray()
                if (content.size >= 2 && content[0].toInt() == KIND && content[1].toInt() == 1) write(IAC, SB, KIND, 0, *"XTERM-256COLOR".map { it.code }.toIntArray(), IAC, SE)
            }
        }
    }

    override val input: InputStream = object : InputStream() {
        private var isAfterReturn = false

        override fun read(): Int = next(waits = true)

        /** Without waiting it returns [NOTHING] when no more has come yet. */
        private fun next(waits: Boolean): Int {
            while (true) {
                if (!waits && source.available() == 0) return NOTHING
                val next = source.read()
                if (next == IAC) {
                    val code = source.read()
                    if (code < 0) return -1
                    if (code == IAC) return IAC
                    command(code)
                    continue
                }
                // A return is followed by a zero when it stands alone.
                val skip = next == 0 && isAfterReturn
                isAfterReturn = next == '\r'.code
                if (!skip) return next
            }
        }

        override fun read(target: ByteArray, start: Int, length: Int): Int {
            if (length == 0) return 0
            val first = read()
            if (first < 0) return -1
            target[start] = first.toByte()
            var count = 1
            while (count < length) {
                val next = next(waits = false)
                if (next < 0) break
                target[start + count++] = next.toByte()
            }
            return count
        }
    }

    override fun close() = socket.close()

    private companion object {
        const val NOTHING = -2
        const val SE = 240
        const val SB = 250
        const val WILL = 251
        const val WONT = 252
        const val DO = 253
        const val DONT = 254
        const val IAC = 255
        const val BINARY = 0
        const val ECHO = 1
        const val QUIET = 3
        const val KIND = 24
        const val SIZE = 31
    }
}
