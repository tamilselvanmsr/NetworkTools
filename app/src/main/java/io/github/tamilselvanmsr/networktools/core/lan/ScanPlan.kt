package io.github.tamilselvanmsr.networktools.core.lan

import io.github.tamilselvanmsr.networktools.core.net.AddressRanges
import io.github.tamilselvanmsr.networktools.core.net.AddressScope
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Subnet

/**
 * One part of a connection that can be scanned.
 *
 * @param more addresses that belong to it but lie outside the block, and what each of them is
 * @param isGuess whether nobody has said how large the block is
 */
data class ScanBlock(val subnet: Subnet, val more: Map<String, String> = emptyMap(), val isGuess: Boolean = false)

/** Works out which addresses can be found behind connections that give the phone no more than an address of its own. */
object ScanPlan {
    const val ROUTER = "Provider's router"
    const val DNS = "DNS server"
    const val BEHIND_VPN = "Behind the VPN"
    private val inner = setOf(AddressScope.PRIVATE, AddressScope.CGNAT, AddressScope.TRANSLATION)

    /** The most blocks to offer for one VPN. Some split the whole internet into dozens. */
    private const val MOST_BLOCKS = 8

    private fun isInner(address: String) = AddressRanges.scopeOf(address) in inner

    /** The routers on the way that belong to the provider: all up to the last one with an address that only works inside. */
    fun providerRouters(hops: List<String>, gateway: String): List<String> = hops.take(hops.indexOfLast { isInner(it) } + 1).filter { it != gateway }.distinct()

    /** Phones are kept apart on mobile networks. What answers is the provider's own equipment. */
    fun mobile(own: Subnet, gateway: String, dns: List<String>, hops: List<String>): ScanBlock =
        ScanBlock(own, (dns.filter { Ip.parseV4(it) != null }.associateWith { DNS } + providerRouters(hops, gateway).associateWith { ROUTER }) - Ip.format(own.address))

    /**
     * @param routes where the VPN leads, such as "192.168.50.0/24"
     * @return the block that the phone is in, then those behind the VPN
     */
    fun vpn(own: Subnet, gateway: String, dns: List<String>, routes: List<String>): List<ScanBlock> {
        val self = Ip.format(own.address)
        val led = routes.mapNotNull { Subnet.parse(it.substringBefore(' ')) }.filter { it.prefix > 0 && AddressRanges.scopeOf(it) in setOf(AddressScope.PRIVATE, AddressScope.CGNAT) }.distinctBy { it.network to it.prefix }
        val (single, blocks) = led.partition { it.prefix >= 31 }
        val around = blocks.filter { own.address in it }.maxByOrNull { it.prefix }
        val more = (single.flatMap { it.hosts().toList() }.map(Ip::format).associateWith { BEHIND_VPN } + (dns + gateway).filter(::isInner).associateWith { if (it == gateway) "" else DNS }) - self
        val first = when {
            own.prefix <= 30 -> ScanBlock(own, more)
            around != null -> ScanBlock(Subnet(own.address, around.prefix), more)
            // Most home-made VPNs hand out addresses from such a block, and the server has the first one.
            else -> ScanBlock(Subnet(own.address, 24), more, isGuess = true)
        }
        return listOf(first) + blocks.filterNot { own.address in it }.sortedByDescending { it.prefix }.take(MOST_BLOCKS).map { ScanBlock(it) }
    }

    /** What lies between a router at home and the internet, or null when that is the internet itself. */
    fun beyond(gateway: String, hops: List<String>): ScanBlock? {
        val routers = providerRouters(hops, gateway).ifEmpty { return null }
        return ScanBlock(Subnet(Ip.parseV4(routers.first()) ?: return null, 32), routers.associateWith { ROUTER })
    }
}
