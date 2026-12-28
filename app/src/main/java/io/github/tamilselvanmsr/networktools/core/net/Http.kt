package io.github.tamilselvanmsr.networktools.core.net

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManager
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

data class HttpReply(val status: Int, val reason: String, val protocol: String, val headers: List<Pair<String, String>>, val body: String, val tls: TlsInfo?, /** The body as it came. */ val bytes: ByteArray = ByteArray(0)) {
    fun header(name: String): String? = headers.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second

    val title: String
        get() = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(body)
            ?.groupValues?.get(1)?.let(::unescapeXml)?.replace(Regex("\\s+"), " ")?.trim()?.take(120).orEmpty()
}

data class CertificateInfo(
    val subject: String,
    val issuer: String,
    val names: List<String>,
    val validFrom: Long,
    val validUntil: Long,
    val serial: String,
    val keyType: String,
    val signature: String,
    val sha256: String,
)

data class TlsInfo(val protocol: String, val cipher: String, val alpn: String, val chain: List<CertificateInfo>, val trustProblem: String?) {
    val commonName: String get() = chain.firstOrNull()?.subject?.let(::commonNameOf).orEmpty()
}

fun commonNameOf(distinguishedName: String): String =
    Regex("""(?:^|,)\s*CN=("[^"]*"|[^,]*)""").find(distinguishedName)?.groupValues?.get(1)?.trim('"') ?: distinguishedName

object Tls {
    /**
     * Accepts any certificate, because the point here is to look at whatever a device presents, and LAN devices
     * nearly always have self-signed ones. Nothing private is ever sent over these sockets. Whether the
     * certificate would really be trusted is worked out separately and shown to the user.
     */
    @Suppress("CustomX509TrustManager")
    private class InspectingTrustManager : X509TrustManager {
        @Suppress("TrustAllX509TrustManager")
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

        @Suppress("TrustAllX509TrustManager")
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private val inspecting: SSLContext by lazy { context(null) }

    private fun context(identity: KeyManager?): SSLContext =
        SSLContext.getInstance("TLS").apply { init(identity?.let { arrayOf(it) }, arrayOf<TrustManager>(InspectingTrustManager()), SecureRandom()) }

    private val systemTrust: X509TrustManager? by lazy {
        runCatching {
            val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            factory.init(null as java.security.KeyStore?)
            factory.trustManagers.filterIsInstance<X509TrustManager>().first()
        }.getOrNull()
    }

    /** @param identity shows a certificate of our own to servers that ask for one */
    fun wrap(socket: Socket, host: String, port: Int, timeoutMs: Int, protocols: Array<String>? = null, identity: KeyManager? = null): SSLSocket {
        val secure = (if (identity == null) inspecting else context(identity)).socketFactory.createSocket(socket, host, port, true) as SSLSocket
        secure.soTimeout = timeoutMs
        val parameters = secure.sslParameters
        if (!Ip.isLiteral(host)) runCatching { parameters.serverNames = listOf(SNIHostName(host)) }
        if (protocols != null) parameters.protocols = protocols
        secure.sslParameters = parameters
        secure.startHandshake()
        return secure
    }

    fun describe(socket: SSLSocket, host: String): TlsInfo {
        val session = socket.session
        val chain = runCatching { session.peerCertificates.filterIsInstance<X509Certificate>() }.getOrDefault(emptyList())
        return TlsInfo(session.protocol, session.cipherSuite, "", chain.map(::describe), trustProblem(chain, host))
    }

    private fun describe(certificate: X509Certificate): CertificateInfo {
        val names = runCatching { certificate.subjectAlternativeNames?.mapNotNull { it.getOrNull(1) as? String } }.getOrNull().orEmpty()
        val key = certificate.publicKey
        val bits = when (key) {
            is java.security.interfaces.RSAPublicKey -> " ${key.modulus.bitLength()} bit"
            is java.security.interfaces.ECPublicKey -> " ${key.params.order.bitLength()} bit"
            else -> ""
        }
        return CertificateInfo(
            certificate.subjectX500Principal.name, certificate.issuerX500Principal.name, names, certificate.notBefore.time, certificate.notAfter.time,
            certificate.serialNumber.toString(16).uppercase(), key.algorithm + bits, certificate.sigAlgName,
            MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString(":") { "%02X".format(it) },
        )
    }

    private fun trustProblem(chain: List<X509Certificate>, host: String): String? {
        val leaf = chain.firstOrNull() ?: return "The server sent no certificate"
        val now = System.currentTimeMillis()
        if (now > leaf.notAfter.time) return "The certificate has expired"
        if (now < leaf.notBefore.time) return "The certificate is not valid yet"
        if (leaf.subjectX500Principal == leaf.issuerX500Principal) return "Self-signed certificate"
        val manager = systemTrust ?: return null
        try {
            manager.checkServerTrusted(chain.toTypedArray(), if (leaf.publicKey.algorithm == "EC") "ECDHE_ECDSA" else "ECDHE_RSA")
        } catch (_: CertificateException) {
            return "Not issued by an authority this device trusts"
        }
        val names = runCatching { leaf.subjectAlternativeNames?.mapNotNull { it.getOrNull(1) as? String } }.getOrNull().orEmpty()
        return if (names.any { matches(it, host) }) null else "The certificate is for a different name"
    }

