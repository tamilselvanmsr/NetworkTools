package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.capture.Firewall
import io.github.tamilselvanmsr.networktools.core.capture.Flow
import io.github.tamilselvanmsr.networktools.core.capture.FlowApp
import io.github.tamilselvanmsr.networktools.core.capture.FlowLog
import io.github.tamilselvanmsr.networktools.core.capture.FlowState
import io.github.tamilselvanmsr.networktools.core.capture.NameCache
import io.github.tamilselvanmsr.networktools.core.capture.PacketSink
import io.github.tamilselvanmsr.networktools.core.capture.Proto
import io.github.tamilselvanmsr.networktools.core.capture.Rule
import io.github.tamilselvanmsr.networktools.core.capture.RuleKind
import io.github.tamilselvanmsr.networktools.core.capture.TcpFlag
import io.github.tamilselvanmsr.networktools.core.capture.Tun
import io.github.tamilselvanmsr.networktools.core.capture.Tunnel
import io.github.tamilselvanmsr.networktools.core.capture.TunnelHost
import io.github.tamilselvanmsr.networktools.core.capture.Verdict
import io.github.tamilselvanmsr.networktools.core.net.DnsCodec
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import kotlin.concurrent.thread
import kotlin.random.Random

/** Runs the tunnel against real sockets on this machine, with an app's side of TCP written out by hand. */
class TunnelTest {
    private class TestTun : Tun {
        val outbound = LinkedBlockingQueue<ByteArray>()
        val inbound = LinkedBlockingQueue<ByteArray>()

        override fun read(into: ByteBuffer): Int = outbound.take().let { packet ->
            if (packet.isEmpty()) return -1
            into.put(packet)
            packet.size
        }

        override fun write(packet: ByteBuffer) {
            inbound.put(ByteArray(packet.remaining()).also { packet.get(it) })
        }

        override fun close() {
            outbound.put(ByteArray(0))
        }
    }

    /** Written apart from the app's own packet code, so that both would have to be wrong in the same way. */
    private class Segment(val bytes: ByteArray) {
        private fun u16(at: Int) = (bytes[at].toInt() and 0xFF shl 8) or (bytes[at + 1].toInt() and 0xFF)
        private fun u32(at: Int) = (u16(at) shl 16) or u16(at + 2)
        private val ipv6 = bytes[0].toInt() ushr 4 == 6
        private val ip = if (ipv6) 40 else (bytes[0].toInt() and 0xF) * 4
        val protocol = bytes[if (ipv6) 6 else 9].toInt()
        val source: InetAddress = InetAddress.getByAddress(if (ipv6) bytes.copyOfRange(8, 24) else bytes.copyOfRange(12, 16))
        val sourcePort = u16(ip)
        val targetPort = u16(ip + 2)
        val sequence get() = u32(ip + 4)
        val receipt get() = u32(ip + 8)
        val flags get() = bytes[ip + 13].toInt() and 0x3F
        val window get() = u16(ip + 14)
        val options get() = bytes.copyOfRange(ip + 20, ip + (bytes[ip + 12].toInt() and 0xF0 ushr 2))
        val payload get() = bytes.copyOfRange(ip + if (protocol == 6) bytes[ip + 12].toInt() and 0xF0 ushr 2 else 8, bytes.size)
        val icmpType get() = bytes[ip].toInt() and 0xFF
        val icmpCode get() = bytes[ip + 1].toInt() and 0xFF
        val quoted get() = bytes.copyOfRange(ip + 8, bytes.size)

        /** Zero when every checksum is right. */
        fun errors(): Int {
            fun sum(start: Int, from: ByteArray): Int {
                var total = start
                for (index in from.indices) total += (from[index].toInt() and 0xFF) shl if (index % 2 == 0) 8 else 0
                while (total ushr 16 != 0) total = (total and 0xFFFF) + (total ushr 16)
                return total
            }
            val length = if (ipv6) 40 + u16(4) else u16(2)
            val header = if (ipv6 || sum(0, bytes.copyOfRange(0, ip)) == 0xFFFF) 0 else 1
            val addresses = if (ipv6) bytes.copyOfRange(8, 40) else bytes.copyOfRange(12, 20)
            val pseudo = if (protocol == 1) 0 else sum(protocol + bytes.size - ip, addresses)
            return header + (if (sum(pseudo, bytes.copyOfRange(ip, bytes.size)) == 0xFFFF) 0 else 1) + if (length == bytes.size) 0 else 1
        }
    }

