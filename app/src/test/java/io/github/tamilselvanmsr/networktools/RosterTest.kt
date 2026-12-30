package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.control.AcMode
import io.github.tamilselvanmsr.networktools.core.control.AcState
import io.github.tamilselvanmsr.networktools.core.control.Advert
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.Beacon
import io.github.tamilselvanmsr.networktools.core.control.Beacons
import io.github.tamilselvanmsr.networktools.core.control.Choice
import io.github.tamilselvanmsr.networktools.core.control.Dial
import io.github.tamilselvanmsr.networktools.core.control.Doing
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Host
import io.github.tamilselvanmsr.networktools.core.control.InputPart
import io.github.tamilselvanmsr.networktools.core.control.Inputs
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.LastState
import io.github.tamilselvanmsr.networktools.core.control.Line
import io.github.tamilselvanmsr.networktools.core.control.NameLibrary
import io.github.tamilselvanmsr.networktools.core.control.Names
import io.github.tamilselvanmsr.networktools.core.control.Quick
import io.github.tamilselvanmsr.networktools.core.control.Roster
import io.github.tamilselvanmsr.networktools.core.control.SeenDevice
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.Ties
import io.github.tamilselvanmsr.networktools.core.control.Tiles
import io.github.tamilselvanmsr.networktools.core.control.Touch
import io.github.tamilselvanmsr.networktools.core.control.UsbNames
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.brief
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who is connected, who could be, what they are, and what the widgets make of it. */
class RosterTest {
    private fun beacon(address: String, name: String = "", kind: GadgetKind = GadgetKind.OTHER, signal: Int? = null, isPaired: Boolean = false, isConnected: Boolean = false, battery: Int? = null, guess: String = "") =
        Beacon(address, name, "", kind, signal, canConnect = true, obeys = false, isPaired = isPaired, isConnected = isConnected, battery = battery, guess = guess)

    @After
    fun forgetNames() {
        Names.library = NameLibrary()
        Names.usb = { _, _ -> "" to "" }
        Names.forget()
    }

    @Test
    fun `tells a mouse from a keyboard`() {
        // The class that Android reads from the device.
        assertEquals(GadgetKind.MOUSE, Beacons.kindOf(0x002580))
        assertEquals(GadgetKind.KEYBOARD, Beacons.kindOf(0x002540))
        assertEquals("Both in one", GadgetKind.INPUT, Beacons.kindOf(0x0025C0))
        assertEquals(GadgetKind.TRACKPAD, Beacons.kindOf(0x002594))
        assertEquals(GadgetKind.GAMEPAD, Beacons.kindOf(0x002508))
        assertEquals(GadgetKind.CAR, Beacons.kindOf(0x240420))
        assertEquals(GadgetKind.PRINTER, Beacons.kindOf(0x040680))
        // What newer devices say that they look like.
        assertEquals(GadgetKind.MOUSE, Beacons.kindOfLook(0x03C2))
        assertEquals(GadgetKind.KEYBOARD, Beacons.kindOfLook(0x03C1))
        assertEquals(GadgetKind.TRACKPAD, Beacons.kindOfLook(0x03C9))
        assertEquals("A sensor is no light", GadgetKind.SENSOR, Beacons.kindOfLook(0x0540))
        for ((name, kind) in listOf("Magic Mouse" to GadgetKind.MOUSE, "MX Master 3S" to GadgetKind.MOUSE, "Magic Trackpad" to GadgetKind.TRACKPAD, "Magic Keyboard" to GadgetKind.KEYBOARD, "Keychron K2" to GadgetKind.KEYBOARD, "DualSense Wireless Controller" to GadgetKind.GAMEPAD, "Xbox Wireless Controller" to GadgetKind.GAMEPAD, "AirTag" to GadgetKind.TRACKER, "HP LaserJet" to GadgetKind.PRINTER)) assertEquals(name, kind, Beacons.kindOf(name))
    }

