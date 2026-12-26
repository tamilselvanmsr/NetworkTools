package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.capture.Flow
import io.github.tamilselvanmsr.networktools.core.capture.FlowApp
import io.github.tamilselvanmsr.networktools.core.capture.FlowState
import io.github.tamilselvanmsr.networktools.core.capture.Proto
import io.github.tamilselvanmsr.networktools.core.capture.SocketTable
import io.github.tamilselvanmsr.networktools.core.capture.Verdict
import io.github.tamilselvanmsr.networktools.core.scan.PortCatalog
import io.github.tamilselvanmsr.networktools.core.scan.Protocol
import io.github.tamilselvanmsr.networktools.core.scan.ServiceFamily
import io.github.tamilselvanmsr.networktools.core.scan.ServiceNames
import io.github.tamilselvanmsr.networktools.platform.Discovery
import io.github.tamilselvanmsr.networktools.platform.InterfaceKind
import io.github.tamilselvanmsr.networktools.ui.components.clock
import io.github.tamilselvanmsr.networktools.ui.components.delayTint
import io.github.tamilselvanmsr.networktools.ui.components.duration
import io.github.tamilselvanmsr.networktools.ui.components.readNetwork
import io.github.tamilselvanmsr.networktools.ui.screens.FlowFilter
import io.github.tamilselvanmsr.networktools.ui.screens.FlowGroup
import io.github.tamilselvanmsr.networktools.ui.screens.FlowLine
import io.github.tamilselvanmsr.networktools.ui.screens.endpoint
import io.github.tamilselvanmsr.networktools.ui.screens.sharesOf
import io.github.tamilselvanmsr.networktools.ui.theme.Tint
import java.net.InetAddress
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small decisions behind the lists of devices, connections and rules. */
class TrafficTest {
    private fun flow(id: Int, remote: String, port: Int, protocol: Int = Proto.TCP, change: Flow.() -> Unit = {}) =
        Flow(id, protocol, InetAddress.getByName("10.111.222.1"), 40_000 + id, InetAddress.getByName(remote), port, 1_000L * id).apply(change)

    private val browser = FlowApp(10_123, "Browser", "org.example.browser")

    @Test
    fun `labels services briefly and names the port only where it is unusual`() {
        val labels = listOf("https" to 443, "http" to 80, "http" to 8801, "ssh" to 22, "ssh" to 2222, "ftp" to 21, "googlecast" to 8009, "" to 1234, "mysql" to 3306).map { (name, port) -> ServiceNames.labelOf(name, port, Protocol.TCP) }
        assertEquals(listOf("HTTPS", "HTTP", "HTTP 8801", "SSH", "SSH 2222", "FTP", "Cast", "Port 1234", "MySQL"), labels)
        assertEquals("DNS", ServiceNames.labelOf("dns", 53, Protocol.UDP))
    }

    @Test
    fun `sorts the usual services into families`() {
        assertEquals(listOf(ServiceFamily.SHELL, ServiceFamily.WEB, ServiceFamily.SECURE_WEB, ServiceFamily.FILES, ServiceFamily.OTHER), listOf("ssh", "http", "https", "ftp", "something").map(ServiceFamily::of))
        // A colour for each of the ports that people meet most.
        for (port in listOf(21, 22, 23, 25, 53, 80, 110, 143, 443, 445, 554, 631, 1883, 3306, 3389, 5432, 5900, 6379, 8080, 9100)) assertTrue("Port $port", ServiceFamily.of(PortCatalog.nameOf(port, Protocol.TCP)) != ServiceFamily.OTHER)
    }

    @Test
    fun `colours answer times by how they feel`() {
        assertEquals(listOf(Tint.GREEN, Tint.YELLOW, Tint.RED), listOf(4.0, 68.6, 250.0).map { delayTint(it) })
        assertEquals("The same time is quick for a server far away", Tint.GREEN, delayTint(68.6, far = true))
    }

    @Test
    fun `reads networks as people type them`() {
        assertEquals(listOf("192.168.50.0/24", "10.0.0.0/20", "172.16.4.128/25"), listOf("192.168.50.17", " 10.0.0.9/20 ", "172.16.4.200/25").map { readNetwork(it).toString() })
        for (text in listOf("", "office", "300.1.1.1", "10.0.0.0/40")) assertNull(text, readNetwork(text))
    }

    @Test
    fun `knows interfaces by their names`() =
        assertEquals(listOf(InterfaceKind.WIFI, InterfaceKind.MOBILE, InterfaceKind.TRANSLATION, InterfaceKind.HOTSPOT, InterfaceKind.VPN, InterfaceKind.LOOPBACK, InterfaceKind.OTHER), listOf("wlan0", "rmnet_data2", "v4-rmnet_data2", "ap0", "tun0", "lo", "dummy0").map(InterfaceKind::of))

