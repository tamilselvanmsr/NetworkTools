package io.github.tamilselvanmsr.networktools.core.remote

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Base64

/** Questions that a server asks at the login, such as for a code from another device. Null gives up. */
typealias AskPerson = (title: String, questions: List<Pair<String, /** Whether the answer may be seen. */ Boolean>>) -> List<String>?

/** One login on an SSH server. Terminals and file lists are channels in it. */
class SshLogin(private val remote: Remote, private val timeoutMs: Int = 20_000, private val ask: AskPerson = { _, _ -> null }) : AutoCloseable {
    private val session: Session
    val isAlive: Boolean get() = session.isConnected

    /** Like "OpenSSH_9.6". */
    val software: String get() = session.serverVersion.orEmpty().removePrefix("SSH-2.0-")

    init {
        val ssh = JSch()
        val keys = Keys()
        ssh.hostKeyRepository = keys
        try {
            if (remote.privateKey.isNotBlank()) ssh.addIdentity("key", remote.privateKey.trim().plus("\n").toByteArray(), null, remote.passphrase.takeIf { it.isNotEmpty() }?.toByteArray())
        } catch (error: JSchException) {
            throw IOException("The private key cannot be read. Is it complete, and is the passphrase right?", error)
        }
        session = ssh.getSession(remote.user.ifEmpty { "root" }, remote.host, remote.port)
        session.setConfig("StrictHostKeyChecking", "yes")
        session.setConfig("PreferredAuthentications", "publickey,password,keyboard-interactive")
        // Older routers and boxes know nothing newer. What both sides know that is better still wins.
        for ((name, more) in listOf("server_host_key" to "ssh-rsa", "PubkeyAcceptedAlgorithms" to "ssh-rsa", "kex" to "diffie-hellman-group14-sha1", "cipher.s2c" to CIPHERS, "cipher.c2s" to CIPHERS)) {
            session.setConfig(name, (session.getConfig(name).orEmpty().split(',') + more.split(',')).filter { it.isNotEmpty() }.distinct().joinToString(","))
        }
        session.userInfo = Person()
        if (remote.password.isNotEmpty()) session.setPassword(remote.password.toByteArray())
        session.setServerAliveInterval(30_000)
        session.serverAliveCountMax = 4
        try {
            session.connect(timeoutMs)
        } catch (error: JSchException) {
            session.disconnect()
            throw keys.refused ?: explained(error)
        }
    }

    private fun explained(error: JSchException): IOException {
        val text = error.message.orEmpty()
        val cause = error.cause
        return when {
            text.contains("Auth fail", ignoreCase = true) || text.contains("Auth cancel", ignoreCase = true) || text.contains("Too many authentication", ignoreCase = true) -> LoginRefused("The server refused the login. Check the name and the password or key.")
            text.contains("Algorithm negotiation", ignoreCase = true) -> IOException("The server and this app know no common way to encrypt. $text")
            text.contains("timeout", ignoreCase = true) || text.contains("timed out", ignoreCase = true) -> java.net.SocketTimeoutException()
            cause is IOException -> cause
            text.contains("connection is closed", ignoreCase = true) || text.contains("End of IO", ignoreCase = true) -> IOException("The server closed the connection. It may be busy or keep strangers out.")
            else -> IOException(text.removePrefix("java.net.").ifEmpty { "The connection failed" }, error)
        }
    }

    /** Knows one key: the one that somebody has agreed to. */
    private inner class Keys : HostKeyRepository {
        var refused: UntrustedServer? = null
        override fun check(host: String, key: ByteArray): Int {
            val shown = fingerprint(key)
            if (shown == remote.trusted) return HostKeyRepository.OK
            refused = UntrustedServer(remote.host, "${typeOf(key)} key", shown, remote.trusted, if (remote.trusted.isEmpty()) "First connection to this server" else "The key is another one than before")
            return if (remote.trusted.isEmpty()) HostKeyRepository.NOT_INCLUDED else HostKeyRepository.CHANGED
        }

        override fun add(key: HostKey?, person: UserInfo?) = Unit
        override fun remove(host: String?, type: String?) = Unit
        override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
        override fun getKnownHostsRepositoryID() = "this app"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }

