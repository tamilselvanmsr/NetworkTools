package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.control.Doing
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Host
import io.github.tamilselvanmsr.networktools.core.control.Journal
import io.github.tamilselvanmsr.networktools.core.control.JournalLine
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.Line
import io.github.tamilselvanmsr.networktools.core.control.Note
import io.github.tamilselvanmsr.networktools.core.control.ProtoReader
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.ToldLine
import io.github.tamilselvanmsr.networktools.core.control.Touch
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.YeelightLine
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the developer log writes down, and above all what it does not. */
class JournalTest {
    private fun lines(place: String): List<JournalLine> = Journal.all().filter { it.place == place }

    @Test
    fun `keeps passwords and keys out`() {
        for (text in listOf("""{"token":"abcdef123"}""", """{"client-key" : "abcdef123"}""", """{"method":"login","params":{"password":"abcdef123"}}""", "GET /x?token=abcdef123&y=1", "Authorization: Basic abcdef123", "Cookie: a=abcdef123", "x-auth-token: abcdef123")) {
            val clean = Journal.clean(text)
            assertFalse(clean, "abcdef123" in clean)
        }
        assertFalse("Philips Hue has its key in the address", "dGhpc2lzYWtleQ1234567890" in Journal.clean("GET /api/dGhpc2lzYWtleQ1234567890/lights"))
        val harmless = """{"method":"setPilot","params":{"dimming":40}}"""
        assertEquals("What is no secret stays as it is", harmless, Journal.clean(harmless))
    }

    @Test
    fun `takes a secret out of what is written already`() {
        val place = "192.0.2.10"
        Journal.sent(place, "HTTP 80", "Login") { "user anna, words correct horse battery" }
        Journal.sent(place, "HTTP 80", "Again") { Journal.hex("correct horse battery".toByteArray()) }
        Journal.hide("correct horse battery")
        Journal.sent(place, "HTTP 80", "Later") { "correct horse battery" }
        assertTrue(lines(place).size == 3)
        assertTrue(lines(place).none { "correct horse" in it.detail || "63 6F 72 72 65 63 74" in it.detail })
        // Short words would tear holes into everything.
        Journal.hide("on")
        Journal.sent(place, "HTTP 80", "Turn on") { "on" }
        assertEquals("on", lines(place).last().detail)
    }

    /** Sends what it is told to a journal of its own, as real lines do. */
    private class Speaking(gadget: Gadget) : Line(gadget, NetBinder.Default) {
        init {
            can(Skills(keys = setOf(Key.MUTE)))
        }

        override fun open(host: Host) = Unit
        override fun press(key: Key, touch: Touch) = Journal.sent(gadget.address, "UDP 1", "code") { key.name }
        override fun type(text: String) = Journal.sent(gadget.address, "UDP 1", "text $text") { text }
        override fun refresh() = Journal.sent(gadget.address, "UDP 1", "How are you?")
    }

    @Test
    fun `writes down orders, but not what somebody types`() {
        val gadget = Gadget("speaking", Way.WIZ, GadgetKind.TV, "192.0.2.11", name = "Bedroom TV")
        Journal.call(gadget.address, gadget.title)
        val line = ToldLine(Speaking(gadget))
        line.press(Key.MUTE, Touch.TAP)
        line.type("my secret")
        line.refresh()
        val told = lines("192.0.2.11")
        assertEquals(listOf(Note.ORDER, Note.SENT, Note.ORDER, Note.SENT, Note.SENT), told.map { it.kind })
        assertEquals("Bedroom TV (192.0.2.11)", told[0].who)
        assertEquals("MUTE", told[1].detail)
        assertEquals("Type 9 characters", told[2].title)
        assertTrue(told.none { "secret" in it.title && "my" in it.title || "my secret" in it.detail })
        assertTrue("Regular questions can be left out", told[4].isRoutine && told.take(4).none { it.isRoutine })
        assertEquals("What the line can do is still known", setOf(Key.MUTE), line.skills.value.keys)
        assertEquals(Doing(), line.state.value)
    }

    @Test
    fun `writes down exactly what goes over the line`() {
        val lamp = FakeLine("127.0.0.31") { socket ->
            val reader = socket.getInputStream().bufferedReader()
            while (true) {
                val question = reader.readLine() ?: break
                val id = Regex(""""id":(\d+)""").find(question)?.groupValues?.get(1) ?: "0"
                socket.getOutputStream().write("""{"id":$id,"result":["on","50"]}""".plus("\r\n").toByteArray())
            }
        }
        lamp.use {
            YeelightLine(gadget(Way.YEELIGHT, lamp.port, "127.0.0.31"), NetBinder.Default).use { line ->
                line.open(Person())
                line.power(false)
            }
        }
        val told = lines("127.0.0.31")
        assertTrue("The port is there", told.all { "${lamp.port}" in it.path })
        assertTrue("What was sent", told.any { it.kind == Note.SENT && "set_power" in it.detail && "off" in it.detail })
        assertTrue("What came back", told.any { it.kind == Note.HEARD && "result" in it.detail })
    }

    @Test
    fun `shows bytes so that a person can read them`() {
        assertEquals("hello", Journal.show("hello".toByteArray()))
        val mixed = Journal.show(bytes(1, 2, 0x4C, 0x69, 0x76, 0x69, 0x6E, 0x67, 0xFF))
        assertTrue(mixed, mixed.startsWith("9 bytes: 01 02 4C 69") && "Text in it: Living" in mixed)
        // Field 1 is a number, and field 2 a message with a word in it.
        assertEquals("""1 = 150, 2 = {1 = "tv"}""", ProtoReader(bytes(0x08, 0x96, 0x01, 0x12, 0x04, 0x0A, 0x02, 0x74, 0x76)).describe())
        val line = JournalLine(1, 0, Note.SENT, "192.0.2.12", "Lamp", "UDP 38899", "Order", "one\ntwo", isRoutine = false)
        assertEquals("12:00  →  Lamp (192.0.2.12) · UDP 38899  Order\n      one\n      two", line.write("12:00"))
    }

    @Test
    fun `can be paused, and does not grow without end`() {
        val place = "192.0.2.13"
        Journal.isOn = false
        try {
            Journal.step(place, "", "Not written")
        } finally {
            Journal.isOn = true
        }
        assertTrue(lines(place).isEmpty())
        val before = Journal.version.value
        repeat(2_100) { Journal.step(place, "", "Line $it") }
        // Another test may still have somebody who says goodbye.
        assertTrue(Journal.version.value >= before + 2_100)
        assertEquals("Line 2099", lines(place).last().title)
        assertTrue(Journal.all().size <= 2_000)
        assertEquals("Every line has a number of its own", Journal.all().size, Journal.all().distinctBy { it.number }.size)
    }
}
