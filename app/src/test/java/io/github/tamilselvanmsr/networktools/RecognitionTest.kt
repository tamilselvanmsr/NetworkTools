package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.lan.Attachment
import io.github.tamilselvanmsr.networktools.core.lan.CablePower
import io.github.tamilselvanmsr.networktools.core.lan.Correction
import io.github.tamilselvanmsr.networktools.core.lan.DeviceBook
import io.github.tamilselvanmsr.networktools.core.lan.DeviceClassifier
import io.github.tamilselvanmsr.networktools.core.lan.DeviceKind
import io.github.tamilselvanmsr.networktools.core.lan.LanDevice
import io.github.tamilselvanmsr.networktools.core.lan.RouterBrands
import io.github.tamilselvanmsr.networktools.core.lan.RouterSurroundings
import io.github.tamilselvanmsr.networktools.core.lan.RouterSurroundings.Kinship
import io.github.tamilselvanmsr.networktools.core.lan.WifiPoint
import io.github.tamilselvanmsr.networktools.core.net.AirPlay
import io.github.tamilselvanmsr.networktools.core.net.AppleModels
import io.github.tamilselvanmsr.networktools.core.net.BinaryPlist
import io.github.tamilselvanmsr.networktools.core.net.CertificateInfo
import io.github.tamilselvanmsr.networktools.core.net.HttpProbe
import io.github.tamilselvanmsr.networktools.core.net.MdnsService
import io.github.tamilselvanmsr.networktools.core.net.Snmp
import io.github.tamilselvanmsr.networktools.core.net.TlsInfo
import io.github.tamilselvanmsr.networktools.core.net.Ubiquiti
import io.github.tamilselvanmsr.networktools.core.net.UpnpDevice
import io.github.tamilselvanmsr.networktools.core.scan.PortResult
import io.github.tamilselvanmsr.networktools.core.scan.PortState
import io.github.tamilselvanmsr.networktools.core.scan.Protocol
import io.github.tamilselvanmsr.networktools.core.scan.ServiceDetector
import io.github.tamilselvanmsr.networktools.core.scan.ServiceInfo
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import kotlin.concurrent.thread
import org.json.JSONArray
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a device is taken for, and why. */
class RecognitionTest {
    private val ip = "192.168.1.60"
    private val made = "8E:2B:4D:01:02:03"
    private val nokia = "Nokia Solutions and Networks India"

    private fun announce(type: String, name: String, port: Int = 0, txt: Map<String, String> = emptyMap()) = MdnsService("$name.$type.local", "$type.local", "host.local", ip, port, txt)
    private fun open(port: Int, service: ServiceInfo? = null, at: String = ip) = PortResult(at, port, Protocol.TCP, PortState.OPEN, 1.0, service)
    private fun ports(vararg numbers: Int) = numbers.map { open(it) }
    private fun look(device: LanDevice) = DeviceClassifier.classify(device)

    private val sharedQueue = announce("_ipp._tcp", "HP LaserJet @ Asha's MacBook", 631, mapOf("rp" to "printers/HP_LaserJet", "ty" to "HP LaserJet M126", "usb_MFG" to "HP", "usb_MDL" to "LaserJet M126", "printer-state" to "3"))

    // ---- Computers and printers ----

    @Test
    fun aMacIsNoPrinter() {
        val quiet = look(LanDevice(ip, made, ports = ports(22, 631, 5900, 7000)))
        assertEquals(DeviceKind.COMPUTER to "Mac", quiet.kind to quiet.typeLabel)
        assertEquals("Mac" to "Apple", quiet.name to quiet.manufacturer)
        assertEquals("macOS", quiet.os)
        assertTrue("${quiet.clues}", quiet.clues.any { "AirPlay" in it })

        val sharing = look(LanDevice(ip, made, ports = ports(22, 631, 5900, 7000), services = listOf(sharedQueue)))
        assertEquals(DeviceKind.COMPUTER to "Mac", sharing.kind to sharing.typeLabel)
        assertEquals("The printer's maker, model and name are not the Mac's", listOf("Mac", "Apple", ""), listOf(sharing.name, sharing.manufacturer, sharing.model))
        assertFalse("${sharing.names}", sharing.names.any { "LaserJet" in it })

        val bare = look(LanDevice(ip, made, ports = ports(22, 631, 5900), services = listOf(announce("_ipp._tcp", "Office", 631))))
        assertEquals("A queue without its details proves nothing", DeviceKind.COMPUTER, bare.kind)
        val screen = look(LanDevice(ip, made, ports = listOf(open(5900, ServiceDetector.fromBanner("RFB 003.889\n".toByteArray(), 5900)))))
        assertEquals("Mac", screen.typeLabel)
        val linux = look(LanDevice(ip, made, ports = listOf(open(22), open(5900, ServiceDetector.fromBanner("RFB 003.008\n".toByteArray(), 5900)))))
        assertEquals("Probably computer", linux.typeLabel)
    }

