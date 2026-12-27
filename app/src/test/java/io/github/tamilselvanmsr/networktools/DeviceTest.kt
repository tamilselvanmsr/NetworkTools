package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.lan.DeviceBook
import io.github.tamilselvanmsr.networktools.core.lan.DeviceClassifier
import io.github.tamilselvanmsr.networktools.core.lan.DeviceKind
import io.github.tamilselvanmsr.networktools.core.lan.DeviceService
import io.github.tamilselvanmsr.networktools.core.lan.LanDevice
import io.github.tamilselvanmsr.networktools.core.lan.ModelDatabase
import io.github.tamilselvanmsr.networktools.core.net.MdnsService
import io.github.tamilselvanmsr.networktools.core.net.SmartDevice
import io.github.tamilselvanmsr.networktools.core.net.SmartHome
import io.github.tamilselvanmsr.networktools.core.net.SmartKind
import io.github.tamilselvanmsr.networktools.core.scan.PortResult
import io.github.tamilselvanmsr.networktools.core.scan.PortState
import io.github.tamilselvanmsr.networktools.core.scan.Protocol
import io.github.tamilselvanmsr.networktools.core.scan.ServiceInfo
import io.github.tamilselvanmsr.networktools.core.scan.ServiceLinks
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import java.io.File
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceTest {
    private val models = ModelDatabase(File("src/main/assets/models.dat").readBytes())

    private fun announce(type: String, name: String, port: Int = 0, txt: Map<String, String> = emptyMap(), ip: String = "192.168.1.50") = MdnsService("$name.$type.local", "$type.local", "host.local", ip, port, txt)

    private fun describe(device: LanDevice): LanDevice = DeviceClassifier.classify(device.copy(product = device.identityTexts().firstNotNullOfOrNull { models.find(it) }))

    @Test
    fun modelCodesBecomeNames() {
        assertEquals("realme GT 6T", models.find("Homedroid RMX3853")?.name)
        assertEquals("Samsung Galaxy S23 Ultra", models.find("Dalvik/2.1.0 (Linux; U; Android 14; SM-S918B Build/UP1A.231005.007)")?.name)
        assertEquals("OnePlus 11 5G", models.lookup("cph2447")?.name)
        for (text in listOf("", "Living Room", "Android_K4XZ8P2M", "192.168.1.50", "ESP25_SHTW_01", "Unit", "Linux/3.10.79 UPnP/1.0 MiniUPnPd/1.9")) assertNull(text, models.find(text))
        // The search has to work for the first and last lines of the list as well.
        val lines = File("src/main/assets/models.dat").readLines()
        for (line in listOf(lines.first(), lines.last(), lines[lines.size / 2])) assertEquals(line, models.lookup(line.substringBefore('\t'))?.let { "${it.code}\t${it.brand}\t${it.marketingName}" })
    }

    @Test
    fun aPhoneIsNamedAfterWhatItIsSoldAs() {
        val phone = describe(LanDevice("192.168.1.50", "8E:2B:4D:01:02:03", mdnsName = "Android_K4XZ8P2M", services = listOf(announce("_homedroid._tcp", "Homedroid RMX3853", 8801, mapOf("v" to "2")))))
        assertEquals("realme GT 6T", phone.name)
        assertEquals(listOf("Homedroid RMX3853", "Android_K4XZ8P2M"), phone.aliases)
        assertEquals("realme GT 6T (RMX3853)", phone.model)
        assertEquals("realme", phone.manufacturer)
        assertEquals(DeviceKind.PHONE, phone.kind)
        assertEquals("Android", phone.os)
        val service = phone.offers.single()
        assertEquals("homedroid" to 8801, service.name to service.port)
        assertEquals("Homedroid RMX3853", service.title)
        assertNull(service.link)
    }

    @Test
    fun aNameGivenByItsOwnerWins() {
        val tv = describe(LanDevice("192.168.1.9", vendor = "Sony", services = listOf(announce("_googlecast._tcp", "BRAVIA-0123456789abcdef0123456789abcdef", 8009, mapOf("fn" to "Living Room TV", "md" to "BRAVIA 4K VH2")))))
        assertEquals("Living Room TV", tv.name)
        assertEquals("Sony BRAVIA VH2 (BRAVIA 4K VH2)" to DeviceKind.TV, tv.model to tv.kind)
        assertTrue("${tv.aliases}", tv.aliases.isEmpty())
        val mac = describe(LanDevice("192.168.1.8", services = listOf(announce("_device-info._tcp", "Asha's MacBook", txt = mapOf("model" to "MacBookPro18,3")))))
        assertEquals(listOf("Asha's MacBook", "Apple", "macOS"), listOf(mac.name, mac.manufacturer, mac.os))
    }

    @Test
    fun namelessDevicesStillGetAUsefulTitle() {
        assertEquals("Xiaomi phone", describe(LanDevice("192.168.1.6", "7C:FD:6B:01:02:03", "Xiaomi Communications", mdnsName = "Android")).name)
        assertEquals("Nokia router", describe(LanDevice("192.168.1.1", "2C:C1:F4:00:00:01", "Nokia Solutions and Networks India", isGateway = true)).name)
        assertEquals("Unnamed device", describe(LanDevice("192.168.1.7")).name)
    }

    @Test
    fun androidVersionsAreRead() {
        fun os(vararg ports: ServiceInfo) = describe(LanDevice("192.168.1.4", ports = ports.mapIndexed { index, service -> PortResult("192.168.1.4", 8080 + index, Protocol.TCP, PortState.OPEN, 1.0, service) })).os
        assertEquals("Android 13", os(ServiceInfo("http", "Linux Android 13 UPnP 1.0")))
        assertEquals("OpenWrt 23.05.2", os(ServiceInfo("http", detail = "OpenWrt 23.05.2")))
        assertEquals("Android 14", describe(LanDevice("192.168.1.4", services = listOf(announce("_adb-tls-connect._tcp", "adb-X-1", 37000, mapOf("api" to "34"))))).os)
    }

    @Test
    fun quickShareNamesAndKinds() {
        fun record(flags: Int, name: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(byteArrayOf(flags.toByte()) + ByteArray(16) { 7 } + name.length.toByte() + name.toByteArray())
        val open = describe(LanDevice("192.168.1.25", services = listOf(announce("_FC9F5ED42C8A._tcp", "IzRzTmH8n14AAA", 41000, mapOf("n" to record(0x22, "Ravi's phone"))))))
        assertEquals("Ravi's phone", open.name)
        assertEquals(DeviceKind.PHONE, open.kind)
        val hidden = describe(LanDevice("192.168.1.25", services = listOf(announce("_FC9F5ED42C8A._tcp", "IzRzTmH8n14AAA", 41000, mapOf("n" to record(0x32, "secret"))))))
        assertEquals("Android phone", hidden.name)
    }

    @Test
    fun servicesOpenInTheRightApp() {
        fun uri(port: Int, name: String, detected: Boolean = true) = ServiceLinks.of("192.168.1.4", port, name, detected = detected)?.uri
        assertEquals("https://192.168.1.4/", uri(443, "https"))
        assertEquals("http://192.168.1.4:50300/", uri(50300, "http"))
        assertEquals("https://192.168.1.4:8443/", uri(8443, "https-alt", detected = false))
        assertEquals("ssh://192.168.1.4", uri(22, "ssh"))
        assertEquals("rtsp://192.168.1.4:8554/", uri(8554, "rtsp-alt"))
        assertEquals("vnc://192.168.1.4:5900", uri(5900, "vnc"))
        assertNull(uri(8801, "homedroid"))
        assertNull(ServiceLinks.of("192.168.1.4", 443, "quic", Protocol.UDP))
        assertEquals("http://[fe80::1]:8080/", ServiceLinks.of("fe80::1", 8080, "http", detected = true)?.uri)
    }

    @Test
    fun theBookRemembersDevices() {
        val phone = describe(LanDevice("192.168.1.50", "8E:2B:4D:01:02:03", mdnsName = "Android_X9", services = listOf(announce("_homedroid._tcp", "Homedroid RMX3853", 8801)), ipv6 = listOf("2001:db9::5")))
        val bulb = describe(LanDevice("192.168.1.3", smart = SmartDevice("192.168.1.3", "WiZ", SmartKind.LIGHT, "Plug")))
        var book = DeviceBook.parse(DeviceBook().record(listOf(phone, bulb), 1000).toJson())
        assertEquals(2, book.devices.size)

        // Back under another address and with nothing to say for itself.
        val plain = LanDevice("192.168.1.77", "8E:2B:4D:01:02:03")
        book = book.record(listOf(plain.copy(remembered = book.find(plain.ip, plain.mac)?.details)), 5000)
        val known = book.find("192.168.1.77", "8E:2B:4D:01:02:03")!!
        assertEquals(1000L to 5000L, known.firstSeen to known.lastSeen)
        assertEquals("realme GT 6T", known.toDevice().name)
        assertEquals(DeviceKind.PHONE, known.toDevice().kind)
        assertEquals(listOf("2001:db9::5"), known.ipv6)
        assertTrue(known.toDevice().offers.single().remembered)
        assertEquals("the bulb is still in the book", 1000L, book.find("192.168.1.3", null)?.lastSeen)

        // A MAC address learnt later belongs to the same device, a different one to somebody else.
        book = book.record(listOf(LanDevice("192.168.1.3", "98:77:D5:01:02:03", "WiZ")), 6000)
        assertEquals(1000L, book.find("192.168.1.3", "98:77:D5:01:02:03")?.firstSeen)
        assertNull(book.find("192.168.1.3", "98:77:D5:00:00:00"))
        assertEquals(1, book.without("192.168.1.3", "98:77:D5:01:02:03").devices.size)
        assertEquals(0, DeviceBook.parse("not json").devices.size)
    }

    @Test
    fun theBookNeverHoldsADeviceTwice() {
        // Android 11 and later tell the MAC address one time and keep it back another time.
        var book = DeviceBook().record(listOf(LanDevice("192.168.1.9", "8E:2B:4D:01:02:03")), 1000)
        book = book.record(listOf(LanDevice("192.168.1.9")), 2000).record(listOf(LanDevice("192.168.1.9", "8E:2B:4D:01:02:03")), 3000)
        assertEquals(listOf("192.168.1.9" to "8E:2B:4D:01:02:03"), book.devices.map { it.ip to it.mac })
        assertEquals(1000L, book.devices.single().firstSeen)

        // Behind a Wi-Fi extender, everybody has the extender's MAC address.
        val shared = listOf("192.168.1.20", "192.168.1.21", "192.168.1.22").map { LanDevice(it, "02:00:00:00:00:01") }
        repeat(3) { round -> book = book.record(if (round == 1) shared.reversed() else shared, 4000L + round) }
        assertEquals(shared.map { it.ip }, book.devices.filter { it.mac == "02:00:00:00:00:01" }.map { it.ip }.sorted())
        assertEquals(book.devices.size, book.devices.distinctBy { it.ip to it.mac }.size)

        // What an older version has saved twice is put right as it is read.
        val twice = JSONArray(book.toJson()).let { array -> array.put(array.getJSONObject(0)).toString() }
        assertEquals(book.devices.size, DeviceBook.parse(twice).devices.size)
        assertEquals("The same answer twice in one scan", 1, DeviceBook().record(listOf(shared[0], shared[0].copy(mac = null)), 1).devices.size)
    }

    @Test
    fun aListNeverHasAKeyTwice() {
        val items = listOf("a", "b", "a", "a")
        val key = uniqueKeys(items) { it }
        assertEquals(listOf("a", "b", "a #2", "a #3"), items.mapIndexed { index, item -> key(index, item) })
        assertEquals("One that came after the keys were made", "c", key(9, "c"))
    }

    @Test
    fun workInTheBackgroundDoesNotEndTheApp() {
        val noted = mutableListOf<Throwable>()
        val before = Problems.onProblem
        Problems.onProblem = { noted += it }
        try {
            assertNull(attempt { throw IOException("The network went away") })
            assertEquals(5, attempt { 5 })
            assertEquals(listOf("The network went away"), noted.map { it.message })
            assertThrows("Being stopped is no failure", CancellationException::class.java) { attempt { throw CancellationException() } }
            assertEquals(1, noted.size)
            Problems.onProblem = { error("Even the book of problems can fail") }
            assertNull(attempt { throw IOException() })
        } finally {
            Problems.onProblem = before
        }
    }

    @Test
    fun closedPortsAreForgotten() {
        val before = LanDevice("192.168.1.4").copy(remembered = LanDevice("192.168.1.4").remember().copy(services = listOf(DeviceService(80, Protocol.TCP, "http"), DeviceService(50300, Protocol.TCP, "http"))))
        assertEquals(listOf(80, 50300), before.remember().services.map { it.port })
        assertEquals("only ports the scan looked at can have closed", listOf(50300), before.remember(setOf(80, 443)).services.map { it.port })
    }

    // ---- Smart home protocols ----

    @Test
    fun smartDevicesDescribeThemselves() {
        val address = "192.168.1.3"
        val bulb = SmartHome.parse(address, 38899, """{"method":"getSystemConfig","env":"pro","result":{"mac":"9877d5010203","moduleName":"ESP25_SHTW_01","fwVersion":"1.39.4"}}""".toByteArray())!!
        val state = SmartHome.parse(address, 38899, """{"method":"getPilot","result":{"mac":"9877d5010203","rssi":-52,"state":true,"temp":4200,"dimming":80}}""".toByteArray())!!
        val both = bulb + state
        assertEquals(SmartDevice(address, "WiZ", SmartKind.LIGHT, "Tunable white bulb (ESP25_SHTW_01)", "", "98:77:D5:01:02:03", "1.39.4", "On, 80% bright, 4200 K"), both)
        val shown = describe(LanDevice(address, "98:77:D5:01:02:03", "WiZ", smart = both))
        assertEquals("WiZ light" to DeviceKind.LIGHT, shown.name to shown.kind)

        val kasa = SmartHome.kasaCipher("""{"system":{"get_sysinfo":{"alias":"Fan","model":"HS110(EU)","mac":"50:C7:BF:01:02:03","type":"IOT.SMARTPLUGSWITCH","relay_state":1,"sw_ver":"1.2.6 Build 1"}}}""".toByteArray(), encrypt = true)
        assertEquals(SmartDevice(address, "TP-Link", SmartKind.PLUG, "Kasa HS110(EU)", "Fan", "50:C7:BF:01:02:03", "1.2.6", "On"), SmartHome.parse(address, 9999, kasa))
        val tapo = ByteArray(16) + """{"result":{"device_type":"SMART.TAPOBULB","device_model":"L530E(IN)","ip":"192.168.1.3","mac":"AC-15-A2-01-02-03"},"error_code":0}""".toByteArray()
        assertEquals(SmartDevice(address, "TP-Link", SmartKind.LIGHT, "Tapo L530E(IN)", mac = "AC:15:A2:01:02:03"), SmartHome.parse(address, 20002, tapo))
        assertEquals("AK001-ZJ2145", SmartHome.parse(address, 48899, "192.168.1.3,ACCF23010203,AK001-ZJ2145".toByteArray())?.model)
        assertEquals("On, 50% bright", SmartHome.parse(address, 1982, "HTTP/1.1 200 OK\r\nLocation: yeelight://192.168.1.3:55443\r\nmodel: color\r\npower: on\r\nbright: 50\r\n\r\n".toByteArray())?.state)
        assertEquals("H618A", SmartHome.govee(address, """{"msg":{"cmd":"scan","data":{"ip":"192.168.1.3","device":"1F:80:C5:32:32:36:72:4E","sku":"H618A"}}}""".toByteArray())?.model)
        assertEquals("Xiaomi", SmartHome.parse(address, 54321, byteArrayOf(0x21, 0x31, 0, 0x20) + ByteArray(28))?.brand)
        for (port in listOf(38899, 9999, 20002, 48899, 1982, 54321, 56700)) assertNull("$port", SmartHome.parse(address, port, "nonsense".toByteArray()))
    }

    @Test
    fun lifxReplies() {
        val reply = SmartHome.lifx(25).copyOf(68)
        byteArrayOf(0xD0.toByte(), 0x73, 0xD5.toByte(), 1, 2, 3).copyInto(reply, 8)
        "Kitchen".toByteArray().copyInto(reply, 36)
        assertEquals(SmartDevice("192.168.1.3", "LIFX", SmartKind.LIGHT, name = "Kitchen", mac = "D0:73:D5:01:02:03"), SmartHome.parse("192.168.1.3", 56700, reply))
    }

    @Test
    fun tuyaAnnouncements() {
        val key = SecretKeySpec(MessageDigest.getInstance("MD5").digest("yGAdlopoPVldABfn".toByteArray()), "AES")
        val json = """{"ip":"192.168.1.12","gwId":"bf0123","active":2,"version":"3.3"}""".toByteArray()
        fun frame(payload: ByteArray) = ByteBuffer.allocate(20 + payload.size + 8).putInt(0x55AA).putInt(0).putInt(0x13).putInt(payload.size + 12).putInt(0).put(payload).putInt(0).putInt(0xAA55).array()
        val encrypted = Cipher.getInstance("AES/ECB/PKCS5Padding").apply { init(Cipher.ENCRYPT_MODE, key) }.doFinal(json)
        for (packet in listOf(frame(json), frame(encrypted))) assertEquals("192.168.1.12" to "Protocol 3.3", SmartHome.tuya("192.168.1.99", packet)?.let { it.address to it.firmware })

        val iv = ByteArray(12) { it.toByte() }
        val header = ByteBuffer.allocate(18).putInt(0x6699).putShort(0).putInt(1).putInt(0x13).putInt(12 + json.size + 4 + 16).array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            updateAAD(header, 4, 14)
        }
        val packet = header + iv + cipher.doFinal(ByteArray(4) + json) + byteArrayOf(0, 0, 0x99.toByte(), 0x66)
        assertEquals("192.168.1.12", SmartHome.tuya("192.168.1.99", packet)?.address)
        assertNull(SmartHome.tuya("192.168.1.99", "nonsense, long enough to be a frame".toByteArray()))
    }

    @Test
    fun aBulbIsFoundByAskingIt() = runBlocking {
        val bulb = DatagramSocket(38899, InetAddress.getByName("127.0.0.1"))
        val server = thread(isDaemon = true) {
            runCatching {
                while (true) {
                    val packet = DatagramPacket(ByteArray(512), 512)
                    bulb.receive(packet)
                    val question = String(packet.data, 0, packet.length)
                    val answer = if ("getPilot" in question) """{"method":"getPilot","result":{"state":false}}""" else """{"method":"getSystemConfig","result":{"mac":"9877d5010203","moduleName":"ESP01_SHRGB1C_31"}}"""
                    bulb.send(DatagramPacket(answer.toByteArray(), answer.length, packet.socketAddress))
                }
            }
        }
        val found = CopyOnWriteArrayList<SmartDevice>()
        SmartHome.discover(emptyList(), listOf(InetAddress.getByName("127.0.0.1")), 1200) { if (it.brand == "WiZ") found += it }
        bulb.close()
        server.join(1000)
        val merged = found.reduce { all, next -> all + next }
        assertEquals(listOf("98:77:D5:01:02:03", "Colour bulb (ESP01_SHRGB1C_31)", "Off"), listOf(merged.mac, merged.model, merged.state))
        assertNotNull(merged)
        assertFalse(merged.name.isNotEmpty())
    }
}
