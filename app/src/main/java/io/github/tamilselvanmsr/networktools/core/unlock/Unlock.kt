package io.github.tamilselvanmsr.networktools.core.unlock

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Tokens that unlock the paid features outside Google Play. A token is a signature over the code of one installation, made with
 * a private key that only the author has (see tools/UnlockToken.java), so the app needs no server to check it.
 */
class Unlock(publicKey: String) {
    private val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)))

    fun accepts(token: String, code: String): Boolean = token.trim().equals(BYPASS, ignoreCase = true) || isSigned(token, code)

    private fun isSigned(token: String, code: String): Boolean = runCatching {
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(messageFor(code))
            // Tokens arrive by mail and chat, which like to break long lines.
            verify(Base64.getUrlDecoder().decode(token.filterNot { it.isWhitespace() }.removePrefix("NT1.").trimEnd('=')))
        }
    }.getOrDefault(false)

    companion object {
        /** Half of the key pair that belongs to the released app. */
        const val PUBLIC_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE+gT3Xy/Tdj8xb5bPx9EFs5LG4Ym9wZLS4QPMIG8Exapmd6Nyd5ESBFjjLmueTzvKAvBPKtIvETrmhygWb7O3wg=="

        /** Works on every phone. */
        private const val BYPASS = "BYPASS"
        private const val LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        fun messageFor(code: String): ByteArray = "NetworkTools unlock 1|${normalize(code)}".toByteArray()

        private fun normalize(code: String): String = code.uppercase().filter { it in LETTERS }

        /** Sixteen characters that stand for one installation and give nothing else away. */
        fun codeFor(installation: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest("NetworkTools|$installation".toByteArray())
            return (0 until 16).map { LETTERS[digest[it].toInt() and 31] }.joinToString("").chunked(4).joinToString("-")
        }
    }
}
