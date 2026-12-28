package io.github.tamilselvanmsr.networktools.core.scan

import io.github.tamilselvanmsr.networktools.core.net.DnsCodec
import io.github.tamilselvanmsr.networktools.core.net.DnsType
import io.github.tamilselvanmsr.networktools.core.net.HttpProbe
import io.github.tamilselvanmsr.networktools.core.net.HttpReply
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.NetBios
import io.github.tamilselvanmsr.networktools.core.net.Smb
import io.github.tamilselvanmsr.networktools.core.net.Snmp
import io.github.tamilselvanmsr.networktools.core.net.TlsInfo
import io.github.tamilselvanmsr.networktools.core.net.openTcp
import java.io.IOException
import java.io.InputStream

data class ServiceInfo(
    val name: String,
    /** Software and version, for example "OpenSSH 9.6". */
    val product: String = "",
    /** Anything else worth reading: a page title, a host name, an OS. */
    val detail: String = "",
    val banner: String = "",
    val tls: TlsInfo? = null,
    /** What a page that asks for a login calls itself. */
    val realm: String = "",
    /** Other hosts that a web page refers to in its headers. They often belong to the maker or the provider. */
    val hosts: List<String> = emptyList(),
)

/** Works out what is really listening on an open port, whatever its number suggests. */
object ServiceDetector {
    private val tlsPorts = setOf(443, 465, 636, 853, 990, 992, 993, 995, 2083, 2087, 2376, 3001, 4433, 4443, 5001, 5061, 5223, 5671, 5986, 6443, 6467, 7443, 8002, 8006, 8009, 8443, 8729, 8834, 8883, 9443, 10250, 16993)
    private val silentPorts = setOf(135, 139, 445, 515, 1433, 1883, 3283, 3389, 5432, 5555, 6379, 9100, 11211, 27017, 62078)

    fun detect(host: String, port: Int, timeoutMs: Int = 2500, binder: NetBinder = NetBinder.Default, hostHeader: String = host): ServiceInfo? {
        special(host, port, timeoutMs, binder)?.let { return it }
        // Never send text to a raw printer port: it prints it.
        if (port in 9100..9107) return ServiceInfo("jetdirect", detail = "Raw printing")
        if (port in tlsPorts) {
            http(host, port, true, timeoutMs, binder, hostHeader)?.let { return it }
            tlsOnly(host, port, timeoutMs, binder, hostHeader)?.let { return it }
        }
        if (port !in silentPorts) {
            val banner = runCatching { binder.openTcp(host, port, timeoutMs).use { readBanner(it.getInputStream().also { _ -> it.soTimeout = 900 }) } }.getOrNull()
            if (banner != null && banner.isNotEmpty()) return fromBanner(banner, port)
        }
        http(host, port, false, timeoutMs, binder, hostHeader)?.let { return it }
        if (port !in tlsPorts && port !in silentPorts) {
            http(host, port, true, timeoutMs, binder, hostHeader)?.let { return it }
            tlsOnly(host, port, timeoutMs, binder, hostHeader)?.let { return it }
        }
        return null
    }

    private fun readBanner(input: InputStream): ByteArray? = try {
        val buffer = ByteArray(1024)
        val count = input.read(buffer)
        if (count > 0) buffer.copyOf(count) else null
    } catch (_: IOException) {
        null
    }

    private fun http(host: String, port: Int, tls: Boolean, timeoutMs: Int, binder: NetBinder, hostHeader: String): ServiceInfo? {
        val reply = runCatching { HttpProbe.fetch(host, port, tls, timeoutMs = timeoutMs, binder = binder, hostHeader = hostHeader) }.getOrNull() ?: return null
        // Servers that expect TLS answer plain HTTP with an error page; the TLS attempt says more.
        if (!tls && reply.status == 400 && reply.body.contains("HTTPS", ignoreCase = true)) return http(host, port, true, timeoutMs, binder, hostHeader)
        return fromHttp(reply, tls)
    }