    internal fun matches(pattern: String, host: String): Boolean = when {
        pattern.equals(host, ignoreCase = true) -> true
        pattern.startsWith("*.") -> host.contains('.') && host.substringAfter('.').equals(pattern.drop(2), ignoreCase = true)
        else -> false
    }

    /** Tries each protocol version on its own connection. Null means this phone cannot offer that version. */
    fun supportedVersions(host: String, port: Int, timeoutMs: Int = 4000): Map<String, Boolean?> {
        val offered = inspecting.supportedSSLParameters.protocols.toSet()
        return listOf("TLSv1", "TLSv1.1", "TLSv1.2", "TLSv1.3").associateWith { version ->
            if (version !in offered) {
                null
            } else {
                runCatching { NetBinder.Default.openTcp(host, port, timeoutMs).use { wrap(it, host, port, timeoutMs, arrayOf(version)).use { true } } }.getOrDefault(false)
            }
        }
    }
}

object HttpProbe {
    /** A bare HTTP/1.1 request that works with odd embedded servers and can be pinned to a network. */
    fun fetch(
        host: String,
        port: Int,
        tls: Boolean,
        path: String = "/",
        timeoutMs: Int = 3000,
        binder: NetBinder = NetBinder.Default,
        maxBytes: Int = 64 * 1024,
        hostHeader: String = host,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        content: ByteArray = ByteArray(0),
        /** "RTSP/1.0" for AirPlay, which looks just the same. */
        version: String = "HTTP/1.1",
    ): HttpReply {
        val raw = Socket()
        try {
            binder.bind(raw)
            raw.connect(InetSocketAddress(host, port), timeoutMs)
            raw.soTimeout = timeoutMs
            val socket = if (tls) Tls.wrap(raw, hostHeader, port, timeoutMs) else raw
            val info = (socket as? SSLSocket)?.let { Tls.describe(it, hostHeader) }
            val suffix = if (port == (if (tls) 443 else 80)) "" else ":$port"
            val name = if (hostHeader.contains(':')) "[$hostHeader]" else hostHeader
            socket.getOutputStream().write(
                buildString {
                    append("$method $path $version\r\nHost: $name$suffix\r\nUser-Agent: Mozilla/5.0 (Android) NetworkTools\r\nAccept: */*\r\nConnection: close\r\n")
                    for ((key, value) in headers) append("$key: $value\r\n")
                    if (content.isNotEmpty()) append("Content-Length: ${content.size}\r\n")
                    append("\r\n")
                }.toByteArray() + content,
            )
            socket.getOutputStream().flush()
            return parse(readLimited(socket.getInputStream(), maxBytes), info, version.substringBefore('/'))
        } finally {
            raw.closeQuietly()
        }
    }

    /** Stops at the end of the body as well as at the limit: some devices never close the connection. */
    private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var expected = Int.MAX_VALUE
        while (out.size() < minOf(maxBytes, expected)) {
            val count = try {
                input.read(buffer)
            } catch (error: java.io.IOException) {
                if (out.size() > 0) break else throw error
            }
            if (count < 0) break
            out.write(buffer, 0, count)
            if (expected == Int.MAX_VALUE) {
                val text = String(out.toByteArray(), Charsets.ISO_8859_1)
                val headerEnd = text.indexOf("\r\n\r\n")
                if (headerEnd > 0) {
                    Regex("(?i)\r\ncontent-length:\\s*(\\d+)").find(text.substring(0, headerEnd))?.groupValues?.get(1)?.toIntOrNull()
                        ?.let { expected = headerEnd + 4 + it }
                }
            }
        }
        return out.toByteArray()
    }

    internal fun parse(bytes: ByteArray, tls: TlsInfo?, protocol: String = "HTTP"): HttpReply {
        val text = String(bytes, Charsets.ISO_8859_1)
        if (!text.startsWith("$protocol/") && !text.startsWith("HTTP/")) throw java.io.IOException("This is not an HTTP server")
        val split = text.indexOf("\r\n\r\n").let { if (it < 0) text.length else it }
        val lines = text.substring(0, split).split("\r\n")
        val status = lines[0].split(' ', limit = 3)
        val headers = lines.drop(1).filter { it.contains(':') }.map { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
        val start = minOf(split + 4, bytes.size)
        var body = bytes.copyOfRange(start, bytes.size)
        if (headers.any { it.first.equals("Transfer-Encoding", ignoreCase = true) && it.second.contains("chunked", ignoreCase = true) }) body = unchunk(body)
        return HttpReply(status.getOrNull(1)?.toIntOrNull() ?: 0, status.getOrNull(2).orEmpty(), status[0], headers, String(body, Charsets.UTF_8), tls, body)
    }

    private fun unchunk(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var position = 0
        while (position < bytes.size) {
            var end = position
            while (end < bytes.size && bytes[end] != '\n'.code.toByte()) end++
            val size = String(bytes, position, end - position, Charsets.ISO_8859_1).trim().substringBefore(';').toIntOrNull(16) ?: break
            if (size == 0) break
            val start = end + 1
            if (start >= bytes.size) break
            out.write(bytes, start, minOf(size, bytes.size - start))
            position = start + size + 2
        }
        return out.toByteArray()
    }
}