    private val phone = InetAddress.getByName("10.111.222.1")
    private val phone6 = InetAddress.getByName("fd00:6e74::1")
    private val virtualDns = InetAddress.getByName("10.111.222.2")
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val tun = TestTun()
    private val log = FlowLog()
    private var firewall = Firewall(emptyList())
    private var dns = listOf<InetSocketAddress>()
    private val app = FlowApp(10_123, "Browser", "org.example.browser")

    private val tunnel = Tunnel(
        tun,
        object : TunnelHost {
            override val dnsServers get() = dns
            override fun appOf(flow: Flow) = app
            override fun judge(flow: Flow) = firewall.match(flow, onMobile = false)?.let { Verdict(it.reason, blocks = true) }
            override fun ping(target: InetAddress, sequence: Int, payload: ByteArray) = payload
        },
        log, NameCache(), listOf(virtualDns), 10_000,
    )
    private val runner = thread { tunnel.run() }

    @After
    fun stop() {
        tunnel.stop()
        runner.join(5_000)
        assertTrue("The tunnel has to end when it is told to", !runner.isAlive)
    }

    private fun packet(protocol: Int, sourcePort: Int, target: InetAddress, targetPort: Int, rest: ByteArray): ByteArray {
        val ipv6 = target.address.size == 16
        val body = ByteBuffer.allocate(4 + rest.size).putShort(sourcePort.toShort()).putShort(targetPort.toShort()).put(rest).array()
        val header = if (ipv6) ByteBuffer.allocate(40).putInt(0x60000000).putShort(body.size.toShort()).put(protocol.toByte()).put(64).put(phone6.address).put(target.address)
        else ByteBuffer.allocate(20).putShort(0x4500).putShort((20 + body.size).toShort()).putInt(0).put(64).put(protocol.toByte()).putShort(0).put(phone.address).put(target.address)
        return header.array() + body
    }

    private fun udp(sourcePort: Int, target: InetAddress, targetPort: Int, payload: ByteArray) =
        tun.outbound.put(packet(17, sourcePort, target, targetPort, ByteBuffer.allocate(4 + payload.size).putShort((8 + payload.size).toShort()).putShort(0).put(payload).array()))

    private fun next(seconds: Long = 5): Segment = Segment(checkNotNull(tun.inbound.poll(seconds, TimeUnit.SECONDS)) { "Nothing came back" }).also { assertEquals("Checksums", 0, it.errors()) }

    /** An app's end of a TCP connection. */
    private inner class Client(val port: Int, val target: InetAddress, val targetPort: Int, var window: Int = 65_535, private val scale: Int = -1) {
        var sequence = Random.nextInt()
        var expected = 0
        val received = java.io.ByteArrayOutputStream()
        var finished = false
        var serverWindow = 0

        fun send(flags: Int, payload: ByteArray = ByteArray(0), options: ByteArray = ByteArray(0), at: Int = sequence) =
            tun.outbound.put(packet(6, port, target, targetPort, ByteBuffer.allocate(16 + options.size + payload.size).putInt(at).putInt(expected).put(((20 + options.size) / 4 shl 4).toByte()).put(flags.toByte()).putShort((if (scale > 0) window shr scale else window).toShort()).putInt(0).put(options).put(payload).array()))

        fun connect(): Segment {
            send(TcpFlag.SYN, options = byteArrayOf(2, 4, 0x26, 0xE8.toByte()) + if (scale >= 0) byteArrayOf(1, 3, 3, scale.toByte()) else ByteArray(0))
            sequence++
            val answer = next()
            if (answer.flags == TcpFlag.SYN or TcpFlag.ACK) {
                expected = answer.sequence + 1
                assertEquals(sequence, answer.receipt)
                send(TcpFlag.ACK)
            }
            return answer
        }

        fun write(payload: ByteArray) {
            send(TcpFlag.ACK or TcpFlag.PSH, payload)
            sequence += payload.size
        }

        fun finish() {
            send(TcpFlag.FIN or TcpFlag.ACK)
            sequence++
        }

        /** Takes one packet and sends a receipt for it. */
        fun take(answer: Segment = next()): Segment {
            serverWindow = answer.window
            if (answer.payload.isNotEmpty()) {
                assertEquals("No gaps", expected, answer.sequence)
                received.write(answer.payload)
                expected += answer.payload.size
            }
            if (answer.flags and TcpFlag.FIN != 0) {
                expected++
                finished = true
            }
            if (answer.payload.isNotEmpty() || answer.flags and TcpFlag.FIN != 0) send(TcpFlag.ACK)
            return answer
        }

        fun takeUntil(done: () -> Boolean) {
            while (!done()) assertEquals("Unexpected end", 0, take().flags and TcpFlag.RST)
        }
    }

