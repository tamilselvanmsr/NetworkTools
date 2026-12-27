package io.github.tamilselvanmsr.networktools.core.remote

import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.KeyPair
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Path
import java.util.Base64
import java.util.UUID
import org.json.JSONObject

/** The kinds of keys that this app makes. */
enum class KeyKind(val label: String, val summary: String, internal val type: Int, internal val size: Int) {
    ED25519("Ed25519", "Short, fast and strong. The right one for nearly every server.", KeyPair.ED25519, 0),
    ECDSA("ECDSA", "For devices that do not know Ed25519.", KeyPair.ECDSA, 256),
    RSA("RSA", "Long and slow, for old servers and routers. 4096 bit.", KeyPair.RSA, 4096),
}

/** The public keys of other people and machines that may log in here, in the file where programs such as `ssh-copy-id` put them. */
class Guests(home: Path) {
    private val file = home.resolve(".ssh/authorized_keys").toFile()

    /** Leaves out what does not simply open the door, such as keys that may run only one command. */
    fun list(): List<String> = runCatching { file.readLines() }.getOrDefault(emptyList()).map { it.trim() }.filter(SshKey::isPublic).distinct()

    /** Keeps the other lines of the file as they are. */
    fun set(keys: List<String>) {
        val old = list()
        if (keys == old) return
        val lines = runCatching { file.readLines() }.getOrDefault(emptyList()).filter { it.trim() !in old || it.trim() in keys } + (keys - old.toSet())
        file.parentFile?.mkdirs()
        file.writeText(lines.joinToString("") { "$it\n" })
    }
}

/** Two halves that belong together: the public one goes to servers, and whoever has the private one gets in. */
data class SshKey(
    val id: String, val name: String, /** Like "Ed25519". */ val kind: String,
    /** One line, as it stands in the servers' "authorized_keys". */
    val publicKey: String,
    val privateKey: String, /** Whether the private half asks for a passphrase. */ val isLocked: Boolean, val created: Long,
) {
    val fingerprint: String get() = SshLogin.fingerprint(Base64.getDecoder().decode(publicKey.split(' ')[1]))

    /** What the two files are called on a computer, without ".pub" for the public one. */
    val fileName: String get() = "id_${kind.lowercase()}_${name.replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-').ifEmpty { "key" }}"

    fun toJson(hide: (String) -> String): JSONObject = JSONObject().put("id", id).put("name", name).put("kind", kind).put("public", publicKey).put("private", hide(privateKey)).put("locked", isLocked).put("created", created)

    companion object {
        /** Null when the private half can no longer be read, for instance after the phone's own keys were reset. */
        fun fromJson(json: JSONObject, reveal: (String) -> String?): SshKey? {
            val secret = reveal(json.optString("private")) ?: return null
            return SshKey(json.optString("id"), json.optString("name"), json.optString("kind"), json.optString("public").takeIf(::isPublic) ?: return null, secret, json.optBoolean("locked"), json.optLong("created"))
        }

        /** Takes a while for RSA. @param passphrase empty for none */
        fun make(kind: KeyKind, name: String, passphrase: String): SshKey {
            SshLogin.useOwnCurves()
            val pair = try {
                KeyPair.genKeyPair(JSch(), kind.type, kind.size)
            } catch (error: JSchException) {
                throw IOException("The key could not be made", error)
            }
            pair.setPublicKeyComment(comment(name))
            val text = ByteArrayOutputStream()
            pair.writeOpenSSHv1PrivateKey(text, passphrase.takeIf { it.isNotEmpty() }?.toByteArray())
            return SshKey(UUID.randomUUID().toString(), name, kind.label, line(pair, name), text.toString("UTF-8"), passphrase.isNotEmpty(), System.currentTimeMillis()).also { pair.dispose() }
        }

        /** Takes over a private key from somewhere else. */
        fun read(text: String, name: String, passphrase: String = ""): SshKey {
            val file = KeyFile.of(text) ?: throw IOException("That file holds no private key that this app can read. It takes keys in OpenSSH, PEM and PuTTY form.")
            val clean = text.trim().plus("\n")
            SshLogin.useOwnCurves()
            val pair = try {
                KeyPair.load(JSch(), clean.toByteArray(), null)
            } catch (error: JSchException) {
                throw IOException("That private key cannot be read", error)
            }
            try {
                if (pair.publicKeyBlob == null && !(passphrase.isNotEmpty() && pair.decrypt(passphrase))) throw IOException(if (passphrase.isEmpty()) "This key needs its passphrase first." else "That is not the passphrase of this key.")
                return SshKey(UUID.randomUUID().toString(), name, file.kind, line(pair, name), clean, file.isLocked, System.currentTimeMillis())
            } finally {
                pair.dispose()
            }
        }

        private fun comment(name: String) = name.replace(Regex("\\s+"), "-").filter { it.code in 33..126 }.ifEmpty { "network-tools" }

        private fun line(pair: KeyPair, name: String): String {
            val blob = pair.publicKeyBlob ?: throw IOException("The key could not be read")
            return "${String(blob, 4, java.nio.ByteBuffer.wrap(blob).int, Charsets.US_ASCII)} ${Base64.getEncoder().encodeToString(blob)} ${comment(name)}"
        }

        /** Whether this is a line for "authorized_keys". */
        fun isPublic(text: String): Boolean {
            val parts = text.trim().split(' ')
            if (parts.size < 2 || text.contains('\n')) return false
            val blob = runCatching { Base64.getDecoder().decode(parts[1]) }.getOrNull() ?: return false
            return blob.size > 32 && runCatching { String(blob, 4, java.nio.ByteBuffer.wrap(blob).int, Charsets.US_ASCII) }.getOrNull() == parts[0]
        }
    }
}
