package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.control.AcMode
import io.github.tamilselvanmsr.networktools.core.control.AcScheme
import io.github.tamilselvanmsr.networktools.core.control.AcState
import io.github.tamilselvanmsr.networktools.core.control.Advert
import io.github.tamilselvanmsr.networktools.core.control.AirLine
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.Beacons
import io.github.tamilselvanmsr.networktools.core.control.Beam
import io.github.tamilselvanmsr.networktools.core.control.BluetoothLine
import io.github.tamilselvanmsr.networktools.core.control.CannotDo
import io.github.tamilselvanmsr.networktools.core.control.CountingStream
import io.github.tamilselvanmsr.networktools.core.control.DeepSearch
import io.github.tamilselvanmsr.networktools.core.control.Dial
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.GattValue
import io.github.tamilselvanmsr.networktools.core.control.Halving
import io.github.tamilselvanmsr.networktools.core.control.Hid
import io.github.tamilselvanmsr.networktools.core.control.Host
import io.github.tamilselvanmsr.networktools.core.control.IrButton
import io.github.tamilselvanmsr.networktools.core.control.IrCode
import io.github.tamilselvanmsr.networktools.core.control.IrCollection
import io.github.tamilselvanmsr.networktools.core.control.IrFile
import io.github.tamilselvanmsr.networktools.core.control.IrLibrary
import io.github.tamilselvanmsr.networktools.core.control.IrLine
import io.github.tamilselvanmsr.networktools.core.control.IrOnline
import io.github.tamilselvanmsr.networktools.core.control.IrProtocol
import io.github.tamilselvanmsr.networktools.core.control.IrRemote
import io.github.tamilselvanmsr.networktools.core.control.IrSignal
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.KeyboardLine
import io.github.tamilselvanmsr.networktools.core.control.KeyboardPort
import io.github.tamilselvanmsr.networktools.core.control.KnownIr
import io.github.tamilselvanmsr.networktools.core.control.Paint
import io.github.tamilselvanmsr.networktools.core.control.Pronto
import io.github.tamilselvanmsr.networktools.core.control.RadioCode
import io.github.tamilselvanmsr.networktools.core.control.RawIr
import io.github.tamilselvanmsr.networktools.core.control.SavedRemote
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.Touch
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.bluetoothUuid
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Remote controls without a network: infrared, Bluetooth, and the phone as a keyboard. */
class ControlCodesTest {
    /** Keeps what the lamp would send. */
    private class Lamp : Beam {
        val sent = mutableListOf<IrSignal>()
        var isOpen = false
        override fun open(host: Host) {
            isOpen = true
        }

        override fun send(signal: IrSignal) {
            sent += signal
        }
    }

    @Test
    fun `writes the signals of remote controls as the makers do`() {
        // LG's power button in NEC: address 04, command 08, each followed by its opposite, the lowest bit first.
        val power = KnownIr(IrProtocol.named("NEC")!!, 0x04, 0x08).press()
        assertEquals(38_000, power.carrier)
        assertEquals(listOf(9000, 4500), power.times.take(2))
        val bits = (0..31).joinToString("") { if (power.times[3 + it * 2] > 1000) "1" else "0" }
        assertEquals("00100000" + "11011111" + "00010000" + "11101111", bits)
        assertTrue("The next message comes after 110 ms: ${power.micros}", power.micros in 105_000..115_000)
        // Sony counts at 40 kHz, and wants to hear everything three times.
        val sony = KnownIr(IrProtocol.named("SIRC")!!, 1, 21).press()
        assertEquals(40_000, sony.carrier)
        assertEquals(3, sony.times.withIndex().count { (index, time) -> index % 2 == 0 && time in 2300..2500 })
    }

    @Test
    fun `recognises what it has written, in every scheme`() {
        for (protocol in IrProtocol.entries) for ((address, command) in listOf(0x04L to 0x08L, 0x01L to 0x15L, 0x07L to 0x02L)) {
            val code = KnownIr(protocol, address, command)
            val heard = IrProtocol.recognise(code.press().times)
            assertNotNull("$protocol", heard)
            // Schemes that look the same for these numbers may be told by the simpler name, but have to mean the same.
            assertEquals("$protocol", code.press().times.take(60), heard!!.press().times.take(60))
            // Real light is never exact.
            val shaken = code.press().times.mapIndexed { index, time -> if (time > 10_000) time else time + if (index % 2 == 0) 60 else -60 }
            assertEquals("$protocol shaken", heard, IrProtocol.recognise(shaken))
        }
    }

    @Test
    fun `keeps codes as text`() {
        val codes = listOf(KnownIr(IrProtocol.named("NEC")!!, 0x04, 0x08), RawIr(36_000, listOf(9000, 4500, 560, 40_000)), RadioCode(433_920_000, "b2c00100"))
        for (code in codes) assertEquals(code, IrCode.parse(code.write()))
        assertNull(IrCode.parse("nonsense"))
        assertNull(IrCode.parse("raw 38000 x y"))
        assertNull(IrCode.parse(""))
        assertThrows(CannotDo::class.java) { codes[2].press() }
    }