    @Test
    fun aMacTellsItsModel() {
        val air = look(LanDevice(ip, made, airplay = AirPlay.Info("Asha's Mac", "Mac16,12"), services = listOf(sharedQueue)))
        assertEquals(listOf("Asha's Mac", "MacBook Air", "MacBook Air 13 (M4, 2025) (Mac16,12)", "Apple", "macOS"), listOf(air.name, air.typeLabel, air.model, air.manufacturer, air.os))
        val nameless = look(LanDevice(ip, made, airplay = AirPlay.Info(model = "Mac16,12")))
        val later = DeviceBook.parse(DeviceBook().record(listOf(nameless), 1).toJson()).devices.single().toDevice()
        assertEquals("The same now and later", listOf("MacBook Air 13 (M4, 2025)", "MacBook Air 13 (M4, 2025)"), listOf(nameless.name, later.name))
        assertEquals("Mac", AppleModels.nameOf("Mac99,1"))
        assertEquals("MacBook Pro", AppleModels.nameOf("MacBookPro15,2"))
        for (fake in listOf("MacSamba", "MacPro7,1@ECOLOR=226,226,224", "Xserve", "")) assertNull(fake, AppleModels.family(fake))
        val nas = look(LanDevice(ip, "00:11:32:01:02:03", "Synology", ports = ports(22, 80, 445, 548, 5000, 5001), services = listOf(announce("_device-info._tcp", "Shelf", txt = mapOf("model" to "MacSamba")), announce("_smb._tcp", "Shelf", 445))))
        assertEquals(DeviceKind.STORAGE to "Synology", nas.kind to nas.manufacturer)
    }

    @Test
    fun aRealPrinterStaysOne() {
        val announced = look(LanDevice(ip, "3C:D9:2B:01:02:03", "Hewlett Packard", ports = ports(80, 443, 631, 445), services = listOf(announce("_ipp._tcp", "HP LaserJet M126", 631, mapOf("rp" to "ipp/print", "ty" to "HP LaserJet M126", "usb_MFG" to "HP")))))
        assertEquals(DeviceKind.PRINTER to "HP LaserJet M126", announced.kind to announced.name)
        assertEquals("HP LaserJet M126", announced.model)
        assertEquals(DeviceKind.PRINTER, look(LanDevice(ip, ports = ports(80, 445, 515, 631, 9100))).kind)
        assertEquals(DeviceKind.PRINTER, look(LanDevice(ip, ports = ports(80, 631))).kind)
    }

    @Test
    fun appleTvsAndSpeakersAreNoComputers() {
        val tv = look(LanDevice(ip, "D0:03:4B:01:02:03", "Apple", ports = ports(7000, 62078, 49152)))
        assertEquals(DeviceKind.STREAMER to "Apple TV", tv.kind to tv.typeLabel)
        val named = look(LanDevice(ip, "D0:03:4B:01:02:03", "Apple", airplay = AirPlay.Info("Living room", "AppleTV14,1"), ports = ports(7000, 62078)))
        assertEquals(DeviceKind.STREAMER to "tvOS", named.kind to named.os)
        assertEquals(DeviceKind.SPEAKER, look(LanDevice(ip, airplay = AirPlay.Info("Kitchen", "AudioAccessory5,1"), ports = ports(7000))).kind)
    }