    private fun serve(work: (Socket) -> Unit): ServerSocket = ServerSocket(0, 50, loopback).also { server ->
        thread(isDaemon = true) { while (!server.isClosed) runCatching { server.accept() }.getOrNull()?.let { socket -> thread(isDaemon = true) { runCatching { socket.use(work) } } } }
    }

    private fun settled(flow: () -> Flow?, wanted: FlowState) {
        val until = System.nanoTime() + 5_000_000_000
        while (flow()?.state != wanted && System.nanoTime() < until) Thread.sleep(10)
        assertEquals(wanted, flow()?.state)
    }

    @Test
    fun `carries a conversation and the app's goodbye`() = serve { it.getInputStream().copyTo(it.getOutputStream()) }.use { server ->
        val client = Client(40_001, loopback, server.localPort)
        val greeting = client.connect()
        assertEquals(TcpFlag.SYN or TcpFlag.ACK, greeting.flags)
        assertArrayEquals("Segment size only, as the app did not offer scaling", byteArrayOf(2, 4, 0x26, 0xE8.toByte()), greeting.options)
        client.write("hello".toByteArray())
        client.takeUntil { client.received.size() == 5 }
        client.write(" again".toByteArray())
        client.takeUntil { client.received.size() == 11 }
        assertEquals("hello again", client.received.toString())
        client.finish()
        client.takeUntil { client.finished }
        settled({ log.snapshot().firstOrNull() }, FlowState.CLOSED)
        val flow = log.snapshot().single()
        assertEquals("Browser", flow.app?.label)
        assertEquals(flow.sentBytes, log.sentBytes)
        assertEquals(flow.receivedBytes, log.receivedBytes)
        assertEquals(1, log.total)
    }

    @Test
    fun `passes on that the server is done while the app still talks`() {
        val heard = LinkedBlockingQueue<String>()
        serve { socket ->
            socket.getOutputStream().write("bye".toByteArray())
            socket.shutdownOutput()
            heard.put(socket.getInputStream().readBytes().decodeToString())
        }.use { server ->
            val client = Client(40_002, loopback, server.localPort)
            client.connect()
            client.takeUntil { client.finished }
            assertEquals("bye", client.received.toString())
            client.write("one more thing".toByteArray())
            client.finish()
            assertEquals("one more thing", heard.poll(5, TimeUnit.SECONDS))
            settled({ log.snapshot().firstOrNull() }, FlowState.CLOSED)
        }
    }

    @Test
    fun `says so when a server refuses`() {
        val free = ServerSocket(0, 1, loopback).use { it.localPort }
        val client = Client(40_003, loopback, free)
        val answer = client.connect()
        assertEquals(TcpFlag.RST or TcpFlag.ACK, answer.flags)
        assertEquals(client.sequence, answer.receipt)
        settled({ log.snapshot().firstOrNull() }, FlowState.FAILED)
        assertEquals("The server refused the connection", log.snapshot().single().note)
    }

