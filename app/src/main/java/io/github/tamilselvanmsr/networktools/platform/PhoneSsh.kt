package io.github.tamilselvanmsr.networktools.platform

import android.util.Base64
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.remote.Guests
import io.github.tamilselvanmsr.networktools.core.remote.LocalShells
import io.github.tamilselvanmsr.networktools.core.remote.ServerEvent
import io.github.tamilselvanmsr.networktools.core.remote.SshHost
import io.github.tamilselvanmsr.networktools.core.remote.SshKey
import java.io.IOException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** The keys that somebody has made or brought along. The private halves are encrypted with a key that never leaves the phone. */
class KeyBook(private val store: Store) {
    private val vault = Vault("ssh-keys")
    private val lock = Mutex()
    private val kept = MutableStateFlow<List<SshKey>?>(null)

    /** The newest first. Null until they have been read. */
    val all: StateFlow<List<SshKey>?> = kept

    suspend fun load(): List<SshKey> = lock.withLock { read() }

    private suspend fun read(): List<SshKey> = kept.value ?: withContext(Dispatchers.IO) {
        val array = runCatching { JSONArray(store.text(NAME, "[]")) }.getOrDefault(JSONArray())
        (0..<array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { SshKey.fromJson(it, vault::reveal) } }
    }.also { kept.value = it }

    private suspend fun change(edit: (List<SshKey>) -> List<SshKey>) = lock.withLock {
        val next = edit(read())
        withContext(Dispatchers.IO) { store.setText(NAME, JSONArray(next.map { it.toJson(vault::hide) }).toString()) }
        kept.value = next
    }

    /** The same key is kept only once. @return the one that is in the list now */
    suspend fun add(key: SshKey): SshKey {
        load().firstOrNull { it.fingerprint == key.fingerprint && it.isLocked == key.isLocked }?.let { return it }
        change { listOf(key) + it }
        return key
    }

    suspend fun rename(id: String, name: String) = change { all -> all.map { if (it.id == id) it.copy(name = name) else it } }
    suspend fun forget(id: String) = change { all -> all.filterNot { it.id == id } }

    private companion object {
        const val NAME = "ssh.keys"
    }
}

data class SshSettings(
    val port: Int, val user: String, val password: String, val takesPassword: Boolean,
    /** Identifiers of keys on this phone that may log in. */
    val keys: Set<String>,
)

/** This phone's own SSH server. */
class PhoneSsh(private val store: Store, private val shells: LocalShells, private val book: KeyBook, private val addresses: OwnAddresses) {
    private val vault = Vault("ssh-server")

    /** They count at once, also while the server is running. */
    val guests = Guests(shells.home)
    private var server: SshHost? = null
    private val current = MutableStateFlow(ServerState())
    val state: StateFlow<ServerState> = current
    private val log = MutableStateFlow<List<ServerEvent>>(emptyList())

    /** The latest first. */
    val events: StateFlow<List<ServerEvent>> = log
    val clients: Int get() = server?.clientCount ?: 0

    fun settings() = SshSettings(
        store.text("sshd.port").toIntOrNull() ?: 8022, store.text("sshd.user", "phone"), store.text("sshd.password").let { if (it.isEmpty()) null else vault.reveal(it) } ?: newPassword(12).also { store.setText("sshd.password", vault.hide(it)) },
        store.flag("sshd.takes-password", true), store.lines("sshd.keys").toSet(),
    )

    fun save(settings: SshSettings) {
        store.setText("sshd.port", "${settings.port}")
        store.setText("sshd.user", settings.user)
        store.setText("sshd.password", vault.hide(settings.password))
        store.setFlag("sshd.takes-password", settings.takesPassword)
        store.setLines("sshd.keys", settings.keys.toList())
    }

    /** What this server shows to those who come. It stays the same, so that they notice when somebody else answers. */
    private fun hostKey(): KeyPair {
        store.text(HOST_KEY).split(' ').takeIf { it.size == 2 }?.let { (open, hidden) ->
            runCatching {
                val factory = KeyFactory.getInstance("EC")
                return KeyPair(factory.generatePublic(X509EncodedKeySpec(Base64.decode(open, Base64.NO_WRAP))), factory.generatePrivate(PKCS8EncodedKeySpec(Base64.decode(vault.reveal(hidden)!!, Base64.NO_WRAP))))
            }
        }
        val made = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        store.setText(HOST_KEY, Base64.encodeToString(made.public.encoded, Base64.NO_WRAP) + " " + vault.hide(Base64.encodeToString(made.private.encoded, Base64.NO_WRAP)))
        return made
    }

    suspend fun start(settings: SshSettings) {
        val keys = book.load().filter { it.id in settings.keys }.map { it.publicKey }
        withContext(Dispatchers.IO) { open(settings, keys) }
    }

    @Synchronized
    private fun open(settings: SshSettings, keys: List<String>) {
        stop()
        try {
            if (!settings.takesPassword && keys.isEmpty() && guests.list().isEmpty()) throw IOException("Nobody could log in. Allow the password or choose a key.")
            val key = hostKey()
            val next = SshHost(shells, settings.port, settings.user, if (settings.takesPassword) settings.password else "", keys, key, isWelcome = addresses::isWelcome) { event -> log.update { (listOf(event) + it).take(200) } }
            try {
                next.start()
            } catch (error: IOException) {
                next.closeQuietly()
                throw IOException("Port ${settings.port} is in use or not allowed. Choose another one above 1024.", error)
            }
            server = next
            current.value = ServerState(isOn = true, fingerprint = SshHost.fingerprint(key))
        } catch (error: Exception) {
            current.value = ServerState(error = error.message ?: "The server could not be started.")
        }
    }

    @Synchronized
    fun stop() {
        server?.closeQuietly()
        server = null
        current.value = ServerState()
    }

    private companion object {
        const val HOST_KEY = "sshd.host-key"
    }
}