    @Test
    fun devicesThatMakeUpTheirAddress() {
        fun label(device: LanDevice) = look(device.copy(mac = made)).typeLabel
        val any = LanDevice(ip)
        assertEquals("iPhone or iPad", label(any.copy(ports = ports(62078))))
        assertEquals("iPhone", label(any.copy(ports = ports(62078), mdnsName = "Ashas-iPhone")))
        assertEquals("iPad", label(any.copy(mdnsName = "iPad")))
        assertEquals("iPhone or iPad", label(any.copy(services = listOf(announce("_remotepairing._tcp", "a1b2", 49152)))))
        assertEquals("Windows PC", label(any.copy(ports = ports(135, 445))))
        assertEquals("Windows PC", label(any.copy(mdnsName = "DESKTOP-1A2B3C4")))
        assertEquals("Probably Windows PC", label(any.copy(ttl = 128)))
        assertEquals("Probably Mac", label(any.copy(ports = ports(7000))))
        assertEquals("Tablet", label(any.copy(mdnsName = "Galaxy-Tab-S9")))
        assertEquals("Phone or tablet", label(any.copy(mdnsName = "Android_K4XZ8P2M")))
        assertEquals("Probably phone or tablet", label(any.copy(ttl = 64)))
        assertEquals("Windows PC", look(LanDevice(ip, made, ports = ports(135, 445))).name)
        assertEquals("ThinkPads are no tablets", DeviceKind.COMPUTER, look(LanDevice(ip, made, mdnsName = "ThinkPad-X1")).kind)
    }

    // ---- What earlier looks have learnt ----

    @Test
    fun aQuickLookForgetsNothing() {
        val first = look(LanDevice(ip, made, ports = ports(22, 88, 445, 5900, 7000)))
        val book = DeviceBook.parse(DeviceBook().record(listOf(first), 1000, setOf(22, 88, 445, 5900, 7000)).toJson())
        val quick = look(LanDevice(ip, made, ttl = 64, remembered = book.find(ip, made)?.details))
        assertEquals(DeviceKind.COMPUTER to "Mac", quick.kind to quick.typeLabel)
        assertTrue(quick.clues.isNotEmpty())
        // The ports are closed now, but nothing speaks for anything else.
        val closed = quick.scanned(setOf(22, 88, 445, 5900, 7000))
        assertEquals(DeviceKind.COMPUTER to "Mac", closed.kind to closed.typeLabel)
        val again = DeviceBook.parse(book.record(listOf(closed), 2000, setOf(22, 88, 445, 5900, 7000)).toJson()).find(ip, made)!!
        assertEquals(DeviceKind.COMPUTER to 0, again.details.kind to again.details.services.size)
        // Something convincing changes the verdict.
        assertEquals(DeviceKind.PRINTER, look(quick.copy(remembered = again.details, ports = ports(9100))).kind)
        // A guess stays marked as one.
        val guess = DeviceBook.parse(DeviceBook().record(listOf(look(LanDevice(ip, made, ports = ports(7000)))), 1).toJson()).devices.single().toDevice()
        assertEquals("Probably Mac", guess.typeLabel)
    }