    @Test
    fun `downloads in order and never sends more than the app has room for`() {
        val data = Random(7).nextBytes(6_000_000)
        serve { it.getOutputStream().write(data) }.use { server ->
            for ((port, window, scale) in listOf(Triple(40_010, 65_535, -1), Triple(40_011, 1 shl 20, 7), Triple(40_012, 3_000, -1))) {
                val wanted = if (window < 10_000) 300_000 else data.size
                val client = Client(port, loopback, server.localPort, window, scale)
                client.connect()
                // Receipts come only when the window is nearly used up, as if the app were slow.
                var open = 0
                while (client.received.size() < wanted) {
                    val answer = next()
                    assertEquals(client.expected, answer.sequence)
                    client.received.write(answer.payload)
                    client.expected += answer.payload.size
                    open += answer.payload.size
                    assertTrue("$open bytes for a window of $window", open <= window)
                    if (open >= window / 2 || tun.inbound.isEmpty()) {
                        client.send(TcpFlag.ACK)
                        open = 0
                    }
                }
                assertArrayEquals(data.copyOf(wanted), client.received.toByteArray().copyOf(wanted))
                client.send(TcpFlag.RST)
                Thread.sleep(100)
                tun.inbound.clear()
            }
        }
    }

    @Test
    fun `waits while the app is full and goes on when it has room again`() {
        val data = Random(8).nextBytes(400_000)
        serve { it.getOutputStream().write(data) }.use { server ->
            val client = Client(40_020, loopback, server.localPort, 20_000)
            client.connect()
            while (client.window > 0) {
                val answer = next()
                client.window -= answer.payload.size
                client.take(answer)
            }
            assertEquals(20_000, client.received.size())
            // The last receipt offered no room at all.
            Thread.sleep(700)
            assertNull(tun.inbound.poll())
            client.window = 65_535
            client.send(TcpFlag.ACK)
            client.takeUntil { client.received.size() == data.size }
            assertArrayEquals(data, client.received.toByteArray())
        }
    }

    @Test
    fun `uploads everything to a server that reads slowly`() {
        val data = Random(9).nextBytes(5_000_000)
        val heard = LinkedBlockingQueue<ByteArray>()
        serve { socket ->
            Thread.sleep(600)
            heard.put(socket.getInputStream().readBytes())
        }.use { server ->
            val client = Client(40_030, loopback, server.localPort, scale = 5)
            val shift = client.connect().options.last().toInt()
            client.serverWindow = 0xFFFF
            var at = 0
            var confirmed = client.sequence
            var room = 65_535
            while (at < data.size) {
                val size = minOf(9_960, data.size - at, room - (client.sequence - confirmed))
                if (size > 0) {
                    client.write(data.copyOfRange(at, at + size))
                    at += size
                }
                while (size <= 0 || tun.inbound.isNotEmpty()) {
                    val answer = next(20)
                    confirmed = answer.receipt
                    room = answer.window shl shift
                    if (room - (client.sequence - confirmed) > 0) break
                }
            }
            client.finish()
            assertArrayEquals(data, heard.poll(20, TimeUnit.SECONDS))
        }
    }

    @Test
    fun `ignores repeats, asks again after a gap and answers a keep-alive`() = serve { it.getInputStream().copyTo(it.getOutputStream()) }.use { server ->
        val client = Client(40_040, loopback, server.localPort)
        client.connect()
        client.write("first".toByteArray())
        client.takeUntil { client.received.size() == 5 }
        // The same again, then something whose beginning is known already.
        client.send(TcpFlag.ACK, "first".toByteArray(), at = client.sequence - 5)
        assertEquals(client.sequence, client.take().receipt)
        client.send(TcpFlag.ACK, "rst second".toByteArray(), at = client.sequence - 3)
        client.sequence += 7
        client.takeUntil { client.received.size() == 12 }
        assertEquals("first second", client.received.toString())
        // A gap brings a receipt for what is there, and nothing gets lost.
        client.send(TcpFlag.ACK, "late".toByteArray(), at = client.sequence + 6)
        assertEquals(client.sequence, client.take().receipt)
        client.send(TcpFlag.ACK, at = client.sequence - 1)
        assertEquals(client.sequence, client.take().receipt)
        assertEquals("first second", client.received.toString())
    }

