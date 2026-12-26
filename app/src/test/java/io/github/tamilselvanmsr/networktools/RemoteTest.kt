package io.github.tamilselvanmsr.networktools

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.remote.AddressHints
import io.github.tamilselvanmsr.networktools.core.remote.Connector
import io.github.tamilselvanmsr.networktools.core.remote.Discovery
import io.github.tamilselvanmsr.networktools.core.remote.DiskFiles
import io.github.tamilselvanmsr.networktools.core.remote.FileSpace
import io.github.tamilselvanmsr.networktools.core.remote.FtpClient
import io.github.tamilselvanmsr.networktools.core.remote.FtpListing
import io.github.tamilselvanmsr.networktools.core.remote.FtpServer
import io.github.tamilselvanmsr.networktools.core.remote.LoginRefused
import io.github.tamilselvanmsr.networktools.core.remote.NearbyServer
import io.github.tamilselvanmsr.networktools.core.remote.Paths
import io.github.tamilselvanmsr.networktools.core.remote.Protection
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import io.github.tamilselvanmsr.networktools.core.remote.RemoteKind
import io.github.tamilselvanmsr.networktools.core.remote.ShareList
import io.github.tamilselvanmsr.networktools.core.remote.TelnetClient
import io.github.tamilselvanmsr.networktools.core.remote.UntrustedServer
import io.github.tamilselvanmsr.networktools.core.remote.WebDavClient
import io.github.tamilselvanmsr.networktools.core.remote.WebDavListing
import io.github.tamilselvanmsr.networktools.core.remote.decodePercent
import io.github.tamilselvanmsr.networktools.core.remote.encodePercent
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.Environment
import org.apache.sshd.server.ExitCallback
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.channel.ChannelSession
import org.apache.sshd.server.command.Command
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.server.shell.ShellFactory
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.concurrent.thread
import kotlin.random.Random

class RemoteTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun FileSpace.fetch(path: String, offset: Long = 0) = read(path, offset).use { it.readBytes() }
    private fun FileSpace.store(path: String, content: ByteArray, size: Long? = content.size.toLong()) = write(path, size).use { it.write(content) }
    private fun remote(kind: RemoteKind, port: Int, protection: Protection = Protection.NONE, trusted: String = "", path: String = "", password: String = "secret") = Remote("1", kind, "127.0.0.1", port, user = "me", password = password, protection = protection, trusted = trusted, path = path)

    /** What every kind of server has to be able to do. */
    private fun exercise(files: FileSpace, root: String) {
        val content = Random(7).nextBytes(700_000)
        val name = "Grüße & 100% #1 [a]*?.bin".let { if (File.separatorChar == '\\') it.replace("*?", "") else it }
        files.makeFolder(Paths.join(root, "new folder"))
        val inside = Paths.join(root, "new folder")
        files.store(Paths.join(inside, name), content)
        files.store(Paths.join(inside, "empty"), ByteArray(0))
        files.store(Paths.join(inside, "unknown size"), content.copyOf(100_000), size = null)
        val listed = files.list(inside).associateBy { it.name }
        assertEquals(setOf(name, "empty", "unknown size"), listed.keys)
        assertEquals(700_000L, listed.getValue(name).size)
        assertFalse(listed.getValue(name).isFolder)
        assertTrue("${listed.getValue(name).modified}", kotlin.math.abs(listed.getValue(name).modified!! - System.currentTimeMillis()) < 120_000)
        assertArrayEquals(content, files.fetch(listed.getValue(name).path))
        assertArrayEquals(content.copyOfRange(600_000, 700_000), files.fetch(listed.getValue(name).path, 600_000))
        assertEquals(100_000, files.fetch(listed.getValue("unknown size").path).size)
        // Somebody loses interest halfway through.
        files.read(listed.getValue(name).path).use { it.read(ByteArray(1000)) }
        files.store(Paths.join(inside, "empty"), "now something".toByteArray())
        assertEquals("now something", String(files.fetch(Paths.join(inside, "empty"))))
        files.rename(Paths.join(inside, "empty"), Paths.join(inside, "full"))
        assertThrows(IOException::class.java) { files.fetch(Paths.join(inside, "empty")) }
        // A second way in, while the first one is in use.
        files.read(listed.getValue(name).path).use { stream ->
            files.another().use { other -> assertEquals(3, other.list(inside).size) }
            assertArrayEquals(content, stream.readBytes())
        }
        assertTrue(files.list(root).first { it.name == "new folder" }.isFolder)
        files.list(inside).forEach(files::delete)
        files.delete(files.list(root).first { it.name == "new folder" })
        assertTrue(files.list(root).none { it.name == "new folder" })
    }

    private fun ftpServer(canWrite: Boolean = true, tls: SSLContext? = null, user: String = "me") = FtpServer(DiskFiles(folder.root), 0, user, "secret", canWrite, tls, InetAddress.getByName("127.0.0.1")).apply { start() }

    @Test
    fun `FTP client and server understand each other`() = ftpServer().use { server ->
        FtpClient(remote(RemoteKind.FTP, server.actualPort)).use { client ->
            assertEquals("/", client.home)
            exercise(client, "/")
            assertThrows(IOException::class.java) { client.list("/nowhere") }
            assertThrows("A line break would start another command", IOException::class.java) { client.makeFolder("/a\r\nDELE b") }
            assertTrue("The connection is still good after an error", client.isAlive && client.list("/").isEmpty())
        }
        assertThrows(LoginRefused::class.java) { FtpClient(remote(RemoteKind.FTP, server.actualPort, password = "wrong")) }
        Unit
    }

    /** The JDK can make a certificate, but only from the command line. */
    private fun certificate(): SSLContext {
        val file = File(folder.newFolder("keys"), "server.p12")
        val tool = File(System.getProperty("java.home"), "bin/keytool").path
        val made = ProcessBuilder(tool, "-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=test", "-validity", "2", "-storetype", "PKCS12", "-storepass", "changeit", "-keystore", file.path).redirectErrorStream(true).start()
        assertTrue(made.waitFor(60, TimeUnit.SECONDS) && made.exitValue() == 0)
        val store = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "changeit".toCharArray()) } }
        file.parentFile!!.deleteRecursively()
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "changeit".toCharArray()) }
        return SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
    }

    @Test
    fun `FTP over TLS asks before it trusts`() = ftpServer(tls = certificate()).use { server ->
        val refusal = assertThrows(UntrustedServer::class.java) { FtpClient(remote(RemoteKind.FTP, server.actualPort, Protection.UPGRADE)) }
        assertEquals("Self-signed certificate", refusal.reason)
        assertTrue(refusal.fingerprint.matches(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")))
        FtpClient(remote(RemoteKind.FTP, server.actualPort, Protection.UPGRADE, trusted = refusal.fingerprint)).use { exercise(it, "/") }
        val changed = assertThrows(UntrustedServer::class.java) { FtpClient(remote(RemoteKind.FTP, server.actualPort, Protection.UPGRADE, trusted = "00:11")) }
        assertEquals("00:11", changed.before)
    }

    @Test
    fun `an FTP server with a certificate lets nothing through in the open`() = ftpServer(tls = certificate()).use { server ->
        Rude(server.actualPort).use { rude ->
            assertTrue(rude.say("USER me").startsWith("530"))
            assertTrue(rude.say("PASS secret").startsWith("530"))
            assertTrue(rude.say("PROT P").startsWith("503"))
            assertTrue(rude.say("PROT C").startsWith("534"))
            assertTrue(rude.say("PWD").startsWith("530"))
        }
        val error = assertThrows(IOException::class.java) { FtpClient(remote(RemoteKind.FTP, server.actualPort)) }
        assertTrue(error.message, error !is LoginRefused && "TLS on request" in error.message.orEmpty())
    }

    /** A bare client, to say things that a decent one would not. */
    private class Rude(port: Int) : AutoCloseable {
        private val socket = Socket("127.0.0.1", port).apply { soTimeout = 10_000 }
        private val reader = socket.getInputStream().bufferedReader()

        init {
            answer()
        }

        private fun answer(): String {
            var line = reader.readLine()
            while (line.getOrNull(3) == '-' || line.startsWith(" ")) line = reader.readLine()
            return line
        }

        fun say(text: String): String {
            socket.getOutputStream().write("$text\r\n".toByteArray())
            return answer()
        }

        override fun close() = socket.close()
    }

    @Test
    fun `the FTP server keeps people inside its folder`() {
        val root = folder.newFolder("shared")
        File(folder.root, "private.txt").writeText("secret")
        File(root, "public.txt").writeText("hello")
        val events = CopyOnWriteArrayList<String>()
        FtpServer(DiskFiles(root), 0, "me", "secret", false, null, InetAddress.getByName("127.0.0.1")) { events += it.text }.use { server ->
            server.start()
            Rude(server.actualPort).use { client ->
                assertEquals("530", client.say("LIST").take(3))
                assertEquals("331", client.say("USER me").take(3))
                assertEquals("530", client.say("PASS nope").take(3))
                assertEquals("530", client.say("RETR public.txt").take(3))
                client.say("USER me")
                assertEquals("230", client.say("PASS secret").take(3))
                assertEquals("213 5", client.say("SIZE public.txt"))
                for (path in listOf("../private.txt", "/../private.txt", "/../../${folder.root.name}/private.txt", "..\\private.txt", folder.root.path + "/private.txt")) assertEquals(path, "550", client.say("SIZE $path").take(3))
                assertEquals("550", client.say("CWD /../..x").take(3))
                assertEquals("250", client.say("CWD ../../..").take(3))
                assertTrue(client.say("PWD").startsWith("257 \"/\""))
                // The server must not become a tool for attacks on others, nor on its own machine.
                assertEquals("504", client.say("PORT 192,0,2,1,200,10").take(3))
                assertEquals("504", client.say("PORT 127,0,0,1,0,80").take(3))
                assertEquals("504", client.say("EPRT |1|192.0.2.1|51210|").take(3))
                for (change in listOf("DELE public.txt", "STOR new", "MKD new", "RNFR public.txt")) assertEquals(change, "550", client.say(change).take(3))
                assertEquals("425", client.say("RETR public.txt").take(3))
            }
        }
        assertTrue(File(root, "public.txt").exists())
        assertTrue("Wrong name or password" in events && "Logged in" in events)
    }

    @Test
    fun `reads the listings of all kinds of FTP servers`() {
        val now = LocalDateTime.of(2026, 3, 1, 12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun local(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0) = LocalDateTime.of(year, month, day, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val unix = FtpListing.parse(
            """
            total 12
            drwxr-xr-x   2 root     root         4096 Feb 27 09:15 my  music
            -rw-r--r--   1 1000     users     1234567 Dec 24 18:00 list of things.txt
            lrwxrwxrwx   1 root     root           11 Jan  5  2024 latest -> releases/42
            -rw-rw-r--+  1 me       domain users   17 Jul 09  2021 a
            """.trimIndent().replace("\n", "\r\n"), "/pub", false, now,
        )
        assertEquals(listOf("my  music", "list of things.txt", "latest", "a"), unix.map { it.name })
        assertEquals(listOf(true, false, true, false), unix.map { it.isFolder })
        assertEquals("/pub/list of things.txt", unix[1].path)
        assertEquals(1234567L, unix[1].size)
        assertEquals("December has passed, so it was last year", local(2025, 12, 24, 18), unix[1].modified)
        assertEquals(local(2024, 1, 5), unix[2].modified)
        assertEquals(17L, unix[3].size)
        assertEquals("Its content belongs to somebody else", listOf(false, false, true, false), unix.map { it.isLink })
        val windows = FtpListing.parse("02-23-26  03:07PM       <DIR>          Program Files\r\n11-05-2025  12:30AM           1,024 read me.txt\r\n", "/", false, now)
        assertEquals(listOf("/Program Files" to null, "/read me.txt" to 1024L), windows.map { it.path to it.size })
        assertEquals(listOf(local(2026, 2, 23, 15, 7), local(2025, 11, 5, 0, 30)), windows.map { it.modified })
        val exact = FtpListing.parse("type=cdir;modify=20260101000000; .\r\nType=dir;Modify=20260203040506.123;UNIX.mode=0755; docs; old\r\ntype=file;size=9;modify=20260203040506; b\r\ntype=file;size=1; ../../evil\r\n", "/x", true)
        assertEquals(listOf("docs; old", "b"), exact.map { it.name })
        assertEquals(Instant.parse("2026-02-03T04:05:06Z").toEpochMilli(), exact[1].modified)
    }

    /** Enough of a WebDAV server to test against. Asks for a login with [challenge] unless it is empty. */
    private inner class Dav(private val challenge: String) : AutoCloseable {
        private val root = folder.newFolder()
        val logins = CopyOnWriteArrayList<String>()
        val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = java.util.concurrent.Executors.newCachedThreadPool()
            createContext("/") { exchange -> exchange.use { handle(it) } }
            start()
        }

        private fun HttpExchange.end(status: Int, body: ByteArray = ByteArray(0)) {
            sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
            if (body.isNotEmpty()) responseBody.write(body)
        }

        private fun handle(exchange: HttpExchange) {
            val login = exchange.requestHeaders.getFirst("Authorization").orEmpty()
            if (challenge.isNotEmpty()) {
                val values = Regex("""(\w+)="?([^",]*)"?""").findAll(login).associate { it.groupValues[1] to it.groupValues[2] }
                val good = if (challenge.startsWith("Basic")) login == "Basic bWU6c2VjcmV0" else login == WebDavClient.digest(
                    mapOf("realm" to "files", "nonce" to "abc", "qop" to "auth", "opaque" to "xyz", "algorithm" to if ("SHA-256" in challenge) "SHA-256" else "MD5"), "me", "secret", exchange.requestMethod, exchange.requestURI.rawPath, values["nc"].orEmpty(), values["cnonce"].orEmpty(),
                )
                logins += login.substringBefore(' ')
                if (!good) {
                    exchange.responseHeaders.add("WWW-Authenticate", challenge)
                    return exchange.end(401)
                }
            }
            val path = exchange.requestURI.path
            if (!path.startsWith("/dav/")) return if (path == "/moved/") exchange.responseHeaders.add("Location", "/dav/").let { exchange.end(301) } else exchange.end(404)
            val file = File(root, path.removePrefix("/dav/"))
            when (exchange.requestMethod) {
                "PROPFIND" -> {
                    if (!file.exists()) return exchange.end(404)
                    val all = listOf(file) + file.listFiles().orEmpty()
                    val text = all.joinToString("", """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">""", "</d:multistatus>") { item ->
                        val href = (listOf("dav") + item.relativeTo(root).path.split(File.separatorChar)).filter { it.isNotEmpty() }.joinToString("/", "/") { encodePercent(it) } + if (item.isDirectory) "/" else ""
                        val time = java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochMilli(item.lastModified()).atOffset(java.time.ZoneOffset.UTC))
                        """<d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype>${if (item.isDirectory) "<d:collection/>" else ""}</d:resourcetype>${if (item.isDirectory) "" else "<d:getcontentlength>${item.length()}</d:getcontentlength>"}<d:getlastmodified>$time</d:getlastmodified></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"""
                    }
                    exchange.end(207, text.toByteArray())
                }
                "GET" -> {
                    if (!file.isFile) return exchange.end(404)
                    val start = exchange.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
                    if (start == null) exchange.end(200, file.readBytes()) else exchange.end(206, file.readBytes().let { it.copyOfRange(start, it.size) })
                }
                "PUT" -> exchange.requestBody.use { source -> file.outputStream().use { source.copyTo(it) } }.also { exchange.end(201) }
                "MKCOL" -> exchange.end(if (file.mkdir()) 201 else 405)
                "DELETE" -> exchange.end(if (file.delete()) 204 else 404)
                "MOVE" -> exchange.end(if (file.renameTo(File(root, java.net.URI(exchange.requestHeaders.getFirst("Destination")).path.removePrefix("/dav/")))) 201 else 409)
                else -> exchange.end(501)
            }
        }

        override fun close() = server.stop(0)
    }

    @Test
    fun `works with files on a web server`() {
        for (challenge in listOf("", "Basic realm=\"files\"", "Digest realm=\"files\", qop=\"auth\", nonce=\"abc\", opaque=\"xyz\"", "Digest realm=\"files\", qop=\"auth\", nonce=\"abc\", opaque=\"xyz\", algorithm=SHA-256")) Dav(challenge).use { dav ->
            WebDavClient(remote(RemoteKind.WEBDAV, dav.server.address.port, path = "/dav")).use { exercise(it, "/") }
            assertEquals("Only the first request comes without a login", 1, dav.logins.count { it.isEmpty() }.let { if (challenge.isEmpty()) 1 else it })
            if (challenge.isNotEmpty()) assertThrows(LoginRefused::class.java) { WebDavClient(remote(RemoteKind.WEBDAV, dav.server.address.port, path = "/dav", password = "wrong")) }
            assertThrows(IOException::class.java) { WebDavClient(remote(RemoteKind.WEBDAV, dav.server.address.port, path = "/other")) }
            WebDavClient(remote(RemoteKind.WEBDAV, dav.server.address.port, path = "/moved")).use { assertTrue(it.list("/").isEmpty()) }
        }
    }

    @Test
    fun `computes digests as the standard shows them`() {
        // The examples of RFC 7616, section 3.9.1.
        for ((algorithm, answer) in listOf("MD5" to "8ca523f5e9506fed4657c9700eebdbec", "SHA-256" to "753927fa0e85d155564e2e272a28d1802ca10daf4496794697cf8db5856cb6c1")) {
            val values = mapOf("realm" to "http-auth@example.org", "qop" to "auth, auth-int", "algorithm" to algorithm, "nonce" to "7ypf/xlj9XXwfDPEoM4URrv/xwf94BcCAzFZH4GiTo0v", "opaque" to "FQhe/qaU925kfnzjCev0ciny7QMkPqMAFRtzCUYo5tdS")
            val text = WebDavClient.digest(values, "Mufasa", "Circle of Life", "GET", "/dir/index.html", "00000001", "f2/wE4q74E6zIJEtWaHKaf5wv/H5QzzpXusqGemxURZJ")
            assertTrue(text, "response=\"$answer\"" in text)
        }
    }

    @Test
    fun `reads what other WebDAV servers write`() {
        val text = """<?xml version="1.0"?><multistatus xmlns="DAV:" xmlns:oc="x"><response><href>https://nas.example/remote.php/dav/files/me/</href><propstat><prop><resourcetype><collection/></resourcetype></prop></propstat></response>
            <response><href>https://nas.example/remote.php/dav/files/me/My%20Photos/</href><propstat><prop><resourcetype><collection/></resourcetype></prop></propstat></response>
            <response><href>/remote.php/dav/files/me/caf%C3%A9.txt</href><propstat><prop><resourcetype/><getcontentlength>5</getcontentlength><getlastmodified>Tue, 03 Feb 2026 04:05:06 GMT</getlastmodified></prop></propstat></response></multistatus>"""
        val files = WebDavListing.parse(text.toByteArray(), "/remote.php/dav/files/me/", "/")
        assertEquals(listOf("/My Photos" to true, "/café.txt" to false), files.map { it.path to it.isFolder })
        assertEquals(Instant.parse("2026-02-03T04:05:06Z").toEpochMilli(), files[1].modified)
        assertThrows(IOException::class.java) { WebDavListing.parse("<!DOCTYPE a [<!ENTITY b SYSTEM \"file:///etc/passwd\">]><multistatus xmlns=\"DAV:\">&b;</multistatus>".toByteArray(), "/", "/") }
    }

    /** Repeats what it hears in capitals and tells the size of the window. */
    private class Echo : Command {
        private lateinit var input: InputStream
        private lateinit var output: OutputStream
        private lateinit var exit: ExitCallback
        override fun setInputStream(stream: InputStream) { input = stream }
        override fun setOutputStream(stream: OutputStream) { output = stream }
        override fun setErrorStream(stream: OutputStream) = Unit
        override fun setExitCallback(callback: ExitCallback) { exit = callback }
        override fun destroy(channel: ChannelSession) = Unit
        override fun start(channel: ChannelSession, environment: Environment) {
            fun size() = "${environment.env["TERM"]} ${environment.env["COLUMNS"]}x${environment.env["LINES"]}"
            thread(isDaemon = true) {
                output.write("${size()}\r\n".toByteArray())
                output.flush()
                while (true) {
                    val next = input.read()
                    if (next < 0 || next == 4) break
                    output.write(if (next == '?'.code) size().toByteArray() else "${next.toChar().uppercaseChar()}".toByteArray())
                    output.flush()
                }
                exit.onExit(0)
            }
        }
    }

    private fun sshServer(algorithm: String = "EC") = SshServer.setUpDefaultServer().apply {
        host = "127.0.0.1"
        port = 0
        keyPairProvider = SimpleGeneratorHostKeyProvider().apply { this.algorithm = algorithm }
        setPasswordAuthenticator { name, password, _ -> name == "me" && password == "secret" }
        shellFactory = ShellFactory { Echo() }
        subsystemFactories = listOf(SftpSubsystemFactory())
        fileSystemFactory = VirtualFileSystemFactory(folder.root.toPath())
        start()
    }

    private fun InputStream.until(text: String): String {
        val all = ByteArrayOutputStream()
        while (!all.toString("UTF-8").contains(text)) all.write(read().also { assertTrue("Ended after $all", it >= 0) })
        return all.toString("UTF-8")
    }

    @Test
    fun `files and terminals over SSH`() {
        val server = sshServer()
        try {
            val stranger = assertThrows(UntrustedServer::class.java) { Connector.files(remote(RemoteKind.SFTP, server.port)) }
            assertTrue(stranger.fingerprint, stranger.fingerprint.matches(Regex("SHA256:[A-Za-z0-9+/]{43}")))
            assertEquals("", stranger.before)
            assertThrows("Another key than the known one", UntrustedServer::class.java) { Connector.files(remote(RemoteKind.SFTP, server.port, trusted = "SHA256:other")) }
            val known = remote(RemoteKind.SFTP, server.port, trusted = stranger.fingerprint)
            assertThrows(LoginRefused::class.java) { Connector.files(known.copy(password = "wrong")) }
            Connector.files(known).use { exercise(it, it.home) }
            val (shell, software) = Connector.shell(known.copy(kind = RemoteKind.SSH), 100, 30)
            shell.use {
                assertTrue(software, software.contains("SSHD", ignoreCase = true))
                it.input.until("xterm-256color 100x30\r\n")
                it.send("hello".toByteArray())
                it.input.until("HELLO")
                it.resize(40, 12)
                Thread.sleep(300)
                it.send("?".toByteArray())
                it.input.until("40x12")
                it.send(byteArrayOf(4))
                assertEquals("The server has hung up", -1, it.input.read())
            }
        } finally {
            server.stop(true)
        }
    }

    @Test
    fun `logs in with a key`() {
        val pair = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pem = "-----BEGIN PRIVATE KEY-----\n" + java.util.Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.private.encoded) + "\n-----END PRIVATE KEY-----"
        val server = sshServer("RSA").apply { setPublickeyAuthenticator { name, key, _ -> name == "me" && key == pair.public } }
        try {
            val stranger = assertThrows(UntrustedServer::class.java) { Connector.files(remote(RemoteKind.SFTP, server.port)) }
            val known = remote(RemoteKind.SFTP, server.port, trusted = stranger.fingerprint, password = "")
            Connector.files(known.copy(privateKey = pem)).use { assertTrue(it.list(it.home).isEmpty()) }
            assertThrows(LoginRefused::class.java) { Connector.files(known) }
            assertThrows("Not a key at all", IOException::class.java) { Connector.files(known.copy(privateKey = "nonsense")) }
        } finally {
            server.stop(true)
        }
    }

    @Test
    fun `speaks Telnet`() = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { door ->
        val heard = ByteArrayOutputStream()
        val host = thread(isDaemon = true) {
            door.accept().use { socket ->
                // Will you tell your size and kind? I will echo. Then a greeting with a doubled 255 in it, and a question about something unknown.
                socket.getOutputStream().write(byteArrayOf(-1, -3, 31, -1, -3, 24, -1, -5, 1) + "hi\r\u0000".toByteArray() + byteArrayOf(-1, -1, -1, -3, 99, -1, -6, 24, 1, -1, -16) + "login: ".toByteArray())
                socket.soTimeout = 1500
                runCatching { while (true) heard.write(socket.getInputStream().read().also { if (it < 0) throw IOException() }) }
            }
        }
        TelnetClient(remote(RemoteKind.TELNET, door.localPort), 80, 24).use { client ->
            val text = ByteArrayOutputStream()
            while (!text.toString("ISO-8859-1").contains("login: ")) {
                val buffer = ByteArray(100)
                val count = client.input.read(buffer)
                assertTrue(count > 0)
                text.write(buffer, 0, count)
            }
            assertEquals("hi\r\u00FFlogin: ", text.toString("ISO-8859-1"))
            client.send("root\r".toByteArray())
            client.resize(255, 24)
            host.join()
        }
        val answers = heard.toByteArray().joinToString(" ") { "${it.toInt() and 0xFF}" }
        for (part in listOf("255 251 31 255 250 31 0 80 0 24 255 240", "255 251 24", "255 253 1", "255 252 99", "255 250 24 0 88 84 69 82 77", "114 111 111 116 13 0", "255 250 31 0 255 255 0 24 255 240")) assertTrue("$part in $answers", part in answers)
    }

    @Test
    fun `reads the list of shares`() {
        val names = listOf(Triple("Media", 0, "Films, Müsik"), Triple("IPC$", 0x80000003.toInt(), "Remote IPC"), Triple("C$", 0x80000000.toInt(), ""))
        val stub = ByteBuffer.allocate(2000).order(ByteOrder.LITTLE_ENDIAN)
        stub.putInt(1).putInt(1).putInt(0x20000).putInt(3).putInt(0x20004).putInt(3)
        names.forEachIndexed { index, (_, type, _) -> stub.putInt(0x20008 + index * 8).putInt(type).putInt(0x2000C + index * 8) }
        for ((name, _, remark) in names) for (text in listOf(name, remark)) {
            stub.putInt(text.length + 1).putInt(0).putInt(text.length + 1)
            "$text\u0000".forEach { stub.putShort(it.code.toShort()) }
            while (stub.position() % 4 != 0) stub.put(0)
        }
        stub.putInt(3).putInt(0).putInt(0)
        val body = stub.array().copyOf(stub.position())
        fun piece(content: ByteArray, flags: Int) = ByteBuffer.allocate(24 + content.size).order(ByteOrder.LITTLE_ENDIAN).put(5).put(0).put(2).put(flags.toByte()).putInt(0x10).putShort((24 + content.size).toShort()).putShort(0).putInt(2).putInt(content.size).putInt(0).put(content).array()
        val whole = piece(body, 3)
        assertTrue(ShareList.isLast(whole))
        val shares = ShareList.parse(whole)
        assertEquals(names, shares.map { Triple(it.name, it.type, it.remark) })
        assertEquals("Windows shows its own shares for administrators too", listOf("Media", "C$"), shares.filter { it.isFolder }.map { it.name })
        // The same in two pieces, cut in the middle of a name.
        val first = piece(body.copyOf(90), 1)
        assertFalse(ShareList.isLast(first))
        val both = first + piece(body.copyOfRange(90, body.size), 2)
        assertTrue(ShareList.isLast(both))
        assertEquals(shares, ShareList.parse(both))
        for (length in 0..<whole.size) runCatching { ShareList.parse(whole.copyOf(length)) }.onFailure { assertTrue("$length: $it", it is IOException) }
    }

    @Test
    fun `understands the addresses that people paste`() {
        fun read(text: String, kind: RemoteKind = RemoteKind.SFTP) = Remote.parse(text, kind)
        assertEquals(Remote("", RemoteKind.SFTP, "nas.local", 2222, user = "me", path = "/media/tv shows"), read("sftp://me@nas.local:2222/media/tv%20shows"))
        assertEquals(Remote("", RemoteKind.SMB, "nas", path = "/Public/Films"), read("\\\\nas\\Public\\Films"))
        assertEquals("p@ss:word", read("ftp://me:p%40ss%3Aword@10.0.0.5")!!.password)
        assertEquals(990 to Protection.TLS, read("ftps://10.0.0.5")!!.run { port to protection })
        for (link in listOf("ftp://me@nas:2121", "ftpes://me@nas:2121/films", "ftps://nas", "http://nas:8080/dav", "https://nas", "smb://nas/media", "sftp://me@[fe80::1]:2222", "ssh://me@nas")) assertEquals(link, read(link)!!.address)
        assertEquals(Triple(RemoteKind.WEBDAV, 80, Protection.NONE), read("http://10.0.0.5/dav/")!!.run { Triple(kind, port, protection) })
        assertEquals("fe80::1" to 22, read("fe80::1%wlan0")!!.run { host to port })
        assertEquals("2001:db8::5" to 2200, read("ssh://[2001:db8::5]:2200")!!.run { host to port })
        assertEquals("nas" to 23, read("nas:23", RemoteKind.TELNET)!!.run { host to port })
        for (wrong in listOf("", "two words", "gopher://x", "nas:99999", "://", "nas:abc")) assertNull(wrong, read(wrong))
        assertEquals("sftp://me@nas.local:2222/media", read("sftp://me:secret@nas.local:2222/media/")!!.address)
        assertEquals("ftps://nas", read("ftps://nas")!!.address)
    }

    @Test
    fun `saves secrets only in hidden form`() {
        val remote = Remote("7", RemoteKind.FTP, "nas", 2121, "Attic", "me", "secret", path = "/a", protection = Protection.UPGRADE, privateKey = "KEY", passphrase = "phrase", trusted = "AA")
        val text = remote.toJson { it.reversed() }.toString()
        for (secret in listOf("\"secret\"", "\"KEY\"", "\"phrase\"")) assertFalse(secret in text)
        assertEquals(remote, Remote.fromJson(JSONObject(text)) { it.reversed() })
        assertEquals("The phone's own key is gone", "", Remote.fromJson(JSONObject(text)) { null }!!.password)
    }

    @Test
    fun `paths stay below the root`() {
        assertEquals("/a/b", Paths.resolve("/a", "b"))
        assertEquals("/c", Paths.resolve("/a", "../../../c"))
        assertEquals("/", Paths.parent("/a"))
        assertEquals("/a", Paths.parent("/a/b/"))
        for (name in listOf("", ".", "..", "a/b", "a\\b")) assertFalse(name, Paths.isName(name))
        assertEquals("100% of ü/", decodePercent("100% of %C3%BC%2F"))
        assertEquals("a%20%25%C3%BC", encodePercent("a %ü"))
    }

    @Test
    fun `suggests addresses that fit`() {
        val servers = listOf(NearbyServer("192.168.1.20", 22, RemoteKind.SSH, software = "OpenSSH 9.6"), NearbyServer("192.168.1.20", 2222, RemoteKind.SFTP), NearbyServer("192.168.1.30", 445, RemoteKind.SMB, name = "NAS"))
        val devices = listOf(AddressHints.Device("192.168.1.20", "Workstation", true), AddressHints.Device("192.168.1.31", "Nabu speaker", true), AddressHints.Device("192.168.1.32", "Old NAS", false))
        fun hints(typed: String, kind: RemoteKind = RemoteKind.SSH) = AddressHints.of(typed, kind, servers, devices, listOf("example.org", "192.168.1.32")).map { it.host }
        assertEquals("Without a hint only what fits or was used", listOf("192.168.1.20", "example.org", "192.168.1.32"), hints(""))
        assertEquals(listOf("192.168.1.30", "192.168.1.31", "192.168.1.32"), hints("na", RemoteKind.SMB))
        assertEquals(listOf("192.168.1.20", "192.168.1.32", "192.168.1.31"), hints("192.168.1."))
        assertEquals(listOf("192.168.1.20"), hints("ssh://me@work"))
        assertEquals(emptyList<String>(), hints("elsewhere"))
        assertEquals("What is complete needs no help", emptyList<String>(), hints("example.org"))
        AddressHints.of("", RemoteKind.SFTP, servers, devices, emptyList()).single().let { assertEquals(Triple("Workstation", 2222, "192.168.1.20:2222"), Triple(it.title, it.port, it.detail)) }
    }

    @Test
    fun `finds servers by what they say`() {
        val ssh = sshServer()
        try {
            ftpServer().use { ftp ->
                Dav("").use { dav ->
                    assertEquals(listOf(RemoteKind.SSH, RemoteKind.SFTP), Discovery.look("127.0.0.1", ssh.port, NetBinder.Default).map { it.kind })
                    assertEquals(listOf(RemoteKind.FTP), Discovery.look("127.0.0.1", ftp.actualPort, NetBinder.Default).map { it.kind })
                    assertTrue(Discovery.look("127.0.0.1", dav.server.address.port, NetBinder.Default).isEmpty())
                }
            }
        } finally {
            ssh.stop(true)
        }
    }
}