    @Test
    fun oldBooksStillLoad() {
        fun entry(kind: String, services: String, model: String = "LaserJet M126") = """{"ip":"$ip","mac":"$made","ipv6":[],"gateway":false,"first":1,"last":2,"name":"","aliases":[],"maker":"HP","model":"$model","kind":"$kind","os":"","services":[$services]}"""
        val ssh = """{"port":22,"udp":false,"name":"ssh","title":"","software":""}"""
        val screen = """{"port":5900,"udp":false,"name":"vnc","title":"","software":"Protocol 3.889"}"""
        val mac = DeviceBook.parse("[${entry("PRINTER", "$ssh,$screen")}]").devices.single().toDevice()
        assertEquals("A mistake of an older version is put right", listOf("Mac", "Apple", ""), listOf(mac.typeLabel, mac.manufacturer, mac.model))
        val printer = DeviceBook.parse("[${entry("PRINTER", """{"port":9100,"udp":false,"name":"jetdirect","title":"","software":""}""")}]").devices.single().toDevice()
        assertEquals(listOf(DeviceKind.PRINTER, "HP"), listOf(printer.kind, printer.manufacturer))
        assertEquals(DeviceKind.CAMERA, look(LanDevice(ip, made, remembered = DeviceBook.parse("[${entry("CAMERA", "", "")}]").devices.single().details)).kind)
    }

    @Test
    fun whatAPersonSaysWins() {
        val mac = look(LanDevice(ip, made, ports = ports(22, 5900, 7000)))
        var book = DeviceBook().record(listOf(mac), 1000).corrected(ip, made, Correction(" Asha's desk ", DeviceKind.SERVER))
        book = DeviceBook.parse(book.toJson())
        fun shown() = book.find(ip, made)!!.toDevice()
        assertEquals(listOf("Asha's desk", DeviceKind.SERVER, "Server"), shown().let { listOf(it.name, it.kind, it.typeLabel) })
        // A scan that began before the correction does not undo it.
        book = DeviceBook.parse(book.record(listOf(mac), 2000).toJson())
        assertEquals("Asha's desk" to DeviceKind.SERVER, shown().let { it.name to it.kind })
        book = book.record(listOf(shown()), 3000)
        assertEquals("What the app thinks is kept underneath", DeviceKind.COMPUTER, book.find(ip, made)?.details?.kind)
        book = DeviceBook.parse(book.corrected(ip, made, Correction()).toJson())
        assertEquals("Mac" to DeviceKind.COMPUTER, shown().let { it.name to it.kind })
        assertNull(book.devices.single().details.correction)
    }

    // ---- Routers ----

    private fun certificate(subject: String) = TlsInfo("TLSv1.2", "", "", listOf(CertificateInfo(subject, subject, emptyList(), 0, 0, "", "", "", "")), null)

    private val policy = HttpProbe.parse("HTTP/1.1 200 OK\r\nContent-Security-Policy: default-src 'self' *.NokiaWifi.com https://www.google.com; img-src data:\r\n\r\n<title></title>".toByteArray(), null)
    private val gateway = LanDevice("192.168.1.1", "2C:C1:F4:01:02:03", nokia, isGateway = true, dnsName = "Unit", ports = listOf(open(443, ServiceInfo("https", tls = certificate("CN=Airtel-CPE-0001,OU=Airtel-CPE,O=Bharti Airtel"), hosts = ServiceDetector.hostsIn(policy)), "192.168.1.1")))

    @Test
    fun aRouterIsNamedAfterItsProvider() {
        assertEquals(listOf("NokiaWifi.com", "www.google.com"), ServiceDetector.hostsIn(policy).map { it.removePrefix("*.") })
        val router = look(gateway)
        assertEquals(listOf("Airtel router", "Nokia", "Nokia"), listOf(router.name, router.subtitle, router.manufacturer))
        assertEquals("Its own word for itself is still there for the page of the device", listOf("Unit"), router.aliases)
        assertEquals(listOf("Airtel-CPE-0001"), RouterBrands.certificateNames(router))
        assertEquals("Nokia router", look(gateway.copy(ports = emptyList())).name)
        assertEquals("Nokia router", look(gateway.copy(ports = emptyList(), dnsName = "")).name)
        assertEquals("Router", look(LanDevice("192.168.1.1", isGateway = true, dnsName = "Unit")).name)

        // Later looks know it without asking again.
        val book = DeviceBook.parse(DeviceBook().record(listOf(router), 1000, setOf(443)).toJson())
        assertEquals("Airtel router" to "Nokia", book.devices.single().toDevice().let { it.name to it.subtitle })
    }

    @Test
    fun aNameFromTheOwnerBeatsTheProvider() {
        assertEquals("Attic", look(gateway.copy(dnsName = "Attic")).name)
        val archer = UpnpDevice("192.168.1.1", "", "", "Archer C7", "TP-Link", "Archer C7", deviceType = "InternetGatewayDevice")
        assertEquals("TP-Link Archer C7", look(LanDevice("192.168.1.1", isGateway = true, upnp = listOf(archer))).name)
        assertEquals("Airtel router" to "TP-Link Archer C7", look(LanDevice("192.168.1.1", isGateway = true, upnp = listOf(archer), ssid = "Airtel_1a2b")).let { it.name to it.subtitle })
        assertEquals("Router", look(LanDevice("192.168.1.1", isGateway = true, ssid = "Asha's home")).name)
        for (word in listOf("Unit", "router", "Gateway", "modem", "ONT", "ONU", "CPE", "Home", "dsldevice", "_gateway", "Airtel-CPE-0001", "Nokia Unit", "JioFiber", "Internet Gateway Device", "home.lan")) assertTrue(word, RouterBrands.isNoName(word))
        for (name in listOf("Attic", "Asha's router", "Archer C7", "OpenWrt")) assertFalse(name, RouterBrands.isNoName(name))
        assertEquals(listOf("Jio", "ACT", "Vi", null, null), listOf("Reliance Jio Infocomm", "ACT Fibernet", "Vodafone Idea", "Redirecting act", "Orange Pi").map(RouterBrands::providerIn))
    }

    @Test
    fun oneBoxOrTwo() {
        val mac = "2C:C1:F4:01:02:03"
        fun kin(bssid: String, vendor: String?) = RouterSurroundings.kinship(mac, nokia, bssid, vendor)
        assertEquals(Kinship.NEIGHBOURS, kin("2C:C1:F4:01:02:05", nokia))
        assertEquals("A second network has a mark in the first byte", Kinship.NEIGHBOURS, kin("2E:C1:F4:01:02:05", null))
        assertEquals(Kinship.SAME_BLOCK, kin("2E:C1:F4:A1:B2:C3", null))
        assertEquals(Kinship.SAME_MAKER, kin("50:E0:EF:01:02:03", "Nokia"))
        assertEquals(Kinship.STRANGERS, kin("B8:EC:A3:01:02:03", "Zyxel Communications"))
        assertEquals(Kinship.UNKNOWN, kin("BA:EC:A3:01:02:03", null))
        assertEquals(Kinship.UNKNOWN, RouterSurroundings.kinship(null, null, "B8:EC:A3:01:02:03", "Zyxel Communications"))
        assertEquals("B8:EC:A3:01:02:03", RouterSurroundings.registered("BA:EC:A3:01:02:03"))
    }

    @Test
    fun theBoxOfTheWifiIsShownAtTheRouter() {
        val router = look(gateway)
        val zyxel = WifiPoint("Airtel_1a2b", "B8:EC:A3:01:02:05", "Zyxel Communications", maker = "Zyxel", model = "AAP4221ZY")
        val apart = RouterSurroundings.arrange(listOf(router), zyxel).single()
        assertEquals("Airtel router" to "Nokia", apart.name to apart.subtitle)
        val box = apart.attachments.single()
        assertEquals(listOf(Attachment.What.WIFI, "Zyxel AAP4221ZY", "", CablePower.LIKELY), listOf(box.what, box.name, box.ip, box.power))
        assertEquals("Probably powered over the network cable (PoE)", box.power.label)
        assertEquals("Kept for later looks", listOf(box), DeviceBook.parse(DeviceBook().record(listOf(apart), 1).toJson()).devices.single().toDevice().attachments)

        // The same with an address of its own.
        val found = RouterSurroundings.arrange(listOf(router, look(LanDevice("192.168.1.2", "B8:EC:A3:01:02:03", "Zyxel Communications"))), zyxel)
        assertEquals(DeviceKind.ACCESS_POINT, found[1].kind)
        assertEquals("192.168.1.2", found[0].attachments.single().ip)

        val one = RouterSurroundings.arrange(listOf(router), WifiPoint("Asha's home", "2E:C1:F4:01:02:05", "", maker = "Nokia", model = "G-2425G-A")).single()
        assertTrue("One box has nothing to show", one.attachments.isEmpty())
        assertEquals("G-2425G-A" to "Nokia G-2425G-A", one.model to one.subtitle)
        val other = RouterSurroundings.arrange(listOf(look(LanDevice("192.168.1.1", "2C:C1:F4:01:02:03", nokia, isGateway = true))), zyxel.copy(ssid = "Asha's home")).single()
        assertEquals("Without the provider, nothing is said about power", CablePower.NONE, other.attachments.single().power)
        assertTrue(RouterSurroundings.arrange(listOf(router), null).single().attachments.isEmpty())
        val chip = RouterSurroundings.arrange(listOf(router), WifiPoint("Asha's home", "2E:C1:F4:01:02:05", "", "RalinkAPS", "Ralink Technology, Corp.", "RT2860")).single()
        assertEquals("The maker of the chip did not make the router", "Airtel router" to "Nokia", chip.name to chip.router.maker)
    }

    @Test
    fun accessPointsAndSwitchesAtTheRouter() {
        val point = look(LanDevice("192.168.1.5", "24:5A:4C:01:02:03", "Ubiquiti", ubiquiti = Ubiquiti.Reply("192.168.1.5", "24:5A:4C:01:02:03", "Hall", "U7PG2")))
        val switch = look(LanDevice("192.168.1.6", mdnsName = "Rack", powered = listOf(Snmp.PoweredPort(3, "Hall"))))
        val router = RouterSurroundings.arrange(listOf(look(gateway), point, switch), null).first()
        assertEquals(listOf("Hall" to CablePower.LIKELY, "Port 3 of Rack" to CablePower.CERTAIN), router.attachments.map { it.name to it.power })
        // A quick look asks neither of them, and one of them may be asleep.
        val second = look(LanDevice("192.168.1.7", "24:5A:4C:01:02:33", "Ubiquiti", ubiquiti = Ubiquiti.Reply("192.168.1.7", "24:5A:4C:01:02:33", "Attic", "U6-Lite")))
        val known = router.copy(remembered = router.remember())
        assertEquals(setOf("Hall", "Attic", "Port 3 of Rack"), RouterSurroundings.arrange(listOf(known, second), null).first().attachments.map { it.name }.toSet())
        assertEquals(2, RouterSurroundings.arrange(listOf(known, point), null).first().attachments.size)
        val book = DeviceBook.parse(DeviceBook().record(listOf(router), 1).toJson())
        assertEquals(2, RouterSurroundings.arrange(listOf(book.devices.single().toDevice()), null).single().attachments.size)
        assertEquals(0, RouterSurroundings.arrange(listOf(book.devices.single().toDevice().scanned(emptySet())), null).single().attachments.size)
    }

    // ---- What devices send ----

    /** Writes a property list of texts and tables, as Apple does. */
    private fun plist(vararg entries: Pair<String, String>): ByteArray {
        val texts = entries.map { it.first } + entries.map { it.second }
        val out = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun put(text: String) {
            offsets += out.size()
            val isPlain = text.all { it.code < 128 }
            val marker = if (isPlain) 0x50 else 0x60
            if (text.length < 15) out.write(marker or text.length) else out.write(byteArrayOf((marker or 15).toByte(), 0x10, text.length.toByte()))
            out.write(text.toByteArray(if (isPlain) Charsets.US_ASCII else Charsets.UTF_16BE))
        }
        out.write("bplist00".toByteArray())
        offsets += out.size()
        out.write(0xD0 or entries.size)
        texts.indices.forEach { out.write(it + 1) }
        texts.forEach(::put)
        val table = out.size()
        offsets.forEach { out.write(it) }
        out.write(byteArrayOf(0, 0, 0, 0, 0, 0, 1, 1))
        out.write(ByteBuffer.allocate(24).putLong(offsets.size.toLong()).putLong(0).putLong(table.toLong()).array())
        return out.toByteArray()
    }

    private val info = plist("name" to "Asha’s Mac", "model" to "Mac16,12", "deviceID" to "8e:2b:4d:01:02:03", "sourceVersion" to "935.7.1")

    @Test
    fun propertyListsAreRead() {
        assertEquals(mapOf("name" to "Asha’s Mac", "model" to "Mac16,12", "deviceID" to "8e:2b:4d:01:02:03", "sourceVersion" to "935.7.1"), BinaryPlist.parse(info))
        assertEquals(AirPlay.Info("Asha’s Mac", "Mac16,12", made, "935.7.1"), AirPlay.parse(info))
        fun single(vararg value: Int) = "bplist00".toByteArray() + value.map { it.toByte() }.toByteArray() + byteArrayOf(8) + byteArrayOf(0, 0, 0, 0, 0, 0, 1, 1) + ByteBuffer.allocate(24).putLong(1).putLong(0).putLong(8L + value.size).array()
        assertEquals(true, BinaryPlist.parse(single(0x09)))
        assertEquals(300L, BinaryPlist.parse(single(0x11, 0x01, 0x2C)))
        assertEquals(1.5, BinaryPlist.parse(single(0x22, 0x3F, 0xC0, 0, 0)))
        assertArrayEquals(byteArrayOf(1, 2), BinaryPlist.parse(single(0x42, 1, 2)) as ByteArray)
        assertNull("A list that contains itself", BinaryPlist.parse(single(0xA1, 0)))
        assertNull("Longer than the file", BinaryPlist.parse(single(0x5F, 0x13, 0x7F, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF)))
        assertNull("Many times itself", BinaryPlist.parse(single(0xAF, 0x10, 4, 0, 0, 0, 0)))
    }

    @Test
    fun brokenPropertyListsDoNoHarm() {
        for (size in info.indices) BinaryPlist.parse(info.copyOf(size))
        for (at in info.indices) for (value in listOf(0, 0x0F, 0x7F, 0xAF, 0xDF, 0xFF)) BinaryPlist.parse(info.copyOf().also { it[at] = value.toByte() })
        for (junk in listOf(ByteArray(0), ByteArray(40), "bplist00".toByteArray(), "<?xml version=\"1.0\"?><plist></plist>".toByteArray(), ByteArray(200) { -1 })) assertNull(BinaryPlist.parse(junk))
        assertNull(AirPlay.parse("nonsense".toByteArray()))
    }

    @Test
    fun aReceiverIsAskedForItsName() {
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            // Like those that only speak RTSP.
            val answers = thread(isDaemon = true) {
                runCatching {
                    while (true) server.accept().use { client ->
                        val request = client.getInputStream().bufferedReader(Charsets.ISO_8859_1).let { reader -> generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList() }
                        val reply = if (request.first() == "GET /info RTSP/1.0") "RTSP/1.0 200 OK\r\nServer: AirTunes/935.7.1\r\nContent-Length: ${info.size}\r\n\r\n".toByteArray() + info else "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n".toByteArray()
                        client.getOutputStream().write(reply)
                    }
                }
            }
            assertEquals("Mac16,12", AirPlay.info("127.0.0.1", server.localPort)?.model)
            server.close()
            answers.join(1000)
        }
    }

    private fun field(type: Int, value: ByteArray) = byteArrayOf(type.toByte(), 0, value.size.toByte()) + value
    private fun packet(version: Int, command: Int, fields: ByteArray) = byteArrayOf(version.toByte(), command.toByte(), (fields.size shr 8).toByte(), fields.size.toByte()) + fields

    @Test
    fun ubiquitiReplies() {
        val address = byteArrayOf(0x24, 0x5A, 0x4C, 1, 2, 3)
        val fields = field(2, address + byteArrayOf(192.toByte(), 168.toByte(), 1, 5)) + field(0x0B, "Hall".toByteArray()) + field(0x15, "U7PG2".toByteArray()) + field(0x16, "6.6.55".toByteArray()) + field(0x0D, "Home".toByteArray())
        val point = Ubiquiti.parse("192.168.1.5", packet(2, 6, fields))
        assertEquals(Ubiquiti.Reply("192.168.1.5", "24:5A:4C:01:02:03", "Hall", "U7PG2", "6.6.55", "Home"), point)
        assertTrue(point!!.isAccessPoint && point.needsPoe)
        assertEquals("NanoStation M5", Ubiquiti.parse("192.168.1.5", packet(1, 0, field(1, address) + field(0x14, "NanoStation M5".toByteArray())))?.model)
        fun reply(model: String) = Ubiquiti.Reply("192.168.1.5", model = model)
        assertFalse("One for the wall socket", reply("UAP-BeaconHD").needsPoe)
        assertTrue(reply("USW-Lite-8-PoE").isSwitch)
        assertFalse(reply("UDM-Pro").isAccessPoint || reply("USG-3P").isSwitch)
        for (wrong in listOf(byteArrayOf(1, 0, 0, 0), packet(2, 6, fields).dropLast(1).toByteArray(), packet(3, 0, fields), "nonsense".toByteArray(), packet(1, 0, byteArrayOf(1, 0, 60, 1)))) assertNull(Ubiquiti.parse("192.168.1.5", wrong))
    }

    /** A switch that knows the values in [table] and answers what comes after a number. */
    private fun switch(table: List<Pair<List<Int>, ByteArray>>, block: (Int) -> Unit) = DatagramSocket(0, InetAddress.getByName("127.0.0.1")).use { socket ->
        val sorted = table.sortedWith { one, other -> compare(one.first, other.first) }
        val server = thread(isDaemon = true) {
            runCatching {
                while (true) {
                    val request = DatagramPacket(ByteArray(1500), 1500)
                    socket.receive(request)
                    val asked = numbers(request.data, request.length)
                    val (number, value) = sorted.firstOrNull { compare(it.first, asked) > 0 } ?: (listOf(1, 3, 9) to Snmp.tlv(2, byteArrayOf(0)))
                    val list = Snmp.tlv(0x30, Snmp.tlv(0x30, Snmp.tlv(6, bytes(number)) + value))
                    val zero = Snmp.tlv(2, byteArrayOf(0))
                    val reply = Snmp.tlv(0x30, zero + Snmp.tlv(4, "public".toByteArray()) + Snmp.tlv(0xA2, zero + zero + zero + list))
                    socket.send(DatagramPacket(reply, reply.size, request.socketAddress))
                }
            }
        }
        block(socket.localPort)
        socket.close()
        server.join(1000)
    }

    private fun compare(one: List<Int>, other: List<Int>): Int = one.zip(other).map { it.first.compareTo(it.second) }.firstOrNull { it != 0 } ?: one.size.compareTo(other.size)
    private fun bytes(number: List<Int>): ByteArray = byteArrayOf((number[0] * 40 + number[1]).toByte()) + number.drop(2).flatMap { part -> if (part < 128) listOf(part) else listOf(part shr 7 or 0x80, part and 0x7F) }.map { it.toByte() }

    /** The number in a question: the last field but one, followed by an empty value. */
    private fun numbers(data: ByteArray, size: Int): List<Int> {
        val start = (0 until size).first { at -> data[at].toInt() == 6 && at + 2 + data[at + 1] == size - 2 }
        val result = mutableListOf(data[start + 2] / 40, data[start + 2] % 40)
        var value = 0
        for (at in start + 3 until size - 2) {
            value = value shl 7 or (data[at].toInt() and 0x7F)
            if (data[at] >= 0) {
                result += value
                value = 0
            }
        }
        return result
    }

    private fun number(text: String) = text.split('.').map { it.toInt() }

    @Test
    fun switchesTellWhichPortsDeliverPower() {
        fun status(port: Int, value: Int) = number("1.3.6.1.2.1.105.1.1.1.6.1.$port") to Snmp.tlv(2, byteArrayOf(value.toByte()))
        val table = listOf(status(1, 2), status(2, 3), status(3, 3), number("1.3.6.1.2.1.105.1.1.1.7.1.1") to Snmp.tlv(2, byteArrayOf(3)), number("1.0.8802.1.1.2.1.4.1.1.9.300.2.1") to Snmp.tlv(4, "Hall".toByteArray()), number("1.0.8802.1.1.2.1.4.1.1.10.300.3.1") to Snmp.tlv(4, "A camera".toByteArray()))
        switch(table) { port -> assertEquals(listOf(Snmp.PoweredPort(2, "Hall"), Snmp.PoweredPort(3, "A camera")), Snmp.poweredPorts("127.0.0.1", port = port)) }
        switch(emptyList()) { port -> assertTrue(Snmp.poweredPorts("127.0.0.1", port = port).isEmpty()) }
    }

    @Test
    fun theBookIsPlainJson() {
        val saved = JSONArray(DeviceBook().record(listOf(look(LanDevice(ip, made, ports = ports(22, 5900, 7000)))), 1).toJson()).getJSONObject(0)
        assertEquals("Mac", saved.getString("type"))
        assertFalse(saved.has("correction"))
    }

    @Test
    fun `a model that names the kind is not repeated`() {
        fun line(model: String) = LanDevice("192.168.1.9", apiName = "Office", apiModel = model, kind = DeviceKind.COMPUTER, type = "MacBook Air").subtitle
        assertEquals("MacBook Air", line("MacBook Air"))
        assertEquals("MacBook Air M3", line("MacBook Air M3"))
        assertEquals("MacBook Air · A2337", line("A2337"))
    }
}