    @Test
    fun `the name and the buttons help where the class is vague`() {
        assertEquals(GadgetKind.MOUSE, Beacons.settle(GadgetKind.INPUT, "Magic Mouse"))
        assertEquals("Somebody has called it after themselves", GadgetKind.MOUSE, Beacons.settle(GadgetKind.INPUT, "Anna's", listOf(InputPart("Anna's", points = true))))
        assertEquals("The class is wrong, as with some trackpads", GadgetKind.TRACKPAD, Beacons.settle(GadgetKind.MOUSE, "Magic Trackpad"))
        assertEquals(GadgetKind.CAR, Beacons.settle(GadgetKind.HEADSET, "Hyundai i20"))
        assertEquals("A headset stays one, whatever its buttons are", GadgetKind.HEADSET, Beacons.settle(GadgetKind.HEADSET, "Evolve2 75", listOf(InputPart("Evolve2 75", types = true))))
        assertEquals(GadgetKind.PHONE, Beacons.settle(GadgetKind.PHONE, "Mouse"))
    }

    @Test
    fun `finds the parts of a device among everything that types and points`() {
        val all = listOf(InputPart("Wireless Controller", 0x054C, 0x0CE6, plays = true, battery = 70), InputPart("Wireless Controller Touchpad", 0x054C, 0x0CE6, touches = true), InputPart("Wireless Controller Motion Sensors", 0x054C, 0x0CE6), InputPart("gpio-keys", types = true), InputPart("Magic Mouse", 0x004C, 0x0269, points = true))
        val pad = Inputs.of(listOf("Wireless Controller"), all)
        assertEquals(2, pad.size)
        assertEquals(GadgetKind.GAMEPAD, Inputs.kindOf(pad))
        assertEquals(70, Inputs.battery(pad))
        assertEquals("DualSense", Inputs.modelOf(0x054C, 0x0CE6))
        assertEquals("The same number, under the number for Bluetooth", "Magic Mouse 2", Inputs.modelOf(0x004C, 0x0269))
        assertEquals("004C:0269", Inputs.number(all.last()))
        assertTrue("Without a name, nobody can say", Inputs.of(listOf("", " "), all).isEmpty())
        assertEquals(GadgetKind.OTHER, Inputs.kindOf(emptyList()))
    }

    @Test
    fun `sorts everybody into connected, available and away`() {
        val mouse = beacon("02:00:00:00:00:01", "Mouse", GadgetKind.MOUSE, isPaired = true, isConnected = true)
        val headset = beacon("02:00:00:00:00:02", "Headset", GadgetKind.HEADSET, isPaired = true)
        val own = beacon("02:00:00:00:00:03", "Speaker", GadgetKind.SPEAKER, signal = -80, isPaired = true)
        val near = beacon("02:00:00:00:00:04", "Printer", GadgetKind.PRINTER, signal = -50)
        val guessed = beacon("02:00:00:00:00:05", signal = -70, guess = "Windows laptop")
        val silent = beacon("02:00:00:00:00:06", signal = -40)
        val held = beacon("02:00:00:00:00:07", "Lamp", GadgetKind.LIGHT, signal = -40)
        val now = 10_000_000L
        val book = listOf(SeenDevice("02:00:00:00:00:04", "Printer", "", GadgetKind.PRINTER, false, -50, 9_000_000, now), SeenDevice("02:00:00:00:00:08", "Old watch", "", GadgetKind.WATCH, false, -70, 1_000_000, 2_000_000))
        val roster = Roster.of(listOf(silent, near, own, headset, mouse, guessed, held), book, now) { it === held }
        assertEquals(listOf(mouse), roster.connected)
        assertEquals("The phone's own first, then the nearest", listOf(own, near, guessed), roster.available)
        assertEquals(listOf(silent), roster.nameless)
        assertEquals(listOf(headset), roster.paired)
        assertEquals(listOf("Old watch"), roster.earlier.map { it.name })
        assertTrue("Whoever came within the last hour is new", book[0].first > roster.newSince)
        assertEquals("On the first look, nobody is", now + 60_000, Roster.of(emptyList(), listOf(book[0].copy(first = now)), now).newSince)
        assertEquals("", Roster.some(emptyList()))
        assertEquals("TV and Lamp", Roster.some(listOf("TV", "Lamp")))
        assertEquals("TV, Lamp and 3 more", Roster.some(listOf("TV", "Lamp", "Fan", "Plug", "Mouse")))
    }

