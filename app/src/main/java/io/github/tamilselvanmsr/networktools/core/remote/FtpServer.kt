package io.github.tamilselvanmsr.networktools.core.remote

import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** Files that a server hands out. Unlike in a [FileSpace], several clients use them at once. Failures are [IOException]s. */
interface SharedFiles {
    /** Null when there is nothing at the path. */
    fun find(path: String): RemoteFile?
    fun list(path: String): List<RemoteFile>
    fun read(path: String, offset: Long): InputStream

    /** @param offset where to go on in a file that is there already */
    fun write(path: String, offset: Long): java.io.OutputStream
    fun makeFolder(path: String)
    fun delete(path: String)
    fun rename(from: String, to: String)
}

/** One line in the server's log. */
data class ServerEvent(val time: Long, val client: String, val text: String, val isProblem: Boolean = false)

/**
 * A small FTP server, so that computers can reach the files of the phone without extra software.
 *
 * @param user empty lets everybody in
 * @param tls nobody gets in without encryption when given
 * @param isWelcome decides by the address of this side that somebody has reached
 */
class FtpServer(
    private val files: SharedFiles, private val port: Int, private val user: String, private val password: String, private val canWrite: Boolean, private val tls: SSLContext? = null, private val address: InetAddress? = null, private val dataPorts: IntRange = 0..0,
    private val isWelcome: (InetAddress) -> Boolean = { true },
    private val onEvent: (ServerEvent) -> Unit = {},
) : AutoCloseable {
    private val door = ServerSocket()
    private val clients = CopyOnWriteArrayList<Client>()
    private val mistakes = ConcurrentHashMap<InetAddress, AtomicInteger>()
    val sent = AtomicLong()
    val received = AtomicLong()
    val clientCount: Int get() = clients.count { it.isIn }
    val actualPort: Int get() = door.localPort

    fun start() {
        door.reuseAddress = true
        door.bind(InetSocketAddress(address, port))
        thread(name = "ftp-server", isDaemon = true) {
            while (!door.isClosed) {
                val socket = try {
                    door.accept()
                } catch (_: IOException) {
                    break
                }
                if (!isWelcome(socket.localAddress)) {
                    socket.closeQuietly()
                    continue
                }
                if (clients.size >= MOST_CLIENTS) {
                    runCatching { socket.getOutputStream().write("421 Too many connections, try again later.\r\n".toByteArray()) }
                    socket.closeQuietly()
                    continue
                }
                val client = Client(socket)
                clients += client
                thread(name = "ftp-client", isDaemon = true) {
                    try {
                        client.serve()
                    } catch (_: Exception) {
                        // The client has gone, or sent something that is no FTP.
                    } finally {
                        client.close()
                        clients -= client
                    }
                }
            }
        }
    }

    override fun close() {
        door.closeQuietly()
        clients.forEach { it.close() }
    }

    private inner class Client(private var socket: Socket) : AutoCloseable {
        private val peer: InetAddress = socket.inetAddress
        private val name = peer.hostAddress.orEmpty().substringBefore('%').removePrefix("::ffff:")
        private var input: InputStream = BufferedInputStream(socket.getInputStream())
        private var given = ""

        @Volatile
        var isIn = false
        private var folder = "/"
        private var offset = 0L
        private var source: String? = null
        private var passive: ServerSocket? = null
        private var active: InetSocketAddress? = null
        private var data: Socket? = null
        private var encryptsData = false
        private var isDone = false

        private fun note(text: String, isProblem: Boolean = false) = onEvent(ServerEvent(System.currentTimeMillis(), name, text, isProblem))

        private fun say(text: String) {
            socket.getOutputStream().run {
                write("$text\r\n".toByteArray())
                flush()
            }
        }

        private fun line(): String? {
            val bytes = ByteArrayOutputStream()
            while (true) {
                val next = input.read()
                if (next < 0) return null
                if (next == '\n'.code) return String(bytes.toByteArray(), Charsets.UTF_8).trimEnd('\r')
                if (bytes.size() >= 8192) throw IOException("Line too long")
                // Telnet commands may be mixed in before ABOR.
                if (next < 0xF0 || bytes.size() > 0) bytes.write(next)
            }
        }

        fun serve() {
            socket.soTimeout = IDLE_MS
            say("220 Network Tools")
            while (!isDone) {
                val text = line() ?: break
                val verb = text.substringBefore(' ').uppercase(Locale.ROOT)
                val argument = text.substringAfter(' ', "")
                try {
                    handle(verb, argument)
                } catch (error: FileNotFoundException) {
                    say("550 ${error.message.orEmpty().ifEmpty { "Not found" }.oneLine()}")
                } catch (error: IOException) {
                    if (socket.isClosed) break
                    say("550 ${error.message.orEmpty().ifEmpty { "That did not work" }.oneLine()}")
                } finally {
                    if (verb != "REST" && verb !in SETTING_UP) offset = 0
                    if (verb != "RNFR") source = null
                }
            }
        }

        private fun String.oneLine() = replace('\r', ' ').replace('\n', ' ')

        /** Whether something still has to be encrypted before anybody may say a password. */
        private val isTooOpen get() = tls != null && socket !is SSLSocket

        private fun same(one: String, two: String) = MessageDigest.isEqual(one.toByteArray(), two.toByteArray())

        private fun handle(verb: String, argument: String) {
            when (verb) {
                "USER", "PASS" -> if (isTooOpen) {
                    note("Turned away: no encryption", isProblem = true)
                    say("530 Only over TLS. Say AUTH TLS first")
                } else if (verb == "PASS") logIn(argument) else {
                    given = argument
                    isIn = false
                    say(if (user.isEmpty()) "331 Any password will do" else "331 Password please")
                }
                "QUIT" -> {
                    say("221 Goodbye")
                    isDone = true
                }
                "AUTH" -> if (tls == null) say("502 Not offered") else if (argument.uppercase(Locale.ROOT) !in setOf("TLS", "TLS-C", "SSL")) say("504 Only TLS") else {
                    say("234 Go ahead")
                    val secure = tls.socketFactory.createSocket(socket, name, socket.port, true) as SSLSocket
                    secure.useClientMode = false
                    secure.startHandshake()
                    socket = secure
                    input = BufferedInputStream(secure.getInputStream())
                    isIn = false
                }
                "PBSZ" -> say("200 PBSZ=0")
                "PROT" -> when (argument.uppercase(Locale.ROOT)) {
                    "P" -> if (socket is SSLSocket) {
                        encryptsData = true
                        say("200 Data is encrypted")
                    } else {
                        say("503 AUTH first")
                    }
                    "C" -> if (tls != null) say("534 Not without encryption") else {
                        encryptsData = false
                        say("200 Data is not encrypted")
                    }
                    else -> say("504 Not offered")
                }
                "FEAT" -> say((listOf("211-Features") + listOf("UTF8", "MLST type*;size*;modify*;", "MLSD", "SIZE", "MDTM", "REST STREAM", "EPSV", "EPRT", "TVFS").map { " $it" } + (if (tls != null) listOf(" AUTH TLS", " PBSZ", " PROT") else emptyList()) + "211 End").joinToString("\r\n"))
                "OPTS" -> say(if (argument.uppercase(Locale.ROOT).startsWith("UTF8") || argument.uppercase(Locale.ROOT).startsWith("MLST")) "200 Fine" else "501 Unknown")
                "SYST" -> say("215 UNIX Type: L8")
                "NOOP" -> say("200 Here")
                "ACCT", "ALLO" -> say("202 Not needed")
                "HELP" -> say("214 See RFC 959")
                else -> if (!isIn) say("530 Log in first") else session(verb, argument)
            }
        }

        /** Whoever keeps guessing has to wait longer and longer. */
        private fun logIn(argument: String) {
            if (user.isEmpty() || same(given, user) and same(argument, password)) {
                mistakes.remove(peer)
                isIn = true
                note("Logged in")
                say("230 Welcome")
                return
            }
            val count = mistakes.getOrPut(peer) { AtomicInteger() }.incrementAndGet()
            note("Wrong name or password", isProblem = true)
            Thread.sleep(minOf(count, 10) * 500L)
            say("530 Wrong name or password")
            if (count % 3 == 0) isDone = true
        }

        private fun session(verb: String, argument: String) {
            val path = Paths.resolve(folder, argument)
            when (verb) {
                "PWD", "XPWD" -> say("257 \"${folder.replace("\"", "\"\"")}\" is the folder")
                "CWD", "XCWD" -> {
                    if (path != "/" && files.find(path)?.isFolder != true) throw FileNotFoundException("No such folder")
                    folder = path
                    say("250 Fine")
                }
                "CDUP", "XCUP" -> {
                    folder = Paths.parent(folder)
                    say("200 Fine")
                }
                "TYPE" -> say(if (argument.uppercase(Locale.ROOT).firstOrNull() in listOf('I', 'A', 'L')) "200 Bytes stay as they are" else "504 Not offered")
                "MODE" -> say(if (argument.uppercase(Locale.ROOT) == "S") "200 Fine" else "504 Only S")
                "STRU" -> say(if (argument.uppercase(Locale.ROOT) == "F") "200 Fine" else "504 Only F")
                "PASV" -> {
                    val own = socket.localAddress.address.let { if (it.size == 16 && it.take(10).all { byte -> byte.toInt() == 0 }) it.copyOfRange(12, 16) else it }
                    if (own.size != 4) say("425 Use EPSV") else {
                        val number = listen().localPort
                        say("227 Entering passive mode (${own.joinToString(",") { "${it.toInt() and 0xFF}" }},${number / 256},${number % 256})")
                    }
                }
                "EPSV" -> if (argument.uppercase(Locale.ROOT) == "ALL") say("200 Fine") else say("229 Entering extended passive mode (|||${listen().localPort}|)")
                "PORT" -> {
                    val numbers = argument.split(',').mapNotNull { it.trim().toIntOrNull()?.takeIf { part -> part in 0..255 } }
                    if (numbers.size != 6) say("501 Six numbers please") else call(numbers.take(4).joinToString("."), numbers[4] * 256 + numbers[5])
                }
                "EPRT" -> {
                    val parts = argument.takeIf { it.isNotEmpty() }?.split(argument[0]).orEmpty()
                    val number = parts.getOrNull(3)?.toIntOrNull()
                    if (number == null || parts[2].any { it !in "0123456789abcdefABCDEF:." }) say("501 That is no address") else call(parts[2], number)
                }
                "ABOR" -> {
                    dropData()
                    say("226 Nothing is running")
                }
                "REST" -> {
                    offset = argument.toLongOrNull()?.takeIf { it >= 0 } ?: return say("501 That is no number")
                    say("350 Starting at $offset")
                }
                "SIZE" -> {
                    val file = files.find(path)?.takeIf { !it.isFolder } ?: throw FileNotFoundException("No such file")
                    say("213 ${file.size ?: 0}")
                }
                "MDTM" -> say("213 ${exactTime.format(Instant.ofEpochMilli((files.find(path) ?: throw FileNotFoundException("No such file")).modified ?: 0).atOffset(ZoneOffset.UTC))}")
                "MLST" -> {
                    val file = files.find(path) ?: throw FileNotFoundException("No such file")
                    say("250-Details\r\n ${facts(file)} $path\r\n250 End")
                }
                "LIST", "NLST", "MLSD" -> list(verb, argument)
                "STAT" -> if (argument.isEmpty()) say("211 Fine") else say("502 Use LIST")
                "RETR" -> {
                    val file = files.find(path)?.takeIf { !it.isFolder } ?: throw FileNotFoundException("No such file")
                    val start = offset
                    withData { data ->
                        files.read(path, start).use { source -> sent.addAndGet(copy(source, data.getOutputStream())) }
                        note("Fetched ${file.path}")
                    }
                }
                "STOR", "APPE" -> change {
                    val start = if (verb == "APPE") files.find(path)?.size ?: 0 else offset
                    if (files.find(path)?.isFolder == true) throw IOException("There is a folder with this name")
                    withData { data ->
                        files.write(path, start).use { target -> received.addAndGet(copy(data.getInputStream(), target)) }
                        note("Stored $path")
                    }
                }
                "STOU" -> say("502 Not offered")
                "MKD", "XMKD" -> change {
                    if (files.find(path) != null) throw IOException("There is something with this name already")
                    files.makeFolder(path)
                    note("New folder $path")
                    say("257 \"${path.replace("\"", "\"\"")}\" is there")
                }
                "DELE", "RMD", "XRMD" -> change {
                    val file = files.find(path) ?: throw FileNotFoundException("Not found")
                    if (path == "/" || file.isFolder != (verb != "DELE")) throw IOException(if (file.isFolder) "That is a folder" else "That is a file")
                    if (file.isFolder && files.list(path).isNotEmpty()) throw IOException("The folder is not empty")
                    files.delete(path)
                    note("Deleted $path")
                    say("250 Gone")
                }
                "RNFR" -> change {
                    if (path == "/" || files.find(path) == null) throw FileNotFoundException("Not found")
                    source = path
                    say("350 And the new name?")
                }
                "RNTO" -> change {
                    val from = source ?: return@change say("503 RNFR first")
                    if (files.find(path) != null) throw IOException("There is something with this name already")
                    if (path.startsWith("$from/")) throw IOException("A folder cannot move into itself")
                    files.rename(from, path)
                    note("Renamed $from to $path")
                    say("250 Done")
                }
                else -> say("502 Not offered")
            }
        }

        private fun change(block: () -> Unit) = if (canWrite) block() else say("550 Nothing may be changed here")

        private fun listen(): ServerSocket {
            dropData()
            val listener = ServerSocket()
            // The computer connects to the address where it found this phone.
            for (candidate in dataPorts) try {
                listener.bind(InetSocketAddress(socket.localAddress, candidate), 1)
                break
            } catch (error: IOException) {
                if (candidate == dataPorts.last) throw error
            }
            listener.soTimeout = 15_000
            passive = listener
            return listener
        }

        /** The other way round. Only to the client itself, or the server could be used to attack others. */
        private fun call(host: String, number: Int) {
            val target = runCatching { InetAddress.getByName(host) }.getOrNull()
            if (target != peer || number < 1024) return say("504 Only to your own address")
            dropData()
            active = InetSocketAddress(target, number)
            say("200 Fine")
        }

        private fun withData(block: (Socket) -> Unit) {
            val listener = passive
            val target = active
            if (listener == null && target == null) return say("425 PASV or PORT first")
            if (tls != null && !encryptsData) return say("522 Say PROT P first, nothing is sent without encryption")
            say("150 Here it comes")
            try {
                var link = if (listener != null) listener.accept() else Socket().apply { connect(target, 15_000) }
                data = link
                // Somebody else could be quicker to connect to the port.
                if (link.inetAddress != peer) throw IOException("The data connection came from another machine")
                link.soTimeout = 60_000
                if (encryptsData) link = (tls!!.socketFactory.createSocket(link, name, link.port, true) as SSLSocket).apply {
                    useClientMode = false
                    startHandshake()
                }
                data = link
                block(link)
                link.close()
            } catch (error: FileNotFoundException) {
                dropData()
                return say("550 ${error.message.orEmpty().ifEmpty { "Not found" }.oneLine()}")
            } catch (error: IOException) {
                dropData()
                note("Broken off: ${error.message}", isProblem = true)
                return say("426 ${error.message.orEmpty().ifEmpty { "Broken off" }.oneLine()}")
            }
            dropData()
            say("226 Done")
        }

        private fun copy(source: InputStream, target: java.io.OutputStream): Long {
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val count = source.read(buffer)
                if (count < 0) return total.also { target.flush() }
                target.write(buffer, 0, count)
                total += count
            }
        }

        private fun list(verb: String, argument: String) {
            // Options such as "-la" change nothing here.
            val name = argument.split(' ').dropWhile { verb == "LIST" && it.startsWith("-") }.joinToString(" ")
            val path = Paths.resolve(folder, name)
            val entry = if (path == "/") null else files.find(path) ?: throw FileNotFoundException("Not found")
            val content = if (entry == null || entry.isFolder) files.list(path) else listOf(entry)
            withData { data ->
                val text = content.joinToString("") { file ->
                    when (verb) {
                        "NLST" -> "${file.name}\r\n"
                        "MLSD" -> "${facts(file)} ${file.name}\r\n"
                        else -> {
                            val time = Instant.ofEpochMilli(file.modified ?: 0).atZone(ZoneOffset.UTC)
                            val isRecent = System.currentTimeMillis() - (file.modified ?: 0) < 180L * 86_400_000
                            "${if (file.isFolder) "d" else "-"}rw-r--r-- 1 phone phone ${"%12d".format(Locale.ROOT, file.size ?: 0)} ${(if (isRecent) recentTime else oldTime).format(time)} ${file.name}\r\n"
                        }
                    }
                }
                data.getOutputStream().write(text.toByteArray())
            }
        }

        private fun facts(file: RemoteFile) = "type=${if (file.isFolder) "dir" else "file"};" + (if (file.isFolder) "" else "size=${file.size ?: 0};") + (file.modified?.let { "modify=${exactTime.format(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC))};" } ?: "")

        private fun dropData() {
            data?.closeQuietly()
            passive?.closeQuietly()
            data = null
            passive = null
            active = null
        }

        override fun close() {
            isIn = false
            dropData()
            socket.closeQuietly()
        }
    }

    private companion object {
        const val MOST_CLIENTS = 30
        const val IDLE_MS = 10 * 60_000

        /** Commands that may stand between REST and the transfer. */
        val SETTING_UP = setOf("PASV", "EPSV", "PORT", "EPRT", "TYPE")
        val exactTime: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss", Locale.ROOT)
        val recentTime: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM dd HH:mm", Locale.ENGLISH)
        val oldTime: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM dd  yyyy", Locale.ENGLISH)
    }
}