    @Test
    fun `finds connections by anything that can be seen of them`() {
        val web = flow(1, "93.184.216.34", 443) {
            app = browser
            host = "www.example.com"
            state = FlowState.OPEN
        }
        val name = flow(2, "10.111.222.2", 53, Proto.UDP) {
            host = "ads.example.net"
            state = FlowState.BLOCKED
            verdict = Verdict("Known for harm: malware", blocks = true, isThreat = true)
        }
        fun found(filter: FlowFilter) = listOf(web, name).filter(filter::matches).map { it.id }
        for (text in listOf("EXAMPLE.com", "93.184", "443", "brow", "org.example", "https")) assertEquals(text, listOf(1), found(FlowFilter(text)))
        assertEquals(listOf(1, 2), found(FlowFilter("example")))
        assertEquals("A port is a whole number", emptyList<Int>(), found(FlowFilter("44")))
        assertEquals(listOf(listOf(1), listOf(2), listOf(2), listOf(2)), listOf(FlowGroup.ACTIVE, FlowGroup.DNS, FlowGroup.BLOCKED, FlowGroup.HARMFUL).map { found(FlowFilter(group = it)) })
        assertEquals(listOf(1), found(FlowFilter(app = "org.example.browser")))
        assertEquals("Connections without a known app can be asked for too", listOf(2), found(FlowFilter(app = FlowFilter.key(null))))
    }

    @Test
    fun `describes connections in a line`() {
        assertEquals(listOf("HTTPS", "TCP 40404", "QUIC", "Ping"), listOf(flow(1, "1.1.1.1", 443), flow(2, "1.1.1.1", 40_404), flow(3, "1.1.1.1", 443, Proto.UDP) { detected = "quic" }, flow(4, "1.1.1.1", 9, Proto.ICMP)).map { FlowLine(it).label })
        assertEquals(listOf("1.1.1.1:443", "[2606:4700::1111]:443", "1.1.1.1"), listOf(endpoint("1.1.1.1", 443), endpoint("2606:4700::1111", 443), endpoint("1.1.1.1", 0)))
        assertEquals("Nothing changed, so nothing has to be drawn again", FlowLine(flow(1, "1.1.1.1", 443)), FlowLine(flow(1, "1.1.1.1", 443)))
    }

    @Test
    fun `adds up what each app has moved`() {
        val flows = listOf(flow(1, "1.1.1.1", 443), flow(2, "1.1.1.1", 443), flow(3, "8.8.8.8", 443), flow(4, "8.8.8.8", 443))
        flows[0].app = browser
        flows[1].app = browser
        flows[0].receivedBytes = 1_000
        flows[1].sentBytes = 500
        flows[2].receivedBytes = 9_000
        val shares = sharesOf(flows)
        assertEquals(listOf(null to 9_000L, browser to 1_500L), shares.map { it.app to it.total })
        assertEquals(listOf(2, 2), shares.map { it.connections })
    }

    @Test
    fun `finds the owner of a connection in the kernel's tables`() {
        val tcp = """
              sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode
               0: 0100007F:13AD 00000000:0000 0A 00000000:00000000 00:00000000 00000000  2000        0 1 1 0000000000000000 100 0 0 10 0
               1: 01DE6F0A:9C41 22D8B85D:01BB 02 00000000:00000000 01:00000000 00000000 10123        0 2 1 0000000000000000 20 4 30 10 -1
        """.trimIndent()
        val target = InetAddress.getByName("93.184.216.34").address
        assertEquals(10_123, SocketTable.ownerOf(tcp.lineSequence(), 40_001, target, 443))
        assertEquals("Another connection from the same port", -1, SocketTable.ownerOf(tcp.lineSequence(), 40_001, InetAddress.getByName("1.1.1.1").address, 443))
        assertEquals("A socket that talks to anyone", 2_000, SocketTable.ownerOf(tcp.lineSequence(), 5_037, target, 443))
        val tcp6 = "   3: 0000000000000000FFFF000001DE6F0A:9C42 0000000000000000FFFF000022D8B85D:01BB 01 00000000:00000000 00:00000000 00000000 10124        0 3\n" +
            "   4: 0000006E00FD00000000000001000000:9C43 00470626000000000000000011110000:01BB 01 00000000:00000000 00:00000000 00000000 10125        0 4"
        assertEquals("IPv4 on an IPv6 socket", 10_124, SocketTable.ownerOf(tcp6.lineSequence(), 40_002, target, 443))
        assertEquals(10_125, SocketTable.ownerOf(tcp6.lineSequence(), 40_003, InetAddress.getByName("2606:4700::1111").address, 443))
        assertEquals(-1, SocketTable.ownerOf(sequenceOf("nonsense", ""), 1, target, 2))
    }

    @Test
    fun `keeps discoveries in one line each`() {
        val found = Discovery(1_700_000_000_000, "Odd\tapp\n", "org.example.odd", "bad.example", "Known for harm: malware", blocked = true)
        assertEquals(found.copy(app = "Odd app "), Discovery.parse(found.toLine()))
        assertNull(Discovery.parse("half a line"))
    }

    @Test
    fun `tells times and durations`() {
        val zone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            assertEquals(listOf("22:13:20", "22:13:20.045"), listOf(clock(1_700_000_000_045), clock(1_700_000_000_045, exact = true)))
        } finally {
            TimeZone.setDefault(zone)
        }
        assertEquals(listOf("400 ms", "2.5 s", "42 s", "2 min 5 s", "3 h 12 min", "3 days 1 h"), listOf(duration(400), duration(2_500), duration(42_000), duration(125_000), duration(11_520_000), duration(262_800_000)))
    }
}