    @Test
    fun `says in a few words how a device is`() {
        assertEquals("Cool · 23°", Doing(climate = AcState(on = true, mode = AcMode.COOL, temperature = 23)).brief())
        assertEquals("Off", Doing(on = false, volume = 12).brief())
        assertEquals("On · 40%", Doing(on = true, brightness = 40).brief())
        assertEquals("On · Volume 12", Doing(on = true, volume = 12).brief())
        assertEquals("A song", Doing(on = true, title = "A song").brief())
        assertEquals("", Doing().brief())
    }

    /** Writes down what it is told. */
    private class Told(skills: Skills, doing: Doing) : Line(gadget(Way.WIZ), NetBinder.Default) {
        val heard = mutableListOf<String>()

        init {
            can(skills)
            now { doing }
        }

        override fun open(host: Host) = Unit
        override fun press(key: Key, touch: Touch) { heard += key.name }
        override fun power(on: Boolean) { heard += "power $on" }
        override fun turn(dial: Dial, value: Int) { heard += "$dial $value" }
        override fun choose(choice: Choice) { heard += "choose ${choice.id}" }
        override fun cool(state: AcState) { heard += "${state.on} ${state.temperature}" }
    }

    private fun told(skills: Skills, doing: Doing, vararg all: Quick) = Told(skills, doing).also { line -> all.forEach { it.perform(line) } }.heard

    @Test
    fun `one touch does what the device understands`() {
        assertEquals(listOf("power false", "BRIGHTNESS 70", "BRIGHTNESS 30"), told(Skills(switches = true, brightness = true), Doing(on = true, brightness = 50), Quick.POWER, Quick.BRIGHTER, Quick.DIMMER))
        assertEquals("Never past the ends", listOf("BRIGHTNESS 100", "BRIGHTNESS 1"), told(Skills(brightness = true), Doing(brightness = 95), Quick.BRIGHTER) + told(Skills(brightness = true), Doing(brightness = 10), Quick.DIMMER))
        assertEquals(listOf("POWER", "VOLUME_UP"), told(Skills(keys = setOf(Key.POWER, Key.VOLUME_UP), volume = true), Doing(), Quick.POWER, Quick.LOUDER))
        assertEquals("Without buttons for it, the volume is set", listOf("VOLUME 25"), told(Skills(keys = setOf(Key.MUTE), volume = true), Doing(volume = 20), Quick.LOUDER))
        assertEquals("Two buttons for on and off", listOf("POWER_OFF", "POWER_ON"), told(Skills(keys = setOf(Key.POWER_ON, Key.POWER_OFF)), Doing(on = true), Quick.POWER) + told(Skills(keys = setOf(Key.POWER_ON, Key.POWER_OFF)), Doing(), Quick.POWER))
        assertEquals(listOf("PAUSE", "PLAY"), told(Skills(keys = setOf(Key.PLAY, Key.PAUSE)), Doing(playing = true), Quick.PLAY) + told(Skills(keys = setOf(Key.PLAY, Key.PAUSE)), Doing(playing = false), Quick.PLAY))
        assertEquals(listOf("true 24", "true 22"), told(Skills(climate = 16..30), Doing(climate = AcState(on = true, temperature = 23)), Quick.WARMER, Quick.COOLER))
        assertEquals(listOf("SPEED 3"), told(Skills(speeds = 5), Doing(speed = 2), Quick.FASTER))
        assertEquals("A fan with one button that goes round", listOf("SPEED"), told(Skills(keys = setOf(Key.POWER, Key.SPEED)), Doing(), Quick.FASTER))
    }

    private fun appliance(id: String, title: String, kind: GadgetKind, way: Way = Way.WIZ) = Appliance(id, listOf(Gadget(id, way, kind, "192.0.2.9", name = title)))

