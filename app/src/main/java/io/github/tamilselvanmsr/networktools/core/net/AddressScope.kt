package io.github.tamilselvanmsr.networktools.core.net

import java.math.BigInteger
import java.net.InetAddress

/** How far an address reaches, which decides who can connect to it. */
enum class AddressScope(val label: String, val summary: String) {
    PRIVATE("Private", "Only works inside your own network. Your router swaps it for a public address on the way to the internet (NAT), so nobody outside can connect to it directly. Millions of homes use the same addresses."),
    CGNAT("CGNAT", "Used inside a provider's network, between your router and the internet. Many customers share one public address, so port forwarding, hosting a server and some games and calls do not work from outside."),
    PUBLIC("Public", "Unique on the whole internet. Other computers can reach it from anywhere, unless a router or firewall stops them."),
    UNIQUE_LOCAL("Private", "The IPv6 kind of private address. It works inside your own network and is never routed on the internet."),
    LINK_LOCAL("Link-local", "Works only between devices on the same cable or Wi-Fi network, and no router passes it on. Every IPv6 device has one. On IPv4 it means that no router handed out an address."),
    LOOPBACK("Loopback", "The device talking to itself. Nothing sent to it ever leaves the device."),
    MULTICAST("Multicast", "Reaches a group of devices at once, which is how they find each other on a network. It never belongs to a single device."),
    BROADCAST("Broadcast", "Reaches every device on the local network at once."),
    DOCUMENTATION("Documentation", "Set aside for examples in manuals, so it is not used on real networks."),
    TRANSLATION("Translation", "Used between IPv4 and IPv6, so that devices with only one of them can reach the other."),
    RESERVED("Reserved", "Set aside for special uses, so it is not given to ordinary devices."),
}

/**
 * The classes into which IPv4 addresses were sorted in the early days, by their first number. Networks may have any size today, but the three
 * private blocks still go by these letters.
 */
enum class AddressClass(val numbers: IntRange, val summary: String) {
    A(0..127, "For very large networks. The private block of this class is 10.0.0.0 to 10.255.255.255."),
    B(128..191, "For medium networks. The private block of this class is 172.16.0.0 to 172.31.255.255."),
    C(192..223, "For small networks. The private block of this class is 192.168.0.0 to 192.168.255.255, which most homes use."),
    D(224..239, "For groups of devices (multicast)."),
    E(240..255, "Kept for experiments."),
}

/** One block from the IANA special-purpose registries. */
data class AddressRange(val block: String, val scope: AddressScope, val use: String, val standard: String) {
    val prefix: Int = block.substringAfter('/').toInt()
    private val start: ByteArray = InetAddress.getByName(block.substringBefore('/')).address
    val isIpv4: Boolean get() = start.size == 4

    /** How many addresses it holds. */
    val size: BigInteger get() = BigInteger.ONE.shiftLeft(start.size * 8 - prefix)

    val first: String get() = block.substringBefore('/')
    val last: String
        get() {
            val end = start.copyOf()
            for (bit in prefix until end.size * 8) end[bit / 8] = (end[bit / 8].toInt() or (0x80 ushr bit % 8)).toByte()
            return InetAddress.getByAddress(end).hostAddress.orEmpty()
        }

    operator fun contains(address: ByteArray): Boolean {
        if (address.size != start.size) return false
        for (bit in 0 until prefix) {
            val mask = 0x80 ushr bit % 8
            if ((address[bit / 8].toInt() xor start[bit / 8].toInt()) and mask != 0) return false
        }
        return true
    }
}

