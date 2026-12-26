package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.iperf.IperfClient
import io.github.tamilselvanmsr.networktools.core.iperf.IperfConfig
import io.github.tamilselvanmsr.networktools.core.iperf.IperfDirection
import io.github.tamilselvanmsr.networktools.core.iperf.IperfReport
import io.github.tamilselvanmsr.networktools.core.net.DnsClient
import io.github.tamilselvanmsr.networktools.core.net.DnsType
import io.github.tamilselvanmsr.networktools.core.net.HttpProbe
import io.github.tamilselvanmsr.networktools.core.net.IpInfoClient
import io.github.tamilselvanmsr.networktools.core.net.Tls
import io.github.tamilselvanmsr.networktools.core.net.Whois
import io.github.tamilselvanmsr.networktools.core.scan.PortResult
import io.github.tamilselvanmsr.networktools.core.scan.PortScanner
import io.github.tamilselvanmsr.networktools.core.scan.PortState
import io.github.tamilselvanmsr.networktools.core.scan.ServiceDetector
import io.github.tamilselvanmsr.networktools.core.speed.SpeedPhase
import io.github.tamilselvanmsr.networktools.core.speed.SpeedServer
import io.github.tamilselvanmsr.networktools.core.speed.SpeedTest
import io.github.tamilselvanmsr.networktools.core.trace.AsnLookup
import java.net.InetAddress
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Talks to public servers. Skipped unless NETWORK_TOOLS_LIVE is set, so CI does not depend on them. */
class LiveTest {
    @Before
    fun onlyWhenAsked() = assumeTrue(System.getenv("NETWORK_TOOLS_LIVE") != null)

    /** Public servers take one test at a time, so move on when one is busy. */
    private fun iperf(direction: IperfDirection, udp: Boolean = false, streams: Int = 1): IperfReport {
        val servers = listOf("sgp.proof.ovh.net" to 5202, "sgp.proof.ovh.net" to 5204, "ping.online.net" to 5203, "ping.online.net" to 5205, "speedtest.uztelecom.uz" to 5203, "iperf.he.net" to 5201)
        val problems = mutableListOf<String>()
        for ((host, port) in servers) {
            try {
                return IperfClient(IperfConfig(host, port, udp, direction, streams, seconds = 2, bitsPerSecond = if (udp) 2_000_000 else 0)).run().also { println("$direction udp=$udp x$streams: $it") }
            } catch (error: java.io.IOException) {
                problems += "$host:$port ${error.message}"
            }
        }
        throw AssertionError(problems.joinToString("\n"))
    }

    @Test
    fun iperfDownload() = assertTrue(iperf(IperfDirection.DOWNLOAD, streams = 3).download!!.bytesReceived > 0)

    @Test
    fun iperfUpload() = assertTrue(iperf(IperfDirection.UPLOAD, streams = 2).upload!!.bytesReceived > 0)

    @Test
    fun iperfUdpUpload() = assertTrue(iperf(IperfDirection.UPLOAD, udp = true).upload!!.packets > 0)

    @Test
    fun iperfUdpDownload() = assertTrue(iperf(IperfDirection.DOWNLOAD, udp = true).download!!.packets > 0)

    @Test
    fun dnsAndOwnership() {
        assertTrue(DnsClient.query("1.1.1.1", "example.com", DnsType.A.code).message.answers.isNotEmpty())
        val large = DnsClient.query("8.8.8.8", "google.com", DnsType.TXT.code)
        println("TXT over ${large.transport}: ${large.message.answers.size}")
        assertTrue(large.message.answers.size > 5)
        for (type in listOf(DnsType.MX, DnsType.SOA, DnsType.HTTPS, DnsType.CAA)) {
            val answer = DnsClient.queryHttps("https://cloudflare-dns.com/dns-query", "google.com", type.code)
            println("$type ${answer.message.answers.map { it.data }}")
            assertTrue(type.name, answer.message.answers.isNotEmpty())
        }
        assertEquals("dns.google", DnsClient.reverse("1.1.1.1", InetAddress.getByName("8.8.8.8")))
        assertEquals(15169, AsnLookup.find("8.8.8.8", "1.1.1.1").also { println(it) }!!.number)
        assertTrue(IpInfoClient.lookup("1.1.1.1").also { println(it) }.countryCode.isNotEmpty())
        val whois = Whois.lookup("google.com")
        println("${whois.map { it.server }} ${Whois.summary(whois)}")
        assertTrue(whois.size >= 2)
    }

    @Test
    fun certificates() {
        val good = HttpProbe.fetch("example.com", 443, tls = true)
        println("${good.status} ${good.title} ${good.tls!!.protocol} ${good.tls!!.chain.first()}")
        assertNull(good.tls!!.trustProblem)
        for (host in listOf("expired.badssl.com", "self-signed.badssl.com", "wrong.host.badssl.com", "untrusted-root.badssl.com")) {
            val problem = HttpProbe.fetch(host, 443, tls = true, timeoutMs = 20_000).tls!!.trustProblem
            println("$host: $problem")
            assertTrue(host, problem != null)
        }
        println(Tls.supportedVersions("example.com", 443))
        assertEquals(true, Tls.supportedVersions("example.com", 443)["TLSv1.2"])
    }

    /** A handful of connections to a host that offers these services to everyone. */
    @Test
    fun portsAndServices() {
        val results = ConcurrentLinkedQueue<PortResult>()
        val address = InetAddress.getAllByName("github.com").first { it.address.size == 4 }
        runBlocking { PortScanner.tcp(address, intArrayOf(22, 80, 443, 9), 16, 3000, 1) { results += it } }
        println(results.sortedBy { it.port }.map { "${it.port} ${it.state}" })
        assertEquals(listOf(22, 80, 443), results.filter { it.state == PortState.OPEN }.map { it.port }.sorted())
        val services = listOf(22, 80, 443).associateWith { ServiceDetector.detect(address.hostAddress!!, it, 5000, hostHeader = "github.com") }
        services.forEach { (port, service) -> println("$port: ${service?.copy(tls = null)}") }
        assertEquals("ssh", services[22]!!.name)
        assertEquals("https", services[443]!!.name)
        println("This PC's file sharing: ${ServiceDetector.detect("127.0.0.1", 445)?.let { it.copy(detail = "(hidden)") }}")
    }

    @Test
    fun speed() {
        val result = runBlocking { SpeedTest(SpeedServer.Cloudflare, connections = 6, seconds = 5) {}.run() }
        println(result.copy(downloadSeries = emptyList(), uploadSeries = emptyList()).toString() + " grade ${result.grade}")
        assertEquals(SpeedPhase.DONE, result.phase)
        assertTrue(result.downloadBps!! > 100_000 && result.uploadBps!! > 50_000)
    }
}
