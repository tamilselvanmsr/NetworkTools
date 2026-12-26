package io.github.tamilselvanmsr.networktools.core.remote

import io.github.tamilselvanmsr.networktools.core.net.Tls
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import javax.net.ssl.SSLSocket

/** Encrypts [socket] and makes sure that it leads to the right machine. @param known a certificate that somebody has agreed to */
internal fun secured(socket: Socket, host: String, port: Int, timeoutMs: Int, known: String): Socket {
    val secure = Tls.wrap(socket, host, port, timeoutMs)
    val info = Tls.describe(secure, host)
    val shown = info.chain.firstOrNull()?.sha256.orEmpty()
    val problem = info.trustProblem ?: return secure
    if (shown.isNotEmpty() && shown == known) return secure
    secure.closeQuietly()
    throw UntrustedServer(host, "certificate", shown, known, problem)
}

/** RFC 959 with the extensions that matter today: 2428 (IPv6), 2640 (UTF-8), 3659 (exact listings, resuming) and 4217 (TLS). */
class FtpClient(private val remote: Remote, private val timeoutMs: Int = 15_000) : FileSpace {
    private var control: Socket
    private var input: InputStream
    private var output: OutputStream
    private var charset = Charsets.UTF_8
    private var features = emptySet<String>()
    private var extendedPassive = true
    private var closed = false

    /** A transfer whose stream has not been closed yet. */
    private var busy = false
    override val home: String
    override val isAlive get() = !closed && !control.isClosed

    init {
        control = Socket().apply {
            connect(InetSocketAddress(remote.host, remote.port), timeoutMs)
            soTimeout = timeoutMs
            keepAlive = true
        }
        input = BufferedInputStream(control.getInputStream())
        output = control.getOutputStream()
        try {
            if (remote.protection == Protection.TLS) encrypt()
            expect(reply(), 220)
            if (remote.protection == Protection.UPGRADE) {
                val answer = command("AUTH TLS")
                if (answer.code != 234) throw IOException("The server offers no TLS: ${answer.text}")
                encrypt()
            }
            logIn()
            if (remote.protection != Protection.NONE) {
                command("PBSZ 0")
                expect(command("PROT P"), 200)
            }
            features = command("FEAT").takeIf { it.code == 211 }?.lines.orEmpty().map { it.trim().uppercase(Locale.ROOT) }.toSet()
            if ("UTF8" in features) command("OPTS UTF8 ON")
            expect(command("TYPE I"), 200)
            home = command("PWD").takeIf { it.code == 257 }?.text?.let { text -> Regex("\"((?:[^\"]|\"\")*)\"").find(text)?.groupValues?.get(1)?.replace("\"\"", "\"") }?.takeIf { it.startsWith("/") } ?: "/"
        } catch (error: Exception) {
            control.closeQuietly()
            throw error
        }
    }

    private class Reply(val code: Int, val lines: List<String>) {
        val text: String get() = lines.joinToString("\n").trim()
        val isGood get() = code in 200..299
    }

    private fun encrypt() {
        control = secured(control, remote.host, remote.port, timeoutMs, remote.trusted)
        input = BufferedInputStream(control.getInputStream())
        output = control.getOutputStream()
    }

    private fun logIn() {
        var answer = command("USER ${remote.user.ifEmpty { "anonymous" }}")
        if (answer.code == 331) answer = command("PASS ${remote.password.ifEmpty { if (remote.user.isEmpty()) "guest@" else "" }}")
        if (!answer.isGood && remote.protection == Protection.NONE && Regex("\\b(TLS|SSL|encrypt\\w*)\\b", RegexOption.IGNORE_CASE).containsMatchIn(answer.text)) throw IOException("This server only lets people in over TLS. Change its encryption to \"${Protection.UPGRADE.label}\".")
        if (answer.code == 332) throw LoginRefused("The server asks for an account besides name and password, which this app cannot give")
        if (answer.code == 530) throw LoginRefused(answer.text.ifEmpty { "The server refused the name or the password" })
        expect(answer, 230, 202)
    }

