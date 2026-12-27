package io.github.tamilselvanmsr.networktools.core.remote

import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.FileSystem
import java.nio.file.Path
import java.security.KeyPair
import java.security.MessageDigest
import java.security.Provider
import java.security.PublicKey
import java.time.Duration
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import org.apache.sshd.common.config.keys.AuthorizedKeyEntry
import org.apache.sshd.common.config.keys.KeyUtils
import org.apache.sshd.common.config.keys.PublicKeyEntryResolver
import org.apache.sshd.common.digest.BuiltinDigests
import org.apache.sshd.common.file.FileSystemFactory
import org.apache.sshd.common.keyprovider.KeyPairProvider
import org.apache.sshd.common.session.Session
import org.apache.sshd.common.session.SessionContext
import org.apache.sshd.common.session.SessionHeartbeatController
import org.apache.sshd.common.session.SessionListener
import org.apache.sshd.common.util.io.PathUtils
import org.apache.sshd.common.util.security.AbstractSecurityProviderRegistrar
import org.apache.sshd.common.util.security.SecurityUtils
import org.apache.sshd.common.util.security.eddsa.bouncycastle.BouncyCastleEdDSASupport
import org.apache.sshd.common.util.security.eddsa.generic.EdDSASupport
import org.apache.sshd.core.CoreModuleProperties
import org.apache.sshd.server.Environment
import org.apache.sshd.server.ExitCallback
import org.apache.sshd.server.Signal
import org.apache.sshd.server.SignalListener
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.password.PasswordAuthenticator
import org.apache.sshd.server.auth.pubkey.PublickeyAuthenticator
import org.apache.sshd.server.channel.ChannelSession
import org.apache.sshd.server.command.Command
import org.apache.sshd.server.command.CommandFactory
import org.apache.sshd.server.session.ServerSession
import org.apache.sshd.server.shell.ShellFactory
import org.apache.sshd.sftp.server.SftpFileSystemAccessor
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.apache.sshd.sftp.server.SftpSubsystemProxy

/** A command line on this device. */
interface LocalShell : Shell {
    /** Waits for the end of it. @return how it ended, 0 when all is well */
    fun await(): Int
}

/** How this device runs commands. */
interface LocalShells {
    /** Where people arrive. */
    val home: Path

    /** With a terminal. @param command null for the command line itself */
    fun open(command: String?, columns: Int, rows: Int): LocalShell

    /** Without one, so that the output arrives byte for byte. */
    fun run(command: String): Process
}

/**
 * An SSH server, so that computers can get at this device's command line and files.
 *
 * @param password empty lets nobody in by password
 * @param keys public keys that may log in, besides the [Guests]
 * @param isWelcome decides by the address of this side that somebody has reached
 */