    @Test
    fun `reads Pronto codes`() {
        val text = "0000 006D 0022 0002 0157 00AC 0015 0015 0015 0015 0015 0041 0015 0015 0015 0015 0015 0015 0015 0015 0015 0015 0015 0041 0015 0041 0015 0015 0015 0041 0015 0041 0015 0041 0015 0041 0015 0041 0015 0015 0015 0015 0015 0015 0015 0041 0015 0015 0015 0015 0015 0015 0015 0015 0015 0041 0015 0041 0015 0041 0015 0015 0015 0041 0015 0041 0015 0041 0015 0041 0015 0689 0157 0056 0015 0E94"
        assertTrue(Pronto.looksLike(text))
        val code = Pronto.parse(text)!!
        assertEquals(38_029, code.carrier, 100)
        assertEquals(KnownIr(IrProtocol.named("NEC")!!, 0x04, 0x08), IrProtocol.recognise(code.times))
        // And back again.
        val written = Pronto.write(KnownIr(IrProtocol.named("NEC")!!, 0x04, 0x08))
        assertEquals(KnownIr(IrProtocol.named("NEC")!!, 0x04, 0x08), IrProtocol.recognise(Pronto.parse(written)!!.times))
        assertFalse(Pronto.looksLike("Power"))
        assertNull(Pronto.parse("0000 006D 0000"))
    }

    private fun assertEquals(wanted: Int, found: Int, most: Int) = assertTrue("$found instead of $wanted", kotlin.math.abs(wanted - found) <= most)

    @Test
    fun `reads and writes files with remote controls`() {
        val text = """
            Filetype: IR signals file
            Version: 1
            # A comment: with a colon
            #
            name: Power
            type: parsed
            protocol: Samsung32
            address: 07 00 00 00
            command: 02 00 00 00
            #
            name: Vol_up
            type: raw
            frequency: 38000
            duty_cycle: 0.330000
            data: 4500 4500 560 1690 560 560
            #
            name: Broken
            type: parsed
            protocol: Unheard of
            address: 07 00 00 00
            command: 02 00 00 00
        """.trimIndent()
        val buttons = IrFile.parse(text)
        assertEquals(listOf("Power", "Vol_up"), buttons.map { it.name })
        assertEquals(KnownIr(IrProtocol.named("Samsung32")!!, 7, 2), buttons[0].code)
        assertEquals(Key.VOLUME_UP, buttons[1].key)
        val all = buttons + IrButton("Curtain", RadioCode(433_920_000, "b2c0"))
        assertEquals(all, IrFile.parse(IrFile.write(IrRemote("Samsung", "BN59", GadgetKind.TV, all))))
        // Windows ends its lines differently.
        assertEquals(buttons, IrFile.read(text.replace("\n", "\r\n")))
    }

    @Test
    fun `reads codes that people paste`() {
        assertEquals(KnownIr(IrProtocol.named("NEC")!!, 4, 8), IrFile.code("NEC 4 8"))
        assertTrue(IrFile.code(" 0000 006D 0002 0000 0157 00AC 0015 0689 ") is RawIr)
        assertNull(IrFile.code("hello world"))
        assertNull(IrFile.code("aGVsbG8gd29ybGQgdGhpcyBpcyBub3QgYSBjb2Rl"))
        val lines = IrFile.read("Power: NEC 4 8\n\"Vol +\" = 0000 006D 0002 0000 0157 00AC 0015 0689,\nnothing here\nMute;NEC 4 9")
        assertEquals(listOf("Power", "Vol +", "Mute"), lines.map { it.name })
        assertEquals(listOf(Key.POWER, Key.VOLUME_UP, Key.MUTE), lines.map { it.key })
    }

    @Test
    fun `finds the buttons behind many spellings`() {
        for (key in Key.entries) {
            assertEquals(key, Key.named(key.plain))
            assertEquals(key, Key.named(key.name))
        }
        for ((name, key) in listOf("Vol_up" to Key.VOLUME_UP, "VOL +" to Key.VOLUME_UP, "Ch-" to Key.CHANNEL_DOWN, "PWR" to Key.POWER, "5" to Key.D5, "Enter" to Key.OK, "Fan_speed" to Key.SPEED, "Bright-" to Key.DIMMER)) assertEquals(name, key, Key.named(name))
        assertNull(Key.named("Ambilight"))
        assertNull(Key.named(" "))
    }

    @Test
    fun `comes with a library of remotes`() {
        val library = File("src/main/assets/remotes.dat").inputStream().use(IrLibrary::load)
        assertTrue("${library.entries.size}", library.entries.size > 150)
        for (kind in listOf(GadgetKind.TV, GadgetKind.FAN, GadgetKind.LIGHT, GadgetKind.SPEAKER, GadgetKind.BOX, GadgetKind.PROJECTOR)) assertTrue("$kind", library.entries.any { it.kind == kind })
        for (entry in library.entries) {
            assertEquals(entry.title, entry.count, entry.remote.buttons.size)
            assertTrue(entry.title, entry.count > 0 && entry.brand.isNotEmpty())
            for (button in entry.remote.buttons) button.code.press().let { signal ->
                assertTrue("${entry.title} ${button.name}: ${signal.times.size}", signal.times.size % 2 == 0 && signal.times.all { it > 0 })
                // Android refuses anything that takes longer than two seconds.
                assertTrue("${entry.title} ${button.name}: ${signal.micros}", signal.micros < 2_000_000)
            }
        }
        val samsung = library.guesses(GadgetKind.TV, "samsung")
        assertTrue(samsung.isNotEmpty())
        assertTrue(samsung.zipWithNext().all { (a, b) -> a.entries.size >= b.entries.size })
        assertEquals("No code comes twice", samsung.size, samsung.map { it.code }.toSet().size)
        assertTrue(library.guesses(GadgetKind.TV).size > samsung.size)
        assertEquals(emptyList<Any>(), IrLibrary.Empty.guesses(GadgetKind.TV))
    }