    private inner class Person : UserInfo, UIKeyboardInteractive {
        /** The saved password answers once. After that the server has refused it. */
        private var isPasswordUsed = false
        override fun getPassphrase(): String? = null
        override fun getPassword(): String? = null
        override fun promptPassword(message: String?) = false
        override fun promptPassphrase(message: String?) = false
        override fun promptYesNo(message: String?) = false
        override fun showMessage(message: String?) = Unit
        override fun promptKeyboardInteractive(destination: String?, name: String?, instruction: String?, prompt: Array<String>, echo: BooleanArray): Array<String>? {
            if (prompt.isEmpty()) return emptyArray()
            if (prompt.size == 1 && !echo[0] && !isPasswordUsed && remote.password.isNotEmpty() && prompt[0].contains("password", ignoreCase = true)) {
                isPasswordUsed = true
                return arrayOf(remote.password)
            }
            return ask(listOf(name, instruction).filter { !it.isNullOrBlank() }.joinToString("\n"), prompt.mapIndexed { index, question -> question.trim() to echo[index] })?.toTypedArray()
        }
    }

    fun shell(columns: Int, rows: Int): Shell = ShellChannel((channel("shell") as ChannelShell).apply {
        setPtyType("xterm-256color", columns, rows, 0, 0)
        setEnv("LANG", "en_US.UTF-8")
    })

    /** Runs one command without a terminal. @return what it says, and how it ended */
    fun run(command: String, input: ByteArray = ByteArray(0)): Pair<String, Int> {
        val channel = channel("exec") as ChannelExec
        channel.setCommand(command)
        channel.inputStream = input.inputStream()
        val answer = channel.inputStream
        try {
            channel.connect(15_000)
            val text = answer.readBytes().toString(Charsets.UTF_8)
            // The code comes shortly after the last words.
            for (turn in 1..50) if (channel.isClosed) break else Thread.sleep(20)
            return text to channel.exitStatus
        } catch (error: JSchException) {
            throw IOException("The server runs no commands", error)
        } finally {
            channel.disconnect()
        }
    }

    /** Lets a key log in from now on, like `ssh-copy-id`. */
    fun admit(publicKey: String) {
        val (text, _) = run(ADMIT, "$publicKey\n".toByteArray())
        if (!text.contains(ADMITTED)) throw IOException("The server did not take the key. This works on Linux, macOS and similar systems. Elsewhere, add the public key by hand.")
    }

    internal fun channel(type: String): com.jcraft.jsch.Channel = try {
        session.openChannel(type)
    } catch (error: JSchException) {
        throw explained(error)
    }

    private class ShellChannel(private val channel: ChannelShell) : Shell {
        override val input: InputStream = channel.inputStream
        private val output = channel.outputStream

        init {
            try {
                channel.connect(15_000)
            } catch (error: JSchException) {
                throw IOException("The server gives no terminal: ${error.message}", error)
            }
        }

        override fun send(bytes: ByteArray) {
            output.write(bytes)
            output.flush()
        }

        override fun resize(columns: Int, rows: Int) = channel.setPtySize(columns, rows, 0, 0)
        override fun close() = channel.disconnect()
    }

    override fun close() = session.disconnect()

    companion object {
        private const val ADMITTED = "key-is-in"

        /** Reads the key from its input. Adds it once, on a line of its own, where only the owner can read it. */
        private const val ADMIT = "exec sh -c 'umask 077; f=\"\$HOME/.ssh/authorized_keys\"; mkdir -p \"\$HOME/.ssh\" && touch \"\$f\" && read -r key && " +
            "{ grep -qxF \"\$key\" \"\$f\" || { [ -z \"\$(tail -c 1 \"\$f\")\" ] || echo; echo \"\$key\"; } >> \"\$f\"; } && echo $ADMITTED'"
        private const val CIPHERS = "chacha20-poly1305@openssh.com,aes128-cbc"

        init {
            useOwnCurves()
        }

        /** Android has these only in its latest versions, so the library that comes with the app does them everywhere. */
        internal fun useOwnCurves() {
            for ((name, type) in listOf("xdh" to "XDH", "keypairgen.eddsa" to "KeyPairGenEdDSA", "ssh-ed25519" to "SignatureEd25519", "ssh-ed448" to "SignatureEd448")) JSch.setConfig(name, "com.jcraft.jsch.bc.$type")
        }

        /** The way `ssh` shows it: "SHA256:…". */
        fun fingerprint(key: ByteArray): String = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(key))

        private fun typeOf(key: ByteArray): String = runCatching { String(key, 4, java.nio.ByteBuffer.wrap(key).int) }.getOrDefault("host").removePrefix("ssh-").removePrefix("ecdsa-sha2-").let { if (it.startsWith("nistp")) "ECDSA" else it.uppercase() }
    }
}