    private fun line(): String {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val next = input.read()
            if (next < 0) throw IOException("The server closed the connection")
            if (next == '\n'.code) break
            if (bytes.size() > 100_000) throw IOException("This is not an FTP server")
            bytes.write(next)
        }
        return decode(bytes.toByteArray()).trimEnd('\r')
    }

    /** Old servers use the Windows character set without saying so. */
    private fun decode(bytes: ByteArray): String {
        if (charset == Charsets.UTF_8) runCatching { return Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString() }.onFailure { charset = Charsets.ISO_8859_1 }
        return String(bytes, charset)
    }

    private fun reply(): Reply {
        val first = line()
        val code = first.take(3).toIntOrNull() ?: throw IOException("This is not an FTP server")
        val lines = mutableListOf(first.drop(4))
        if (first.getOrNull(3) == '-') while (true) {
            val next = line()
            if (next.startsWith("$code ")) {
                lines += next.drop(4)
                break
            }
            lines += next.removePrefix("$code-")
        }
        if (code == 421) {
            close()
            throw IOException("The server ended the session: ${lines.joinToString(" ")}")
        }
        return Reply(code, lines)
    }

    private fun send(text: String) {
        output.write("$text\r\n".toByteArray(charset))
        output.flush()
    }

    private fun command(text: String): Reply {
        check(!busy) { "A transfer is still running" }
        if (!isAlive) throw IOException("The connection has ended")
        // A line break in a file name would be a second command.
        if (text.any { it == '\r' || it == '\n' || it == '\u0000' }) throw IOException("FTP cannot handle names with line breaks")
        try {
            send(text)
            return reply()
        } catch (error: IOException) {
            // Without an answer nobody knows where the conversation stands, so it has to begin anew.
            closed = true
            control.closeQuietly()
            throw error
        }
    }

    private fun expect(reply: Reply, vararg codes: Int): Reply = if (reply.code in codes || codes.isEmpty() && reply.isGood) reply else throw IOException(reply.text.ifEmpty { "The server answered ${reply.code}" })

    /** Opens the second connection, which carries the data. */
    private fun data(): Socket {
        if (extendedPassive) {
            val answer = command("EPSV")
            val port = if (answer.code == 229) Regex("""\((.)\1\1(\d+)\1\)""").find(answer.text)?.groupValues?.get(2)?.toIntOrNull() else null
            if (port != null) return connect(port)
            extendedPassive = false
        }
        val numbers = Regex("""(\d+),(\d+),(\d+),(\d+),(\d+),(\d+)""").find(expect(command("PASV"), 227).text)?.groupValues?.drop(1)?.map { it.toInt() } ?: throw IOException("The server gave no address for the data")
        // The address in the answer is ignored: behind a router it is wrong, and it must not send the phone to another machine.
        return connect(numbers[4] * 256 + numbers[5])
    }

    private fun connect(port: Int): Socket = Socket().apply {
        try {
            connect(InetSocketAddress(control.inetAddress, port), timeoutMs)
            soTimeout = timeoutMs * 2
        } catch (error: IOException) {
            closeQuietly()
            throw IOException("The server's data port $port cannot be reached", error)
        }
    }

    /**
     * Shows the port of the first connection instead of its own. Servers want both connections to share one TLS session, and Java looks sessions up by address and port.
     */
    private inner class Twin(private val real: Socket) : Socket() {
        override fun getPort() = remote.port
        override fun getInetAddress(): InetAddress = real.inetAddress
        override fun getInputStream(): InputStream = real.getInputStream()
        override fun getOutputStream(): OutputStream = real.getOutputStream()
        override fun isConnected() = real.isConnected
        override fun isClosed() = real.isClosed
        override fun isBound() = real.isBound
        override fun isInputShutdown() = real.isInputShutdown
        override fun isOutputShutdown() = real.isOutputShutdown
        override fun getLocalAddress(): InetAddress = real.localAddress
        override fun getLocalPort() = real.localPort
        override fun getRemoteSocketAddress(): java.net.SocketAddress = InetSocketAddress(real.inetAddress, remote.port)
        override fun setSoTimeout(timeout: Int) = real.setSoTimeout(timeout)
        override fun getSoTimeout() = real.soTimeout
        override fun setTcpNoDelay(on: Boolean) = real.setTcpNoDelay(on)
        override fun shutdownOutput() = real.shutdownOutput()
        override fun shutdownInput() = real.shutdownInput()
        override fun close() = real.close()
    }

    /** Sends a command that moves data and returns the connection for it. */
    private fun transfer(command: String, offset: Long = 0): Socket {
        val socket = data()
        try {
            if (offset > 0 && command("REST $offset").code != 350) throw IOException("The server cannot continue a file in the middle")
            val answer = command(command)
            if (answer.code != 125 && answer.code != 150) throw IOException(answer.text.ifEmpty { "The server answered ${answer.code}" })
            busy = true
            if (remote.protection == Protection.NONE) return socket
            val secure = Tls.wrap(Twin(socket), remote.host, remote.port, timeoutMs * 2)
            // The certificate has been checked on the first connection. Here it has to be the same one.
            if (secure.session.peerCertificates.first() != (control as SSLSocket).session.peerCertificates.first()) throw IOException("Another machine answered in place of the server")
            return secure
        } catch (error: Exception) {
            socket.closeQuietly()
            if (busy) close()
            throw error
        }
    }

    /** Reads the server's word on a transfer. */
    private fun finish(isComplete: Boolean) {
        busy = false
        try {
            val answer = reply()
            if (isComplete && !answer.isGood) throw IOException(answer.text)
        } catch (error: IOException) {
            if (!isComplete) close() else throw error
        }
    }

    override fun list(path: String): List<RemoteFile> {
        expect(command("CWD $path"), 250, 200)
        val isExact = features.any { it.startsWith("MLST") || it == "MLSD" }
        val text = ByteArrayOutputStream()
        val socket = transfer(if (isExact) "MLSD" else "LIST")
        try {
            socket.getInputStream().copyTo(text)
        } catch (error: IOException) {
            // Some servers forget the proper end of a TLS connection. What follows tells whether all is well.
            if (error !is javax.net.ssl.SSLException) throw error.also { close() }
        } finally {
            socket.closeQuietly()
        }
        finish(true)
        return FtpListing.parse(decode(text.toByteArray()), path, isExact)
    }

    override fun read(path: String, offset: Long): InputStream {
        val socket = transfer("RETR $path", offset)
        val source = socket.getInputStream()
        return object : InputStream() {
            private var isAtEnd = false
            private var done = false
            override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }
            override fun read(target: ByteArray, start: Int, length: Int): Int {
                val count = try {
                    source.read(target, start, length)
                } catch (error: javax.net.ssl.SSLException) {
                    // Here too, a missing end is for the server's reply to judge.
                    if (error.message.orEmpty().contains("close", true) || error.message.orEmpty().contains("EOF", true)) -1 else throw error
                }
                if (count < 0) isAtEnd = true
                return count
            }

            override fun close() {
                if (done) return
                done = true
                socket.closeQuietly()
                finish(isAtEnd)
            }
        }
    }

    override fun write(path: String, size: Long?): OutputStream {
        val socket = transfer("STOR $path")
        val target = socket.getOutputStream()
        return object : OutputStream() {
            private var done = false
            private var failed = false
            override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)
            override fun write(source: ByteArray, start: Int, length: Int) = try {
                target.write(source, start, length)
            } catch (error: IOException) {
                failed = true
                // The reason, such as a full disk, comes over the first connection.
                throw runCatching { reply() }.getOrNull()?.takeIf { !it.isGood }?.let { IOException(it.text) } ?: error
            }

            override fun flush() = target.flush()
            override fun close() {
                if (done) return
                done = true
                if (failed) {
                    socket.closeQuietly()
                    busy = false
                    this@FtpClient.close()
                    return
                }
                socket.close()
                finish(true)
            }
        }
    }

    override fun makeFolder(path: String) {
        expect(command("MKD $path"), 257, 250, 200)
    }

    override fun delete(file: RemoteFile) {
        expect(command("${if (file.isFolder && !file.isLink) "RMD" else "DELE"} ${file.path}"), 250, 200)
    }

    override fun rename(from: String, to: String) {
        expect(command("RNFR $from"), 350)
        expect(command("RNTO $to"), 250, 200)
    }

    override fun another(): FileSpace = FtpClient(remote, timeoutMs)

    override fun close() {
        if (closed) return
        closed = true
        if (!busy) runCatching { send("QUIT") }
        control.closeQuietly()
    }
}

