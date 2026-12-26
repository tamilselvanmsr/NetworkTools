package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.net.DnsCodec
import io.github.tamilselvanmsr.networktools.core.net.DnsType
import io.github.tamilselvanmsr.networktools.core.net.HttpProbe
import io.github.tamilselvanmsr.networktools.core.net.Mdns
import io.github.tamilselvanmsr.networktools.core.net.NetBios
import io.github.tamilselvanmsr.networktools.core.net.Smb
import io.github.tamilselvanmsr.networktools.core.net.Snmp
import io.github.tamilselvanmsr.networktools.core.net.Ssdp
import io.github.tamilselvanmsr.networktools.core.net.Tls
import io.github.tamilselvanmsr.networktools.core.net.UpnpDevice
import io.github.tamilselvanmsr.networktools.core.net.Whois
import io.github.tamilselvanmsr.networktools.core.net.WsDiscovery
import io.github.tamilselvanmsr.networktools.core.ping.PingParser
import io.github.tamilselvanmsr.networktools.core.ping.PingReply
import io.github.tamilselvanmsr.networktools.core.ping.PingStats
import io.github.tamilselvanmsr.networktools.core.scan.ServiceDetector
import io.github.tamilselvanmsr.networktools.core.trace.AsnLookup
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    private fun hex(text: String) = text.filter { !it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private class DnsWriter(answers: Int) {
        val out = ByteArrayOutputStream().apply { write(byteArrayOf(0, 0, 0x84.toByte(), 0, 0, 0, 0, answers.toByte(), 0, 0, 0, 0)) }

        fun name(text: String) = ByteArrayOutputStream().apply {
            // "|" separates labels here, so that labels may contain dots.
            for (label in text.split('|')) {
                write(label.toByteArray().size)
                write(label.toByteArray())
            }
            write(0)
        }.toByteArray()

        fun record(name: String, type: DnsType, data: ByteArray) = apply {
            out.write(name(name))
            out.write(byteArrayOf(0, type.code.toByte(), 0, 1, 0, 0, 0, 60, (data.size ushr 8).toByte(), data.size.toByte()))
            out.write(data)
        }
    }

    @Test
    fun parsesCompressedDnsAnswers() {
        // example.com A, with the answer's name compressed.
        val message = DnsCodec.parse(hex("1234 8180 0001 0001 0000 0000 07 6578616d706c65 03 636f6d 00 0001 0001 c00c 0001 0001 0000 0e10 0004 5db8d822"))
        assertEquals(0x1234, message.id)
        assertEquals("example.com", message.answers.single().name)
        assertEquals("93.184.216.34", message.answers.single().data)
        assertEquals(3600, message.answers.single().ttl)
    }

    @Test
    fun rejectsLoopsAndTruncation() {
        assertThrows(IllegalArgumentException::class.java) { DnsCodec.parse(hex("0000 8180 0001 0000 0000 0000 c00c 0001 0001")) }
        assertThrows(IllegalArgumentException::class.java) { DnsCodec.parse(hex("0000 8180 0001 0001 0000")) }
        assertThrows(IllegalArgumentException::class.java) { DnsCodec.query(1, listOf("a".repeat(64) + ".com" to 1)) }
    }

    @Test
    fun collectsMdnsServices() {
        val writer = DnsWriter(4)
        writer.record("_raop|_tcp|local", DnsType.PTR, writer.name("A1B2C3D4E5F6@Living. Room|_raop|_tcp|local"))
        writer.record("A1B2C3D4E5F6@Living. Room|_raop|_tcp|local", DnsType.SRV, byteArrayOf(0, 0, 0, 0, 0x1B, 0x58) + writer.name("Speaker|local"))
        writer.record("A1B2C3D4E5F6@Living. Room|_raop|_tcp|local", DnsType.TXT, byteArrayOf(8) + "am=Test1".toByteArray())
        writer.record("Speaker|local", DnsType.A, byteArrayOf(10, 0, 0, 7))
        val state = Mdns.State()
        state.add(DnsCodec.parse(writer.out.toByteArray()), "10.0.0.7")
        val result = state.snapshot()
        val service = result.services.single()
        assertEquals("A1B2C3D4E5F6@Living. Room", service.label)
        assertEquals("10.0.0.7", service.address)
        assertEquals(7000, service.port)
        assertEquals("Test1", service.txt["am"])
        assertEquals("Speaker", result.hostNames["10.0.0.7"])
        assertEquals("A1:B2:C3:D4:E5:F6", result.macs["10.0.0.7"])
    }

    @Test
    fun parsesNetBios() {
        fun entry(name: String, suffix: Int, flags: Int) = name.padEnd(15).toByteArray() + byteArrayOf(suffix.toByte(), flags.toByte(), 0)
        val reply = ByteArray(56) + byteArrayOf(3) + entry("OFFICE-PC", 0, 4) + entry("WORKGROUP", 0, 0x84) + entry("OFFICE-PC", 0x20, 4) + hex("001122334455") + ByteArray(20)
        val result = NetBios.parse(reply, reply.size)!!
        assertEquals("OFFICE-PC", result.name)
        assertEquals("WORKGROUP", result.workgroup)
        assertEquals("00:11:22:33:44:55", result.mac)
        assertTrue(result.isServer)
        assertNull(NetBios.parse(reply, 70))
    }

    @Test
    fun encodesAndDecodesSnmp() {
        // The well-known encoding of sysDescr.0 has to appear in the request.
        assertTrue(Snmp.probe.joinToString("") { "%02x".format(it) }.contains("06082b06010201010100"))
        fun bind(last: Int, value: ByteArray) = Snmp.tlv(0x30, hex("06082b060102010101") .copyOf(9).also { it[8] = last.toByte() } + byteArrayOf(0) + value)
        val binds = Snmp.tlv(0x30, bind(1, Snmp.tlv(4, "RouterOS RB750".toByteArray())) + bind(5, Snmp.tlv(4, "attic".toByteArray())) + bind(3, Snmp.tlv(0x43, hex("0186A0"))))
        val pdu = Snmp.tlv(0xA2, hex("020101 020100 020100") + binds)
        val info = Snmp.parseSystem(Snmp.tlv(0x30, hex("020101") + Snmp.tlv(4, "public".toByteArray()) + pdu))!!
        assertEquals("RouterOS RB750", info.description)
        assertEquals("attic", info.name)
        assertEquals(1000L, info.uptimeSeconds)
    }

    @Test
    fun parsesUpnpAndOnvif() {
        val headers = Ssdp.parseHeaders("HTTP/1.1 200 OK\r\nLOCATION: http://10.0.0.5:80/d.xml\r\nServer: Linux UPnP/1.0\r\n\r\n")
        assertEquals("http://10.0.0.5:80/d.xml", headers["location"])
        val device = Ssdp.parseDescription(
            UpnpDevice("10.0.0.5", "", ""),
            "<root><device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>Tom &amp; Ann&apos;s TV</friendlyName><manufacturer>LG</manufacturer><modelName>OLED55</modelName><modelNumber>1.0</modelNumber></device></root>",
        )
        assertEquals("Tom & Ann's TV", device.friendlyName)
        assertEquals("MediaRenderer", device.deviceType)
        assertEquals("OLED55 1.0", device.model)
        val camera = WsDiscovery.parse("10.0.0.6", "<d:Types>dn:NetworkVideoTransmitter</d:Types><d:Scopes>onvif://www.onvif.org/name/Front%20Door onvif://www.onvif.org/hardware/C200</d:Scopes><d:XAddrs>http://10.0.0.6/onvif/device_service</d:XAddrs>")
        assertTrue(camera.isCamera)
        assertEquals("Front Door", camera.name)
        assertEquals("C200", camera.hardware)
    }

    @Test
    fun readsNtlmChallenge() {
        fun pair(id: Int, text: String) = text.toByteArray(Charsets.UTF_16LE).let { byteArrayOf(id.toByte(), 0, it.size.toByte(), 0) + it }
        val info = pair(2, "CORP") + pair(1, "PC1") + pair(3, "pc1.corp.local") + ByteArray(4)
        val message = "NTLMSSP\u0000".toByteArray() + byteArrayOf(2, 0, 0, 0) + ByteArray(28) + byteArrayOf(info.size.toByte(), 0, info.size.toByte(), 0, 56, 0, 0, 0) + byteArrayOf(10, 0, 0x65, 0x4A, 0, 0, 0, 15) + info
        val challenge = Smb.parseChallenge(ByteArray(9) + message)
        assertEquals("PC1", challenge[1])
        assertEquals("CORP", challenge[2])
        assertEquals("pc1.corp.local", challenge[3])
        assertEquals("10.0.19045", challenge[0])
        assertEquals("Windows 10 (build 19045)", Smb.osName(challenge[0]!!))
        assertEquals("Linux or NAS (Samba)", Smb.osName("6.1.0"))
        assertTrue(Smb.osName("10.0.26100").startsWith("Windows 11"))
    }

    @Test
    fun parsesHttp() {
        val reply = HttpProbe.parse("HTTP/1.1 200 OK\r\nServer: nginx/1.25\r\nTransfer-Encoding: chunked\r\n\r\n12\r\n<title>My &amp; Ro\r\n9\r\nuter</tit\r\n3\r\nle>\r\n0\r\n\r\n".toByteArray(), null)
        assertEquals("My & Router", reply.title)
        assertEquals("nginx/1.25", reply.header("server"))
        assertThrows(java.io.IOException::class.java) { HttpProbe.parse("SSH-2.0-x".toByteArray(), null) }
        assertTrue(Tls.matches("*.example.com", "www.example.com"))
        assertFalse(Tls.matches("*.example.com", "a.b.example.com"))
        assertFalse(Tls.matches("*.example.com", "example.com"))
    }

    @Test
    fun parsesPingOutput() {
        fun reply(line: String) = (PingParser.parse(line) as PingParser.Line.Reply).reply
        assertEquals(PingReply(1, 12.3, 117, "8.8.8.8"), reply("64 bytes from 8.8.8.8: icmp_seq=1 ttl=117 time=12.3 ms"))
        assertEquals(PingReply(2, 0.045, 64, "142.250.1.1"), reply("64 bytes from maa.example.net (142.250.1.1): icmp_seq=2 ttl=64 time=0.045 ms"))
        assertEquals(PingReply(3, 20.0, 118, "2404:6800::200e"), reply("64 bytes from 2404:6800::200e: icmp_seq=3 ttl=118 time=20 ms"))
        assertNull(reply("no answer yet for icmp_seq=4").rttMs)
        assertEquals("192.168.1.1", reply("From 192.168.1.1: icmp_seq=1 Time to live exceeded").from)
        assertEquals("10.0.0.1", reply("From gw.example (10.0.0.1): icmp_seq=1 Time to live exceeded").from)
        assertEquals("Destination Host Unreachable", reply("From 10.0.0.2 icmp_seq=5 Destination Host Unreachable").problem)
        assertEquals(PingParser.Line.Header("google.com", "142.250.1.1"), PingParser.parse("PING google.com (142.250.1.1) 56(84) bytes of data."))
        assertTrue(PingParser.parse("ping: unknown host nope.invalid") is PingParser.Line.Failure)
        assertNull(PingParser.parse("--- google.com ping statistics ---"))
    }

    @Test
    fun summarisesPings() {
        val stats = PingStats.of(listOf(PingReply(1, 10.0), PingReply(2, 20.0), PingReply(3, null), PingReply(4, 12.0)))
        assertEquals(25.0, stats.lossPercent, 0.001)
        assertEquals(14.0, stats.avg, 0.001)
        assertEquals(9.0, stats.jitter, 0.001)
        assertEquals(100.0, PingStats.of(listOf(PingReply(1, null))).lossPercent, 0.0)
        assertEquals(0.0, PingStats.of(emptyList()).lossPercent, 0.0)
    }

    @Test
    fun followsWhoisReferrals() {
        assertEquals("whois.verisign-grs.com", Whois.referral("domain: COM\nwhois:        whois.verisign-grs.com\n"))
        assertEquals("whois.ripe.net", Whois.referral("ReferralServer:  whois://whois.ripe.net:43"))
        assertNull(Whois.referral("nothing here"))
        assertEquals("Google LLC", AsnLookup.tidy("GOOGLE - Google LLC, US"))
        assertNotNull(Whois.summary(listOf(Whois.Result("x", "Domain Name: EXAMPLE.COM\nCreation Date: 1995"))).firstOrNull { it.first == "Created" })
        val summary = Whois.summary(listOf(Whois.Result("x", "Registrant Organization: REDACTED FOR PRIVACY\nCreation Date: 2007-10-09T18:20:50Z\nRegistrant Country: US")))
        assertEquals(listOf("Country" to "US", "Created" to "2007-10-09"), summary)
        val registry = Whois.Result("whois.iana.org", "domain: COM\norganisation: VeriSign Global Registry Services\ncreated: 1985-01-01")
        assertEquals(listOf("Domain" to "EXAMPLE.COM"), Whois.summary(listOf(registry, Whois.Result("whois.verisign-grs.com", "Domain Name: EXAMPLE.COM"))))
    }

    @Test
    fun namesBanners() {
        val ssh = ServiceDetector.fromBanner("SSH-2.0-OpenSSH_9.6p1 Ubuntu-3\r\n".toByteArray(), 2222)
        assertEquals("ssh" to "OpenSSH 9.6p1", ssh.name to ssh.product)
        assertEquals("Ubuntu-3", ssh.detail)
        assertEquals("http2", ServiceDetector.fromBanner(hex("000012 04 00 00000000 000300000064 000400400000 000600004000"), 8554).name)
        val binary = ServiceDetector.fromBanner(hex("0102400304400506"), 9999)
        assertEquals("Binary protocol, sent 8 bytes first", binary.detail)
        assertEquals("", binary.banner)
    }
}