object AddressRanges {
    val v4: List<AddressRange> = listOf(
        AddressRange("10.0.0.0/8", AddressScope.PRIVATE, "Large private networks: companies, VPNs and some providers", "RFC 1918"),
        AddressRange("172.16.0.0/12", AddressScope.PRIVATE, "Medium private networks, and what Docker uses by default", "RFC 1918"),
        AddressRange("192.168.0.0/16", AddressScope.PRIVATE, "Home and small office networks", "RFC 1918"),
        AddressRange("100.64.0.0/10", AddressScope.CGNAT, "Between a provider's NAT and its customers' routers", "RFC 6598"),
        AddressRange("127.0.0.0/8", AddressScope.LOOPBACK, "The device itself, also called localhost", "RFC 1122"),
        AddressRange("169.254.0.0/16", AddressScope.LINK_LOCAL, "What a device picks for itself when no router hands out an address", "RFC 3927"),
        AddressRange("224.0.0.0/4", AddressScope.MULTICAST, "Groups, such as mDNS (224.0.0.251) and UPnP (239.255.255.250)", "RFC 5771"),
        AddressRange("255.255.255.255/32", AddressScope.BROADCAST, "Everyone on the local network", "RFC 919"),
        AddressRange("192.0.2.0/24", AddressScope.DOCUMENTATION, "Examples in manuals", "RFC 5737"),
        AddressRange("198.51.100.0/24", AddressScope.DOCUMENTATION, "Examples in manuals", "RFC 5737"),
        AddressRange("203.0.113.0/24", AddressScope.DOCUMENTATION, "Examples in manuals", "RFC 5737"),
        AddressRange("192.0.0.0/24", AddressScope.TRANSLATION, "What phones give themselves on mobile networks that only carry IPv6", "RFC 7335"),
        AddressRange("198.18.0.0/15", AddressScope.RESERVED, "Speed tests between lab equipment", "RFC 2544"),
        AddressRange("0.0.0.0/8", AddressScope.RESERVED, "\"This network\": no address yet, or any address", "RFC 791"),
        AddressRange("240.0.0.0/4", AddressScope.RESERVED, "Kept for the future and never used", "RFC 1112"),
    )

    val v6: List<AddressRange> = listOf(
        AddressRange("fe80::/10", AddressScope.LINK_LOCAL, "Every device's own address on its local network", "RFC 4291"),
        AddressRange("fc00::/7", AddressScope.UNIQUE_LOCAL, "Private networks. In practice they start with fd", "RFC 4193"),
        AddressRange("fec0::/10", AddressScope.UNIQUE_LOCAL, "Site-local addresses, the former kind of private network", "RFC 3879"),
        AddressRange("2001:db8::/32", AddressScope.DOCUMENTATION, "Examples in manuals", "RFC 3849"),
        AddressRange("2000::/3", AddressScope.PUBLIC, "Global addresses, the public internet of IPv6", "RFC 4291"),
        AddressRange("::1/128", AddressScope.LOOPBACK, "The device itself", "RFC 4291"),
        AddressRange("64:ff9b::/96", AddressScope.TRANSLATION, "IPv4 addresses as seen from networks that only carry IPv6 (NAT64)", "RFC 6052"),
        AddressRange("ff00::/8", AddressScope.MULTICAST, "Groups, such as all devices on the network (ff02::1)", "RFC 4291"),
    )

    /** The special block an address belongs to. Null for ordinary public IPv4 addresses and for text that is no address. */
    fun of(address: String): AddressRange? {
        val bytes = bytesOf(address) ?: return null
        return (if (bytes.size == 4) v4 else v6).filter { bytes in it }.maxByOrNull { it.prefix }
    }

    fun scopeOf(address: String): AddressScope? {
        val bytes = bytesOf(address) ?: return null
        return of(address)?.scope ?: if (bytes.size == 4) AddressScope.PUBLIC else AddressScope.RESERVED
    }

    /** Null for IPv6, which has no classes. */
    fun classOf(address: String): AddressClass? = bytesOf(address)?.takeIf { it.size == 4 }?.let { bytes -> AddressClass.entries.first { (bytes[0].toInt() and 0xFF) in it.numbers } }

    /** The scope that every address of a block has, or null when the block spans several. */
    fun scopeOf(subnet: Subnet): AddressScope? {
        val first = of(Ip.format(subnet.network))
        val last = of(Ip.format(subnet.broadcast))
        if (first != null || last != null) return first?.scope?.takeIf { it == last?.scope && first.prefix <= subnet.prefix && last!!.prefix <= subnet.prefix }
        val special = v4.any { range -> Ip.parseV4(range.first)?.let { it in subnet } == true }
        return if (special) null else AddressScope.PUBLIC
    }

    private fun bytesOf(address: String): ByteArray? {
        val text = address.substringBefore('/').substringBefore('%').trim()
        if (!Ip.isLiteral(text)) return null
        return runCatching { InetAddress.getByName(text).address }.getOrNull()
    }
}