    @Test
    fun `has the buttons that somebody has found for a Westinghouse TV`() {
        val library = File("src/main/assets/remotes.dat").inputStream().use(IrLibrary::load)
        val remote = library.entries.first { it.brand == "Westinghouse" && it.remote[Key.POWER] == IrCode.parse("NEC 2 5") }.remote
        for ((key, command) in listOf(Key.UP to "48", Key.DOWN to "40", Key.LEFT to "47", Key.RIGHT to "4", Key.OK to "44", Key.BACK to "5b", Key.PLAY_PAUSE to "b", Key.INFO to "1b", Key.PICTURE to "14")) assertEquals("$key", IrCode.parse("NEC 2 $command"), remote[key])
        assertEquals("no two buttons send the same", remote.buttons.size, remote.buttons.map { it.code }.toSet().size)
    }

    @Test
    fun `buttons change their meaning without losing a code`() {
        val remote = IrRemote("", "My TV", GadgetKind.TV, listOf(IrButton("Left", IrCode.parse("NEC 2 4")!!), IrButton("Right", IrCode.parse("NEC 2 f")!!), IrButton("Button 3", IrCode.parse("NEC 2 40")!!)))
        val swapped = remote.renamed(0, "Right")
        assertEquals("two that were mixed up change places", listOf("Right", "Left", "Button 3"), swapped.buttons.map { it.name })
        assertEquals(remote.buttons.map { it.code }, swapped.buttons.map { it.code })
        assertEquals(setOf(Key.LEFT, Key.RIGHT, Key.DOWN), remote.renamed(2, "Down").keys)
        assertEquals("another way to write the same name", listOf("cursor_right", "Left", "Button 3"), remote.renamed(0, "cursor_right").buttons.map { it.name })
        assertEquals("the same button stays where it is", "arrow_left", remote.renamed(0, "arrow_left").buttons[0].name)
        assertEquals(remote, remote.renamed(7, "Up"))
        assertEquals("a new button", 4, remote.with("Up", IrCode.parse("NEC 2 41")!!).buttons.size)
        val other = remote.with("dpad left", IrCode.parse("NEC 2 41")!!)
        assertEquals(3, other.buttons.size)
        assertEquals(IrCode.parse("NEC 2 41"), other[Key.LEFT])
        assertEquals(listOf("Left", "Button 3"), remote.without(1).buttons.map { it.name })
    }

    @Test
    fun `names with pictures and words of their own find their icon`() {
        assertEquals(Key.SLEEP, Key.named("Sleep \uD83D\uDCA4"))
        assertEquals(Key.FREEZE, Key.named("Freeze"))
        assertEquals(Key.INFO, Key.named("Source Info"))
        assertNull(Key.named("\uD83D\uDCA4"))
        assertNull(Key.named("Picture Mode D"))
        assertEquals(Key.PICTURE, Key.like("Picture Mode D"))
        assertNull("nothing may look like the power button that is none", Key.like("Power saver"))
        assertNull(Key.like("Curtain"))
        for (key in Key.entries) if (key.plain != "Dash") assertEquals(key, Key.named(key.plain))
    }

    @Test
    fun `a pasted recording becomes the two numbers behind it`() {
        val code = IrCode.parse("NEC 2 40")!!
        assertEquals(code, IrFile.code(Pronto.write(code)))
        assertEquals(code, RawIr(38_029, code.press().times).known())
        val two = code.press().times + IrCode.parse("NEC 2 41")!!.press().times
        assertNull("two commands in one recording stay as they are", RawIr(38_000, two).known())
        assertNull(RawIr(38_000, List(20) { 300 + it * 40 }).known())
        val saved = SavedRemote("ab", IrRemote("", "TV", GadgetKind.TV, listOf(IrButton("Power", code))), tried = setOf(6L, 9L))
        assertEquals(saved, SavedRemote.fromJson(saved.toJson()))
    }

    @Test
    fun `speaks to the boxes of Airtel and Tata Play`() {
        val library = File("src/main/assets/remotes.dat").inputStream().use(IrLibrary::load)
        // Recorded from a real remote of Airtel: the digit 4 is 0x26002604. Two bits stand in each pause.
        val four = library.entries.first { it.brand == "Airtel" }.remote.buttons.first { it.key == Key.D4 }.code
        fun value(turn: Int) = four.press(turn).times.drop(3).filterIndexed { index, _ -> index % 2 == 0 }.take(16).fold(0L) { sum, pause -> sum * 4 + (pause - 278) / 167 }
        assertEquals(0x26002604L, value(0))
        assertEquals("the next press is another one", 0x2600A604L, value(1))
        assertEquals(four, IrProtocol.recognise(four.press(1).times))
        assertEquals(36_000, four.carrier)
        // The power button of Tata Play, as somebody has recorded it.
        val power = library.entries.first { it.brand == "Tata Play" }.remote.buttons.first { it.key == Key.POWER }.code
        val recorded = listOf(2663, 888, 444, 444, 444, 444, 444, 888, 444, 888, 888) + List(31) { 444 } + listOf(888, 444, 444, 888, 444, 444, 444)
        assertTrue(recorded.zip(power.press().times).all { (a, b) -> kotlin.math.abs(a - b) < 10 } && power.press().times.size == recorded.size + 1)
        // Other programs do not know these schemes, so a file for them holds the light itself.
        val file = IrFile.write(IrRemote("Airtel", "", GadgetKind.BOX, listOf(IrButton("4", four))))
        assertTrue(file, "type: raw" in file && "RCMM" !in file)
        assertTrue(library.others(GadgetKind.TV, "Westinghouse").first().entries.any { it.brand in listOf("Thomson", "Kodak", "Reconnect", "VEON", "Blaupunkt") })
        assertTrue("every TV gets its turn", library.others(GadgetKind.TV, "Westinghouse").size > 30)
    }