class SshHost(
    private val shells: LocalShells, private val port: Int, private val user: String, private val password: String, keys: List<String>, hostKey: KeyPair, address: String? = null,
    private val isWelcome: (InetAddress) -> Boolean = { true }, private val onEvent: (ServerEvent) -> Unit = {},
) : AutoCloseable {
    private val mistakes = ConcurrentHashMap<InetAddress, Pair<Int, Long>>()
    private val guests = Guests(shells.home)
    private val hasKeys: Boolean
    private val server: SshServer
    val actualPort: Int get() = server.port
    val clientCount: Int get() = server.activeSessions.count { it.isAuthenticated }

    init {
        OwnCurves.install()
        // On a phone, the usual setting leads nowhere.
        PathUtils.setUserHomeFolderResolver { shells.home }
        val known = keys.mapNotNull(::keyIn)
        server = SshServer.setUpDefaultServer()
        server.host = address
        server.port = port
        server.keyPairProvider = KeyPairProvider.wrap(hostKey)
        CoreModuleProperties.SERVER_IDENTIFICATION.set(server, "NetworkTools")
        CoreModuleProperties.IDLE_TIMEOUT.set(server, Duration.ZERO)
        CoreModuleProperties.NIO2_READ_TIMEOUT.set(server, Duration.ZERO)
        CoreModuleProperties.AUTH_TIMEOUT.set(server, Duration.ofMinutes(2))
        CoreModuleProperties.MAX_AUTH_REQUESTS.set(server, 8)
        // Whoever has gone without a word is noticed.
        server.setSessionHeartbeat(SessionHeartbeatController.HeartbeatType.IGNORE, Duration.ofSeconds(30))
        server.passwordAuthenticator = if (password.isEmpty()) null else PasswordAuthenticator { name, given, session -> judge(session, same(name, user) and same(given, password), "a wrong name or password") }
        server.publickeyAuthenticator = PublickeyAuthenticator { name, key, session ->
            // Programs offer every key they have, so an unknown one is no attack.
            !isLockedOut(session) && same(name, user) && (known + guests.list().mapNotNull(::keyIn)).any { KeyUtils.compareKeys(it, key) }
        }
        hasKeys = known.isNotEmpty()
        server.keyboardInteractiveAuthenticator = null
        server.shellFactory = ShellFactory { Program(null) }
        server.commandFactory = CommandFactory { _, command -> Program(command) }
        server.subsystemFactories = listOf(SftpSubsystemFactory().apply {
            fileSystemAccessor = object : SftpFileSystemAccessor {
                override fun resolveLocalFilePath(subsystem: SftpSubsystemProxy, rootDir: Path?, remotePath: String): Path {
                    // Paths without a "/" in front would begin where this program happens to run.
                    val path = super.resolveLocalFilePath(subsystem, shells.home, remotePath)
                    // The library changes nothing below a symbolic link. On a phone, there is one on the way to every file.
                    val folder = path.parent?.let { runCatching { it.toRealPath() }.getOrNull() } ?: return path
                    return folder.resolve(path.fileName)
                }
            }
        })
        server.fileSystemFactory = object : FileSystemFactory {
            override fun getUserHomeDir(session: SessionContext?): Path = shells.home
            override fun createFileSystem(session: SessionContext?): FileSystem = shells.home.fileSystem
        }
        server.addSessionListener(object : SessionListener {
            override fun sessionCreated(session: Session) {
                val own = (session.ioSession.localAddress as? InetSocketAddress)?.address
                if (own == null || !isWelcome(own) || isLockedOut(session)) session.close(true)
            }

            override fun sessionEvent(session: Session, event: SessionListener.Event) {
                if (event == SessionListener.Event.Authenticated) note(session, "Logged in")
            }

            override fun sessionClosed(session: Session) {
                if (session.isAuthenticated) note(session, "Left")
            }
        })
    }

    /** Fails when somebody else uses the port. */
    fun start() {
        if (password.isEmpty() && !hasKeys && guests.list().isEmpty()) throw IOException("Nobody could log in. Allow a password or a key.")
        server.start()
    }

    override fun close() = runCatching { server.stop(true) }.let { }

    private fun keyIn(line: String): PublicKey? = runCatching { AuthorizedKeyEntry.parseAuthorizedKeyEntry(line).resolvePublicKey(null, PublicKeyEntryResolver.IGNORING) }.getOrNull()
    private fun same(one: String, two: String) = MessageDigest.isEqual(one.toByteArray(), two.toByteArray())
    private fun peer(session: SessionContext): InetAddress? = (session.remoteAddress as? InetSocketAddress)?.address
    private fun note(session: SessionContext, text: String, isProblem: Boolean = false) = onEvent(ServerEvent(System.currentTimeMillis(), peer(session)?.hostAddress.orEmpty().substringBefore('%').removePrefix("::ffff:"), text, isProblem))

    private fun isLockedOut(session: SessionContext): Boolean {
        val (count, since) = peer(session)?.let(mistakes::get) ?: return false
        return count >= MOST_MISTAKES && System.nanoTime() - since < PAUSE_NS
    }

    /** Whoever guesses has to wait after a few tries. */
    private fun judge(session: SessionContext, isRight: Boolean, what: String): Boolean {
        val peer = peer(session) ?: return false
        if (isLockedOut(session)) return false
        if (isRight) {
            mistakes.remove(peer)
            return true
        }
        val (count) = mistakes.compute(peer) { _, old -> (if (old == null || System.nanoTime() - old.second > PAUSE_NS) 1 else old.first + 1) to System.nanoTime() }!!
        note(session, if (count >= MOST_MISTAKES) "Locked out for a minute after $count wrong passwords" else "Turned away: $what", isProblem = true)
        return false
    }

    /** Connects somebody's terminal, or a single command, with a program on this device. */
    private inner class Program(private val command: String?) : Command {
        private lateinit var input: InputStream
        private lateinit var output: OutputStream
        private lateinit var errors: OutputStream
        private lateinit var exit: ExitCallback

        @Volatile
        private var stop: () -> Unit = {}
        override fun setInputStream(stream: InputStream) { input = stream }
        override fun setOutputStream(stream: OutputStream) { output = stream }
        override fun setErrorStream(stream: OutputStream) { errors = stream }
        override fun setExitCallback(callback: ExitCallback) { exit = callback }
        override fun destroy(channel: ChannelSession) = stop()

        override fun start(channel: ChannelSession, environment: Environment) {
            val session: ServerSession = channel.session
            note(session, if (command == null) "Opened a terminal" else "Ran ${command.take(200)}")
            val hasTerminal = environment.env.containsKey(Environment.ENV_TERM)
            if (command == null || hasTerminal) openShell(environment) else runPlain(command)
        }

        private fun openShell(environment: Environment) {
            fun number(name: String, usual: Int) = environment.env[name]?.toIntOrNull()?.takeIf { it in 1..1000 } ?: usual
            fun columns() = number(Environment.ENV_COLUMNS, 80)
            fun rows() = number(Environment.ENV_LINES, 24)
            val shell = shells.open(command, columns(), rows())
            val listener = SignalListener { _, _ -> runCatching { shell.resize(columns(), rows()) } }
            environment.addSignalListener(listener, Signal.WINCH)
            stop = {
                environment.removeSignalListener(listener)
                shell.closeQuietly()
            }
            pump(input, "ssh-in", {}) { bytes, count -> shell.send(bytes.copyOf(count)) }
            thread(name = "ssh-out", isDaemon = true) {
                copy(shell.input) { bytes, count -> give(output, bytes, count) }
                runCatching { exit.onExit(shell.await()) }
            }
        }

        private fun runPlain(command: String) {
            val process = shells.run(command)
            stop = process::destroy
            pump(input, "ssh-in", { process.outputStream.closeQuietly() }) { bytes, count -> give(process.outputStream, bytes, count) }
            val complaints = pump(process.errorStream, "ssh-err", {}) { bytes, count -> give(errors, bytes, count) }
            thread(name = "ssh-out", isDaemon = true) {
                copy(process.inputStream) { bytes, count -> give(output, bytes, count) }
                complaints.join()
                runCatching { exit.onExit(process.waitFor()) }
            }
        }

        private fun give(target: OutputStream, bytes: ByteArray, count: Int) {
            target.write(bytes, 0, count)
            target.flush()
        }

        private fun copy(source: InputStream, take: (ByteArray, Int) -> Unit) {
            val buffer = ByteArray(16 * 1024)
            try {
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    take(buffer, count)
                }
            } catch (_: Exception) {
                // One of the two sides has gone.
            }
        }

        private fun pump(source: InputStream, name: String, onEnd: () -> Unit, take: (ByteArray, Int) -> Unit) = thread(name = name, isDaemon = true) {
            copy(source, take)
            onEnd()
        }
    }

    companion object {
        private const val MOST_MISTAKES = 6
        private const val PAUSE_NS = 60_000_000_000L

        /** The way that `ssh` shows it. */
        fun fingerprint(hostKey: KeyPair): String = KeyUtils.getFingerPrint(BuiltinDigests.sha256, hostKey.public)
    }
}

