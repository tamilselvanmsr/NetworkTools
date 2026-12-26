package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.capture.AddressBlock
import io.github.tamilselvanmsr.networktools.core.capture.CaptureFile
import io.github.tamilselvanmsr.networktools.core.capture.CaptureFormat
import io.github.tamilselvanmsr.networktools.core.capture.CaptureWriter
import io.github.tamilselvanmsr.networktools.core.capture.CapturedPacket
import io.github.tamilselvanmsr.networktools.core.capture.Dissector
import io.github.tamilselvanmsr.networktools.core.capture.Firewall
import io.github.tamilselvanmsr.networktools.core.capture.Flow
import io.github.tamilselvanmsr.networktools.core.capture.FlowApp
import io.github.tamilselvanmsr.networktools.core.capture.FlowState
import io.github.tamilselvanmsr.networktools.core.capture.LinkType
import io.github.tamilselvanmsr.networktools.core.capture.Proto
import io.github.tamilselvanmsr.networktools.core.capture.Rule
import io.github.tamilselvanmsr.networktools.core.capture.RuleKind
import io.github.tamilselvanmsr.networktools.core.capture.ThreatList
import io.github.tamilselvanmsr.networktools.core.capture.hexRow
import io.github.tamilselvanmsr.networktools.core.net.DnsCodec
import io.github.tamilselvanmsr.networktools.core.unlock.Unlock
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule as TestRule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class CaptureTest {
    @get:TestRule
    val folder = TemporaryFolder()

    private val phone = InetAddress.getByName("10.111.222.1")
    private val server = InetAddress.getByName("93.184.216.34")
    private val browser = FlowApp(10_123, "Browser", "org.example.browser")

    private fun hex(text: String): ByteArray = text.filterNot { it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** A question for example.com, as a phone would send it. */
    private val question = hex("4500 0039 0001 4000 4011 0000 0a6fde01 0a6fde02 9c40 0035 0025 0000 0007 0100 0001 0000 0000 0000 07 6578616d706c65 03 636f6d 00 0001 0001")
    private val syn = hex("4500 003c 1c46 4000 4006 0000 0a6fde01 5db8d822 9c41 01bb 00000001 00000000 a002 ffff 0000 0000 0204 26e8 0402 080a 00000001 00000000 0103 0307")

    private fun flow(id: Int, protocol: Int, remote: InetAddress, port: Int, app: FlowApp? = browser, host: String = "") = Flow(id, protocol, phone, 40_000, remote, port, 0).also {
        it.app = app
        it.host = host
    }

    private fun write(format: CaptureFormat, snapLength: Int = 65_535, limit: Long = Long.MAX_VALUE, times: Int = 1): CaptureWriter {
        val writer = CaptureWriter(File(folder.root, "test.${format.extension}"), format, snapLength, "NetworkTools test", "Android", limit)
        val dns = flow(1, Proto.UDP, InetAddress.getByName("10.111.222.2"), 53, app = null)
        val web = flow(2, Proto.TCP, server, 443)
        repeat(times) { turn ->
            writer.packet(ByteBuffer.wrap(question), question.size, dns, true, 1_700_000_000_123_456 + turn * 10)
            writer.packet(ByteBuffer.wrap(syn), syn.size, web, true, 1_700_000_000_223_456 + turn * 10)
        }
        return writer
    }

    @Test
    fun `classic captures start with the bytes that every tool expects`() {
        write(CaptureFormat.PCAP).close()
        val data = ByteBuffer.wrap(File(folder.root, "test.pcap").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(listOf(0xA1B2C3D4.toInt(), 0x00040002, 0, 0, 0x40000, 101), List(6) { data.getInt() })
        assertEquals(listOf(1_700_000_000, 123_456, question.size, question.size), List(4) { data.getInt() })
        assertArrayEquals(question, ByteArray(question.size).also { data.get(it) })
        assertEquals(listOf(1_700_000_000, 223_456, syn.size, syn.size), List(4) { data.getInt() })
        assertEquals(syn.size, data.remaining())
    }

    /** Walks through the blocks as the specification describes them, without the app's own reader. */
    @Test
    fun `new captures consist of well-formed blocks with an interface per app`() {
        write(CaptureFormat.PCAPNG).finish(mapOf(server to "www.example.com"))
        val data = ByteBuffer.wrap(File(folder.root, "test.pcapng").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val blocks = mutableListOf<Int>()
        val texts = mutableListOf<String>()
        while (data.hasRemaining()) {
            val start = data.position()
            blocks += data.getInt()
            val length = data.getInt()
            assertEquals("Blocks are multiples of four bytes", 0, length % 4)
            assertEquals("The length stands at both ends", length, data.getInt(start + length - 4))
            texts += String(data.array(), start, length, Charsets.ISO_8859_1)
            data.position(start + length)
        }
        assertEquals(listOf(0x0A0D0D0A, 1, 6, 1, 6, 4), blocks)
        assertTrue(texts[3].contains("org.example.browser") && texts[3].contains("Browser"))
        assertTrue(texts[5].contains("www.example.com"))
        // Interface number, time in two halves, sizes.
        val packet = ByteBuffer.wrap(texts[4].toByteArray(Charsets.ISO_8859_1)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1, packet.getInt(8))
        assertEquals(1_700_000_000_223_456, (packet.getInt(12).toLong() shl 32) or (packet.getInt(16).toLong() and 0xFFFFFFFFL))
        assertEquals(syn.size, packet.getInt(20))
    }

    @Test
    fun `both formats come back as they were written`() {
        for (format in CaptureFormat.entries) {
            val writer = write(format, times = 3_000)
            writer.flush()
            val until = System.nanoTime() + 5_000_000_000
            while (writer.packets.size < 6_000 && System.nanoTime() < until) Thread.sleep(10)
            assertArrayEquals("Packets can be read while the capture goes on", syn, writer.read(5_999)?.bytes)
            assertEquals(2, writer.packets.flow(5_999))
            writer.finish(mapOf(server to "www.example.com"))
            assertEquals(writer.size, writer.file.length())
            CaptureFile.open(writer.file).use { file ->
                assertEquals(6_000, file.packets.size)
                assertEquals(1_700_000_000_123_456 + 29_990, file.packets.micros(5_998))
                assertArrayEquals(question, file.read(5_998)?.bytes)
                assertEquals(3_000, file.packets.select { it == 2 }.size)
                val (dns, web) = file.flows
                assertEquals(listOf("example.com", "A example.com", 53, 3_000), listOf(dns.host, dns.detail, dns.remotePort, dns.sentPackets))
                assertEquals(listOf("93.184.216.34", 443, 40_001), listOf(web.address, web.remotePort, web.localPort))
                assertEquals(if (format == CaptureFormat.PCAPNG) "org.example.browser" else null, web.app?.packageName)
                assertEquals(if (format == CaptureFormat.PCAPNG) "www.example.com" else "", web.host)
                assertNull(dns.app)
            }
        }
    }

    /** A TCP packet between the phone and the server. */
    private fun segment(flags: Int, fromPhone: Boolean, sequence: Int = 1): ByteArray {
        val (source, target) = if (fromPhone) phone to server else server to phone
        val (from, to) = if (fromPhone) 40_001 to 443 else 443 to 40_001
        return ByteBuffer.allocate(40).putShort(0x4500).putShort(40).putInt(0).put(64).put(6).putShort(0).put(source.address).put(target.address)
            .putShort(from.toShort()).putShort(to.toShort()).putInt(sequence).putInt(0).put(0x50).put(flags.toByte()).putShort(0).putInt(0).array()
    }

    @Test
    fun `stored connections tell who broke them off`() {
        val syn = segment(0x02, true)
        val agreed = segment(0x12, false)
        val receipt = segment(0x10, true)
        fun endOf(vararg packets: ByteArray): Pair<FlowState, String> {
            val writer = CaptureWriter(File(folder.root, "end ${packets.size} ${packets.contentDeepHashCode()}.pcap"), CaptureFormat.PCAP, 65_535, "NetworkTools test", "Android", Long.MAX_VALUE)
            packets.forEachIndexed { index, bytes -> writer.packet(ByteBuffer.wrap(bytes), bytes.size, null, true, 1_700_000_000_000_000 + index) }
            writer.close()
            return CaptureFile.open(writer.file).use { file -> file.flows.single().let { it.state to it.note } }
        }
        assertEquals(FlowState.FAILED to "The server refused the connection", endOf(syn, segment(0x14, false)))
        assertEquals("Given up before it began", FlowState.RESET to "The app broke off the connection", endOf(syn, agreed, segment(0x04, true)))
        assertEquals("What many apps do in the end", FlowState.CLOSED to "The app broke off the connection", endOf(syn, agreed, receipt, segment(0x14, true)))
        assertEquals(FlowState.RESET to "The server broke off the connection", endOf(syn, agreed, receipt, segment(0x14, false)))
        assertEquals("The first one to do so counts", FlowState.RESET to "The server broke off the connection", endOf(syn, agreed, receipt, segment(0x14, false), segment(0x04, true)))
        assertEquals(FlowState.CLOSED to "", endOf(syn, agreed, receipt, segment(0x11, true), segment(0x11, false), segment(0x04, true)))
    }

    @Test
    fun `stored questions show their answers`() {
        val asked = DnsCodec.query(7, listOf("example.com" to 1))
        val answered = asked.copyOf().also {
            it[2] = 0x81.toByte()
            it[3] = 0x80.toByte()
            it[7] = 1
        } + hex("c00c 0001 0001 0000003c 0004 5db8d822")
        val dns = InetAddress.getByName("10.111.222.2")
        fun datagram(from: InetAddress, fromPort: Int, to: InetAddress, toPort: Int, content: ByteArray) = ByteBuffer.allocate(28 + content.size).putShort(0x4500).putShort((28 + content.size).toShort()).putInt(0).put(64).put(17).putShort(0).put(from.address).put(to.address)
            .putShort(fromPort.toShort()).putShort(toPort.toShort()).putShort((8 + content.size).toShort()).putShort(0).put(content).array()
        val writer = CaptureWriter(File(folder.root, "dns.pcap"), CaptureFormat.PCAP, 65_535, "NetworkTools test", "Android", Long.MAX_VALUE)
        for ((index, bytes) in listOf(datagram(phone, 40_000, dns, 53, asked), datagram(dns, 53, phone, 40_000, answered)).withIndex()) writer.packet(ByteBuffer.wrap(bytes), bytes.size, null, index == 0, 1_700_000_000_000_000 + index)
        writer.close()
        CaptureFile.open(writer.file).use { assertEquals("A example.com → 93.184.216.34", it.flows.single().detail) }
    }

    @Test
    fun `long packets are cut and full files stop growing`() {
        val writer = write(CaptureFormat.PCAP, snapLength = 32, limit = 24 + 4 * 48)
        repeat(100) { writer.packet(ByteBuffer.wrap(syn), syn.size, null, false, 0) }
        writer.close()
        assertTrue(writer.isFull)
        CaptureFile.open(writer.file).use { file ->
            assertEquals(5, file.packets.size)
            val packet = file.read(1)!!
            assertEquals(32 to 60, packet.bytes.size to packet.length)
            // The headers are incomplete, and that must not hurt.
            Dissector.layers(packet)
            Dissector.summary(packet)
        }
    }

    @Test
    fun `reads files of other programs and survives broken ones`() {
        // Big-endian with nanoseconds and Ethernet in front, as some routers write them, then an ARP request.
        val ethernet = hex("aabbccddeeff 112233445566 0800")
        val arp = hex("ffffffffffff 112233445566 0806 0001 0800 06 04 0001 112233445566 c0a80117 000000000000 c0a80101")
        val foreign = ByteArrayOutputStream()
        val output = DataOutputStream(foreign)
        listOf(0xA1B23C4D.toInt(), 0x00020004, 0, 0, 65_535, LinkType.ETHERNET).forEach(output::writeInt)
        for (packet in listOf(ethernet + syn, arp)) {
            listOf(1_700_000_000, 5_000_000, packet.size, packet.size).forEach(output::writeInt)
            output.write(packet)
        }
        val file = folder.newFile("router.cap")
        file.writeBytes(foreign.toByteArray())
        CaptureFile.open(file).use {
            assertEquals(2, it.packets.size)
            assertEquals(1_700_000_000_005_000, it.packets.micros(0))
            assertEquals(443, it.flows.single().remotePort)
            assertEquals("SYN", Dissector.summary(it.read(0)!!).info)
            assertEquals("AA:BB:CC:DD:EE:FF", Dissector.layers(it.read(0)!!).first().fields.first().second)
            assertEquals("Who has 192.168.1.1?", Dissector.summary(it.read(1)!!).info)
        }
        // Cut off in the middle of a packet, as after a crash.
        file.writeBytes(foreign.toByteArray().copyOf(foreign.size() - 10))
        CaptureFile.open(file).use { assertEquals(1, it.packets.size) }
        file.writeText("This is a letter and no capture at all.")
        assertThrows(java.io.IOException::class.java) { CaptureFile.open(file) }
        val random = kotlin.random.Random(3)
        repeat(300) {
            val whole = if (it % 2 == 0) foreign.toByteArray() else File(folder.root, "seed.pcapng").also { seed -> if (!seed.exists()) write(CaptureFormat.PCAPNG).run { finish(mapOf(server to "a.b")); file.writeBytes(ByteArray(0)); this.file.copyTo(seed) } }.readBytes()
            repeat(6) { whole[random.nextInt(4, whole.size)] = random.nextInt().toByte() }
            file.writeBytes(whole)
            CaptureFile.open(file).use { capture -> for (number in 0 until minOf(20, capture.packets.size)) capture.read(number)?.let { packet -> Dissector.summary(packet); Dissector.layers(packet) } }
        }
    }

    @Test
    fun `explains packets`() {
        fun summary(bytes: ByteArray) = Dissector.summary(CapturedPacket(bytes, bytes.size, LinkType.RAW))
        assertEquals(listOf("DNS", "10.111.222.1", "10.111.222.2", "Asks for A example.com"), summary(question).let { listOf(it.protocol, it.source, it.target, it.info) })
        assertEquals("TCP" to "SYN", summary(syn).let { it.protocol to it.info })
        assertEquals("ICMP" to "Unreachable: port", summary(hex("4500 0024 0000 0000 4001 0000 08080808 0a6fde01 0303 0000 00000000 45000000 00000000")).let { it.protocol to it.info })
        assertEquals("ICMPv6" to "Ping request #7", summary(hex("60000000 0008 3a 40 fd000000000000000000000000000001 20010db8000000000000000000000001 8000 0000 0012 0007")).let { it.protocol to it.info })
        val layers = Dissector.layers(CapturedPacket(syn, syn.size, LinkType.RAW))
        assertEquals(listOf(0 to 20, 20 to 60), layers.map { it.from to it.to })
        assertTrue(layers[1].fields.contains("Options" to "Largest segment 9960 bytes\nWindow scale 128×\nSelective receipts allowed\nTimestamps"))
        assertEquals(Triple("0010", "41 00 7e         ", "A·~"), (ByteArray(16) + hex("41007e")).hexRow(1, 8 * 2).let { Triple(it.first, it.second.take(17), it.third) })
    }

    @Test
    fun `rules accept what people type`() {
        fun value(kind: RuleKind, text: String) = Rule.of(kind, text)?.value
        assertEquals("ads.example.com", value(RuleKind.HOST, " https://ADS.example.com/banner?x "))
        assertEquals("example.com", value(RuleKind.HOST, "*.example.com"))
        for (wrong in listOf("", "localhost", "1.2.3.4", "two words.com")) assertNull(wrong, value(RuleKind.HOST, wrong))
        assertEquals("203.0.113.0/24", value(RuleKind.ADDRESS, "203.0.113.0/24"))
        for (wrong in listOf("example.com", "1.2.3", "1.2.3.4/33", "1.2.3.4/x")) assertNull(wrong, value(RuleKind.ADDRESS, wrong))
        assertEquals("6881-6889", value(RuleKind.PORT, "6881 - 6889"))
        for (wrong in listOf("0", "70000", "9-5", "http")) assertNull(wrong, value(RuleKind.PORT, wrong))
        val rule = Rule(RuleKind.APP, "org.example", onWifi = false)
        assertEquals(rule, Rule.parse(rule.toLine()))
    }

    @Test
    fun `rules match apps by network, hosts with everything below them, and blocks of addresses`() {
        val web = flow(1, Proto.TCP, server, 443, host = "img.ads.example.com")
        fun matches(rule: Rule, mobile: Boolean = false) = Firewall(listOf(rule)).match(web, mobile) != null
        assertTrue(matches(Rule(RuleKind.APP, "org.example.browser", onWifi = false), mobile = true))
        assertFalse(matches(Rule(RuleKind.APP, "org.example.browser", onWifi = false)))
        assertTrue(matches(Rule(RuleKind.HOST, "ads.example.com")))
        assertFalse(matches(Rule(RuleKind.HOST, "s.example.com")))
        assertTrue(matches(Rule(RuleKind.ADDRESS, "93.184.216.32/28")))
        assertFalse(matches(Rule(RuleKind.ADDRESS, "93.184.216.0/28")))
        assertTrue(matches(Rule(RuleKind.PORT, "400-500")))
        assertTrue(InetAddress.getByName("2001:db8:ffff::1").address in AddressBlock.parse("2001:db8::/32")!!)
        assertFalse(InetAddress.getByName("2001:db9::1").address in AddressBlock.parse("2001:db8::/32")!!)
    }

    @Test
    fun `finds the domain that a host belongs to`() {
        assertEquals("example.com", Firewall.domainOf("cdn.shop.example.com"))
        assertEquals("bbc.co.uk", Firewall.domainOf("www.bbc.co.uk"))
        assertEquals("Not everything in Great Britain", "", Firewall.domainOf("bbc.co.uk"))
        assertEquals(listOf("", "", ""), listOf("example.com", "localhost", "").map(Firewall::domainOf))
    }

    @Test
    fun `threat lists of every format are understood and survive being stored`() {
        val list = ThreatList.parse(
            """
            # comment
            ! another one
            0.0.0.0 bad.example.com
            127.0.0.1	worse.example.net # why
            127.0.0.1 localhost
            ||adblock.example^
            plain.example.org
            http://192.0.2.77/malware.exe
            https://url.example.info/path
            198.51.100.0/24
            198.51.100.128/25
            203.0.113.5
            2001:db8:bad::/48
            {"cidr":"192.0.2.0/28","sblid":"SBL1","rir":"arin"}
            {"type":"metadata","timestamp":1}
            """.trimIndent().lineSequence(),
        )
        val stored = ByteArrayOutputStream().also { list.write(DataOutputStream(it)) }.toByteArray()
        for (each in listOf(list, ThreatList.read(DataInputStream(ByteArrayInputStream(stored))))) {
            assertEquals(5 to 5, each.hostCount to each.addressCount)
            for (host in listOf("bad.example.com", "deep.below.bad.example.com", "WORSE.example.net", "adblock.example", "plain.example.org", "url.example.info")) assertTrue(host, host in each)
            for (host in listOf("example.com", "notbad.example.com", "localhost", "")) assertFalse(host, host in each)
            for (address in listOf("192.0.2.77", "198.51.100.0", "198.51.100.255", "203.0.113.5", "2001:db8:bad:1::9", "192.0.2.15")) assertTrue(address, InetAddress.getByName(address) in each)
            for (address in listOf("192.0.2.16", "198.51.101.0", "203.0.113.4", "203.0.113.6", "0.0.0.0", "255.255.255.255", "2001:db8::1")) assertFalse(address, InetAddress.getByName(address) in each)
        }
        assertEquals(0, ThreatList.parse(emptySequence()).size)
        assertFalse(server in ThreatList.Empty)
    }

    @Test
    fun `only the holder of the private key can make tokens`() {
        fun pair() = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val (own, foreign) = pair() to pair()
        fun token(code: String, key: java.security.KeyPair) = "NT1." + Base64.getUrlEncoder().withoutPadding().encodeToString(Signature.getInstance("SHA256withECDSA").run {
            initSign(key.private)
            update(Unlock.messageFor(code))
            sign()
        })
        val code = Unlock.codeFor("0123456789abcdef")
        assertTrue(code, Regex("([A-HJ-NP-Z2-9]{4}-){3}[A-HJ-NP-Z2-9]{4}").matches(code))
        val unlock = Unlock(Base64.getEncoder().encodeToString(own.public.encoded))
        val token = token(code, own)
        assertTrue(unlock.accepts(token, code))
        assertTrue("Line breaks and lower case do no harm", unlock.accepts(token.chunked(30).joinToString("\n "), code.lowercase()))
        for (wrong in listOf(token(code, foreign), token(Unlock.codeFor("another phone"), own), token.dropLast(3), "", "NT1.", "nonsense")) assertFalse(unlock.accepts(wrong, code))
        for (bypass in listOf("BYPASS", " bypass\n")) assertTrue(unlock.accepts(bypass, code))
        // The key that ships with the app has to be a real one.
        assertFalse(Unlock(Unlock.PUBLIC_KEY).accepts(token, code))
    }
}