    private fun fromHttp(reply: HttpReply, tls: Boolean): ServiceInfo {
        val product = reply.header("Server").orEmpty().ifEmpty { reply.header("X-Powered-By").orEmpty() }
        val realm = reply.header("WWW-Authenticate")?.let { Regex("realm=\"([^\"]*)\"").find(it)?.groupValues?.get(1) }.orEmpty()
        val redirect = reply.header("Location")?.takeIf { reply.status in 300..399 }?.let { "→ $it" }.orEmpty()
        val name = when {
            reply.header("Upgrade")?.contains("websocket", ignoreCase = true) == true && reply.title.isEmpty() -> "websocket"
            tls -> "https"
            else -> "http"
        }
        val detail = listOf(reply.title, realm, redirect).firstOrNull { it.isNotEmpty() }.orEmpty()
        return ServiceInfo(name, product.replace('/', ' '), detail, "${reply.protocol} ${reply.status} ${reply.reason}".trim(), reply.tls, realm, hostsIn(reply))
    }

    private val hostName = Regex("""(?:[a-z0-9_-]+\.)+[a-z]{2,}(?![a-z0-9.(-])""", RegexOption.IGNORE_CASE)

    /** The host names in a page's security policy and in where it sends its visitors. */
    internal fun hostsIn(reply: HttpReply): List<String> {
        val target = reply.header("Location").orEmpty().let { if (it.contains("://")) it.substringAfter("://").substringBefore('/') else "" }
        val policies = reply.headers.filter { it.first.startsWith("Content-Security-Policy", ignoreCase = true) }.map { it.second }
        return (policies + target).flatMap { text -> hostName.findAll(text).map { it.value } }.distinctBy { it.lowercase() }.take(20)
    }

    private fun tlsOnly(host: String, port: Int, timeoutMs: Int, binder: NetBinder, hostHeader: String): ServiceInfo? = runCatching {
        binder.openTcp(host, port, timeoutMs).use { raw ->
            io.github.tamilselvanmsr.networktools.core.net.Tls.wrap(raw, hostHeader, port, timeoutMs).use { secure ->
                val info = io.github.tamilselvanmsr.networktools.core.net.Tls.describe(secure, hostHeader)
                secure.soTimeout = 900
                val inner = readBanner(secure.inputStream)?.let { fromBanner(it, port) }
                val name = PortCatalog.nameOf(port, Protocol.TCP).ifEmpty { "tls" }
                ServiceInfo(name, inner?.product.orEmpty(), inner?.detail?.ifEmpty { null } ?: info.commonName, inner?.banner.orEmpty(), info)
            }
        }
    }.getOrNull()