    @Test
    fun `a widget shows whoever is connected first, and then the last used`() {
        val now = 100_000_000L
        val (tv, lamp, fan) = listOf(appliance("tv", "TV", GadgetKind.TV, Way.ANDROID_TV), appliance("lamp", "Lamp", GadgetKind.LIGHT), appliance("fan", "Fan", GadgetKind.FAN))
        val roster = Roster.of(listOf(beacon("02:00:00:00:00:01", "Mouse", GadgetKind.MOUSE, isPaired = true, isConnected = true, battery = 65), beacon("02:00:00:00:00:02", "Headset", GadgetKind.HEADSET, isPaired = true, isConnected = true), beacon("02:00:00:00:00:03", "Keyboard", GadgetKind.KEYBOARD, isPaired = true)), emptyList(), now)
        val states = mapOf("lamp" to LastState("On · 40%", true, now - 60_000), "fan" to LastState("Does not answer", null, now - 10 * 60_000, isTrouble = true))
        val tiles = Tiles.of(listOf(tv to Doing(on = true, volume = 18)), roster, listOf(lamp, tv, fan), states, mapOf("fan" to 5L, "lamp" to 3L), now)
        assertEquals("what does not answer comes behind what does", listOf("TV", "Mouse", "Headset", "Lamp", "Fan", "Keyboard"), tiles.map { it.title })
        assertEquals("3 connected · 1 available", Tiles.headline(tiles))
        assertEquals("On · Volume 18", tiles[0].text)
        assertEquals("Battery 65 %", tiles[1].text)
        assertTrue("Android disconnects a mouse, so its button leads there", tiles[1].links && tiles[1].quick.isEmpty())
        assertEquals(listOf(Quick.PLAY, Quick.QUIETER, Quick.LOUDER), tiles[2].quick)
        assertEquals("sound:02:00:00:00:00:02", tiles[2].id)
        assertEquals("silence stays true until somebody has looked again", "Does not answer", tiles[4].text)
        assertTrue(tiles[3].isOn && tiles[3].isAvailable && !tiles[4].isAvailable)
        val twins = Tiles.of(emptyList(), roster, listOf(lamp, appliance("lamp2", "Lamp", GadgetKind.LIGHT), appliance("wifi", "headset", GadgetKind.SPEAKER)), emptyMap(), emptyMap(), now)
        assertEquals("Two lamps are two, but a headset that is connected anyway is one", listOf("Mouse", "Headset", "Lamp", "Lamp", "Keyboard"), twins.map { it.title })
        val copy = LastState.fromJson(states.getValue("lamp").toJson())
        assertEquals(states["lamp"], copy)
        assertNull(LastState.fromJson(states.getValue("fan").toJson()).isOn)
    }

    @Test
    fun `available is what could be used now and nothing else`() {
        val now = 100_000_000L
        fun seen(address: String, name: String, minutes: Int) = SeenDevice(address, name, "", GadgetKind.SPEAKER, false, -60, 0, now - minutes * 60_000L)
        val lamp = appliance("lamp", "Lamp", GadgetKind.LIGHT)
        val mine = listOf(lamp, appliance("tv", "TV", GadgetKind.TV, Way.ANDROID_TV), appliance("ir", "Old TV", GadgetKind.TV, Way.INFRARED), appliance("new", "Never asked", GadgetKind.PLUG))
        val roster = Roster.of(listOf(beacon("02:00:00:00:00:01", "Speaker", GadgetKind.SPEAKER, signal = -50), beacon("02:00:00:00:00:02", "Headset", GadgetKind.HEADSET, isPaired = true)), emptyList(), now)
        val found = listOf(appliance("lamp", "Lamp", GadgetKind.LIGHT), appliance("fan", "Fan", GadgetKind.FAN))
        val states = mapOf("lamp" to LastState("Off", false, now), "tv" to LastState("Does not answer", null, now, isTrouble = true))
        val tiles = Tiles.of(emptyList(), roster, mine, states, emptyMap(), now, found, listOf(seen("02:00:00:00:00:01", "Speaker", 1), seen("02:00:00:00:00:05", "Radio", 10), seen("02:00:00:00:00:06", "Long gone", 90)))
        assertEquals(listOf("Lamp", "Old TV", "Fan", "Speaker", "Radio", "TV", "Never asked", "Headset"), tiles.map { it.title })
        assertEquals("0 connected · 5 available", Tiles.headline(tiles))
        assertEquals(listOf("Off", "Available", "On your network", "In range", "In range", "Does not answer", "WiZ", "Paired, not connected"), tiles.map { it.text })
    }