object FtpListing {
    private val unix = Regex("""^([-dlbcps])([-rwxsStTlL]{9})[+@.]?\s+\d+\s+(.*?)\s+(\d+)\s+([A-Za-z]{3})\s+(\d{1,2})\s+(\d{4}|\d{1,2}:\d{2})\s(.+)$""")
    private val windows = Regex("""^(\d{2})-(\d{2})-(\d{2,4})\s+(\d{2}):(\d{2})\s*([AaPp][Mm])?\s+(<DIR>|<JUNCTION>|[\d,.]+)\s+(.+)$""")
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    fun parse(text: String, folder: String, isExact: Boolean, now: Long = System.currentTimeMillis()): List<RemoteFile> =
        text.split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() }.mapNotNull { if (isExact) exact(it, folder) else loose(it, folder, now) }.filter { Paths.isName(it.name) }

    /** RFC 3659: "type=file;size=17;modify=20260102030405; name". */
    private fun exact(line: String, folder: String): RemoteFile? {
        val name = line.substringAfter(' ', "")
        val facts = line.substringBefore(' ').split(';').filter { it.contains('=') }.associate { it.substringBefore('=').lowercase(Locale.ROOT) to it.substringAfter('=') }
        val type = facts["type"]?.lowercase(Locale.ROOT).orEmpty()
        if (type == "cdir" || type == "pdir" || name.isEmpty()) return null
        val isFolder = type == "dir" || type.startsWith("os.unix=slink") && facts["size"] == null
        return RemoteFile(name, Paths.join(folder, name), isFolder, if (isFolder) null else facts["size"]?.toLongOrNull(), facts["modify"]?.let(::moment), facts["unix.mode"].orEmpty(), type.startsWith("os.unix=slink"))
    }

    /** "20260102030405", in universal time. */
    fun moment(text: String): Long? = runCatching {
        fun part(from: Int, to: Int) = text.substring(from, to).toInt()
        LocalDateTime.of(part(0, 4), part(4, 6), part(6, 8), part(8, 10), part(10, 12), part(12, 14)).toInstant(ZoneOffset.UTC).toEpochMilli()
    }.getOrNull()

    /** The output of `ls -l` or of `dir`, meant for people. */
    private fun loose(line: String, folder: String, now: Long): RemoteFile? {
        unix.find(line)?.let { match ->
            val (type, rights, owner, size, month, day, yearOrTime, rest) = match.destructured
            val name = if (type == "l") rest.substringBefore(" -> ") else rest
            val number = months.indexOf(month.lowercase(Locale.ROOT)) + 1
            val today = java.time.Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDateTime()
            val time = if (number == 0) null else runCatching {
                if (yearOrTime.contains(':')) {
                    val (hour, minute) = yearOrTime.split(':').map { it.toInt() }
                    // Without a year it is the last time that this day has passed. One day of leeway for other time zones.
                    LocalDateTime.of(today.year, number, day.toInt(), hour, minute).let { if (it.isAfter(today.plusDays(1))) it.minusYears(1) else it }
                } else {
                    LocalDateTime.of(yearOrTime.toInt(), number, day.toInt(), 0, 0)
                }.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()
            // A link may lead to a file as well, but a folder that does not open is the smaller harm.
            val isFolder = type == "d" || type == "l"
            return RemoteFile(name, Paths.join(folder, name), isFolder, if (isFolder) null else size.toLongOrNull(), time, "$type$rights  ${owner.replace(Regex("\\s+"), " ")}", type == "l")
        }
        windows.find(line)?.let { match ->
            val (month, day, year, hour, minute, half, size, name) = match.destructured
            val time = runCatching {
                val clock = if (half.isEmpty()) hour.toInt() else hour.toInt() % 12 + if (half.equals("pm", true)) 12 else 0
                LocalDateTime.of(year.toInt().let { if (it < 70) it + 2000 else if (it < 100) it + 1900 else it }, month.toInt(), day.toInt(), clock, minute.toInt()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()
            val isFolder = size.startsWith("<")
            return RemoteFile(name, Paths.join(folder, name), isFolder, if (isFolder) null else size.filter { it.isDigit() }.toLongOrNull(), time)
        }
        return null
    }
}