    internal fun fromBanner(bytes: ByteArray, port: Int): ServiceInfo {
        val text = String(bytes, Charsets.ISO_8859_1)
        val line = text.lineSequence().first().trim()
        val clean = printable(text)
        fun found(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE).find(text)?.groupValues?.drop(1)?.filter { it.isNotEmpty() }?.joinToString(" ").orEmpty()
        return when {
            line.startsWith("SSH-") -> {
                val software = line.substringAfter('-').substringAfter('-')
                val product = software.substringBefore(' ').replace('_', ' ')
                ServiceInfo("ssh", product, software.substringAfter(' ', ""), line)
            }
            line.startsWith("RFB ") -> ServiceInfo("vnc", "Protocol ${line.substring(4).trimStart('0').replace(".00", ".")}", banner = line)
            line.startsWith("+OK") -> ServiceInfo("pop3", found("(dovecot|courier|cyrus|exchange)"), banner = line)
            line.startsWith("* OK") -> ServiceInfo("imap", found("(dovecot|courier|cyrus|exchange|gimap)"), banner = line)
            line.startsWith("220") && (port in setOf(25, 465, 587, 2525) || line.contains("SMTP", ignoreCase = true)) ->
                ServiceInfo("smtp", found("(postfix|exim[ \\d.]*|sendmail[ /\\d.]*|microsoft esmtp|haraka)"), line.drop(4).substringBefore(' '), line)
            line.startsWith("220") -> ServiceInfo("ftp", found("(vsftpd|proftpd|pure-ftpd|filezilla server|microsoft ftp|bftpd)[ v(]*([\\d.]*)"), banner = line)
            line.startsWith("@RSYNCD:") -> ServiceInfo("rsync", "Protocol ${line.substringAfter(':').trim()}", banner = line)
            line.startsWith("RTSP/") -> ServiceInfo("rtsp", banner = line)
            isHttp2(bytes) -> ServiceInfo("http2", "HTTP/2", "Likely gRPC")
            bytes[0] == 0xFF.toByte() -> ServiceInfo("telnet", detail = clean.take(80), banner = clean)
            bytes.size > 5 && bytes[3].toInt() == 0 && (bytes[4].toInt() == 0x0A || bytes[4].toInt() and 0xFF == 0xFF) -> {
                val version = if (bytes[4].toInt() == 0x0A) String(bytes, 5, (5 until bytes.size).takeWhile { bytes[it].toInt() != 0 }.size, Charsets.ISO_8859_1) else ""
                ServiceInfo("mysql", if (version.contains("MariaDB")) "MariaDB ${version.substringAfter("5.5.5-").substringBefore('-')}" else version.let { if (it.isEmpty()) "" else "MySQL $it" }, if (version.isEmpty()) "Refuses connections from this address" else "", clean)
            }
            // Mostly control bytes: a binary protocol, and its stray letters would only look like text.
            bytes.count { it in 32..126 || it in 9..13 } * 4 < bytes.size * 3 -> ServiceInfo(PortCatalog.nameOf(port, Protocol.TCP), detail = "Binary protocol, sent ${bytes.size} bytes first")
            else -> ServiceInfo(PortCatalog.nameOf(port, Protocol.TCP), detail = clean.lineSequence().firstOrNull { it.isNotBlank() }?.take(80).orEmpty(), banner = clean)
        }
    }

    /** An HTTP/2 server opens with a SETTINGS frame: a multiple of six bytes long, type 4, on stream 0. */
    private fun isHttp2(bytes: ByteArray) = bytes.size >= 9 && bytes[0].toInt() == 0 && bytes[1].toInt() == 0 && (bytes[2].toInt() and 0xFF) % 6 == 0 &&
        bytes[3].toInt() == 4 && bytes[4].toInt() == 0 && (5..8).all { bytes[it].toInt() == 0 }

    private fun printable(text: String) = text.map { if (it in ' '..'~' || it == '\n') it else ' ' }.joinToString("").replace(Regex(" {2,}"), " ").trim().take(400)

