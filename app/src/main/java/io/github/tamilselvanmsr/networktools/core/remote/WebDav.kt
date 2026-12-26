package io.github.tamilselvanmsr.networktools.core.remote

import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** RFC 4918. Every request has a connection of its own, so that several can run side by side. */
class WebDavClient(private val remote: Remote, private val timeoutMs: Int = 20_000) : FileSpace {
    private val isSecure = remote.protection != Protection.NONE

    /** What the server asked for at the last login, so that the next request brings it along. */
    @Volatile
    private var challenge: Challenge? = null
    private var counter = 0

    @Volatile
    private var closed = false

    /** The folder on the server that this app shows as "/". */
    private val base = Paths.resolve("/", remote.path).trimEnd('/')
    override val home = "/"
    override val isAlive get() = !closed

    init {
        list("/")
    }

    private class Challenge(val isDigest: Boolean, val values: Map<String, String>)
    /** @param target where the answer came from in the end */
    private class Answer(val target: String, val status: Int, val reason: String, val headers: List<Pair<String, String>>, val body: InputStream) : AutoCloseable {
        fun header(name: String): String? = headers.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second
        val isGood get() = status in 200..299
        override fun close() = body.close()
    }

    /** What to send, and how much of it, or null for "as much as comes". */
    private class Content(val size: Long?, val type: String, val send: (OutputStream) -> Unit)

    private fun address(path: String, isFolder: Boolean = false): String = ("$base/$path").split('/').filter { it.isNotEmpty() }.joinToString("/", "/") { encodePercent(it) }.let { if (isFolder && !it.endsWith("/")) "$it/" else it }

    private val hostName = (if (remote.host.contains(':')) "[${remote.host}]" else remote.host) + if (remote.port == (if (isSecure) 443 else 80)) "" else ":${remote.port}"