    @Test
    fun `the buttons of every remote have the same size`() {
        val lamp = Tiles.even(Tiles.pad(Gadget("lamp", Way.WIZ, GadgetKind.LIGHT, "192.0.2.9"), 3))
        assertEquals(listOf(listOf(Quick.POWER, Quick.DIMMER, Quick.BRIGHTER), listOf(Quick.NIGHT_LIGHT, Quick.WARM_WHITE, Quick.DAYLIGHT)), lamp)
        assertEquals(listOf(listOf(null, Quick.POWER, null)), Tiles.even(Tiles.pad(Gadget("plug", Way.KASA, GadgetKind.PLUG, "192.0.2.9"), 3)))
        for (kind in GadgetKind.entries) for (way in listOf(Way.WIZ, Way.ANDROID_TV, Way.SOUND, Way.INFRARED)) for (lines in 1..4) {
            val gadget = Gadget("x", way, kind, "192.0.2.9")
            val even = Tiles.even(Tiles.pad(gadget, lines))
            assertTrue("$kind $way", even.map { it.size }.distinct().size <= 1)
            assertEquals("no button is lost", Tiles.pad(gadget, lines).flatten().filterNotNull(), even.flatten().filterNotNull())
        }
        val scenes = Skills(switches = true, brightness = true, warmth = 2700..5000, choices = listOf(Choice("14", "Night light", "Scenes")))
        assertEquals("the lamp knows a night light of its own", listOf("choose 14", "WARMTH 2700", "WARMTH 5000"), told(scenes, Doing(on = true), Quick.NIGHT_LIGHT, Quick.WARM_WHITE, Quick.DAYLIGHT))
        assertEquals(listOf("WARMTH 2700", "BRIGHTNESS 5"), told(Skills(brightness = true, warmth = 2700..6500), Doing(on = true), Quick.NIGHT_LIGHT))
    }

    @Test
    fun `a widget shows as much as it has room for`() {
        assertEquals(1, Tiles.lines(40, 60, 52))
        assertEquals(3, Tiles.lines(220, 60, 52))
        assertEquals(listOf(1, 2, 3), listOf(150, 200, 320).map(Tiles::buttons))
        val tv = Gadget("tv", Way.ANDROID_TV, GadgetKind.TV, "192.0.2.9")
        assertEquals("The whole remote", 3, Tiles.pad(tv, 3).size)
        assertEquals(listOf(listOf(Quick.POWER, Quick.QUIETER, Quick.LOUDER)), Tiles.pad(tv, 1))
        val two = Tiles.pad(tv, 2).flatten()
        assertFalse("Half a cross for the direction is of no use", Quick.UP in two || Quick.OK in two)
        assertTrue(Quick.MUTE in two && Quick.BACK in two)
        for (kind in GadgetKind.entries) for (way in listOf(Way.WIZ, Way.SOUND, Way.KEYBOARD, Way.BROADLINK)) for (lines in 1..4) assertTrue("$kind $way", Tiles.pad(Gadget("x", way, kind, "192.0.2.9"), lines).size <= lines)
    }