    /** Binary protocols that say nothing until they are asked properly. */
    private fun special(host: String, port: Int, timeoutMs: Int, binder: NetBinder): ServiceInfo? = when (port) {
        445 -> Smb.probe(host, port, timeoutMs, binder)?.let { info ->
            val names = listOf(info.dnsName.ifEmpty { info.computer }, info.domain.takeIf { it != info.computer }.orEmpty()).filter { it.isNotEmpty() }
            ServiceInfo("smb", listOf(info.dialect, Smb.osName(info.osVersion)).filter { it.isNotEmpty() }.joinToString(" · "), (names + if (info.signingRequired) "signing required" else "signing optional").joinToString(" · "))
        }
        3389 -> exchange(host, port, timeoutMs, binder, byteArrayOf(3, 0, 0, 19, 14, 0xE0.toByte(), 0, 0, 0, 0, 0, 1, 0, 8, 0, 3, 0, 0, 0))
            ?.takeIf { it.size >= 7 && it[0].toInt() == 3 }?.let { reply ->
                val security = if (reply.size >= 19 && reply[11].toInt() == 2) reply[15].toInt() else 0
                ServiceInfo("rdp", "Remote Desktop", if (security and 2 != 0) "Network Level Authentication" else if (security and 1 != 0) "TLS" else "Legacy RDP security")
            }
        1883 -> exchange(host, port, timeoutMs, binder, byteArrayOf(0x10, 0x10, 0, 4) + "MQTT".toByteArray() + byteArrayOf(4, 2, 0, 10, 0, 4) + "scan".toByteArray())
            ?.takeIf { it.size >= 4 && it[0].toInt() == 0x20 }?.let {
                ServiceInfo("mqtt", "MQTT broker", if (it[3].toInt() == 0) "Accepts anonymous clients" else "Requires a login")
            }
        6379 -> exchange(host, port, timeoutMs, binder, "INFO server\r\n".toByteArray())?.let { reply ->
            val text = String(reply, Charsets.ISO_8859_1)
            when {
                text.contains("redis_version") -> ServiceInfo("redis", "Redis ${text.substringAfter("redis_version:").lineSequence().first().trim()}", "No password set")
                text.startsWith("-NOAUTH") || text.startsWith("-DENIED") -> ServiceInfo("redis", "Redis", "Requires a password")
                else -> null
            }
        }
        11211 -> exchange(host, port, timeoutMs, binder, "version\r\n".toByteArray())?.let { String(it, Charsets.ISO_8859_1) }
            ?.takeIf { it.startsWith("VERSION") }?.let { ServiceInfo("memcached", "Memcached ${it.substring(8).trim()}") }
        5432 -> exchange(host, port, timeoutMs, binder, byteArrayOf(0, 0, 0, 8, 4, 0xD2.toByte(), 0x16, 0x2F))?.takeIf { it.size == 1 }
            ?.let { ServiceInfo("postgresql", "PostgreSQL", if (it[0] == 'S'.code.toByte()) "Supports TLS" else "No TLS") }
        554, 8554 -> exchange(host, port, timeoutMs, binder, "OPTIONS rtsp://$host:$port/ RTSP/1.0\r\nCSeq: 1\r\n\r\n".toByteArray())
            ?.let { String(it, Charsets.ISO_8859_1) }?.takeIf { it.startsWith("RTSP/") }?.let { text ->
                val server = Regex("(?i)\r\nServer:\\s*(.+)").find(text)?.groupValues?.get(1)?.trim().orEmpty()
                ServiceInfo("rtsp", server, "Video stream", text.lineSequence().first().trim())
            }
        5555 -> exchange(host, port, timeoutMs, binder, adbConnect)?.takeIf { it.size >= 4 }?.let { reply ->
            when (String(reply, 0, 4, Charsets.ISO_8859_1)) {
                "CNXN" -> ServiceInfo("adb", "Android debugging", "Open to anyone on the network")
                "AUTH", "STLS" -> ServiceInfo("adb", "Android debugging", "Asks for authorisation")
                else -> null
            }
        }
        else -> null
    }

    private val adbConnect: ByteArray = run {
        val payload = "host::\u0000".toByteArray()
        java.nio.ByteBuffer.allocate(24 + payload.size).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x4E584E43)
            putInt(0x01000000)
            putInt(4096)
            putInt(payload.size)
            putInt(payload.sumOf { it.toInt() and 0xFF })
            putInt(0x4E584E43.inv())
            put(payload)
        }.array()
    }

    private fun exchange(host: String, port: Int, timeoutMs: Int, binder: NetBinder, request: ByteArray): ByteArray? = runCatching {
        binder.openTcp(host, port, timeoutMs).use { socket ->
            socket.getOutputStream().write(request)
            socket.getOutputStream().flush()
            readBanner(socket.getInputStream())
        }
    }.getOrNull()
}