/** What there is to know about a private key without using it. */
data class KeyFile(val kind: String, val bits: Int, val isLocked: Boolean) {
    companion object {
        /** Null when the text is no private key. */
        fun of(text: String): KeyFile? {
            if (!text.contains("PRIVATE KEY") && !text.startsWith("PuTTY")) return null
            val pair = runCatching { KeyPair.load(JSch(), text.trim().plus("\n").toByteArray(), null) }.getOrNull() ?: return null
            val kind = when (pair.keyType) {
                KeyPair.RSA -> "RSA"
                KeyPair.DSA -> "DSA"
                KeyPair.ECDSA -> "ECDSA"
                KeyPair.ED25519 -> "Ed25519"
                KeyPair.ED448 -> "Ed448"
                else -> ""
            }
            return KeyFile(kind, if (kind == "RSA" && !pair.isEncrypted) pair.keySize else 0, pair.isEncrypted).also { pair.dispose() }
        }
    }
}

/** A command line on another machine. */
interface Shell : AutoCloseable {
    /** What the other side writes. Ends when it hangs up. */
    val input: InputStream
    fun send(bytes: ByteArray)
    fun resize(columns: Int, rows: Int)
}

/** @param ownsLogin whether the login ends with this list of files */
class SftpFiles(private val login: SshLogin, private val ownsLogin: Boolean = true) : FileSpace {
    private val channel = (login.channel("sftp") as ChannelSftp).apply {
        try {
            connect(15_000)
        } catch (error: JSchException) {
            throw IOException("The server offers no file access (SFTP)", error)
        }
        // Keeps more requests under way, which matters over long distances.
        bulkRequests = 64
    }

    /** Some servers on Windows say "C:/Users/me", which would count as a name within the current folder. */
    override val home: String = "/" + act { channel.home }.trimStart('/')
    override val isAlive get() = channel.isConnected && login.isAlive

    private fun <T> act(block: () -> T): T = try {
        block()
    } catch (error: SftpException) {
        val text = error.message.orEmpty()
        throw when (error.id) {
            ChannelSftp.SSH_FX_NO_SUCH_FILE -> java.io.FileNotFoundException("There is nothing with this name")
            ChannelSftp.SSH_FX_PERMISSION_DENIED -> IOException("The server does not allow that")
            ChannelSftp.SSH_FX_FAILURE -> IOException(if (text.isEmpty() || text.endsWith("Failure")) "The server could not do that. The name may be taken, or the folder not empty." else text)
            else -> error.cause as? IOException ?: IOException(text.ifEmpty { "The server could not do that" }, error)
        }
    }

    /** The library takes these characters for wildcards. */
    private fun plain(path: String): String = path.replace(Regex("""[\\*?]""")) { "\\" + it.value }

    override fun list(path: String): List<RemoteFile> {
        val found = mutableListOf<Triple<String, SftpATTRS, String>>()
        act { channel.ls(plain(path)) { entry -> found += Triple(entry.filename, entry.attrs, entry.longname.orEmpty()); ChannelSftp.LsEntrySelector.CONTINUE } }
        return found.filter { Paths.isName(it.first) }.map { (name, attributes, line) ->
            val full = Paths.join(path, name)
            // A link is what it leads to.
            val real = if (attributes.isLink) runCatching { channel.stat(plain(full)) }.getOrNull() ?: attributes else attributes
            // "-rw-r--r-- 1 me users 17 Jan 1 file"
            val owner = line.split(Regex("\\s+")).takeIf { it.size > 4 }?.let { "${it[2]} ${it[3]}" }.orEmpty()
            RemoteFile(name, full, real.isDir, if (real.isDir) null else real.size, real.mTime.toLong().and(0xFFFFFFFFL) * 1000, "${attributes.permissionsString.orEmpty()}  $owner".trim(), attributes.isLink)
        }
    }

    override fun read(path: String, offset: Long): InputStream = act { channel.get(plain(path), null, offset) }
    override fun write(path: String, size: Long?): OutputStream = act { channel.put(plain(path), ChannelSftp.OVERWRITE) }
    override fun makeFolder(path: String) = act { channel.mkdir(path) }
    override fun delete(file: RemoteFile) = act { if (file.isFolder && !file.isLink) channel.rmdir(plain(file.path)) else channel.rm(plain(file.path)) }
    override fun rename(from: String, to: String) {
        // OpenSSH would replace the other file without a word.
        if (runCatching { channel.lstat(plain(to)) }.isSuccess) throw IOException("There is something with this name already")
        act { channel.rename(plain(from), plain(to)) }
    }

    override fun another(): FileSpace = SftpFiles(login, ownsLogin = false)

    override fun close() {
        channel.disconnect()
        if (ownsLogin) login.close()
    }
}