    @Test
    fun `reads the lists of names from the web`() {
        val companies = NameLibrary.companies("""[{"code": 76, "name": "Apple, Inc."}, {"code": 741, "name": "Espressif Systems (Shanghai) Co., Ltd."}, {"code": 9, "name": ""}, {"code": 65001, "name": "Nimbus Devices GmbH"}]""")
        assertEquals(mapOf(76 to "Apple", 741 to "Espressif Systems (Shanghai)", 65001 to "Nimbus Devices"), companies)
        assertEquals("Co-op Lights", NameLibrary.tidy("Co-op Lights Inc"))
        assertEquals("Only from the end", "AB Sound", NameLibrary.tidy("AB Sound Ltd."))
        val numbers = NameLibrary.numbers("""[{"name": "Battery Service", "uuid": "180F"}, {"name": "Of one maker", "uuid": "0000FE59-1212-EFDE-1523-785FEABCD123"}]""")
        assertEquals(mapOf(0x180F to "Battery Service"), numbers)
        val looks = NameLibrary.looks("""[{"category": 0, "name": "Unknown"}, {"category": 28, "name": "Access Control", "subcategory": [{"value": 8, "name": "Door Lock"}]}]""")
        assertEquals("Door Lock", looks[(28 shl 6) or 8])
        assertEquals("Access Control", looks[28 shl 6])
        assertFalse(0 in looks)
        Names.library = NameLibrary(companies, numbers, emptyMap(), looks)
        assertEquals("Apple", Names.company(76))
        assertEquals("Door Lock", Names.look(1800))
        val advert = Advert("", emptySet(), emptySet(), mapOf(65001 to bytes(1, 2)), emptyMap(), 0)
        assertEquals("Somebody whom only the list knows", "Nimbus Devices", Beacons.read("02:00:00:00:00:09", "", advert, -50, canConnect = true, seen = 1).maker)
    }

    @Test
    fun `finds a model by its numbers`() {
        val list = "# Vendors, devices and interfaces\n\n046d  Logitech, Inc.\n\t0a38  Headset H340\n\tb023  MX Master 3\n\t\t01  Something below\n05ac  Apple, Inc.\n\t0999  Magic Something\n".lines()
        assertEquals("Logitech" to "MX Master 3", UsbNames.find(list.asSequence(), 0x046D, 0xB023))
        assertEquals("Logitech" to "", UsbNames.find(list.asSequence(), 0x046D, 0x0999))
        assertEquals("" to "", UsbNames.find(list.asSequence(), 0x1234, 1))
        assertEquals(3, UsbNames.count(list.asSequence()))
        Names.usb = { vendor, product -> UsbNames.find(list.asSequence(), vendor, product) }
        assertEquals("Logitech MX Master 3", Names.model(0x046D, 0xB023))
        assertEquals("Apple has another number over Bluetooth", "Apple Magic Something", Names.model(0x004C, 0x0999))
        assertEquals("What the app knows by heart comes first", "Magic Mouse 2", Names.model(0x05AC, 0x0269))
        // Two for the list of USB, then the maker, the product and the version, each with the small end first.
        assertEquals("Logitech MX Master 3 · 046D:B023 · version 1.10", Names.ofModel(bytes(2, 0x6D, 0x04, 0x23, 0xB0, 0x10, 0x01)))
        assertNull(Names.ofModel(bytes(2, 0x6D)))
    }
}

class TiesTest {
    @Test
    fun `what somebody has disconnected stays that way until somebody wants it back`() {
        val ties = Ties().held("lamp", isAsked = false).held("tv", isAsked = true)
        assertEquals(setOf("lamp", "tv"), ties.wanted)
        val released = ties.released("lamp")
        assertEquals(setOf("tv"), released.wanted)
        assertEquals("the app itself does not overrule it", released, released.held("lamp", isAsked = false))
        assertEquals(false, released.mayHold("lamp"))
        assertEquals(setOf("lamp", "tv"), released.held("lamp", isAsked = true).wanted)
        assertEquals(released, Ties.parse(released.toJson()))
        assertEquals(Ties(), Ties.parse("nonsense"))
    }

    @Test
    fun `the notification of one device never moves because another one comes`() {
        fun anchor(before: String?, vararg all: String) = Ties.anchor(before, all.toList())
        assertEquals("headset", anchor(null, "headset"))
        assertEquals("headset", anchor("headset", "tv", "headset"))
        assertEquals("tv", anchor("headset", "tv"))
        assertEquals(null, anchor("tv"))
    }
}