    private fun open(): Socket {
        if (closed) throw IOException("The connection has ended")
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(remote.host, remote.port), timeoutMs)
            socket.soTimeout = timeoutMs
            return if (isSecure) secured(socket, remote.host, remote.port, timeoutMs, remote.trusted) else socket
        } catch (error: Exception) {
            socket.closeQuietly()
            throw error
        }
    }

    private fun ask(method: String, target: String, headers: Map<String, String> = emptyMap(), content: Content? = null, hops: Int = 0): Answer {
        repeat(2) { round ->
            val answer = send(method, target, headers, content)
            if (answer.status == 401) {
                val offers = answer.headers.filter { it.first.equals("WWW-Authenticate", ignoreCase = true) }.map { it.second }
                answer.closeQuietly()
                val next = challengeIn(offers)
                val isStale = next?.values?.get("stale").equals("true", ignoreCase = true)
                if (remote.user.isEmpty()) throw LoginRefused("The server asks for a name and a password")
                if (next == null) throw LoginRefused("The server wants a kind of login that this app does not know: ${offers.joinToString { it.substringBefore(' ') }}")
                val wasSent = challenge != null && !isStale
                challenge = next
                if (wasSent && round > 0 || round == 1) throw LoginRefused("The server refused the name or the password")
                return@repeat
            }
            if (answer.status in setOf(301, 302, 307, 308)) {
                val place = answer.header("Location").orEmpty()
                answer.closeQuietly()
                val here = "${if (isSecure) "https" else "http"}://$hostName"
                val path = if (place.startsWith("/")) place else if (place.startsWith("$here/", ignoreCase = true)) place.drop(here.length) else throw IOException("The server points to another address: $place")
                if (hops >= 3) throw IOException("The server keeps pointing elsewhere")
                return ask(method, path, headers, content, hops + 1)
            }
            return answer
        }
        throw LoginRefused("The server refused the name or the password")
    }

    private fun send(method: String, target: String, headers: Map<String, String>, content: Content?): Answer {
        val socket = open()
        try {
            val output = socket.getOutputStream().buffered()
            val input = BufferedInputStream(socket.getInputStream())
            val waits = content != null && content.size.let { it == null || it > 4096 }
            output.write(buildString {
                append("$method $target HTTP/1.1\r\nHost: $hostName\r\nUser-Agent: NetworkTools\r\nAccept: */*\r\nConnection: close\r\n")
                headers.forEach { (name, value) -> append("$name: $value\r\n") }
                challenge?.let { append("Authorization: ${authorization(it, method, target)}\r\n") }
                if (content != null) append("Content-Type: ${content.type}\r\n").append(content.size?.let { "Content-Length: $it\r\n" } ?: "Transfer-Encoding: chunked\r\n")
                if (waits) append("Expect: 100-continue\r\n")
                append("\r\n")
            }.toByteArray(Charsets.ISO_8859_1))
            output.flush()
            if (content != null) {
                // Asks before sending a large file. Servers that do not know the question stay silent, and get it after a moment.
                if (waits) {
                    socket.soTimeout = 2000
                    input.mark(1)
                    val spoke = try {
                        input.read() >= 0
                    } catch (_: SocketTimeoutException) {
                        false
                    }
                    socket.soTimeout = timeoutMs
                    if (spoke) {
                        input.reset()
                        val first = head(input)
                        if (first.first != 100) return answer(first, input, socket, method, target)
                    }
                }
                if (content.size != null) {
                    content.send(output)
                } else {
                    val chunks = Chunks(output)
                    content.send(chunks)
                    chunks.end()
                }
                output.flush()
                // Storing a large file can take a while.
                socket.soTimeout = timeoutMs * 3
            }
            var head = head(input)
            while (head.first in 100..199) head = head(input)
            return answer(head, input, socket, method, target)
        } catch (error: Exception) {
            socket.closeQuietly()
            throw error
        }
    }

    private fun answer(head: Triple<Int, String, List<Pair<String, String>>>, input: InputStream, socket: Socket, method: String, target: String): Answer {
        fun header(name: String) = head.third.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second
        val length = header("Content-Length")?.trim()?.toLongOrNull()
        val body: InputStream = when {
            method == "HEAD" || head.first == 204 || head.first == 304 -> ByteArrayInputStream(ByteArray(0))
            header("Transfer-Encoding").orEmpty().contains("chunked", ignoreCase = true) -> Unchunked(input)
            length != null -> Limited(input, length)
            else -> input
        }
        return Answer(target, head.first, head.second, head.third, object : InputStream() {
            override fun read() = body.read()
            override fun read(target: ByteArray, start: Int, count: Int) = body.read(target, start, count)
            override fun close() = socket.close()
        })
    }

    private fun head(input: InputStream): Triple<Int, String, List<Pair<String, String>>> {
        val status = input.textLine() ?: throw IOException("The server closed the connection without an answer")
        if (!status.startsWith("HTTP/")) throw IOException("This is not a web server")
        val headers = mutableListOf<Pair<String, String>>()
        while (true) {
            val line = input.textLine()?.takeIf { it.isNotEmpty() } ?: break
            if (headers.size > 200) throw IOException("The server's answer makes no sense")
            if (line.contains(':')) headers += line.substringBefore(':').trim() to line.substringAfter(':').trim()
        }
        return Triple(status.split(' ').getOrNull(1)?.toIntOrNull() ?: 0, status.split(' ', limit = 3).getOrNull(2).orEmpty(), headers)
    }

    private fun challengeIn(offers: List<String>): Challenge? {
        // Several offers may share one line: Digest realm="a", Basic realm="b"
        val all = offers.flatMap { it.split(Regex(""",\s*(?=(?:Basic|Digest|Bearer|NTLM|Negotiate)\b)""", RegexOption.IGNORE_CASE)) }
        val digests = all.filter { it.startsWith("Digest", ignoreCase = true) }.map { offer -> Challenge(true, Regex("""(\w+)\s*=\s*(?:"((?:[^"\\]|\\.)*)"|([^\s,]+))""").findAll(offer).associate { it.groupValues[1].lowercase(Locale.ROOT) to it.groupValues[2].ifEmpty { it.groupValues[3] } }) }
        fun strength(challenge: Challenge) = listOf("SHA-256-SESS", "SHA-256", "MD5-SESS", "MD5").indexOf(challenge.values["algorithm"]?.uppercase(Locale.ROOT) ?: "MD5")
        return digests.filter { strength(it) >= 0 }.minByOrNull(::strength) ?: if (all.any { it.startsWith("Basic", ignoreCase = true) }) Challenge(false, emptyMap()) else null
    }

    private fun authorization(challenge: Challenge, method: String, target: String): String {
        if (!challenge.isDigest) return "Basic " + Base64.getEncoder().encodeToString("${remote.user}:${remote.password}".toByteArray())
        val count = "%08x".format(synchronized(this) { ++counter })
        val own = ByteArray(8).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        return digest(challenge.values, remote.user, remote.password, method, target, count, own)
    }

    private fun fail(answer: Answer): Nothing {
        val text = when (answer.status) {
            403 -> "The server does not allow that"
            404, 410 -> "There is nothing at this address"
            405, 501 -> "The server does not support that. Is WebDAV switched on, and is the path right?"
            409 -> "The folder for it does not exist"
            412 -> "There is something with this name already"
            413 -> "The file is too large for the server"
            423 -> "Somebody else has locked the file"
            507 -> "The server is full"
            else -> "The server answered ${answer.status} ${answer.reason}".trim()
        }
        answer.closeQuietly()
        throw IOException(text)
    }

    private fun done(answer: Answer) {
        if (!answer.isGood) fail(answer)
        // Some of it may have failed all the same.
        val problem = if (answer.status == 207) Regex("""HTTP/1\.\d\s+([45]\d\d[^<]*)""").find(answer.use { it.body.readBytes().toString(Charsets.UTF_8) })?.groupValues?.get(1) else null
        answer.closeQuietly()
        if (problem != null) throw IOException("The server answered $problem")
    }

    override fun list(path: String): List<RemoteFile> {
        val target = address(path, isFolder = true)
        val body = """<?xml version="1.0" encoding="utf-8"?><D:propfind xmlns:D="DAV:"><D:prop><D:resourcetype/><D:getcontentlength/><D:getlastmodified/></D:prop></D:propfind>""".toByteArray()
        val answer = ask("PROPFIND", target, mapOf("Depth" to "1"), Content(body.size.toLong(), "application/xml; charset=utf-8") { it.write(body) })
        if (answer.status != 207) {
            if (answer.isGood) {
                answer.closeQuietly()
                throw IOException("This web server offers no WebDAV at this address")
            }
            fail(answer)
        }
        return WebDavListing.parse(answer.use { it.body.readBytes() }, answer.target, path)
    }

    override fun read(path: String, offset: Long): InputStream {
        val answer = ask("GET", address(path), if (offset > 0) mapOf("Range" to "bytes=$offset-") else emptyMap())
        if (!answer.isGood) fail(answer)
        // A server may send all of it nevertheless.
        if (offset > 0 && answer.status == 200) {
            var left = offset
            val buffer = ByteArray(64 * 1024)
            while (left > 0) {
                val count = answer.body.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (count < 0) break
                left -= count
            }
        }
        return answer.body
    }

    /** The request runs in a thread of its own, since it wants to pull what callers want to push. */
    override fun write(path: String, size: Long?): OutputStream {
        val pipe = java.io.PipedOutputStream()
        val source = java.io.PipedInputStream(pipe, 256 * 1024)
        var failure: Exception? = null
        val worker = kotlin.concurrent.thread(name = "webdav-put", isDaemon = true) {
            try {
                done(ask("PUT", address(path), content = Content(size, "application/octet-stream") { source.copyTo(it, 64 * 1024) }))
            } catch (error: Exception) {
                failure = error
            } finally {
                source.closeQuietly()
            }
        }
        return object : OutputStream() {
            private var isClosed = false
            private var written = 0L
            override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)
            override fun write(bytes: ByteArray, start: Int, length: Int) = try {
                pipe.write(bytes, start, length)
                written += length
            } catch (error: IOException) {
                worker.join(2000)
                throw failure ?: error
            }

            override fun close() {
                if (isClosed) return
                isClosed = true
                pipe.closeQuietly()
                worker.join()
                failure?.let { throw it }
                if (size != null && written != size) throw IOException("The file changed while it was being sent")
            }
        }
    }

    override fun makeFolder(path: String) = done(ask("MKCOL", address(path, isFolder = true)))
    override fun delete(file: RemoteFile) = done(ask("DELETE", address(file.path, file.isFolder)))
    override fun rename(from: String, to: String) = done(ask("MOVE", address(from), mapOf("Destination" to "${if (isSecure) "https" else "http"}://$hostName${address(to)}", "Overwrite" to "F")))
    override fun another(): FileSpace = this.let { original ->
        object : FileSpace by original {
            override fun close() = Unit
        }
    }

    override fun close() {
        closed = true
    }

    private class Limited(private val source: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }
        override fun read(target: ByteArray, start: Int, length: Int): Int {
            if (left <= 0) return -1
            val count = source.read(target, start, minOf(length.toLong(), left).toInt())
            if (count < 0) throw IOException("The connection broke off")
            left -= count
            return count
        }
    }

    private class Unchunked(private val source: InputStream) : InputStream() {
        private var left = 0L
        private var isFirst = true
        private var isAtEnd = false
        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }
        override fun read(target: ByteArray, start: Int, length: Int): Int {
            if (isAtEnd) return -1
            if (left == 0L) {
                if (!isFirst) source.textLine()
                isFirst = false
                left = source.textLine()?.substringBefore(';')?.trim()?.toLongOrNull(16) ?: throw IOException("The connection broke off")
                if (left == 0L) {
                    isAtEnd = true
                    return -1
                }
            }
            val count = source.read(target, start, minOf(length.toLong(), left).toInt())
            if (count < 0) throw IOException("The connection broke off")
            left -= count
            return count
        }
    }

    private class Chunks(private val target: OutputStream) : OutputStream() {
        override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)
        override fun write(source: ByteArray, start: Int, length: Int) {
            if (length == 0) return
            target.write("${length.toString(16)}\r\n".toByteArray())
            target.write(source, start, length)
            target.write("\r\n".toByteArray())
        }

        fun end() = target.write("0\r\n\r\n".toByteArray())
    }

    companion object {
        private fun InputStream.textLine(): String? {
            val bytes = ByteArrayOutputStream()
            while (true) {
                val next = read()
                if (next < 0) return if (bytes.size() == 0) null else String(bytes.toByteArray(), Charsets.ISO_8859_1)
                if (next == '\n'.code) return String(bytes.toByteArray(), Charsets.ISO_8859_1).trimEnd('\r')
                if (bytes.size() > 64 * 1024) throw IOException("The server's answer makes no sense")
                bytes.write(next)
            }
        }

        /** RFC 7616. */
        internal fun digest(values: Map<String, String>, user: String, password: String, method: String, target: String, count: String, own: String): String {
            val algorithm = values["algorithm"] ?: "MD5"
            fun hash(text: String) = MessageDigest.getInstance(if (algorithm.startsWith("SHA-256", ignoreCase = true)) "SHA-256" else "MD5").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
            val realm = values["realm"].orEmpty()
            val nonce = values["nonce"].orEmpty()
            val quality = values["qop"]?.split(',')?.map { it.trim() }?.firstOrNull { it.equals("auth", ignoreCase = true) }
            var secret = hash("$user:$realm:$password")
            if (algorithm.endsWith("-sess", ignoreCase = true)) secret = hash("$secret:$nonce:$own")
            val request = hash("$method:$target")
            val answer = if (quality == null) hash("$secret:$nonce:$request") else hash("$secret:$nonce:$count:$own:$quality:$request")
            fun quoted(text: String) = "\"${text.replace("\\", "\\\\").replace("\"", "\\\"")}\""
            return buildString {
                append("Digest username=${quoted(user)}, realm=${quoted(realm)}, nonce=${quoted(nonce)}, uri=${quoted(target)}, algorithm=$algorithm, response=\"$answer\"")
                values["opaque"]?.let { append(", opaque=${quoted(it)}") }
                if (quality != null) append(", qop=$quality, nc=$count, cnonce=\"$own\"")
            }
        }
    }
}