    @Test
    fun `knows which commands of a device are still free`() {
        fun remote(vararg codes: String) = IrRemote("", "", GadgetKind.BOX, codes.mapIndexed { index, code -> IrButton("B$index", IrCode.parse(code)!!) })
        val box = remote("RCMM32 260026 c", "RCMM32 260026 d", "RCMM32 260026 10", "RCMM32 260026 11", "RCMM32 260026 54", "NEC 4 8")
        val free = box.free()
        assertEquals(251, free.size)
        assertTrue("those next to known ones come first", free.take(6).map { it.command }.toSet() == setOf(0xBL, 0xEL, 0xFL, 0x12L, 0x53L, 0x55L))
        assertTrue(free.all { it.address == 0x260026L })
        val tv = remote("NECext f700 f30c", "NECext f700 ef10", "NECext f700 f00f", "NECext f700 f10e", "NECext f700 f20d").free()
        assertTrue("both halves of a command belong together", tv.size == 251 && tv.all { (it.command and 0xFF) xor (it.command shr 8) == 0xFFL })
        assertTrue("two buttons of a mixed remote tell too little", remote("NEC 4 8", "NEC 4 9", "SIRC 1 15").free().isEmpty())
        assertEquals("one button that was found is enough to go on", 255, remote("NEC 4 8").free().size)
    }

    @Test
    fun `makes up power codes and finds the right one by halves`() {
        val library = File("src/main/assets/remotes.dat").inputStream().use(IrLibrary::load)
        val codes = DeepSearch.plan(library, GadgetKind.TV)
        assertEquals("No code comes twice", codes.size, codes.toSet().size)
        assertTrue("${codes.size}", codes.size in 5_000..9_000)
        val real = library.guesses(GadgetKind.TV).map { it.code }.toSet()
        assertTrue("what the list has was tried before", codes.none { it in real })
        assertTrue("nothing for factories", codes.none { it.address and 0xFF == 0x88L || it.address == 0x8800L })
        assertTrue("less than 20 minutes: ${DeepSearch.seconds(codes, 0)}", DeepSearch.seconds(codes, 0) in 600..1_200)
        for (at in listOf(0, 7, DeepSearch.blocks(codes) - 1)) {
            val signal = DeepSearch.signal(codes.drop(at * DeepSearch.BLOCK).take(DeepSearch.BLOCK))
            assertTrue("Android takes two seconds at most: ${signal.micros}", signal.micros <= 1_900_000 && signal.times.size % 2 == 0)
        }
        // The TV obeys one code. Somebody notices it three blocks later.
        val right = codes[1_000]
        var state = Halving(DeepSearch.suspects(codes, 1_000 / DeepSearch.BLOCK + 3))
        assertTrue(right in state.pool)
        var questions = 0
        while (state.found == null) {
            questions++
            assertTrue(state.half.isNotEmpty())
            state = state.answer(right in state.half)!!
        }
        assertEquals(right, state.found)
        assertTrue("$questions questions", questions <= 8)
        assertEquals("Something else has turned it off", null, Halving(listOf(right)).answer(false))
        // The remote has the button that works, and those of a remote with the same address.
        val found = DeepSearch.remotes(library, GadgetKind.TV, KnownIr(IrProtocol.named("NEC")!!, 4, 0x77), "Westinghouse")
        assertTrue(found.size > 1 && found.all { it[Key.POWER] == KnownIr(IrProtocol.named("NEC")!!, 4, 0x77) })
        assertEquals("Westinghouse" to 1, found.last().let { it.title to it.buttons.size })
    }

    @Test
    fun `goes on with the brands of the same factory and then with all others`() {
        val library = IrLibrary.parse("=TV|LG|\nPower\tNEC 4 8\n=TV|Kodak|\nPower\tNEC 5 1\n=TV|Westinghouse|\nPower\tNEC 6 1\n=TV|Sony|\nPower\tNEC 6 1\n=BOX|Thomson|\nPower\tNEC 7 1\n")
        assertEquals(listOf("NEC 6 1"), library.guesses(GadgetKind.TV, "westinghouse").map { it.code.write() })
        assertEquals("what was tried does not come again", listOf("NEC 5 1", "NEC 4 8"), library.others(GadgetKind.TV, "westinghouse").map { it.code.write() })
        assertEquals("a brand without codes gets all of them", 1, library.others(GadgetKind.BOX, "Jio").size)
    }

    @Test
    fun `knows its way around the collection on the web`() {
        val list = """{"tree":[{"path":"README.md"},{"path":"TVs/Samsung/Samsung_BN59-01315.ir","sha":"a1"},{"path":"Fans/Dyson_AM07.ir","sha":"b1"},{"path":"_Converted_/TVs/x.ir"},{"path":"ACs/LG/LG AC & Heat.ir","sha":"c1"}]}"""
        val index = IrOnline.parseIndex(list)
        assertEquals(mapOf("TVs/Samsung/Samsung_BN59-01315.ir" to "a1", "Fans/Dyson_AM07.ir" to "b1", "ACs/LG/LG AC & Heat.ir" to "c1"), index)
        val entries = index.keys.mapNotNull(IrOnline::entry)
        assertEquals(setOf("Samsung BN59-01315", "Dyson AM07", "LG AC & Heat"), entries.map { it.title }.toSet())
        assertEquals(GadgetKind.FAN, entries.first { it.brand == "Dyson" }.kind)
        assertTrue(IrOnline.url("ACs/LG/LG AC & Heat.ir").endsWith("/ACs/LG/LG%20AC%20%26%20Heat.ir"))
    }

    private fun signals(vararg buttons: Pair<String, String>) = "Filetype: IR signals file\nVersion: 1\n" + buttons.joinToString("") { (name, command) -> "#\nname: $name\ntype: parsed\nprotocol: NEC\naddress: 04 00 00 00\ncommand: $command 00 00 00\n" }

