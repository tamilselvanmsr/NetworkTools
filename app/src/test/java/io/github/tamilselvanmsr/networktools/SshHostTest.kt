package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.remote.Connector
import io.github.tamilselvanmsr.networktools.core.remote.Guests
import io.github.tamilselvanmsr.networktools.core.remote.KeyFile
import io.github.tamilselvanmsr.networktools.core.remote.KeyKind
import io.github.tamilselvanmsr.networktools.core.remote.LocalShell
import io.github.tamilselvanmsr.networktools.core.remote.LocalShells
import io.github.tamilselvanmsr.networktools.core.remote.LoginRefused
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import io.github.tamilselvanmsr.networktools.core.remote.RemoteKind
import io.github.tamilselvanmsr.networktools.core.remote.ServerEvent
import io.github.tamilselvanmsr.networktools.core.remote.SshHost
import io.github.tamilselvanmsr.networktools.core.remote.SshKey
import io.github.tamilselvanmsr.networktools.core.remote.SshLogin
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The phone as an SSH server, and the keys to get into it. */
class SshHostTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val hostKey = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val events = CopyOnWriteArrayList<ServerEvent>()

    /** Answers in capitals. "?" asks for the size of the window, and "!" ends it. */
    private class Parrot(private var columns: Int, private var rows: Int) : LocalShell {
        private val end = CompletableFuture<Int>()
        private val mouth = PipedOutputStream()
        override val input: InputStream = PipedInputStream(mouth, 65536)
        override fun send(bytes: ByteArray) {
            for (byte in bytes) when (byte.toInt().toChar()) {
                '?' -> mouth.write("$columns x $rows;".toByteArray())
                '!' -> close()
                else -> mouth.write(byte.toInt().toChar().uppercaseChar().code)
            }
            mouth.flush()
        }

        override fun resize(columns: Int, rows: Int) {
            this.columns = columns
            this.rows = rows
        }

        override fun await(): Int = end.get()
        override fun close() {
            mouth.close()
            end.complete(3)
        }
    }

    private val shells = object : LocalShells {
        override val home: Path get() = folder.root.toPath()
        override fun open(command: String?, columns: Int, rows: Int): LocalShell = Parrot(columns, rows)
        override fun run(command: String): Process = ProcessBuilder(if (File.separatorChar == '\\') listOf("cmd", "/c", command) else listOf("sh", "-c", command)).directory(folder.root).start()
    }

    private fun host(password: String = "secret", keys: List<String> = emptyList(), isWelcome: Boolean = true) = SshHost(shells, 0, "phone", password, keys, hostKey, "127.0.0.1", { isWelcome }) { events += it }.apply { start() }
    private fun remote(host: SshHost, kind: RemoteKind = RemoteKind.SSH) = Remote("1", kind, "127.0.0.1", host.actualPort, user = "phone", password = "secret", trusted = SshHost.fingerprint(hostKey))
    private fun InputStream.until(text: String): String = buildString { while (!contains(text)) append(this@until.read().also { assertTrue("Ended after $this", it >= 0) }.toChar()) }

    @Test
    fun `offers a terminal, commands and files`() = host().use { host ->
        val (shell, software) = Connector.shell(remote(host), 100, 30)
        shell.use {
            assertTrue(software, software.contains("NetworkTools"))
            it.send("hello?".toByteArray())
            assertEquals("HELLO100 x 30;", it.input.until(";"))
            it.resize(40, 12)
            Thread.sleep(300)
            it.send("?".toByteArray())
            assertEquals("40 x 12;", it.input.until(";"))
            it.send("!".toByteArray())
            assertEquals("The end of the program ends the terminal", -1, it.input.read())
        }
        SshLogin(remote(host)).use {
            val (text, code) = it.run("echo one two")
            assertEquals("one two", text.trim())
            assertEquals(0, code)
            assertEquals("How a command ends gets through", 7, it.run("exit 7").second)
        }
        Connector.files(remote(host, RemoteKind.SFTP)).use { files ->
            assertEquals("People arrive in the home folder", folder.root.canonicalFile, File(if (File.separatorChar == '\\') files.home.trimStart('/') else files.home).canonicalFile)
            val path = files.home.trimEnd('/') + "/a file.bin"
            val content = ByteArray(300_000) { (it * 7).toByte() }
            files.write(path, content.size.toLong()).use { it.write(content) }
            assertTrue(content.contentEquals(File(folder.root, "a file.bin").readBytes()))
            assertTrue(content.contentEquals(files.read(path).use { it.readBytes() }))
            assertEquals(listOf("a file.bin"), files.list(files.home).map { it.name })
            files.makeFolder("${files.home}/sub")
            files.rename(path, "${files.home}/sub/b.bin")
            // Some computers let only administrators make links.
            val link = runCatching { Files.createSymbolicLink(File(folder.root, "link").toPath(), File(folder.root, "sub").toPath()) }.isSuccess
            files.delete(files.list(files.home + if (link) "/link" else "/sub").single())
            assertEquals(0, File(folder.root, "sub").list()?.size)
        }
        assertTrue("$events", events.any { it.text == "Logged in" } && events.any { it.text == "Opened a terminal" } && events.any { it.text == "Ran echo one two" })
    }

    @Test
    fun `lets in nobody without the right login`() {
        host().use { host ->
            assertThrows(LoginRefused::class.java) { SshLogin(remote(host).copy(password = "wrong")) }
            assertThrows(LoginRefused::class.java) { SshLogin(remote(host).copy(user = "root")) }
            assertThrows(LoginRefused::class.java) { SshLogin(remote(host).copy(password = "")) }
            SshLogin(remote(host)).close()
            // The right one has wiped the slate clean. Now somebody guesses.
            for (guess in 1..6) assertThrows(IOException::class.java) { SshLogin(remote(host).copy(password = "guess$guess")) }
            assertThrows("Even the right password has to wait now", IOException::class.java) { SshLogin(remote(host)) }
            assertTrue("$events", events.any { it.isProblem && it.text.startsWith("Locked out") })
        }
        host(isWelcome = false).use { host -> assertThrows(IOException::class.java) { SshLogin(remote(host)) } }
        assertThrows("No password and no key, no server", IOException::class.java) { host(password = "") }
    }

    @Test
    fun `makes keys that open the door`() {
        for (kind in KeyKind.entries) for (passphrase in listOf("", "open sesame")) {
            // One long key is enough, they take seconds.
            if (kind == KeyKind.RSA && passphrase.isEmpty()) continue
            val key = SshKey.make(kind, "My phone", passphrase)
            assertTrue(key.publicKey, SshKey.isPublic(key.publicKey) && key.publicKey.endsWith(" My-phone"))
            assertEquals(passphrase.isNotEmpty(), key.isLocked)
            assertEquals(kind.label, KeyFile.of(key.privateKey)?.kind)
            assertTrue(key.fingerprint, key.fingerprint.matches(Regex("SHA256:[A-Za-z0-9+/]{43}")))
            assertEquals("The same after reading it back", key.publicKey, SshKey.read(key.privateKey, "My phone", passphrase).publicKey)
            host(password = "", keys = listOf("# a remark", key.publicKey)).use { host ->
                val login = remote(host).copy(password = "", privateKey = key.privateKey, passphrase = passphrase)
                SshLogin(login).use { assertTrue(it.isAlive) }
                assertThrows("Only for this user", LoginRefused::class.java) { SshLogin(login.copy(user = "root")) }
                val other = SshKey.make(KeyKind.ED25519, "other", "")
                assertThrows("Another key does not fit", LoginRefused::class.java) { SshLogin(login.copy(privateKey = other.privateKey, passphrase = "")) }
            }
        }
    }

    @Test
    fun `takes the keys that ssh-copy-id leaves behind`() {
        val key = SshKey.make(KeyKind.ED25519, "laptop", "")
        val other = SshKey.make(KeyKind.ED25519, "other", "")
        val guests = Guests(folder.root.toPath())
        val file = File(folder.root, ".ssh/authorized_keys")
        assertEquals(emptyList<String>(), guests.list())
        host().use { host ->
            val login = remote(host).copy(password = "", privateKey = key.privateKey)
            assertThrows(LoginRefused::class.java) { SshLogin(login) }
            file.parentFile!!.mkdirs()
            file.writeText("# mine\n\n${key.publicKey}\ncommand=\"date\" ${other.publicKey}\n")
            SshLogin(login).use { assertTrue("Without starting the server again", it.isAlive) }
            assertThrows("Meant for one command only", LoginRefused::class.java) { SshLogin(login.copy(privateKey = other.privateKey)) }
        }
        assertEquals(listOf(key.publicKey), guests.list())
        host(password = "").close()
        guests.set(listOf(other.publicKey))
        assertEquals(listOf("# mine", "", "command=\"date\" ${other.publicKey}", other.publicKey), file.readLines())
        guests.set(emptyList())
        assertEquals(emptyList<String>(), guests.list())
    }

    @Test
    fun `keeps keys and refuses what is none`() {
        val key = SshKey.make(KeyKind.ED25519, "Büro / Laptop", "")
        val json = key.toJson { it.reversed() }.toString()
        assertFalse("The private half is never written down as it is", "PRIVATE KEY" in json)
        assertEquals(key, SshKey.fromJson(JSONObject(json)) { it.reversed() })
        assertNull("Lost with the phone's own keys", SshKey.fromJson(JSONObject(json)) { null })
        assertEquals("id_ed25519_B-ro-Laptop", key.fileName)
        assertThrows(IOException::class.java) { SshKey.read("hello", "x") }
        assertThrows(IOException::class.java) { SshKey.read(key.publicKey, "x") }
        for (text in listOf("", "ssh-ed25519", "ssh-ed25519 AAAA", "ssh-rsa " + key.publicKey.split(' ')[1], key.publicKey + "\n" + key.publicKey)) assertFalse(text, SshKey.isPublic(text))
    }
}
