package io.github.tamilselvanmsr.networktools.core.net

import java.net.DatagramPacket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI

data class UpnpDevice(
    val address: String,
    val location: String,
    val server: String,
    val friendlyName: String = "",
    val manufacturer: String = "",
    val model: String = "",
    val modelDescription: String = "",
    val serial: String = "",
    val deviceType: String = "",
    val presentationUrl: String = "",
    val services: List<String> = emptyList(),
)

object Ssdp {
    private const val GROUP = "239.255.255.250"
    private const val PORT = 1900

    private val everything = listOf("ssdp:all", "upnp:rootdevice", "roku:ecp", "urn:dial-multiscreen-org:service:dial:1")

    fun discover(durationMs: Long, binder: NetBinder = NetBinder.Default, isActive: () -> Boolean = { true }, targets: List<String> = everything): Map<String, Map<String, String>> {
        val replies = LinkedHashMap<String, Map<String, String>>()
        binder.openUdp(250).use { socket ->
            val group = InetAddress.getByName(GROUP)
            fun ask() {
                for (target in targets) {
                    val request = "M-SEARCH * HTTP/1.1\r\nHOST: $GROUP:$PORT\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n\r\n".toByteArray()
                    runCatching { socket.send(DatagramPacket(request, request.size, group, PORT)) }
                }
            }
            ask()
            val deadline = System.nanoTime() + durationMs * 1_000_000
            var repeatAt = System.nanoTime() + durationMs * 1_000_000 / 3
            val buffer = ByteArray(4096)
            while (System.nanoTime() < deadline && isActive()) {
                if (System.nanoTime() > repeatAt) {
                    repeatAt = Long.MAX_VALUE
                    ask()
                }
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val headers = parseHeaders(String(buffer, 0, packet.length, Charsets.ISO_8859_1))
                val address = packet.address.hostAddress.orEmpty()
                val location = headers["location"].orEmpty()
                replies.putIfAbsent("$address|$location", headers + ("source" to address))
            }
        }
        return replies
    }

