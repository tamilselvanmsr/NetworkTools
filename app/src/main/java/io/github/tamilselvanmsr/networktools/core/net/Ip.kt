package io.github.tamilselvanmsr.networktools.core.net

import java.net.Inet4Address
import java.net.InetAddress

/** IPv4 addresses are handled as Ints in network order, which keeps sweeps over large ranges cheap. */
object Ip {
    fun parseV4(text: String): Int? {
        val parts = text.trim().split('.')
        if (parts.size != 4) return null
        var value = 0
        for (part in parts) {
            if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return null
            val octet = part.toInt()
            if (octet > 255) return null
            value = (value shl 8) or octet
        }
        return value
    }

    fun format(address: Int): String =
        "${address ushr 24 and 0xFF}.${address ushr 16 and 0xFF}.${address ushr 8 and 0xFF}.${address and 0xFF}"

    fun toInet(address: Int): InetAddress = InetAddress.getByAddress(toBytes(address))

    fun toBytes(address: Int): ByteArray =
        byteArrayOf((address ushr 24).toByte(), (address ushr 16).toByte(), (address ushr 8).toByte(), address.toByte())

    fun fromBytes(bytes: ByteArray, offset: Int = 0): Int =
        (bytes[offset].toInt() and 0xFF shl 24) or (bytes[offset + 1].toInt() and 0xFF shl 16) or
            (bytes[offset + 2].toInt() and 0xFF shl 8) or (bytes[offset + 3].toInt() and 0xFF)

    fun fromInet(address: InetAddress): Int? = (address as? Inet4Address)?.let { fromBytes(it.address) }

    fun isLiteral(text: String): Boolean = parseV4(text) != null || (text.contains(':') && text.all { it.isLetterOrDigit() || it in ":.%" })

    /** Sorts numerically, so .9 comes before .10. */
    val comparator: Comparator<String> = Comparator { a, b ->
        val left = parseV4(a)
        val right = parseV4(b)
        when {
            left != null && right != null -> Integer.compareUnsigned(left, right)
            left != null -> -1
            right != null -> 1
            else -> a.compareTo(b)
        }
    }

    fun reverseName(address: Int): String =
        "${address and 0xFF}.${address ushr 8 and 0xFF}.${address ushr 16 and 0xFF}.${address ushr 24 and 0xFF}.in-addr.arpa"

    fun reverseName(address: InetAddress): String {
        fromInet(address)?.let { return reverseName(it) }
        val hex = address.address.joinToString("") { "%02x".format(it) }
        return hex.reversed().toList().joinToString(".") + ".ip6.arpa"
    }

    /** Public addresses are the only ones worth sending to a geolocation service. */
    fun isPublic(text: String): Boolean {
        val address = runCatching { if (isLiteral(text)) InetAddress.getByName(text.substringBefore('%')) else null }.getOrNull() ?: return false
        if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress || address.isAnyLocalAddress) return false
        val v4 = fromInet(address) ?: return (address.address[0].toInt() and 0xFE) != 0xFC
        val first = v4 ushr 24
        val second = v4 ushr 16 and 0xFF
        return !(first == 100 && second in 64..127) && first != 0 && first < 224
    }
}

data class Subnet(val address: Int, val prefix: Int) {
    init {
        require(prefix in 0..32) { "Prefix length must be between 0 and 32" }
    }

    val mask: Int get() = if (prefix == 0) 0 else -1 shl (32 - prefix)
    val network: Int get() = address and mask
    val broadcast: Int get() = network or mask.inv()
    val size: Long get() = 1L shl (32 - prefix)
    val firstHost: Int get() = if (prefix >= 31) network else network + 1
    val lastHost: Int get() = if (prefix >= 31) broadcast else broadcast - 1
    val hostCount: Long get() = if (prefix >= 31) size else size - 2
    val wildcard: Int get() = mask.inv()

    operator fun contains(other: Int): Boolean = (other and mask) == network

    fun hosts(): Sequence<Int> = generateSequence(0L) { it + 1 }.takeWhile { it < hostCount }.map { firstHost + it.toInt() }

    /** Splits this block into equal blocks of [newPrefix]. */
    fun split(newPrefix: Int): Sequence<Subnet> {
        require(newPrefix in prefix..32)
        val count = 1L shl (newPrefix - prefix)
        val step = 1L shl (32 - newPrefix)
        return generateSequence(0L) { it + 1 }.takeWhile { it < count }.map { Subnet((network + it * step).toInt(), newPrefix) }
    }

    /** A block of at most [maxHosts] addresses around this address, for networks too large to sweep whole. */
    fun limitedTo(maxHosts: Long): Subnet {
        var narrowed = prefix
        while (narrowed < 32 && (1L shl (32 - narrowed)) > maxHosts) narrowed++
        return Subnet(address, narrowed)
    }

    override fun toString(): String = "${Ip.format(network)}/$prefix"

    companion object {
        fun parse(text: String): Subnet? {
            val address = Ip.parseV4(text.substringBefore('/')) ?: return null
            val suffix = text.substringAfter('/', "32").trim()
            val prefix = suffix.toIntOrNull() ?: Ip.parseV4(suffix)?.let { prefixOf(it) } ?: return null
            return if (prefix in 0..32) Subnet(address, prefix) else null
        }

        fun prefixOf(mask: Int): Int? {
            val ones = Integer.bitCount(mask)
            return if (ones == 0 || mask == (-1 shl (32 - ones))) ones else null
        }
    }
}

object TargetParser {
    const val MAX_TARGETS = 65_536

    /** Accepts host names, single addresses, CIDR blocks and ranges, separated by commas, spaces or lines. */
    fun parse(text: String): List<String> {
        val result = LinkedHashSet<String>()
        for (token in text.split(',', ' ', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }) {
            when {
                token.contains('/') -> {
                    val subnet = Subnet.parse(token) ?: throw IllegalArgumentException("\"$token\" is not a valid address block")
                    require(subnet.size <= MAX_TARGETS) { "$token is too large to scan; use /16 or smaller" }
                    subnet.hosts().forEach { result += Ip.format(it) }
                }
                token.contains('-') && Ip.parseV4(token.substringBefore('-')) != null -> {
                    val start = Ip.parseV4(token.substringBefore('-'))!!
                    val endText = token.substringAfter('-')
                    val end = Ip.parseV4(endText)
                        ?: endText.toIntOrNull()?.takeIf { it in 0..255 }?.let { (start and 0xFF.inv()) or it }
                        ?: throw IllegalArgumentException("\"$token\" is not a valid range")
                    val count = (end.toLong() and 0xFFFFFFFFL) - (start.toLong() and 0xFFFFFFFFL)
                    require(count in 0 until MAX_TARGETS) { "\"$token\" is not a valid range" }
                    for (offset in 0..count) result += Ip.format(start + offset.toInt())
                }
                else -> result += hostOf(token)
            }
            require(result.size <= MAX_TARGETS) { "Too many targets" }
        }
        return result.toList()
    }

    /** People paste URLs into host fields; keep only the host. */
    fun hostOf(text: String): String {
        val host = text.trim().substringAfter("://").substringBefore('/').substringAfterLast('@')
        return when {
            host.startsWith("[") -> host.substringAfter('[').substringBefore(']')
            host.count { it == ':' } == 1 -> host.substringBefore(':')
            else -> host
        }
    }
}