    @Test
    fun `sends again what the app has not confirmed`() = serve { it.getOutputStream().write("important".toByteArray()); Thread.sleep(4_000) }.use { server ->
        val client = Client(40_050, loopback, server.localPort)
        client.connect()
        val lost = next()
        assertEquals("important", lost.payload.decodeToString())
        val again = next(4)
        assertEquals(lost.sequence, again.sequence)
        assertEquals("important", again.payload.decodeToString())
        client.take(again)
        assertNull(tun.inbound.poll(1_500, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `dismisses what belongs to no connection`() {
        val client = Client(40_060, loopback, 9)
        client.expected = 77
        client.send(TcpFlag.ACK, "old".toByteArray())
        val answer = next()
        assertEquals(TcpFlag.RST or TcpFlag.ACK, answer.flags)
        assertEquals(77, answer.sequence)
        assertEquals(client.sequence + 3, answer.receipt)
        assertEquals(0, log.total)
    }

    @Test
    fun `carries datagrams of both address families from one port`() {
        for ((address, name) in listOf(loopback to "4", InetAddress.getByName("::1") to "6")) DatagramSocket(0, address).use { server ->
            server.soTimeout = 5_000
            udp(41_000, address, server.localPort, "ping$name".toByteArray())
            val request = DatagramPacket(ByteArray(100), 100)
            server.receive(request)
            assertEquals("ping$name", String(request.data, 0, request.length))
            server.send(DatagramPacket("pong$name".toByteArray(), 5, request.socketAddress))
            val answer = next()
            assertEquals("pong$name", answer.payload.decodeToString())
            assertEquals(address, answer.source)
            assertEquals(41_000, answer.targetPort)
            // Somebody else who knows the way in, as in a call between two phones.
            if (name == "4") DatagramSocket(0, address).use { other ->
                other.send(DatagramPacket("hi".toByteArray(), 2, request.socketAddress))
                assertEquals(other.localPort, next().also { assertEquals("hi", it.payload.decodeToString()) }.sourcePort)
            }
        }
        assertEquals(3, log.total)
    }

    @Test
    fun `answers pings of other apps`() {
        val echo = byteArrayOf(8, 0, 0, 0, 0x12, 0x34, 0, 7) + "abc".toByteArray()
        tun.outbound.put(packet(1, 0x0800, loopback, 0, echo.copyOfRange(4, echo.size)))
        val answer = next()
        assertEquals(0, answer.icmpType)
        assertArrayEquals(echo.copyOfRange(4, echo.size), answer.bytes.copyOfRange(24, answer.bytes.size))
    }

    /** Answers every question with 127.0.0.1, or whatever [address] says. */
    private fun dnsServer(): DatagramSocket = DatagramSocket(0, loopback).also { server ->
        dns = listOf(InetSocketAddress(loopback, server.localPort))
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                val packet = DatagramPacket(ByteArray(512), 512)
                server.receive(packet)
                val query = packet.data.copyOf(packet.length)
                query[2] = 0x81.toByte()
                query[3] = 0x80.toByte()
                query[7] = 1
                val answer = query + byteArrayOf(0xC0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 127, 0, 0, 1)
                server.send(DatagramPacket(answer, answer.size, packet.socketAddress))
            }
        }
    }

    @Test
    fun `gives connections the name that DNS had for their address`() = dnsServer().use {
        serve { it.getInputStream().read() }.use { server ->
            udp(42_000, virtualDns, 53, DnsCodec.query(5, listOf("Shop.Example.com" to 1)))
            val answer = next()
            assertEquals("Answers seem to come from the address the app asked", virtualDns, answer.source)
            assertEquals(5, DnsCodec.parse(answer.payload).id)
            val client = Client(42_001, loopback, server.localPort)
            client.connect()
            val (question, connection) = log.snapshot()
            assertEquals("shop.example.com", connection.host)
            assertEquals("shop.example.com", question.host)
            assertEquals("A Shop.Example.com → 127.0.0.1", question.detail)
            assertEquals(1, log.dnsQueries)
        }
    }

    @Test
    fun `turns down encrypted DNS so that Android asks readably`() {
        assertEquals(TcpFlag.RST or TcpFlag.ACK, Client(42_010, virtualDns, 853).connect().flags)
        udp(42_011, virtualDns, 853, byteArrayOf(1, 2, 3))
        assertEquals("Over QUIC as well", 3, next().icmpType)
        assertEquals("That stays between Android and the tunnel", 0 to 0L, log.total to log.sentPackets)
    }

    @Test
    fun `says which DNS server really answers`() = dnsServer().use {
        udp(42_015, virtualDns, 53, DnsCodec.query(6, listOf("example.com" to 28)))
        next()
        val flow = log.snapshot().single()
        assertEquals("127.0.0.1", flow.server)
        assertEquals("An answer without what was asked for", "AAAA example.com → No AAAA record", flow.detail)
        udp(42_016, loopback, dns.single().port, byteArrayOf(1))
        settled({ log.snapshot().getOrNull(1) }, FlowState.OPEN)
        assertEquals("Only where one address stands for another", "", log.snapshot()[1].server)
    }

    private fun clientHello(name: String): ByteArray {
        val engine = SSLContext.getDefault().createSSLEngine()
        engine.useClientMode = true
        engine.sslParameters = engine.sslParameters.apply {
            serverNames = listOf(SNIHostName(name))
            applicationProtocols = arrayOf("h2", "http/1.1")
        }
        val output = ByteBuffer.allocate(engine.session.packetBufferSize)
        engine.wrap(ByteBuffer.allocate(0), output)
        return ByteArray(output.position()) { output.get(it) }
    }

    @Test
    fun `reads the server's name even when the greeting comes in pieces`() = serve { it.getInputStream().readBytes() }.use { server ->
        val client = Client(42_020, loopback, server.localPort)
        client.connect()
        val hello = clientHello("Secret.Example.org")
        for (part in hello.toList().chunked(100)) client.write(part.toByteArray())
        client.takeUntil { log.snapshot().single().host.isNotEmpty() }
        val flow = log.snapshot().single()
        assertEquals("secret.example.org", flow.host)
        assertEquals("https", flow.service)
        assertEquals("Offers h2, http/1.1", flow.detail)
    }

    @Test
    fun `reads plain web requests and their answers`() = serve { it.getInputStream().read(ByteArray(500)); it.getOutputStream().write("HTTP/1.1 204 No Content\r\n\r\n".toByteArray()) }.use { server ->
        val client = Client(42_030, loopback, server.localPort)
        client.connect()
        client.write("GET /generate_204 HTTP/1.1\r\nHost: check.example.net:8080\r\n\r\n".toByteArray())
        client.takeUntil { client.finished }
        val flow = log.snapshot().single()
        assertEquals(listOf("http", "check.example.net", "GET /generate_204 → 204 No Content"), listOf(flow.service, flow.host, flow.detail))
    }

    private fun rules(vararg rules: Pair<RuleKind, String>) {
        firewall = Firewall(rules.map { checkNotNull(Rule.of(it.first, it.second)) })
    }

    @Test
    fun `keeps blocked apps, addresses and ports offline and counts their attempts`() = serve { it.getInputStream().read() }.use { server ->
        for ((index, rule) in listOf(RuleKind.APP to "org.example.browser", RuleKind.ADDRESS to "127.0.0.0/8", RuleKind.PORT to "${server.localPort}").withIndex()) {
            rules(rule)
            repeat(3) { assertEquals(TcpFlag.RST or TcpFlag.ACK, Client(43_000 + index * 10 + it, loopback, server.localPort).connect().flags) }
        }
        assertEquals(9, log.blocked)
        assertEquals("One line for the same attempt", 9, log.snapshot().single().attempts)
        rules(RuleKind.APP to "org.example.other")
        assertEquals(TcpFlag.SYN or TcpFlag.ACK, Client(43_100, loopback, server.localPort).connect().flags)
        rules(RuleKind.PORT to "9999")
        udp(43_200, loopback, 9999, "x".toByteArray())
        val answer = next()
        assertEquals("Told at once instead of waiting", 3, answer.icmpType)
        assertEquals("Nobody listens", 3, answer.icmpCode)
        assertEquals("The refused packet is quoted", 9999, (answer.quoted[22].toInt() and 0xFF shl 8) or (answer.quoted[23].toInt() and 0xFF))
    }

    @Test
    fun `tells a ping that it was filtered`() {
        rules(RuleKind.ADDRESS to "127.0.0.0/8")
        tun.outbound.put(packet(1, 0x0800, loopback, 0, byteArrayOf(0x12, 0x34, 0, 7) + "abc".toByteArray()))
        assertEquals(3 to 13, next().let { it.icmpType to it.icmpCode })
    }

    @Test
    fun `blocks a host by name in DNS and in the first bytes`() = dnsServer().use {
        rules(RuleKind.HOST to "example.org")
        udp(43_300, virtualDns, 53, DnsCodec.query(9, listOf("ads.example.org" to 1)))
        val answer = DnsCodec.parse(next().payload)
        assertEquals(listOf(9, 3, 0), listOf(answer.id, answer.rcode, answer.answers.size))
        udp(43_301, virtualDns, 53, DnsCodec.query(10, listOf("notexample.org" to 1)))
        assertEquals(0, DnsCodec.parse(next().payload).rcode)
        serve { it.getInputStream().readBytes() }.use { server ->
            val client = Client(43_310, loopback, server.localPort)
            client.connect()
            client.write(clientHello("www.example.org"))
            assertEquals(TcpFlag.RST or TcpFlag.ACK, next().flags)
            settled({ log.snapshot().last() }, FlowState.BLOCKED)
            assertEquals("The firewall blocks example.org", log.snapshot().last().note)
        }
    }

    @Test
    fun `answers a blocked app's DNS questions, so that Android does not blame the server`() = dnsServer().use {
        rules(RuleKind.APP to "org.example.browser")
        repeat(2) {
            udp(43_350 + it, virtualDns, 53, DnsCodec.query(20 + it, listOf("shop.example.com" to 1)))
            val answer = DnsCodec.parse(next().payload)
            assertEquals(listOf(20 + it, 3, 0), listOf(answer.id, answer.rcode, answer.answers.size))
        }
        udp(43_360, virtualDns, 53, DnsCodec.query(30, listOf("Mail.example.com" to 28)))
        next()
        assertEquals("None of them went out", 0, log.dnsQueries)
        val (shop, mail) = log.snapshot()
        assertEquals("One line for each name", listOf("shop.example.com", "A shop.example.com", 2), listOf(shop.host, shop.detail, shop.attempts))
        assertEquals(listOf("mail.example.com", "AAAA Mail.example.com", 1), listOf(mail.host, mail.detail, mail.attempts))
        assertEquals(listOf(FlowState.BLOCKED, FlowState.BLOCKED), listOf(shop.state, mail.state))
    }

    @Test
    fun `applies new rules to connections that are open`() = serve { it.getInputStream().read() }.use { server ->
        val client = Client(43_400, loopback, server.localPort)
        client.connect()
        settled({ log.snapshot().firstOrNull() }, FlowState.OPEN)
        rules(RuleKind.APP to "org.example.browser")
        tunnel.reconsider()
        assertEquals(TcpFlag.RST or TcpFlag.ACK, next().flags)
        settled({ log.snapshot().single() }, FlowState.BLOCKED)
    }

    @Test
    fun `carries many connections at once`() = serve { it.getInputStream().copyTo(it.getOutputStream()) }.use { server ->
        val clients = (0 until 200).associate { 44_000 + it to Client(44_000 + it, loopback, server.localPort) }
        for (client in clients.values) {
            client.send(TcpFlag.SYN)
            client.sequence++
        }
        val texts = clients.keys.associateWith { "text of $it" }
        while (clients.values.any { it.received.size() < 13 }) {
            val answer = next(10)
            val client = checkNotNull(clients[answer.targetPort])
            if (answer.flags and TcpFlag.SYN != 0) {
                client.expected = answer.sequence + 1
                client.write(texts.getValue(client.port).toByteArray())
            } else {
                client.take(answer)
            }
        }
        for ((port, client) in clients) assertEquals(texts[port], client.received.toString())
        assertEquals(200, log.total)
        assertNotNull(log.find(200))
    }

    @Test
    fun `tells apps when the tunnel goes away, but keeps that out of the file`() = serve { it.getInputStream().read() }.use { server ->
        val kept = LinkedBlockingQueue<Int>()
        tunnel.sink = PacketSink { data, size, _, _, _ -> kept += Segment(ByteArray(size) { data.get(it) }).flags }
        Client(45_000, loopback, server.localPort).connect()
        settled({ log.snapshot().firstOrNull() }, FlowState.OPEN)
        tunnel.stop()
        assertEquals(TcpFlag.RST or TcpFlag.ACK, next().flags)
        assertEquals(Proto.TCP, log.snapshot().single().protocol)
        assertTrue("What came before belongs in it", kept.any { it and TcpFlag.SYN != 0 })
        assertTrue("It would look as if the server had broken off", kept.none { it and TcpFlag.RST != 0 })
    }
}
