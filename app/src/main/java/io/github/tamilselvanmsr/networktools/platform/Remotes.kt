package io.github.tamilselvanmsr.networktools.platform

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.tamilselvanmsr.networktools.core.remote.Remote
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** Encrypts with a key that stays inside the phone's security hardware, where it has any. A copy of the app's files is worth nothing without it. */
class Vault(private val alias: String) {
    /** One at a time: a second key of the same name would make the first one, and what it has encrypted, worthless. */
    private fun key(): SecretKey = synchronized(lock) {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }

    fun hide(text: String): String {
        val cipher = Cipher.getInstance(KIND).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    fun reveal(text: String): String? = try {
        val bytes = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(KIND).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV)) }
        String(cipher.doFinal(bytes, IV, bytes.size - IV))
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        val lock = Any()
        const val STORE = "AndroidKeyStore"
        const val KIND = "AES/GCM/NoPadding"
        const val IV = 12
    }
}

/** The servers that somebody has added. */
class RemoteBook(private val store: Store) {
    private val vault = Vault("remote-servers")
    private val lock = Mutex()
    private val saved = MutableStateFlow<List<Remote>?>(null)

    /** The last used first. Null until they have been read. */
    val all: StateFlow<List<Remote>?> = saved

    /** Servers that are not to be saved. They are gone once the app has been closed. */
    private val passing = ConcurrentHashMap<String, Remote>()

    /** Names and passwords for saved servers that are not to be written down. */
    private val lent = ConcurrentHashMap<String, Remote>()

    suspend fun load() = lock.withLock { read() }

    private suspend fun read(): List<Remote> = saved.value ?: withContext(Dispatchers.IO) {
        val array = runCatching { JSONArray(store.text(NAME, "[]")) }.getOrDefault(JSONArray())
        (0..<array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { Remote.fromJson(it, vault::reveal) } }
    }.also { saved.value = it }

    private suspend fun change(edit: (List<Remote>) -> List<Remote>) = lock.withLock {
        val next = edit(read())
        withContext(Dispatchers.IO) { store.setText(NAME, JSONArray(next.map { it.toJson(vault::hide) }).toString()) }
        saved.value = next
    }

    suspend fun find(id: String): Remote? = (passing[id] ?: load().firstOrNull { it.id == id })?.let { remote -> lent[id]?.let { remote.copy(user = it.user, password = it.password, passphrase = it.passphrase) } ?: remote }
    fun isSaved(id: String): Boolean = saved.value.orEmpty().any { it.id == id }

    suspend fun save(remote: Remote) {
        passing.remove(remote.id)
        lent.remove(remote.id)
        change { all -> if (all.any { it.id == remote.id }) all.map { if (it.id == remote.id) remote else it } else listOf(remote) + all }
    }

    fun keepForNow(remote: Remote) {
        passing[remote.id] = remote
    }

    /** Uses the login of [remote] until the app is closed, and leaves what is saved as it is. */
    fun lend(remote: Remote) {
        lent[remote.id] = remote
    }

    /** Puts what has been learnt about a server where the server is. */
    suspend fun update(id: String, edit: (Remote) -> Remote) {
        passing[id]?.let { passing[id] = edit(it) } ?: change { all -> all.map { if (it.id == id) edit(it) else it } }
    }

    suspend fun touch(id: String) {
        if (saved.value?.firstOrNull()?.id != id && isSaved(id)) change { all -> all.sortedByDescending { it.id == id } }
    }

    /** The name and password that new servers begin with. */
    suspend fun usualLogin(): Pair<String, String> = withContext(Dispatchers.IO) { store.text("login.user") to store.text("login.password").takeIf { it.isNotEmpty() }?.let(vault::reveal).orEmpty() }

    suspend fun setUsualLogin(user: String, password: String) = withContext(Dispatchers.IO) {
        store.setText("login.user", user)
        store.setText("login.password", if (password.isEmpty()) "" else vault.hide(password))
    }

    suspend fun forget(id: String) {
        lent.remove(id)
        change { all -> all.filterNot { it.id == id } }
    }

    private companion object {
        const val NAME = "remotes"
    }
}