    private fun archive(vararg files: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((path, text) in files) {
                zip.putNextEntry(ZipEntry("Flipper-IRDB-main/$path"))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()

    @Test
    fun `keeps the whole collection on the phone and fetches only what is new`() {
        val packed = archive(
            ".github/x.ir" to signals("Power" to "01"), "ACs/readme.txt" to "nothing", "TVs/LG/LG_One.ir" to signals("Vol_up" to "02", "Power" to "08"), "TVs/LG/LG_Two.ir" to signals("Power" to "08", "=Odd" to "09"), "TVs/Sony/Broken.ir" to "no codes at all",
            "TVs/Sony/Sony_X.ir" to signals("Something" to "11"), "_Converted_/TVs/LG/LG_Three.ir" to signals("Power" to "30"),
        )
        // The connection ends where nothing more is needed.
        val end = String(packed, Charsets.ISO_8859_1).indexOf("_Converted_/TVs/LG/LG_Three.ir") + 40
        var counted = 0L
        val first = IrCollection.unpack(CountingStream(ByteArrayInputStream(packed, 0, end)) { counted = it })
        assertTrue(counted in 1..end)
        assertEquals(listOf(".github/x.ir", "TVs/LG/LG_One.ir", "TVs/LG/LG_Two.ir", "TVs/Sony/Broken.ir", "TVs/Sony/Sony_X.ir"), first.files.map { it.path })
        val whole = ByteArrayOutputStream().also(first::write).toByteArray().let { IrCollection.read(ByteArrayInputStream(it)) }
        assertEquals(first.files.map { Triple(it.path, it.mark, it.lines) }, whole.files.map { Triple(it.path, it.mark, it.lines) })
        val guesses = whole.library.guesses(GadgetKind.TV, "lg")
        assertEquals("Both have the same power button", listOf(2), guesses.map { it.entries.size })
        assertEquals(Key.POWER, guesses.single().button.key)
        assertEquals("One without a power button is tried with what it has", "Something", whole.library.guesses(GadgetKind.TV, "Sony").single().button.name)
        assertEquals(listOf("Power", " =Odd"), whole.library.entries.first { it.model == "Two" }.remote.buttons.map { it.name })

        // As git marks files.
        assertEquals("c1b0730e0133447badcfd47fd144e254807b06e1", IrCollection.item("TVs/a.ir", "x".toByteArray()).mark)
        assertEquals("e69de29bb2d1d6434b8b29ae775ad8c2e48c5391", IrCollection.item("TVs/a.ir", ByteArray(0)).mark)
        val index = whole.files.associate { it.path to it.mark }
        assertTrue(whole.changes(index).run { wanted.isEmpty() && gone.isEmpty() })
        val changes = whole.changes(index - "TVs/Sony/Broken.ir" + ("TVs/LG/LG_One.ir" to "other") + ("TVs/LG/LG_Four.ir" to "new"))
        assertEquals(Triple(listOf("TVs/LG/LG_Four.ir"), listOf("TVs/LG/LG_One.ir"), listOf("TVs/Sony/Broken.ir")), Triple(changes.added, changes.changed, changes.gone))
        val next = whole.updated(changes, changes.wanted.map { IrCollection.item(it, signals("Power" to "40").toByteArray()) }, "W/\"2\"")
        assertEquals(listOf(2, 1), next.library.guesses(GadgetKind.TV, "LG").map { it.entries.size })
        assertEquals("W/\"2\"", ByteArrayOutputStream().also(next::write).toByteArray().let { IrCollection.read(ByteArrayInputStream(it)) }.version)
        assertTrue(runCatching { IrCollection.unpack(ByteArrayInputStream(archive("README.md" to "moved"))) }.exceptionOrNull() is java.io.IOException)
    }

    @Test
    fun `lists a remote once that is in the app and in the collection`() {
        val own = IrLibrary.parse("=TV|LG|One\nPower\tNEC 4 8\n=TV|LG|Old\nPower\tNEC 4 8\n=NOTHING|LG|Odd\nPower\tNEC 4 8\n")
        val more = IrCollection(listOf(IrCollection.item("TVs/LG/LG_One.ir", signals("Power" to "08", "Mute" to "09").toByteArray()))).library
        val both = own + more
        assertEquals(listOf("LG Old" to 1, "LG One" to 2), both.entries.map { it.title to it.count })
        assertEquals(both.entries.indices.toList(), both.entries.map { it.index })
        assertTrue(own + IrLibrary.Empty === own)
    }

    /** Takes the bits out of a signal again. */
    private fun heard(signal: IrSignal, skip: Int, bytes: Int, isLowFirst: Boolean): String = (0..<bytes).joinToString("") { byte ->
        val bits = (0..7).map { bit -> signal.times[skip + (byte * 8 + bit) * 2 + 1] > 900 }
        "%02x".format((if (isLowFirst) bits.reversed() else bits).fold(0) { sum, bit -> sum * 2 + if (bit) 1 else 0 })
    }

    @Test
    fun `sends air conditioners their whole state`() {
        val warm = AcState(on = true, mode = AcMode.COOL, temperature = 24)
        assertEquals("b24dbf4040bf", heard(AcScheme.COOLIX.signal(warm), 2, 6, false))
        assertEquals("b24d7b84e01f", heard(AcScheme.COOLIX.signal(warm.copy(on = false)), 2, 6, false))
        // LG has 28 bits: 8800 95E for this, and 88C0 051 for off.
        fun digits(signal: IrSignal) = (0..<28).fold(0) { sum, bit -> sum * 2 + if (signal.times[3 + bit * 2] > 900) 1 else 0 }
        assertEquals(0x880095E, digits(AcScheme.LG.signal(warm)))
        assertEquals(0x88C0051, digits(AcScheme.LG.signal(warm.copy(on = false))))
        assertEquals("f20d03fc017001", heard(AcScheme.TOSHIBA.signal(warm), 2, 7, false))
        assertEquals("1463001010fe0930810100000000", heard(AcScheme.FUJITSU.signal(warm), 2, 14, true))
        assertEquals("146300101002fd", heard(AcScheme.FUJITSU.signal(warm.copy(on = false)), 2, 7, true))
        val mitsubishi = hex(heard(AcScheme.MITSUBISHI.signal(warm), 2, 18, true))
        assertArrayEquals(hex("23cb26010020"), mitsubishi.copyOf(6))
        assertEquals("24 degrees are 8 above the lowest", 8, mitsubishi[7].toInt())
        assertEquals("The last byte adds up the others", mitsubishi.copyOf(17).sum().toByte(), mitsubishi[17])
    }

    @Test
    fun `gives every air conditioner a signal for every state`() {
        for (scheme in AcScheme.entries) {
            val seen = HashSet<List<Int>>()
            for (mode in AcMode.entries) for (temperature in 10..35 step 5) for (fan in 0..3) for (swing in listOf(false, true)) for (on in listOf(true, false)) {
                val signal = scheme.signal(AcState(on, mode, temperature, fan, swing))
                assertTrue("$scheme", signal.times.size % 2 == 0 && signal.times.all { it in 1..60_000 } && signal.micros < 2_000_000 && signal.times.last() >= 5000)
                seen += signal.times
            }
            assertTrue("$scheme: ${seen.size}", seen.size > 20)
            // One degree more is another signal.
            assertTrue("$scheme", scheme.signal(AcState(temperature = 22)) != scheme.signal(AcState(temperature = 23)))
        }
        val state = AcState(false, AcMode.HEAT, 27, 2, true)
        assertEquals(state, AcState.parse(state.write()))
        assertNull(AcState.parse("nonsense"))
    }

    @Test
    fun `controls a device through infrared`() {
        val remote = IrRemote("LG", "AKB", GadgetKind.TV, listOf(IrButton("Power", KnownIr(IrProtocol.named("NEC")!!, 4, 8)), IrButton("Vol_up", KnownIr(IrProtocol.named("NEC")!!, 4, 2)), IrButton("Energy", KnownIr(IrProtocol.named("NEC")!!, 4, 0x95)), IrButton("Curtain", RadioCode(433_920_000, "b2c0"))))
        val saved = SavedRemote("abc", remote)
        assertEquals(saved, SavedRemote.fromJson(JSONObject(saved.toJson().toString())))
        assertEquals("ir:abc", saved.toGadget().key)
        assertEquals("mac:1", saved.toGadget("mac:1").details["hub"])
        val lamp = Lamp()
        IrLine(saved.toGadget(), remote, lamp).use { line ->
            line.open(Person())
            assertTrue(lamp.isOpen)
            assertEquals(setOf(Key.POWER, Key.VOLUME_UP), line.skills.value.keys)
            assertEquals(listOf("Energy", "Curtain"), line.skills.value.choices.map { it.title })
            line.press(Key.VOLUME_UP)
            line.press(Key.VOLUME_UP, Touch.UP)
            assertEquals("Letting go sends nothing", 1, lamp.sent.size)
            line.again(Key.VOLUME_UP)
            assertEquals("NEC has a short message for a button that stays down", 4, lamp.sent.last().times.size)
            line.choose(line.skills.value.choices[0])
            assertEquals(remote.buttons[2].code.press().times, lamp.sent.last().times)
            assertThrows(CannotDo::class.java) { line.choose(line.skills.value.choices[1]) }
            assertThrows(CannotDo::class.java) { line.press(Key.MUTE) }
            line.power(true)
            assertEquals(remote.buttons[0].code.press().times, lamp.sent.last().times)
        }
    }

    @Test
    fun `controls an air conditioner through infrared`() {
        val lamp = Lamp()
        var last: AcState? = null
        AirLine(gadget(Way.INFRARED), AcScheme.SAMSUNG, AcState(on = false), lamp) { last = it }.use { line ->
            line.open(Person())
            assertEquals(16..30, line.skills.value.climate)
            line.press(Key.POWER)
            assertEquals(true, last?.on)
            line.cool(AcState(true, AcMode.HEAT, 21))
            assertEquals(AcScheme.SAMSUNG.signal(AcState(true, AcMode.HEAT, 21)), lamp.sent.last())
            assertEquals(21, line.state.value.climate?.temperature)
            line.press(Key.POWER)
            assertEquals(AcState(false, AcMode.HEAT, 21), last)
        }
    }

    // Bluetooth

    private fun value(service: Int, id: Int, canListen: Boolean = false, canRead: Boolean = false) = GattValue(bluetoothUuid(service), bluetoothUuid(id), canRead, !canRead, !canRead, canListen)

    @Test
    fun `controls the most common Bluetooth strips`() {
        val target = value(0xFFF0, 0xFFF3)
        val battery = value(0x180F, 0x2A19, canRead = true)
        val gatt = FakeGatt(listOf(battery, target), mapOf(battery to bytes(87)))
        BluetoothLine(gadget(Way.BLUETOOTH, name = "ELK-BLEDOM   ")) { gatt }.use { line ->
            line.open(Person())
            assertTrue(line.skills.value.color && line.skills.value.brightness && line.skills.value.switches)
            assertTrue(line.state.value.facts.toString(), "Battery" to "87 %" in line.state.value.facts)
            line.power(true)
            line.paint(0xFF8000)
            line.turn(Dial.BRIGHTNESS, 40)
            line.turn(Dial.WARMTH, 6500)
            line.choose(line.skills.value.choices.first { it.title == "Seven colours jumping" })
            assertEquals(listOf("7e0404f00001ff00ef", "7e070503ff800010ef", "7e040128ff00ff00ef", "7e0705020064ff08ef", "7e05038803ffff00ef"), gatt.written.map { it.second })
            assertEquals(true, line.state.value.on)
        }
        assertFalse(gatt.isOpen)
    }

    @Test
    fun `controls other Bluetooth lights`() {
        // Triones tells how it is.
        val order = value(0xFFD5, 0xFFD9)
        val report = value(0xFFD0, 0xFFD4, canListen = true)
        val gatt = FakeGatt(listOf(report, order)) { bytes -> if (bytes.hex() == "ef0177") listeners[report]?.invoke(hex("6604 23 41 20 10 00 80 00 00 03 99")) }
        BluetoothLine(gadget(Way.BLUETOOTH, name = "Triones-1234")) { gatt }.use { line ->
            line.open(Person())
            assertEquals(true, line.state.value.on)
            assertEquals(0x00FF00, line.state.value.color)
            assertEquals(50, line.state.value.brightness)
            line.paint(0xFF0000)
            assertEquals("56ff00000000f0aa".length, gatt.written.last().second.length + 2)
            line.power(false)
            assertEquals("cc2433", gatt.written.last().second)
        }
        // Govee closes with the sum of all bytes.
        val govee = GattValue(UUID.fromString("00010203-0405-0607-0809-0a0b0c0d1910"), UUID.fromString("00010203-0405-0607-0809-0a0b0c0d2b11"), false, true, true, false)
        val strip = FakeGatt(listOf(govee))
        BluetoothLine(gadget(Way.BLUETOOTH, name = "ihoment_H6159_1234")) { strip }.use { line ->
            line.open(Person())
            line.power(true)
            assertEquals("3301010000000000000000000000000000000033", strip.written.last().second)
            line.refresh()
            assertEquals("Says that it is still there", "aa010000000000000000000000000000000000ab", strip.written.last().second)
        }
        // A SwitchBot presses a button for somebody.
        val bot = FakeGatt(listOf(GattValue(UUID.fromString("cba20d00-224d-11e6-9fb8-0002a5d5c51b"), UUID.fromString("cba20002-224d-11e6-9fb8-0002a5d5c51b"), false, true, true, false)))
        BluetoothLine(gadget(Way.BLUETOOTH, details = mapOf("bot" to "H"))) { bot }.use { line ->
            line.open(Person())
            line.press(Key.OK)
            line.power(false)
            assertEquals(listOf("570100", "570102"), bot.written.map { it.second })
        }
        // Whatever else it is, its values can be looked at.
        BluetoothLine(gadget(Way.BLUETOOTH, name = "Scale")) { FakeGatt(listOf(value(0x181D, 0x2A9D, canListen = true))) }.use { line ->
            line.open(Person())
            assertEquals(Skills(), line.skills.value)
            assertEquals(1, line.gatt!!.values.size)
        }
    }

    @Test
    fun `reads what Bluetooth devices shout`() {
        // Flags, a name, a 16-bit service, and what the maker wants to say.
        val strip = Advert.parse(hex("020106 0b09 454c4b2d424c45444f4d 0303 f0ff 05ff 0212 3456 00000000"))
        assertEquals("ELK-BLEDOM", strip.name)
        assertEquals(setOf(0xFFF0), strip.services)
        assertArrayEquals(bytes(0x34, 0x56), strip.makers[0x1202])
        val beacon = Beacons.read("AA:BB:CC:DD:EE:FF", "", strip, -60, canConnect = true, seen = 1)
        assertEquals(GadgetKind.LIGHT, beacon.kind)
        assertTrue(beacon.obeys)
        assertEquals("ble:AA:BB:CC:DD:EE:FF", beacon.toGadget().key)
        assertFalse("One that nobody can connect to", Beacons.read("A", "ELK-BLEDOM", Advert.Empty, -60, canConnect = false, seen = 1).obeys)
        // The identifiers of other makers' services are written backwards.
        assertEquals(setOf(UUID.fromString("cba20d00-224d-11e6-9fb8-0002a5d5c51b")), Advert.parse(hex("1107 1bc5d5a50200b89fe6114d22000da2cb")).longServices)
        // Cut off in the middle.
        assertEquals("", Advert.parse(hex("0b09 454c4b")).name)
        assertEquals("", Advert.parse(ByteArray(0)).name)
        assertEquals(GadgetKind.TV, Beacons.read("A", "[TV] Samsung 7 Series (55)", Advert.Empty, -60, true, 1).kind)
        assertEquals("Headphones", GadgetKind.HEADSET, Beacons.kindOf(0x240418))
        assertEquals("A headset for calls", GadgetKind.HEADSET, Beacons.kindOf(0x240404))
        assertEquals(GadgetKind.SPEAKER, Beacons.kindOf(0x240414))
        assertEquals(GadgetKind.PHONE, Beacons.kindOf(0x5A020C))
        assertEquals(GadgetKind.TV, Beacons.kindOf(0x08043C))
        assertEquals(GadgetKind.COMPUTER, Beacons.kindOf(0x2A010C))
        assertEquals("Tuya", Beacons.read("A", "LED strip", Advert.parse(hex("05ff d007 3456")), -60, true, 1).also { assertFalse(it.obeys) }.maker)
    }

    @Test
    fun `reads thermometers without connecting`() {
        fun readings(text: String) = Beacons.readings(Advert.parse(hex(text))).toMap()
        // Ruuvi's own example: 24.3 degrees, 53.49 percent, 1000.44 hPa.
        assertEquals(mapOf("Temperature" to "24.3 °C", "Humidity" to "53 %", "Air pressure" to "1000 hPa"), readings("1bff 9904 0512fc5394c37c0004fffc040cac364200cdcbb8334c884f"))
        // An open sensor's own example: 25.06 degrees and 50.55 percent.
        assertEquals(mapOf("Temperature" to "25.1 °C", "Humidity" to "51 %"), readings("0a16 d2fc 4002ca0903bf13"))
        // Govee, once below zero.
        assertEquals(mapOf("Temperature" to "21.5 °C", "Humidity" to "58 %", "Battery" to "100 %"), readings("09ff 88ec 00 034a1a 64 00"))
        assertEquals("-5.0 °C", readings("09ff 88ec 00 80c4d6 64 00")["Temperature"])
        // Xiaomi's thermometer with open software.
        assertEquals(mapOf("Temperature" to "22.3 °C", "Humidity" to "41 %", "Battery" to "88 %"), readings("1016 1a18 a4c138112233 00df 29 58 0b86 01"))
        assertEquals(emptyMap<String, String>(), readings("020106"))
    }

    // The phone as a keyboard

    private class Port : KeyboardPort {
        val sent = mutableListOf<Pair<Int, String>>()
        override var isOpen = false
        override fun open(host: Host) {
            isOpen = true
        }

        override fun send(id: Int, report: ByteArray) {
            sent += id to report.hex()
        }

        override fun close() {
            isOpen = false
        }
    }

    @Test
    fun `types and points as a keyboard`() {
        val port = Port()
        KeyboardLine(gadget(Way.KEYBOARD), port).use { line ->
            line.open(Person())
            line.press(Key.VOLUME_UP)
            assertEquals(listOf(Hid.MEDIA to "e900", Hid.MEDIA to "0000"), port.sent)
            port.sent.clear()
            line.press(Key.LEFT, Touch.DOWN)
            line.press(Key.LEFT, Touch.UP)
            assertEquals(listOf(Hid.KEYBOARD to "0000500000000000", Hid.KEYBOARD to "0000000000000000"), port.sent)
            port.sent.clear()
            line.type("Hi 5!")
            assertEquals(listOf("02000b", "00000c", "00002c", "000022", "02001e"), port.sent.filterIndexed { index, _ -> index % 2 == 0 }.map { it.second.take(6) })
            port.sent.clear()
            line.move(300, -5)
            assertEquals("A long way takes several steps", listOf("007ffb00", "007f0000", "002e0000"), port.sent.map { it.second })
            assertTrue(port.sent.all { it.first == Hid.MOUSE })
            port.sent.clear()
            line.scroll(3)
            line.click()
            assertEquals(listOf("000000fd", "01000000", "00000000"), port.sent.map { it.second })
        }
        for (key in Hid.all) assertNotNull("$key", Hid.report(key))
        for (char in "abcXYZ0189 -=[]\\;'`,./_+{}|:\"~<>?!@#$%^&*()\n\t\b") assertNotNull("$char", Hid.letter(char))
        assertNull(Hid.letter('ß'))
        assertEquals(0x38 to true, Hid.letter('?'))
        assertEquals(0x26 to true, Hid.letter('('))
        assertEquals(0x27 to true, Hid.letter(')'))
        // The description has to close whatever it opens.
        assertEquals(Hid.descriptor.toList().zipWithNext().count { (a, _) -> a == 0xA1.toByte() }, Hid.descriptor.count { it == 0xC0.toByte() })
    }

    // The devices themselves

    @Test
    fun `puts the ways to one device together`() {
        val cast = Gadget("cast:1", Way.CAST, GadgetKind.TV, "10.0.0.5", 8009, model = "BRAVIA", name = "Living room")
        val sony = Gadget("sony:1", Way.SONY, GadgetKind.TV, "10.0.0.5", 80, "Sony", "KD-55")
        val group = Gadget("cast:2", Way.CAST, GadgetKind.SPEAKER, "10.0.0.5", 32187, name = "Everywhere", details = mapOf("group" to "yes"))
        val lamp = Gadget("mac:aa", Way.WIZ, GadgetKind.LIGHT, "10.0.0.6", 0, "WiZ")
        val all = Appliance.of(listOf(cast, lamp, sony, group))
        assertEquals(3, all.size)
        val tv = all.first { it.ways.size == 2 }
        assertEquals("The better way comes first", Way.SONY, tv.best.way)
        assertEquals("Living room", tv.title)
        assertEquals(tv, Appliance.fromJson(JSONObject(tv.toJson().toString())))
        // The router has given it another address.
        val moved = Appliance.of(listOf(sony.copy(address = "10.0.0.9"))).single()
        assertTrue(tv.meets(moved))
        assertTrue(tv.updated(moved).ways.all { it.address == "10.0.0.9" })
        assertEquals(tv.id, tv.updated(moved).id)
        // An infrared remote has no address, and keeps none.
        val withRemote = tv.copy(ways = tv.ways + Gadget("ir:1", Way.INFRARED, GadgetKind.TV, "", 0))
        assertEquals("", withRemote.updated(moved).ways.last().address)
    }

    @Test
    fun `mixes colours`() {
        for (rgb in listOf(0xFF0000, 0x00FF00, 0x0000FF, 0xFF8000, 0x80FFFF)) Paint.hsv(rgb).let { (hue, saturation, value) -> assertEquals(rgb, Paint.rgb(hue, saturation, value)) }
        assertEquals(0f, Paint.hsv(0xFFFFFF).second, 0f)
        assertTrue(Paint.blue(Paint.white(2700)) < 200 && Paint.blue(Paint.white(6500)) > 230)
    }
}