/** Files in one folder of the machine this runs on. Nothing outside of it can be reached, not even through links. */
class DiskFiles(root: java.io.File) : SharedFiles {
    private val root = root.canonicalFile

    private fun at(path: String): java.io.File {
        val file = java.io.File(root, Paths.resolve("/", path).drop(1)).canonicalFile
        if (file != root && !file.path.startsWith(root.path.trimEnd(java.io.File.separatorChar) + java.io.File.separator)) throw FileNotFoundException("Not found")
        return file
    }

    private fun java.io.File.described(path: String) = RemoteFile(name, path, isDirectory, if (isDirectory) null else length(), lastModified().takeIf { it > 0 })
    private fun check(done: Boolean) = if (done) Unit else throw IOException("The phone does not allow that")

    override fun find(path: String): RemoteFile? = try {
        at(path).takeIf { it.exists() }?.described(path)
    } catch (_: FileNotFoundException) {
        null
    }

    override fun list(path: String): List<RemoteFile> = (at(path).listFiles() ?: throw IOException("This folder cannot be read")).mapNotNull { find(Paths.join(path, it.name)) }.sortedBy { it.name.lowercase() }
    override fun read(path: String, offset: Long): InputStream = java.io.FileInputStream(at(path)).apply { channel.position(offset) }

    override fun write(path: String, offset: Long): java.io.OutputStream {
        val file = java.io.RandomAccessFile(at(path), "rw")
        file.setLength(offset)
        file.seek(offset)
        return java.io.FileOutputStream(file.fd).let { stream ->
            object : java.io.FilterOutputStream(stream) {
                override fun write(source: ByteArray, start: Int, length: Int) = stream.write(source, start, length)
                override fun close() {
                    stream.close()
                    file.close()
                }
            }
        }
    }

    override fun makeFolder(path: String) = check(at(path).mkdir())
    override fun delete(path: String) = check(at(path).delete())
    override fun rename(from: String, to: String) = check(at(from).renameTo(at(to)))
}
