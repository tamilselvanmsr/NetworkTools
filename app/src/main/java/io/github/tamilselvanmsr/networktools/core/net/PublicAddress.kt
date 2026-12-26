package io.github.tamilselvanmsr.networktools.core.net

import java.net.DatagramPacket
import java.net.InetAddress
import java.net.URI

/** The addresses the rest of the internet sees this connection under. */
data class PublicAddress(val ipv4: String = "", val ipv6: String = "", val provider: IpInfo? = null) {
    val any: String get() = ipv4.ifEmpty { ipv6 }
}

object PublicAddressClient {
    /** Plain-text services. Asking for a fixed IPv4 or IPv6 address decides which of the two answers come back. */
    private val ipv4Sources = listOf("https://1.1.1.1/cdn-cgi/trace", "https://api.ipify.org", "https://checkip.amazonaws.com")
    private val ipv6Sources = listOf("https://[2606:4700:4700::1111]/cdn-cgi/trace", "https://api6.ipify.org")

    fun ipv4(timeoutMs: Int = 5000): String = first(ipv4Sources, timeoutMs) { Ip.parseV4(it) != null }

    fun ipv6(timeoutMs: Int = 4000): String = first(ipv6Sources, timeoutMs) { it.contains(':') && Ip.isLiteral(it) }

    private fun first(sources: List<String>, timeoutMs: Int, isValid: (String) -> Boolean): String =
        sources.firstNotNullOfOrNull { source -> runCatching { parse(IpInfoClient.get(source, timeoutMs)) }.getOrNull()?.takeIf(isValid) }.orEmpty()

    internal fun parse(body: String): String = body.lineSequence().firstOrNull { it.startsWith("ip=") }?.substring(3)?.trim() ?: body.trim()
}

/** What stands between this device and the internet. */
enum class NatKind(val label: String, val summary: String) {
    NONE("No NAT", "This device has a public address of its own, so it can be reached from the internet directly."),
    ROUTER("Router NAT", "Your router has the public address and shares it among your devices. Port forwarding works."),
    CGNAT("CGNAT", "Your provider shares this public address between many customers. Port forwarding does not work, and devices here cannot be reached from the internet."),
    DOUBLE("Double NAT", "Your router is itself behind another router, either yours or your provider's. Port forwarding only works if it is set up on both."),
    MOBILE("Carrier NAT", "The mobile operator shares this public address between many phones, so this one cannot be reached from the internet."),
    UNKNOWN("NAT", "Your devices share this public address. Your router does not tell whether it has the address to itself or whether your provider shares it with other customers (CGNAT). To find out, compare it with the WAN address on the router's status page."),
}

object Nat {
    /**
     * @param wan the internet-side address the router reports, if it tells
     * @param hops the routers after the gateway, nearest first
     */
    fun classify(local: String, public: String, wan: String?, hops: List<String>, mobile: Boolean): NatKind {
        if (public.isEmpty()) return NatKind.UNKNOWN
        if (local == public) return NatKind.NONE
        if (mobile) return NatKind.MOBILE
        if (wan != null) {
            if (wan == public) return NatKind.ROUTER
            return if (AddressRanges.scopeOf(wan) == AddressScope.PRIVATE) NatKind.DOUBLE else NatKind.CGNAT
        }
        // Providers number their own routers from any private range, so only the range made for CGNAT proves anything.
        return if (hops.any { AddressRanges.scopeOf(it) == AddressScope.CGNAT }) NatKind.CGNAT else NatKind.UNKNOWN
    }
}

/** Asks the router for its address on the internet side, over NAT-PMP or UPnP. Neither needs a password. */
object RouterWan {
    fun find(gateway: String, binder: NetBinder = NetBinder.Default, timeoutMs: Int = 2500): String? = natPmp(gateway, binder) ?: upnp(gateway, binder, timeoutMs)

    private fun natPmp(gateway: String, binder: NetBinder): String? = runCatching {
        binder.openUdp(400).use { socket ->
            repeat(2) { attempt ->
                socket.send(DatagramPacket(ByteArray(2), 2, InetAddress.getByName(gateway), 5351))
                val reply = DatagramPacket(ByteArray(64), 64)
                runCatching { socket.receive(reply) }.onSuccess { return parseNatPmp(reply.data, reply.length) }.onFailure { if (attempt == 1) return null }
            }
        }
        null
    }.getOrNull()

    internal fun parseNatPmp(data: ByteArray, length: Int): String? =
        if (length >= 12 && data[1] == 128.toByte() && data[2].toInt() == 0 && data[3].toInt() == 0) usable(Ip.format(Ip.fromBytes(data, 8))) else null

    private fun upnp(gateway: String, binder: NetBinder, timeoutMs: Int): String? {
        val replies = runCatching { Ssdp.discover(timeoutMs.toLong() / 2, binder, targets = listOf("urn:schemas-upnp-org:device:InternetGatewayDevice:1", "urn:schemas-upnp-org:service:WANIPConnection:1")) }.getOrNull() ?: return null
        for (location in replies.values.filter { it["source"] == gateway }.mapNotNull { it["location"] }.distinct()) {
            val base = runCatching { URI(location) }.getOrNull()?.takeIf { it.host == gateway } ?: continue
            val port = if (base.port > 0) base.port else 80
            val description = runCatching { HttpProbe.fetch(gateway, port, false, base.rawPath.ifEmpty { "/" }, timeoutMs, binder, 128 * 1024).body }.getOrNull() ?: continue
            for ((service, control) in controlPoints(description)) {
                val path = runCatching { base.resolve(control).rawPath }.getOrNull() ?: continue
                val body = """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:GetExternalIPAddress xmlns:u="$service"/></s:Body></s:Envelope>"""
                val headers = mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPAction" to "\"$service#GetExternalIPAddress\"")
                val reply = runCatching { HttpProbe.fetch(gateway, port, false, path, timeoutMs, binder, method = "POST", headers = headers, content = body.toByteArray()).body }.getOrNull() ?: continue
                Regex("<NewExternalIPAddress>\\s*([\\d.]+)\\s*</NewExternalIPAddress>").find(reply)?.groupValues?.get(1)?.let(::usable)?.let { return it }
            }
        }
        return null
    }

    internal fun controlPoints(xml: String): List<Pair<String, String>> = Regex("<service>(.*?)</service>", RegexOption.DOT_MATCHES_ALL).findAll(xml).mapNotNull { match ->
        fun tag(name: String) = Regex("<$name>\\s*(.*?)\\s*</$name>", RegexOption.DOT_MATCHES_ALL).find(match.value)?.groupValues?.get(1)
        val type = tag("serviceType") ?: return@mapNotNull null
        if (type.contains(":WANIPConnection:") || type.contains(":WANPPPConnection:")) tag("controlURL")?.let { type to it } else null
    }.toList()

    private fun usable(address: String): String? = address.takeIf { Ip.parseV4(it) != null && it != "0.0.0.0" }
}