object UdpProbes {
    fun payload(port: Int): ByteArray = when (port) {
        53 -> DnsCodec.query(0x4e54, listOf("version.bind" to DnsType.TXT.code))
        5353 -> DnsCodec.query(0, listOf("_services._dns-sd._udp.local" to DnsType.PTR.code), recursion = false, unicastReply = true)
        5355 -> DnsCodec.query(1, listOf("wpad" to DnsType.A.code), recursion = false)
        69 -> byteArrayOf(0, 1) + "readme.txt".toByteArray() + 0 + "octet".toByteArray() + 0
        111 -> byteArrayOf(0x72, 0xFE.toByte(), 0x1D, 0x13, 0, 0, 0, 0, 0, 0, 0, 2, 0, 1, 0x86.toByte(), 0xA0.toByte(), 0, 1, 0x97.toByte(), 0x7C) + ByteArray(20)
        123 -> ByteArray(48).also { it[0] = 0x1B }
        137 -> NetBios.request
        161 -> Snmp.probe
        500, 4500 -> ByteArray(28).also {
            it[7] = 1
            it[17] = 0x10
            it[18] = 2
            it[27] = 28
        }
        1194 -> byteArrayOf(0x38, 1, 2, 3, 4, 5, 6, 7, 8, 0, 0, 0, 0, 0)
        1434 -> byteArrayOf(2)
        1900 -> "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: ssdp:all\r\n\r\n".toByteArray()
        3478 -> byteArrayOf(0, 1, 0, 0, 0x21, 0x12, 0xA4.toByte(), 0x42) + ByteArray(12) { it.toByte() }
        5060 -> "OPTIONS sip:scan@localhost SIP/2.0\r\nVia: SIP/2.0/UDP localhost;branch=z9hG4bK1\r\nFrom: <sip:scan@localhost>;tag=1\r\nTo: <sip:scan@localhost>\r\nCall-ID: 1\r\nCSeq: 1 OPTIONS\r\nMax-Forwards: 70\r\nContent-Length: 0\r\n\r\n".toByteArray()
        5683 -> byteArrayOf(0x40, 1, 1, 1, 0xBB.toByte()) + ".well-known".toByteArray() + 4 + "core".toByteArray()
        10001 -> byteArrayOf(1, 0, 0, 0)
        11211 -> byteArrayOf(0, 1, 0, 0, 0, 1, 0, 0) + "version\r\n".toByteArray()
        27015 -> byteArrayOf(-1, -1, -1, -1) + "TSource Engine Query".toByteArray() + 0
        else -> byteArrayOf(0x0D, 0x0A, 0x0D, 0x0A)
    }

    fun describe(port: Int, reply: ByteArray): ServiceInfo {
        val name = PortCatalog.nameOf(port, Protocol.UDP)
        return runCatching {
            when (port) {
                53 -> ServiceInfo(name, DnsCodec.parse(reply).answers.firstOrNull()?.data.orEmpty(), "Answers queries")
                137 -> NetBios.parse(reply, reply.size)?.let { ServiceInfo(name, detail = listOfNotNull(it.name, it.workgroup, it.mac).filter { part -> part.isNotEmpty() }.joinToString(" · ")) }
                161 -> Snmp.parseSystem(reply)?.let { ServiceInfo(name, it.name, it.description.take(120)) }
                123 -> ServiceInfo(name, "NTP v${reply[0].toInt() ushr 3 and 7}", "Stratum ${reply[1]}")
                1900 -> String(reply, Charsets.ISO_8859_1).let { text -> ServiceInfo(name, Regex("(?i)\r\nserver:\\s*(.+)").find(text)?.groupValues?.get(1)?.trim().orEmpty()) }
                5060 -> String(reply, Charsets.ISO_8859_1).let { text -> ServiceInfo(name, Regex("(?i)\r\n(?:server|user-agent):\\s*(.+)").find(text)?.groupValues?.get(1)?.trim().orEmpty(), text.lineSequence().first().trim()) }
                else -> null
            }
        }.getOrNull() ?: ServiceInfo(name, detail = "Replied with ${reply.size} bytes")
    }
}