/** Ed25519 and X25519 from the library that comes with the app. Android knows them only in its latest versions, and everything else better by itself. */
private object OwnCurves : AbstractSecurityProviderRegistrar("org.apache.sshd.security.provider.OwnCurves") {
    private const val PARTS = "org.bouncycastle.jcajce.provider.asymmetric.edec"

    @Suppress("DEPRECATION")
    private object Curves : Provider("OwnCurves", 1.0, "Ed25519 and X25519") {
        private fun readResolve(): Any = Curves

        init {
            for (name in listOf("EdDSA", "Ed25519")) {
                put("KeyFactory.$name", "$PARTS.KeyFactorySpi\$$name")
                put("KeyPairGenerator.$name", "$PARTS.KeyPairGeneratorSpi\$$name")
                put("Signature.$name", "$PARTS.SignatureSpi\$$name")
            }
            for (name in listOf("XDH", "X25519")) {
                put("KeyFactory.$name", "$PARTS.KeyFactorySpi\$$name")
                put("KeyPairGenerator.$name", "$PARTS.KeyPairGeneratorSpi\$$name")
                put("KeyAgreement.$name", "$PARTS.KeyAgreementSpi\$$name")
            }
        }
    }

    override fun getProviderName(): String = Curves.name
    override fun getSecurityProvider(): Provider = Curves
    override fun isSupported() = true
    override fun isNamedProviderUsed() = false
    override fun isSecurityEntitySupported(type: Class<*>, name: String): Boolean = Curves.getService(type.simpleName, name) != null
    override fun getEdDSASupport(): Optional<EdDSASupport<*, *>> = Optional.of(BouncyCastleEdDSASupport())

    private var isInstalled = false

    @Synchronized
    fun install() {
        if (isInstalled) return
        isInstalled = true
        // Android has a library of the same name, with half of it missing.
        SecurityUtils.setAPrioriDisabledProvider(SecurityUtils.BOUNCY_CASTLE, true)
        SecurityUtils.registerSecurityProvider(this)
    }
}