    /** Fetches each device's description. Only follows links that point back at the device that sent them. */
    fun describe(headers: Map<String, String>, binder: NetBinder = NetBinder.Default, timeoutMs: Int = 2500): UpnpDevice {
        val address = headers["source"].orEmpty()
        val location = headers["location"].orEmpty()
        val plain = UpnpDevice(address, location, headers["server"].orEmpty())
        val uri = runCatching { URI(location) }.getOrNull() ?: return plain
        if (uri.host != address) return plain
        val path = (uri.rawPath?.ifEmpty { "/" } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
        val body = runCatching { HttpProbe.fetch(address, if (uri.port > 0) uri.port else 80, uri.scheme == "https", path, timeoutMs, binder, maxBytes = 128 * 1024).body }
            .getOrNull() ?: return plain
        return parseDescription(plain, body)
    }

    internal fun parseDescription(base: UpnpDevice, xml: String): UpnpDevice {
        fun tag(name: String): String = Regex("<$name>(.*?)</$name>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(xml)?.groupValues?.get(1)?.let(::unescapeXml)?.trim().orEmpty()
        val model = listOf(tag("modelName"), tag("modelNumber")).filter { it.isNotEmpty() }.distinct().joinToString(" ")
        return base.copy(
            friendlyName = tag("friendlyName"),
            manufacturer = tag("manufacturer"),
            model = model,
            modelDescription = tag("modelDescription"),
            serial = tag("serialNumber"),
            deviceType = tag("deviceType").substringAfter("device:").substringBefore(':'),
            presentationUrl = tag("presentationURL"),
            services = Regex("<serviceType>(.*?)</serviceType>", RegexOption.IGNORE_CASE).findAll(xml)
                .map { it.groupValues[1].substringAfter("service:").substringBefore(':') }.distinct().toList(),
        )
    }

    internal fun parseHeaders(text: String): Map<String, String> = text.lineSequence().drop(1)
        .filter { it.contains(':') }
        .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
}

internal fun unescapeXml(text: String): String = text
    .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&nbsp;", " ")
    .replace(Regex("&#(\\d+);")) { match -> match.groupValues[1].toIntOrNull()?.takeIf { it in 1..0xFFFF }?.toChar()?.toString() ?: "" }
    .replace("&amp;", "&")

/** WS-Discovery: how ONVIF cameras and network printers announce themselves. */
object WsDiscovery {
    data class Reply(val address: String, val name: String, val hardware: String, val types: List<String>, val urls: List<String>) {
        val isCamera: Boolean get() = types.any { it.contains("NetworkVideoTransmitter") } || urls.any { it.contains("onvif", ignoreCase = true) }
        val isPrinter: Boolean get() = types.any { it.contains("Print", ignoreCase = true) || it.contains("Scan", ignoreCase = true) }
        val isComputer: Boolean get() = types.any { it.contains("Computer", ignoreCase = true) }
    }

    fun discover(durationMs: Long, binder: NetBinder = NetBinder.Default, isActive: () -> Boolean = { true }): List<Reply> {
        val found = LinkedHashMap<String, Reply>()
        binder.openUdp(250).use { socket ->
            val body = """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope" xmlns:a="http://schemas.xmlsoap.org/ws/2004/08/addressing" xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"><s:Header><a:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</a:Action><a:MessageID>urn:uuid:${java.util.UUID.randomUUID()}</a:MessageID><a:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</a:To></s:Header><s:Body><d:Probe/></s:Body></s:Envelope>""".toByteArray()
            repeat(2) { runCatching { socket.send(DatagramPacket(body, body.size, InetAddress.getByName("239.255.255.250"), 3702)) } }
            val deadline = System.nanoTime() + durationMs * 1_000_000
            val buffer = ByteArray(16_384)
            while (System.nanoTime() < deadline && isActive()) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val address = packet.address.hostAddress.orEmpty()
                found[address] = parse(address, String(buffer, 0, packet.length))
            }
        }
        return found.values.toList()
    }

    internal fun parse(address: String, xml: String): Reply {
        fun words(tag: String) = Regex("<(?:\\w+:)?$tag[^>]*>(.*?)</(?:\\w+:)?$tag>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
            .flatMap { it.groupValues[1].trim().split(Regex("\\s+")) }.filter { it.isNotEmpty() }.toList()
        val scopes = words("Scopes")
        fun scope(key: String) = scopes.firstOrNull { it.contains("/$key/", ignoreCase = true) }?.substringAfterLast('/')
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }.orEmpty()
        return Reply(address, scope("name"), scope("hardware"), words("Types").map { it.substringAfter(':') }, words("XAddrs"))
    }
}

object NetBios {
    data class Result(val name: String, val workgroup: String, val mac: String?, val isServer: Boolean)

    /** Node status request (NBSTAT): Windows and Samba answer with their name, workgroup and MAC address. */
    val request: ByteArray = byteArrayOf(0x13, 0x37, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0x20) +
        "CKAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA".toByteArray() + byteArrayOf(0, 0, 0x21, 0, 1)

    fun query(address: String, timeoutMs: Int = 700, binder: NetBinder = NetBinder.Default): Result? = runCatching {
        binder.openUdp(timeoutMs).use { socket ->
            socket.send(DatagramPacket(request, request.size, InetAddress.getByName(address), 137))
            val buffer = ByteArray(1024)
            val packet = DatagramPacket(buffer, buffer.size)
            socket.receive(packet)
            parse(buffer, packet.length)
        }
    }.getOrNull()

    internal fun parse(bytes: ByteArray, length: Int): Result? {
        if (length < 57) return null
        val count = bytes[56].toInt() and 0xFF
        val end = 57 + count * 18
        if (length < end + 6) return null
        var name = ""
        var workgroup = ""
        var server = false
        for (index in 0 until count) {
            val offset = 57 + index * 18
            val text = String(bytes, offset, 15, Charsets.ISO_8859_1).trim { it <= ' ' }
            val suffix = bytes[offset + 15].toInt() and 0xFF
            val group = bytes[offset + 16].toInt() and 0x80 != 0
            when {
                suffix == 0x00 && !group && name.isEmpty() -> name = text
                suffix == 0x00 && group && workgroup.isEmpty() -> workgroup = text
                suffix == 0x20 -> server = true
            }
        }
        val mac = Mac.format(bytes, end).takeIf(Mac::isUsable)
        return if (name.isEmpty() && mac == null) null else Result(name, workgroup, mac, server)
    }
}