object WebDavListing {
    private const val DAV = "DAV:"

    /**
     * @param target the address that was asked, which the answer contains as well
     * @param folder what the app calls it
     */
    fun parse(bytes: ByteArray, target: String, folder: String): List<RemoteFile> {
        // A document type can pull in files or blow up in memory, and no server needs one here.
        if (String(bytes, Charsets.ISO_8859_1).contains("<!DOCTYPE", ignoreCase = true)) throw IOException("The server's answer makes no sense")
        val document = try {
            DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().apply { setErrorHandler(null) }.parse(ByteArrayInputStream(bytes))
        } catch (error: org.xml.sax.SAXException) {
            throw IOException("The server's answer makes no sense", error)
        }
        val own = decodePercent(target).trimEnd('/')
        val responses = document.getElementsByTagNameNS(DAV, "response")
        return (0 until responses.length).mapNotNull { index ->
            val response = responses.item(index) as Element
            val address = response.first("href")?.textContent?.trim().orEmpty()
            val path = decodePercent(address.replace(Regex("^[A-Za-z][A-Za-z0-9+.-]*://[^/]*"), "")).trimEnd('/')
            val name = path.substringAfterLast('/')
            if (path == own || !Paths.isName(name)) return@mapNotNull null
            val type = response.first("resourcetype")
            val isFolder = type != null && type.first("collection") != null
            RemoteFile(name, Paths.join(folder, name), isFolder, if (isFolder) null else response.first("getcontentlength")?.textContent?.trim()?.toLongOrNull(), response.first("getlastmodified")?.textContent?.trim()?.let(::moment))
        }
    }

    private fun Element.first(name: String): Element? = getElementsByTagNameNS(DAV, name).let { if (it.length == 0) null else it.item(0) as Element }
    private fun moment(text: String): Long? = runCatching { ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
}
