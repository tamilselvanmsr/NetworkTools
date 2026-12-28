package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.net.AddressRanges
import io.github.tamilselvanmsr.networktools.core.net.AddressScope
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.net.Nat
import io.github.tamilselvanmsr.networktools.core.net.NatKind
import io.github.tamilselvanmsr.networktools.core.net.OuiDatabase
import io.github.tamilselvanmsr.networktools.core.net.PublicAddressClient
import io.github.tamilselvanmsr.networktools.core.net.RouterWan
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.net.TargetParser
import io.github.tamilselvanmsr.networktools.core.net.WakeOnLan
import io.github.tamilselvanmsr.networktools.core.scan.PortCatalog
import io.github.tamilselvanmsr.networktools.core.scan.PortParser
import io.github.tamilselvanmsr.networktools.core.scan.Protocol
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AddressTest {
    @Test
    fun parsesAndFormatsAddresses() {
        for (text in listOf("0.0.0.0", "192.168.1.254", "255.255.255.255")) assertEquals(text, Ip.format(Ip.parseV4(text)!!))
        for (text in listOf("256.1.1.1", "1.2.3", "a.b.c.d", "1.2.3.4.5", "", "1..2.3")) assertNull(text, Ip.parseV4(text))
        assertEquals("4.3.2.1.in-addr.arpa", Ip.reverseName(Ip.parseV4("1.2.3.4")!!))
    }

    @Test
    fun knowsPublicFromPrivate() {
        for (text in listOf("8.8.8.8", "2606:4700::1111")) assertTrue(text, Ip.isPublic(text))
        for (text in listOf("10.0.0.1", "192.168.1.1", "172.16.0.1", "100.64.3.2", "127.0.0.1", "169.254.1.1", "224.0.0.1", "fe80::1", "fd00::1", "example.com")) assertFalse(text, Ip.isPublic(text))
    }

    @Test
    fun calculatesSubnets() {
        val subnet = Subnet.parse("192.168.10.77/26")!!
        assertEquals("192.168.10.64", Ip.format(subnet.network))
        assertEquals("192.168.10.127", Ip.format(subnet.broadcast))
        assertEquals("255.255.255.192", Ip.format(subnet.mask))
        assertEquals(62, subnet.hosts().count())
        assertEquals(subnet.network, Subnet.parse("192.168.10.77/255.255.255.192")!!.network)
        assertEquals(2, Subnet.parse("10.0.0.0/31")!!.hosts().count())
        assertEquals(1, Subnet.parse("10.0.0.5")!!.hosts().count())
        assertEquals(4_294_967_294L, Subnet.parse("0.0.0.0/0")!!.hostCount)
        assertNull(Subnet.parse("10.0.0.0/33"))
        assertNull(Subnet.parse("10.0.0.0/255.0.255.0"))
        assertEquals(listOf("10.0.0.0/25", "10.0.0.128/25"), Subnet.parse("10.0.0.0/24")!!.split(25).map { it.toString() }.toList())
        assertEquals("172.16.40.0/22", Subnet.parse("172.16.43.9/16")!!.limitedTo(1024).toString())
    }

    @Test
    fun parsesTargets() {
        assertEquals(listOf("10.0.0.1", "10.0.0.2", "10.0.0.3", "host.local"), TargetParser.parse("10.0.0.1-3, host.local 10.0.0.2"))
        assertEquals(6, TargetParser.parse("192.168.1.0/29").size)
        assertEquals(258, TargetParser.parse("10.0.0.255-10.0.2.0").size)
        assertEquals("example.com", TargetParser.hostOf("https://user@example.com:8443/path?q=1"))
        assertEquals("2001:db8::1", TargetParser.hostOf("http://[2001:db8::1]:80/"))
        assertEquals("fe80::1", TargetParser.hostOf("fe80::1"))
        assertThrows(IllegalArgumentException::class.java) { TargetParser.parse("10.0.0.0/8") }
        assertThrows(IllegalArgumentException::class.java) { TargetParser.parse("10.0.0.9-3") }
    }

    @Test
    fun parsesPorts() {
        assertArrayEquals(intArrayOf(22, 80, 81, 82), PortParser.parse("80-82, 22, 80"))
        assertEquals(65535, PortParser.parse("1-").size)
        for (bad in listOf("", "0", "65536", "9-3", "http")) assertThrows(bad, IllegalArgumentException::class.java) { PortParser.parse(bad) }
        assertEquals("ssh", PortCatalog.nameOf(22, Protocol.TCP))
        for (preset in PortCatalog.Preset.entries) for (protocol in Protocol.entries) {
            val ports = preset.ports(protocol, "1")
            assertEquals("$preset has repeated ports", ports.size, ports.distinct().size)
        }
    }

    @Test
    fun handlesMacAddresses() {
        assertEquals("AA:BB:CC:DD:EE:0F", Mac.normalize("aabb.ccdd.ee0f"))
        assertNull(Mac.normalize("AA:BB:CC"))
        assertTrue(Mac.isRandomized("DA:A1:19:00:00:01"))
        assertFalse(Mac.isRandomized("00:1A:11:00:00:01"))
        assertEquals("00:11:22:33:44:55", Mac.fromEui64(java.net.InetAddress.getByName("fe80::211:22ff:fe33:4455").address))
        val packet = WakeOnLan.packet("01-02-03-04-05-06")
        assertEquals(102, packet.size)
        assertArrayEquals(byteArrayOf(-1, -1, -1, -1, -1, -1, 1, 2, 3, 4, 5, 6), packet.copyOf(12))
    }

    @Test
    fun findsVendors() {
        val database = File("src/main/assets/oui.dat").inputStream().use { OuiDatabase.load(it) }
        assertTrue(database.size > 50_000)
        assertEquals("Raspberry Pi Foundation", database.lookup("B8:27:EB:12:34:56"))
        assertTrue(database.lookup("3C:5A:B4:00:00:00")!!.contains("Google"))
        assertNull(database.lookup("02:00:00:00:00:01"))
    }

    @Test
    fun addressScopes() {
        val expected = mapOf(
            "192.168.1.50" to AddressScope.PRIVATE, "10.255.0.1" to AddressScope.PRIVATE, "172.31.9.9" to AddressScope.PRIVATE, "172.32.0.1" to AddressScope.PUBLIC,
            "100.64.0.1" to AddressScope.CGNAT, "100.127.255.255" to AddressScope.CGNAT, "100.128.0.1" to AddressScope.PUBLIC, "8.8.8.8" to AddressScope.PUBLIC, "127.0.0.1" to AddressScope.LOOPBACK,
            "169.254.3.4" to AddressScope.LINK_LOCAL, "224.0.0.251" to AddressScope.MULTICAST, "255.255.255.255" to AddressScope.BROADCAST, "240.0.0.1" to AddressScope.RESERVED,
            "2606:4700:4700::1111" to AddressScope.PUBLIC, "fe80::1%wlan0" to AddressScope.LINK_LOCAL, "fd12::1/64" to AddressScope.UNIQUE_LOCAL, "::1" to AddressScope.LOOPBACK, "2001:db8::1" to AddressScope.DOCUMENTATION, "ff02::1" to AddressScope.MULTICAST,
        )
        for ((address, scope) in expected) assertEquals(address, scope, AddressRanges.scopeOf(address))
        for (text in listOf("example.com", "", "1.2.3")) assertNull(text, AddressRanges.scopeOf(text))
        assertEquals("192.168.0.0/16", AddressRanges.of("192.168.1.1")?.block)
        assertNull(AddressRanges.of("8.8.8.8"))
        val shared = AddressRanges.of("100.64.0.1")!!
        assertEquals(listOf("100.64.0.0", "100.127.255.255", "4194304"), listOf(shared.first, shared.last, shared.size.toString()))
    }

    @Test
    fun scopesOfWholeBlocks() {
        fun scope(block: String) = AddressRanges.scopeOf(Subnet.parse(block)!!)
        assertEquals(AddressScope.PRIVATE, scope("10.0.0.0/22"))
        assertEquals(AddressScope.CGNAT, scope("100.64.0.0/10"))
        assertEquals(AddressScope.PUBLIC, scope("8.8.8.0/24"))
        assertNull("from private into public", scope("192.168.0.0/15"))
        assertNull("everything", scope("0.0.0.0/0"))
        assertNull("private and more", scope("172.0.0.0/8"))
    }

    @Test
    fun natKinds() {
        val home = "192.168.1.5"
        val public = "122.164.10.20"
        assertEquals(NatKind.NONE, Nat.classify(public, public, null, emptyList(), mobile = false))
        assertEquals(NatKind.ROUTER, Nat.classify(home, public, public, listOf("100.64.0.1"), mobile = false))
        assertEquals(NatKind.CGNAT, Nat.classify(home, public, "100.72.3.4", emptyList(), mobile = false))
        assertEquals(NatKind.DOUBLE, Nat.classify(home, public, "192.168.0.7", emptyList(), mobile = false))
        assertEquals(NatKind.CGNAT, Nat.classify(home, public, null, listOf("100.64.0.1", "182.79.1.1"), mobile = false))
        assertEquals(NatKind.UNKNOWN, Nat.classify(home, public, null, listOf("10.1.1.1"), mobile = false))
        assertEquals(NatKind.MOBILE, Nat.classify("10.120.1.1", public, null, emptyList(), mobile = true))
        assertEquals("122.164.10.20", PublicAddressClient.parse("fl=1\nh=1.1.1.1\nip=122.164.10.20\nloc=IN\n"))
        assertEquals("122.164.10.20", PublicAddressClient.parse("122.164.10.20\n"))
    }

    @Test
    fun routersTellTheirOutsideAddress() {
        assertEquals("100.72.3.4", RouterWan.parseNatPmp(byteArrayOf(0, 128.toByte(), 0, 0, 0, 0, 0, 9, 100, 72, 3, 4), 12))
        assertNull(RouterWan.parseNatPmp(byteArrayOf(0, 128.toByte(), 0, 3, 0, 0, 0, 9, 0, 0, 0, 0), 12))
        val xml = "<service><serviceType>urn:schemas-upnp-org:service:Layer3Forwarding:1</serviceType><controlURL>/l3</controlURL></service><service><serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType>\n<controlURL>/ctl/IPConn</controlURL></service>"
        assertEquals(listOf("urn:schemas-upnp-org:service:WANIPConnection:1" to "/ctl/IPConn"), RouterWan.controlPoints(xml))
    }

    @Test
    fun `tells the classes of addresses apart`() {
        for ((address, family) in listOf("10.1.2.3" to "A", "8.8.8.8" to "A", "127.0.0.1" to "A", "172.16.5.4" to "B", "172.217.1.1" to "B", "192.168.1.1/24" to "C", "203.0.113.7" to "C", "224.0.0.251" to "D", "255.255.255.255" to "E")) assertEquals(address, family, AddressRanges.classOf(address)?.name)
        assertNull(AddressRanges.classOf("fe80::1"))
        assertNull(AddressRanges.classOf("router"))
    }
}
