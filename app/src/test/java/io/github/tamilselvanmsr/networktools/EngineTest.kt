package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.iperf.IperfClient
import io.github.tamilselvanmsr.networktools.core.iperf.IperfConfig
import io.github.tamilselvanmsr.networktools.core.iperf.IperfDirection
import io.github.tamilselvanmsr.networktools.core.iperf.IperfInterval
import io.github.tamilselvanmsr.networktools.core.iperf.IperfReport
import io.github.tamilselvanmsr.networktools.core.iperf.IperfSecond
import io.github.tamilselvanmsr.networktools.core.iperf.IperfServer
import io.github.tamilselvanmsr.networktools.core.iperf.perSecond
import io.github.tamilselvanmsr.networktools.core.lan.DeviceKind
import io.github.tamilselvanmsr.networktools.core.lan.LanScanner
import io.github.tamilselvanmsr.networktools.core.lan.LanTarget
import io.github.tamilselvanmsr.networktools.core.lan.LinkLayer
import io.github.tamilselvanmsr.networktools.core.lan.ModelDatabase
import io.github.tamilselvanmsr.networktools.core.lan.Neighbour
import io.github.tamilselvanmsr.networktools.core.lan.ScanPlan
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.OuiDatabase
import io.github.tamilselvanmsr.networktools.core.net.Subnet
import io.github.tamilselvanmsr.networktools.core.scan.PortResult
import io.github.tamilselvanmsr.networktools.core.scan.PortScanner
import io.github.tamilselvanmsr.networktools.core.scan.PortState
import io.github.tamilselvanmsr.networktools.core.scan.ServiceDetector
import io.github.tamilselvanmsr.networktools.core.trace.ProbeReply
import io.github.tamilselvanmsr.networktools.core.trace.TraceEngine
import io.github.tamilselvanmsr.networktools.core.trace.Traceroute
import io.github.tamilselvanmsr.networktools.ui.components.breakable
import io.github.tamilselvanmsr.networktools.ui.components.withoutTrailingZeros
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the engines against real sockets on this machine. */
class EngineTest {
    private val loopback = InetAddress.getByName("127.0.0.1")

