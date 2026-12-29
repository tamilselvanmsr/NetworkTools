package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.control.Advert
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.Beacon
import io.github.tamilselvanmsr.networktools.core.control.Beacons
import io.github.tamilselvanmsr.networktools.core.control.Buzz
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.KnownHere
import io.github.tamilselvanmsr.networktools.core.control.Pace
import io.github.tamilselvanmsr.networktools.core.control.SeenBook
import io.github.tamilselvanmsr.networktools.core.control.Sighting
import io.github.tamilselvanmsr.networktools.core.control.SightingLog
import io.github.tamilselvanmsr.networktools.core.control.Way
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyTest {
    private fun beacon(address: String, name: String = "", signal: Int? = -60, kind: GadgetKind = GadgetKind.OTHER, isClassic: Boolean = false, isPaired: Boolean = false, isConnected: Boolean = false, maker: String = "") =
        Beacon(address, name, maker, kind, signal, canConnect = !isClassic, obeys = false, isPaired = isPaired, isConnected = isConnected, isClassic = isClassic)

    @Test
    fun `knows headsets by their name, their maker and their class`() {
        for (name in listOf("Jabra Evolve2 55", "Evolve2 65", "LE-Jabra Evolve2 55", "WH-1000XM5", "Galaxy Buds2 Pro", "AirPods Pro", "boAt Rockerz 450", "Plantronics Voyager Focus 2", "OnePlus Buds 3", "realme Buds Air 5")) assertEquals(name, GadgetKind.HEADSET, Beacons.kindOf(name))
        for (name in listOf("JBL Flip 6", "SRS-XB13", "Echo Dot")) assertEquals(name, GadgetKind.SPEAKER, Beacons.kindOf(name))
        assertEquals(GadgetKind.WATCH, Beacons.kindOf("Galaxy Watch6"))
        assertEquals(GadgetKind.PHONE, Beacons.kindOf("realme GT 6T"))
        assertEquals(GadgetKind.KEYBOARD, Beacons.kindOf("MX Keys Mini"))
        assertEquals("Jabra", Beacons.makerOf("Jabra Evolve2 55"))
        // Without a name, only the number of the maker tells.
        val silent = Beacons.read("70:BF:92:00:00:01", "", Advert.parse(byteArrayOf(5, 0xFF.toByte(), 0x67, 0, 1, 2)), -50, canConnect = true, seen = 1)
        assertEquals("Jabra" to GadgetKind.HEADSET, silent.maker to silent.kind)
    }

    @Test
    fun `a headset with two addresses is one device`() {
        val classic = beacon("70:BF:92:00:00:01", "Jabra Evolve2 55", null, GadgetKind.HEADSET, isClassic = true, isPaired = true, isConnected = true, maker = "Jabra")
        val modern = beacon("70:BF:92:00:00:02", "LE-Jabra Evolve2 55", -48, maker = "Jabra")
        val whole = Beacons.merge(listOf(modern, classic, beacon("11:22:33:44:55:66", "Mi Band 8"))).also { assertEquals(2, it.size) }.first { it.isClassic }
        assertEquals("70:BF:92:00:00:01", whole.address)
        assertEquals("70:BF:92:00:00:02", whole.twin)
        assertEquals(-48, whole.signal)
        assertEquals("sound:70:BF:92:00:00:01", whole.toSound().key)
        assertEquals("The values are read where the new kind of Bluetooth is spoken", "70:BF:92:00:00:02", whole.toGadget().address)
        // While it is connected it may announce itself without a name.
        assertEquals(1, Beacons.merge(listOf(classic, modern.copy(name = ""))).size)
        assertEquals("Another one of the same maker", 2, Beacons.merge(listOf(classic.copy(isConnected = false), modern.copy(name = ""))).size)
        assertEquals("Two with the same name that are both old", 2, Beacons.merge(listOf(classic, classic.copy(address = "70:BF:92:00:00:09"))).size)
        val paired = Beacons.merge(listOf(modern.copy(isPaired = true, isConnected = true, links = setOf("Data"), battery = 80), classic.copy(isConnected = false))).single()
        assertTrue("Connected over the new kind only", paired.isConnected && paired.battery == 80 && paired.address == classic.address)
    }

    @Test
    fun `a phone that is connected twice is one device`() {
        val calls = beacon("5C:11:22:33:44:01", "Anna's phone", null, GadgetKind.PHONE, isClassic = true, isPaired = true, isConnected = true)
        val data = beacon("5C:11:22:33:44:02", "Anna's phone", -50, isConnected = true).copy(links = setOf("Data"))
        for (all in listOf(listOf(calls, data), listOf(data, calls), listOf(calls, data.copy(isPaired = true)), listOf(calls, data.copy(isClassic = true)), listOf(data.copy(address = "5C:11:22:33:44:03", kind = GadgetKind.PHONE), calls, data))) {
            val whole = Beacons.merge(all).single()
            assertEquals(calls.address, whole.address)
            assertEquals(setOf("Data"), whole.links)
            assertTrue(whole.isConnected && whole.isPaired)
        }
        assertEquals("Two new ones without the old kind", 1, Beacons.merge(listOf(data.copy(kind = GadgetKind.PHONE), data.copy(address = "5C:11:22:33:44:04"))).size)
        val bud = beacon("5C:11:22:33:44:05", "Galaxy Buds3", kind = GadgetKind.HEADSET, isPaired = true, isConnected = true).copy(links = setOf("LE Audio"))
        assertEquals("Left and right", 1, Beacons.merge(listOf(bud, bud.copy(address = "5C:11:22:33:44:06"))).size)
        val pad = beacon("5C:11:22:33:44:07", "Xbox Wireless Controller", kind = GadgetKind.INPUT, isPaired = true, isConnected = true)
        assertEquals("Two players", 2, Beacons.merge(listOf(pad, pad.copy(address = "5C:11:22:33:44:08"))).size)
        assertEquals("Not here now, so nobody knows", 2, Beacons.merge(listOf(calls, calls.copy(address = "5C:11:22:33:44:09", isConnected = false))).size)
        // The app holds the keyboard that this phone is for the other one, while Android lists the other one itself.
        val whole = Beacons.merge(listOf(calls, data)).single()
        fun held(way: Way, address: String, name: String) = Appliance.of(listOf(Gadget("$way:$address", way, GadgetKind.PHONE, address, name = name))).single()
        assertTrue(Beacons.isSame(whole, held(Way.KEYBOARD, calls.address.lowercase(), "")))
        assertTrue(Beacons.isSame(whole, held(Way.BLUETOOTH, data.address, "Something")))
        assertTrue(Beacons.isSame(whole, held(Way.CAST, "192.168.1.7", "anna's phone")))
        assertFalse(Beacons.isSame(whole, held(Way.CAST, "192.168.1.8", "TV")))
    }

    @Test
    fun `tells which addresses do not last`() {
        assertTrue(Beacons.changesAddress("5C:11:22:33:44:55", isClassic = false))
        assertFalse("A fixed one", Beacons.changesAddress("D4:11:22:33:44:55", isClassic = false))
        assertFalse(Beacons.changesAddress("5C:11:22:33:44:55", isClassic = true))
        assertEquals("right here", Beacons.distance(-40))
    }

    @Test
    fun `remembers who has been around`() {
        val (first, all) = SeenBook().record(listOf(beacon("A1", "Mi Band 8", kind = GadgetKind.WATCH), beacon("A2"), beacon("A3", "Speaker", signal = null)), 1000)
        assertEquals("Without a name or not here, nobody gets in", listOf("Mi Band 8"), all.map { it.name })
        val (second, fresh) = SeenBook.parse(first.toJson()).record(listOf(beacon("A1", "Mi Band 8"), beacon("B1", "JBL Flip 6", kind = GadgetKind.SPEAKER)), 2000)
        assertEquals(listOf("JBL Flip 6"), fresh.map { it.name })
        assertEquals(1000L to 2000L, second.find("A1")!!.let { it.first to it.last })
        assertEquals("What it is stays known", GadgetKind.WATCH, second.find("A1")!!.kind)
        // The same band under another address is nobody new, unless the first one is here as well.
        val (third, renamed) = second.record(listOf(beacon("A9", "Mi Band 8")), 3000)
        assertEquals(emptyList<Beacon>(), renamed)
        assertEquals(1000L, third.find("A9")!!.first)
        assertNull(third.find("A1"))
        assertEquals(listOf("A7"), third.record(listOf(beacon("A9", "Mi Band 8"), beacon("A7", "Mi Band 8")), 4000).second.map { it.address })
        assertEquals("Absent ones stay in the book", listOf("A9", "B1"), third.devices.map { it.address })
        assertFalse(third.find("B1")!!.toBeacon().isHere)
        assertEquals(1, third.without("B1").devices.size)
        assertEquals(0, SeenBook.parse("{").devices.size)
    }

    @Test
    fun `tells newcomers on a network from the others`() {
        var known = KnownHere()
        assertFalse(known.isKnown("Home"))
        known = known.plus("Home", listOf("192.168.1.1", "AA:01", "192.168.1.5"))
        assertTrue(known.isKnown("Home"))
        // The router, somebody who moved, and somebody new.
        assertEquals(setOf("192.168.1.8"), known.newAmong("Home", mapOf("192.168.1.1" to null, "192.168.1.5" to "AA:05", "192.168.1.7" to "AA:01", "192.168.1.8" to "AA:08")))
        assertEquals("Another network has other people", setOf("192.168.1.1"), known.newAmong("Office", mapOf("192.168.1.1" to null)))
        val again = KnownHere.parse(known.toJson())
        assertEquals(emptySet<String>(), again.newAmong("Home", mapOf("192.168.1.5" to null)))
        assertTrue("Nothing new, nothing to save", again.plus("Home", listOf("AA:01")) === again)
        var many = known
        repeat(40) { many = many.plus("Café $it", listOf("10.0.0.$it")) }
        assertFalse(many.isKnown("Home"))
        assertTrue(many.isKnown("Café 39") && many.isKnown("Café 30"))
    }

    @Test
    fun `keeps the latest newcomers`() {
        fun sighting(key: String, time: Long) = Sighting(key, "TV $key", GadgetKind.TV, listOf("Sony", "192.168.1.5", "Living room"), "192.168.1.5", "Home", time, isBluetooth = false)
        var log = SightingLog() + listOf(sighting("a", 1)) + listOf(sighting("b", 2), sighting("a", 3))
        assertEquals(listOf("a" to 3L, "b" to 2L), log.all.map { it.key to it.time })
        assertEquals("Sony · 192.168.1.5", log.all.first().summary)
        assertEquals(log.all, SightingLog.parse(log.toJson()).all)
        assertEquals(listOf("b"), (log - "a").all.map { it.key })
        repeat(50) { log += listOf(sighting("$it", 10L + it)) }
        assertEquals(30, log.all.size)
        assertEquals(0, SightingLog.parse("").all.size)
    }

    @Test
    fun `vibrates longer for more`() {
        for (buzz in Buzz.entries) {
            assertEquals("$buzz", buzz.steps.size, buzz.strengths.size)
            assertTrue("$buzz", buzz.strengths.all { it in 0..255 } && buzz.length < 500)
        }
        assertEquals("Each is longer than the one before", listOf(Buzz.NOTCH, Buzz.KEY, Buzz.STRONG, Buzz.DISCONNECTED, Buzz.CONNECTED), (Buzz.entries - Buzz.FAILED).sortedBy { it.length })
        assertEquals(listOf(Buzz.CONNECTED, Buzz.DISCONNECTED, Buzz.FAILED), Buzz.entries.filter { it.isEvent })
        // From one end of a slider to the other.
        val felt = (0..<100).mapNotNull { Buzz.between(it / 100f, (it + 1) / 100f) }
        assertEquals(1, felt.count { it == Buzz.STRONG })
        assertTrue("${felt.size}", felt.size in 18..21)
        assertNull(Buzz.between(0.5f, 0.5f))
        assertEquals(Buzz.STRONG, Buzz.between(0.3f, 0f))
    }

    @Test
    fun `looks around less often in the pocket`() {
        assertEquals(listOf(30_000L, 10_000L, 30_000L, 60_000L, 300_000L, 600_000L), Pace.entries.map { it.pause(isScreenOn = true) })
        assertEquals(listOf(300_000L, 300_000L, 300_000L, 300_000L, 300_000L, 600_000L), Pace.entries.map { it.pause(isScreenOn = false) })
    }

    @Test
    fun `looks around less often while nothing changes`() {
        assertEquals(listOf(30_000L, 60_000L, 120_000L, 300_000L, 300_000L), listOf(0, 4, 8, 14, 500).map { Pace.AUTO.pause(isScreenOn = true, calm = it) })
        assertEquals("In the pocket too", 600_000L, Pace.AUTO.pause(isScreenOn = false, calm = 8))
        assertEquals("What somebody has chosen stays", 10_000L, Pace.TEN_SECONDS.pause(isScreenOn = true, calm = 500))
        assertEquals("The battery saver goes first", setOf(600_000L), Pace.entries.map { it.pause(isScreenOn = true, isSaving = true) }.toSet())
    }
}
