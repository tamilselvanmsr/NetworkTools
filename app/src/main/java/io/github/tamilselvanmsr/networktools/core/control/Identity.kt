package io.github.tamilselvanmsr.networktools.core.control

import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager

/** A key and a certificate by which a TV recognises this phone again. */
class Identity(val certificate: X509Certificate, private val key: PrivateKey) {
    val publicKey: RSAPublicKey get() = certificate.publicKey as RSAPublicKey

    val keyManager = object : X509ExtendedKeyManager() {
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
        override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS.takeIf { keyType == null || "RSA" in keyType }
        override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS.takeIf { keyType == null || "RSA" in keyType }
        override fun getCertificateChain(alias: String?) = arrayOf(certificate)
        override fun getPrivateKey(alias: String?) = key
    }

    fun write(): String = Base64.getEncoder().encodeToString(certificate.encoded) + "," + Base64.getEncoder().encodeToString(key.encoded)

    companion object {
        private const val ALIAS = "phone"

        fun read(text: String): Identity? = runCatching {
            val (certificate, key) = text.split(',').map { Base64.getDecoder().decode(it) }
            Identity(parse(certificate), KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(key)))
        }.getOrNull()

        private fun parse(bytes: ByteArray) = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate

        /** Neither Java nor Android can make a certificate for a key outside their key stores, so this puts one together. */
        fun make(name: String, now: Long = System.currentTimeMillis()): Identity {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val algorithm = Der.list(Der.of(0x06, 0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x0B), Der.of(0x05))
            val owner = Der.list(Der.wrap(0x31, Der.list(Der.of(0x06, 0x55, 0x04, 0x03), Der.wrap(0x0C, name.toByteArray()))))
            val content = Der.list(
                Der.wrap(0xA0, Der.of(0x02, 2)), Der.wrap(0x02, BigInteger(63, SecureRandom()).add(BigInteger.ONE).toByteArray()), algorithm, owner,
                Der.list(Der.time(now - 24 * 3600_000L), Der.time(now + 30L * 365 * 24 * 3600_000)), owner, pair.public.encoded,
            )
            val signature = Signature.getInstance("SHA256withRSA").run {
                initSign(pair.private)
                update(content)
                sign()
            }
            return Identity(parse(Der.list(content, algorithm, Der.wrap(0x03, byteArrayOf(0) + signature))), pair.private)
        }
    }

    /** The nested boxes that certificates are made of: a tag, a length and the content. */
    private object Der {
        fun wrap(tag: Int, content: ByteArray): ByteArray {
            val size = content.size
            val head = when {
                size < 0x80 -> byteArrayOf(tag.toByte(), size.toByte())
                size < 0x100 -> byteArrayOf(tag.toByte(), 0x81.toByte(), size.toByte())
                else -> byteArrayOf(tag.toByte(), 0x82.toByte(), (size shr 8).toByte(), size.toByte())
            }
            return head + content
        }

        fun of(tag: Int, vararg content: Int) = wrap(tag, ByteArray(content.size) { content[it].toByte() })
        fun list(vararg parts: ByteArray) = wrap(0x30, parts.fold(ByteArray(0)) { all, part -> all + part })

        /** Years from 2050 on need four digits, and earlier ones must have two. */
        fun time(at: Long): ByteArray {
            fun format(pattern: String) = SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(at))
            return if (format("yyyy").toInt() < 2050) wrap(0x17, format("yyMMddHHmmss'Z'").toByteArray()) else wrap(0x18, format("yyyyMMddHHmmss'Z'").toByteArray())
        }
    }
}