    private fun serving(greeting: String, answer: String = "", block: (Int) -> Unit) = ServerSocket(0, 50, loopback).use { server ->
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    runCatching {
                        socket.use {
                            if (greeting.isNotEmpty()) it.getOutputStream().write(greeting.toByteArray())
                            val request = ByteArray(2048)
                            if (it.getInputStream().read(request) > 0 && answer.isNotEmpty()) it.getOutputStream().write(answer.toByteArray())
                        }
                    }
                }
            }
        }
        block(server.localPort)
    }

    @Test
    fun findsOpenTcpPorts() = serving("SSH-2.0-OpenSSH_9.6p1 Ubuntu-3\r\n") { port ->
        val results = ConcurrentLinkedQueue<PortResult>()
        val closed = ServerSocket(0, 1, loopback).use { it.localPort }
        runBlocking { PortScanner.tcp(loopback, intArrayOf(port, closed), 16, 3000) { results += it } }
        assertEquals(PortState.OPEN, results.single { it.port == port }.state)
        assertEquals(PortState.CLOSED, results.single { it.port == closed }.state)
        val service = ServiceDetector.detect("127.0.0.1", port)!!
        assertEquals("ssh", service.name)
        assertEquals("OpenSSH 9.6p1", service.product)
        assertEquals("Ubuntu-3", service.detail)
    }

    @Test
    fun reportsEveryPortExactlyOnce() {
        val results = ConcurrentLinkedQueue<PortResult>()
        val ports = (40_000..40_399).toList().toIntArray()
        runBlocking { PortScanner.tcp(loopback, ports, 128, 250, retries = 1) { results += it } }
        assertEquals(ports.toList(), results.map { it.port }.sorted())
    }

    @Test
    fun recognisesWebServers() = serving("", "HTTP/1.1 200 OK\r\nServer: lighttpd/1.4\r\nContent-Length: 30\r\n\r\n<html><title>Camera</title></h") { port ->
        val service = ServiceDetector.detect("127.0.0.1", port)!!
        assertEquals("http", service.name)
        assertEquals("lighttpd 1.4", service.product)
        assertEquals("Camera", service.detail)
    }

    @Test
    fun findsOpenUdpPorts() = DatagramSocket(0, loopback).use { server ->
        thread(isDaemon = true) {
            runCatching {
                val packet = DatagramPacket(ByteArray(512), 512)
                while (true) {
                    server.receive(packet)
                    server.send(DatagramPacket(byteArrayOf(1, 2, 3), 3, packet.socketAddress))
                }
            }
        }
        val results = ConcurrentLinkedQueue<PortResult>()
        runBlocking { PortScanner.udp(loopback, intArrayOf(server.localPort), 4, 1500) { results += it } }
        assertEquals(PortState.OPEN, results.single().state)
    }

    @Test
    fun tracesRoutes() {
        // Three routers, the second of which never answers, then the destination.
        val engine = object : TraceEngine {
            override val exactTiming = true
            override suspend fun probe(target: InetAddress, ttl: Int, timeoutMs: Int) = when (ttl) {
                1 -> ProbeReply("10.0.0.1", 1.0, false)
                2 -> ProbeReply(null, null, false)
                3 -> ProbeReply("10.0.2.1", 9.0, false)
                else -> ProbeReply("127.0.0.1", 12.0, true)
            }
        }
        val trace = Traceroute(loopback, engine, maxHops = 30, timeoutMs = 100)
        runBlocking { repeat(3) { trace.round {} } }
        assertTrue(trace.reached)
        assertEquals(listOf(1, 2, 3, 4), trace.route.map { it.ttl })
        assertEquals(100.0, trace.route[1].lossPercent, 0.0)
        assertEquals(3, trace.route[3].sent)
        assertEquals(12.0, trace.route[3].average!!, 0.0)
    }

    private fun freePort() = ServerSocket(0).use { it.localPort }

    @Test
    fun iperfClientAndServerAgree() {
        val port = freePort()
        val reports = CopyOnWriteArrayList<IperfReport>()
        val events = CopyOnWriteArrayList<String>()
        val server = IperfServer(port, onEvent = { events += it }, onReport = { reports += it })
        thread(isDaemon = true) { server.run() }
        Thread.sleep(300)
        server.use {
            for (direction in IperfDirection.entries) {
                val report = IperfClient(IperfConfig("127.0.0.1", port, direction = direction, streams = 2, seconds = 1)).run()
                if (direction != IperfDirection.DOWNLOAD) assertTrue("$direction: ${report.upload}", report.upload!!.bytesReceived > 1_000_000)
                if (direction != IperfDirection.UPLOAD) assertTrue("$direction: ${report.download}", report.download!!.bytesReceived > 1_000_000)
            }
            val samples = CopyOnWriteArrayList<IperfInterval>()
            val udp = IperfClient(IperfConfig("127.0.0.1", port, udp = true, direction = IperfDirection.UPLOAD, seconds = 1, bitsPerSecond = 8_000_000)) { samples += it }.run()
            assertEquals("the samples cover the whole test", udp.upload!!.bytesSent.toDouble(), samples.perSecond().sumOf { it.sentBytes }, 100_000.0)
            assertEquals(8_000_000.0, udp.upload.bitsPerSecond, 1_500_000.0)
            assertEquals(0.0, udp.upload.lossPercent, 1.0)
            // The server writes its last report after the client has left.
            val end = System.nanoTime() + 5_000_000_000
            while (reports.size < 4 && System.nanoTime() < end) Thread.sleep(20)
        }
        assertEquals("$events", 4, reports.size)
        assertTrue("$events", events.none { "failed" in it })
        assertNotNull(reports[1].upload)
    }

    /** A block set aside for documentation, so nothing real is scanned. */
    @Test
    fun iperfSamplesBecomeWholeSeconds() {
        // Twice a second, a little late each time, the way they really arrive: 8 Mbps is 1 MB per second.
        val samples = (1..7).map { IperfInterval(it * 0.503, 0.0, if (it <= 2) 8e6 else 16e6) }
        val seconds = samples.perSecond()
        assertEquals(listOf(1, 2, 3, 4), seconds.map { it.second })
        assertEquals(8e6, seconds[0].receivedBps, 1.0)
        assertEquals(1_006_000.0, seconds[0].receivedBytes, 1.0)
        assertEquals("nothing is lost or counted twice", (2 * 8e6 + 5 * 16e6) / 8 * 0.503, seconds.sumOf { it.receivedBytes }, 1.0)
        assertEquals("the last one is only half a second long", 16e6, seconds[3].receivedBps, 1.0)
        assertEquals(emptyList<IperfSecond>(), emptyList<IperfInterval>().perSecond())
    }

    @Test
    fun scalesAndAddressesReadWell() {
        assertEquals(listOf("40 Mbps", "4 MB/s", "1.5 Mbps", "0 Mbps", "100 Mbps", "-50 dBm", "10.05"), listOf("40.0 Mbps", "4.00 MB/s", "1.50 Mbps", "0 Mbps", "100 Mbps", "-50 dBm", "10.05").map { it.withoutTrailingZeros() })
        assertEquals("fe80:\u200B:\u200B1", "fe80::1".breakable())
    }

    @Test
    fun scansOffTheCallersThread() = runBlocking {
        val caller = Thread.currentThread()
        val threads = CopyOnWriteArrayList<Thread>()
        val link = object : LinkLayer {
            override suspend fun sweep(addresses: List<Int>, timeoutMs: Int, onReply: (address: Int, rttMs: Double, ttl: Int?) -> Unit) {
                threads += Thread.currentThread()
                addresses.firstOrNull { Ip.format(it) == "192.0.2.2" }?.let { onReply(it, 1.5, 64) }
            }

            override fun neighbours(): List<Neighbour> {
                threads += Thread.currentThread()
                return listOf(
                    Neighbour("192.0.2.2", "B8:27:EB:01:02:03", true), Neighbour("fe80::ba27:ebff:fe01:203", "B8:27:EB:01:02:03", true),
                    // A leftover from a device that has gone, and one from another network.
                    Neighbour("192.0.2.3", "B8:27:EB:07:08:09", false), Neighbour("198.51.100.1", "B8:27:EB:04:05:06", true),
                )
            }
        }
        val target = LanTarget(Subnet.parse("192.0.2.0/29")!!, "192.0.2.1", null, emptyList())
        val vendors = File("src/main/assets/oui.dat").inputStream().use { OuiDatabase.load(it) }
        val found = LanScanner(target, link, vendors, ModelDatabase.Empty, aggressive = false).run()
        assertTrue(threads.isNotEmpty() && caller !in threads)
        assertEquals(listOf("192.0.2.1", "192.0.2.2"), found.map { it.ip })
        assertEquals("B8:27:EB:01:02:03", found[1].mac)
        assertTrue(found[1].vendor.orEmpty(), found[1].vendor.orEmpty().contains("Raspberry"))
        assertEquals(listOf("fe80::ba27:ebff:fe01:203"), found[1].ipv6)
    }

    @Test
    fun `greets strangers and leaves their ports alone`() = runBlocking {
        val asked = CopyOnWriteArrayList<Int>()
        val link = object : LinkLayer {
            override suspend fun sweep(addresses: List<Int>, timeoutMs: Int, onReply: (address: Int, rttMs: Double, ttl: Int?) -> Unit) {
                asked += addresses
                addresses.filter { Ip.format(it) in listOf("127.0.0.1", "127.9.9.9") }.forEach { onReply(it, 20.0, 60) }
            }

            override fun neighbours(): List<Neighbour> = emptyList()
        }
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            val visits = AtomicInteger()
            val waiter = thread { runCatching { while (true) server.accept().use { visits.incrementAndGet() } } }
            // The phone has the first address of its block, which is nobody's at home.
            val target = LanTarget(Subnet.parse("127.0.0.0/30")!!, "127.0.0.0", null, emptyList(), more = mapOf("127.9.9.9" to ScanPlan.ROUTER), isShared = true)
            val scanner = LanScanner(target, link, File("src/main/assets/oui.dat").inputStream().use { OuiDatabase.load(it) }, ModelDatabase.Empty, aggressive = true)
            val found = scanner.run()
            assertEquals(listOf("127.0.0.0", "127.0.0.1", "127.9.9.9"), found.map { it.ip })
            assertTrue(found[0].isSelf)
            assertEquals(ScanPlan.ROUTER, found[2].name)
            assertEquals(DeviceKind.ROUTER, found[2].kind)
            assertTrue(found.all { it.ports.isEmpty() } && scanner.checkedPorts.isEmpty() && visits.get() == 0)
            assertEquals(setOf("127.0.0.1", "127.0.0.2", "127.9.9.9"), asked.map(Ip::format).toSet())
            server.close()
            waiter.join()
        }
    }

    @Test
    fun `finds the networks behind mobile data, a VPN and a router`() {
        fun net(text: String) = Subnet.parse(text)!!
        val hops = listOf("192.168.1.1", "100.71.0.1", "10.50.1.9", "203.0.114.7", "198.41.0.4")
        assertEquals(listOf("100.71.0.1", "10.50.1.9"), ScanPlan.providerRouters(hops, "192.168.1.1"))
        val beyond = ScanPlan.beyond("192.168.1.1", hops)!!
        assertEquals("100.71.0.1/32", "${beyond.subnet}")
        assertEquals(mapOf("100.71.0.1" to ScanPlan.ROUTER, "10.50.1.9" to ScanPlan.ROUTER), beyond.more)
        assertNull("The router is on the internet itself", ScanPlan.beyond("192.168.1.1", listOf("192.168.1.1", "203.0.114.7")))
        assertNull(ScanPlan.beyond("192.168.1.1", emptyList()))

        val mobile = ScanPlan.mobile(net("100.80.3.4/30"), "100.80.3.5", listOf("203.0.114.53", "2001:db8::53"), listOf("100.80.3.5", "10.1.1.1", "203.0.114.7"))
        assertEquals("100.80.3.4/30", "${mobile.subnet}")
        assertEquals(mapOf("203.0.114.53" to ScanPlan.DNS, "10.1.1.1" to ScanPlan.ROUTER), mobile.more)

        val office = ScanPlan.vpn(net("10.8.0.6/24"), "", listOf("10.8.0.1", "1.1.1.1"), listOf("0.0.0.0/0", "10.8.0.0/24", "192.168.50.0/24 via 10.8.0.1", "203.0.114.0/24", "fd00::/64"))
        assertEquals(listOf("10.8.0.0/24", "192.168.50.0/24"), office.map { "${it.subnet}" })
        assertEquals(mapOf("10.8.0.1" to ScanPlan.DNS), office[0].more)
        assertFalse(office[0].isGuess)
        // WireGuard gives out single addresses. The routes, if there are any, say how large the network is.
        val single = ScanPlan.vpn(net("10.2.0.2/32"), "", listOf("10.2.0.1"), listOf("0.0.0.0/0", "10.2.0.2/32"))
        assertEquals("10.2.0.0/24", "${single.single().subnet}")
        assertTrue(single.single().isGuess)
        val mesh = ScanPlan.vpn(net("100.90.1.2/32"), "", emptyList(), listOf("100.90.1.2/32", "100.101.5.6/32", "100.64.0.0/10"))
        assertEquals("100.64.0.0/10", "${mesh.single().subnet}")
        assertEquals("A scan stays around the phone", "100.90.0.0/20", "${mesh.single().subnet.limitedTo(4096)}")
        assertEquals(mapOf("100.101.5.6" to ScanPlan.BEHIND_VPN), mesh.single().more)
        assertTrue(ScanPlan.vpn(net("10.2.0.2/32"), "", emptyList(), (0..50).map { "172.16.$it.0/24" }).size <= 9)
    }
}
