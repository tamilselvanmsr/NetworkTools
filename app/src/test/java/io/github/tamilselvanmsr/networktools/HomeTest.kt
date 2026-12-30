package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.control.AcState
import io.github.tamilselvanmsr.networktools.core.control.ActiveScene
import io.github.tamilselvanmsr.networktools.core.control.Appliance
import io.github.tamilselvanmsr.networktools.core.control.AtTime
import io.github.tamilselvanmsr.networktools.core.control.CannotDo
import io.github.tamilselvanmsr.networktools.core.control.Choice
import io.github.tamilselvanmsr.networktools.core.control.Dial
import io.github.tamilselvanmsr.networktools.core.control.Doing
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Homing
import io.github.tamilselvanmsr.networktools.core.control.Host
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.Line
import io.github.tamilselvanmsr.networktools.core.control.OnArrival
import io.github.tamilselvanmsr.networktools.core.control.Scene
import io.github.tamilselvanmsr.networktools.core.control.SceneLook
import io.github.tamilselvanmsr.networktools.core.control.SceneStep
import io.github.tamilselvanmsr.networktools.core.control.Skills
import io.github.tamilselvanmsr.networktools.core.control.Touch
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.Whereabouts
import io.github.tamilselvanmsr.networktools.core.control.WishLine
import io.github.tamilselvanmsr.networktools.core.control.Wish
import io.github.tamilselvanmsr.networktools.core.lan.DeviceKind
import io.github.tamilselvanmsr.networktools.core.lan.Passage
import io.github.tamilselvanmsr.networktools.core.lan.PresenceBook
import io.github.tamilselvanmsr.networktools.core.lan.Present
import io.github.tamilselvanmsr.networktools.core.lan.Pulse
import io.github.tamilselvanmsr.networktools.core.lan.Resident
import io.github.tamilselvanmsr.networktools.core.lan.Stay
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.wifi.HomeMap
import io.github.tamilselvanmsr.networktools.core.wifi.Reception
import io.github.tamilselvanmsr.networktools.core.wifi.Spot
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.hypot
import kotlin.math.log10
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MINUTE = 60_000L

/** Scenes for several devices, and when they start by themselves. */
class ScenesTest {
    /** Writes down what it is told. */
    private class Told(skills: Skills, doing: Doing = Doing()) : Line(Gadget("test", Way.WIZ, GadgetKind.LIGHT, "192.168.1.20"), NetBinder.Default) {
        val orders = ArrayList<String>()

        init {
            can(skills)
            now { doing }
        }

        override fun open(host: Host) = Unit
        override fun power(on: Boolean) = orders.plusAssign(if (on) "on" else "off")
        override fun press(key: Key, touch: Touch) = orders.plusAssign(key.name)
        override fun turn(dial: Dial, value: Int) = orders.plusAssign("${dial.name} $value")
        override fun paint(rgb: Int) = orders.plusAssign("paint $rgb")
        override fun choose(choice: Choice) = orders.plusAssign("choose ${choice.id}")
        override fun switch(part: String, on: Boolean) = orders.plusAssign("$part $on")
        override fun show(link: String) = orders.plusAssign("show $link")
        override fun cool(state: AcState) = orders.plusAssign("cool ${state.write()}")
    }

    private val lamp = Appliance("lamp", listOf(Gadget("lamp", Way.WIZ, GadgetKind.LIGHT, "192.168.1.20", name = "Desk lamp")))
    private val bulb = Skills(setOf(Key.POWER), switches = true, brightness = true, color = true, warmth = 2700..6500, choices = listOf(Choice("6", "Cosy", "Scenes")))
    private fun told(wish: Wish, skills: Skills, doing: Doing = Doing()) = Told(skills, doing).also(wish::perform).orders

    @Test
    fun `a light is remembered as it is and comes back like that`() {
        val wish = Wish.capture(lamp, Doing(on = true, brightness = 40, warmth = 2700), bulb)!!
        assertEquals("On · 2700 K · 40%", wish.describe())
        assertEquals(listOf("on", "WARMTH 2700", "BRIGHTNESS 40"), told(wish, bulb))
        val off = Wish.capture(lamp, Doing(on = false, brightness = 40, warmth = 2700), bulb)!!
        assertEquals("Off", off.describe())
        assertEquals("a light that is to be off gets no brightness, which would turn it on", listOf("off"), told(off, bulb))
        val cosy = Wish.capture(lamp, Doing(on = true, brightness = 70, scene = "6"), bulb)!!
        assertEquals("the effect comes last, since a colour would end it", listOf("on", "BRIGHTNESS 70", "choose 6"), told(cosy, bulb))
        assertNull("nothing is known, so there is nothing to keep", Wish.capture(lamp, Doing(), bulb))
    }

    @Test
    fun `nothing is asked for that the device cannot do any more`() {
        val wish = Wish("lamp", "Lamp", on = true, brightness = 300, color = 0xFF0000, warmth = 9000, speed = 9, volume = 20, position = 10, parts = mapOf("1" to true))
        assertEquals(listOf("on", "WARMTH 6500", "BRIGHTNESS 100"), told(wish, bulb))
        assertEquals(listOf("on"), told(wish, Skills(switches = true)))
        assertEquals(listOf("on", "SPEED 3"), told(wish, Skills(switches = true, speeds = 3)))
    }

    @Test
    fun `a device with one button for on and off never gets the opposite`() {
        val remote = Skills(setOf(Key.POWER, Key.VOLUME_UP))
        assertEquals("it is on already", emptyList<String>(), told(Wish("tv", "TV", on = true), remote, Doing(on = true)))
        assertEquals(listOf("POWER"), told(Wish("tv", "TV", on = false), remote, Doing(on = true)))
        assertEquals("it is off already", emptyList<String>(), told(Wish("tv", "TV", on = false), remote, Doing(on = false)))
        assertThrows(CannotDo::class.java) { told(Wish("tv", "TV", on = false), remote) }
        assertFalse(Wish.canTurn(remote, Doing()))
        assertTrue(Wish.canTurn(remote, Doing(on = false)))
        assertEquals("somebody has asked for exactly these buttons", listOf("POWER", "VOLUME_UP"), told(Wish("tv", "TV", keys = listOf(Key.POWER, Key.VOLUME_UP)), remote))
        assertEquals(listOf("POWER_OFF"), told(Wish("tv", "TV", on = false), Skills(setOf(Key.POWER, Key.POWER_ON, Key.POWER_OFF)), Doing(on = true)))
    }

    @Test
    fun `players air conditioners and strips with several sockets keep what matters`() {
        val player = Skills(setOf(Key.PLAY), volume = true, position = true, links = true)
        val music = Wish.capture(lamp, Doing(playing = true, volume = 25, position = 93), player)!!
        assertNull("nobody wants to have the 93rd second again", music.position)
        assertEquals(listOf("VOLUME 25"), told(music, player))
        val air = Skills(setOf(Key.POWER), switches = true, climate = 16..30)
        val cool = Wish.capture(lamp, Doing(climate = AcState(temperature = 22)), air)!!
        assertEquals("Cool · 22°", cool.describe())
        assertTrue(cool.wantsOn)
        assertEquals(listOf("cool 1 COOL 22 0 0"), told(cool, air))
        val strip = Skills(setOf(Key.POWER), switches = true, parts = listOf(Choice("1", "Left"), Choice("2", "Right")))
        val half = Wish.capture(lamp, Doing(on = true, parts = mapOf("1" to true, "2" to false)), strip)!!
        assertEquals("all on first would switch the wrong one on", listOf("1 true", "2 false"), told(half, strip))
        val blind = Skills(setOf(Key.UP, Key.DOWN), position = true)
        assertEquals(listOf("POSITION 60"), told(Wish.capture(lamp, Doing(position = 60), blind)!!, blind))
    }

    /** The page of a device, as somebody uses it to set what a scene does. */
    private class Editor(known: Skills, current: Doing = Doing(on = false), before: Wish = Wish("lamp", "Lamp", GadgetKind.LIGHT)) {
        var wish = before
        val device = Told(known, current)
        val line = WishLine(Gadget("test", Way.WIZ, GadgetKind.LIGHT, "192.168.1.20"), known, before, current, { wish = it }) { it(device) }
    }

    @Test
    fun `everything on the page of a device can be part of a scene`() {
        val page = Editor(bulb)
        page.line.choose(Choice("6", "Cosy", "Scenes"))
        page.line.turn(Dial.BRIGHTNESS, 55)
        assertEquals("On · Cosy · 55%", page.wish.describe())
        assertEquals("the page shows it", "6", page.line.state.value.scene)
        assertEquals("the lamp shows it as well", listOf("choose 6", "BRIGHTNESS 55"), page.device.orders)
        page.line.choose(Choice("6", "Cosy", "Scenes"))
        assertEquals("the same one again takes it away", "On · 55%", page.wish.describe())
        page.line.paint(0xFF0000)
        page.line.turn(Dial.WARMTH, 3000)
        assertEquals("white ends the colour", "On · 3000 K · 55%", page.wish.describe())
        page.line.press(Key.POWER)
        assertEquals("Off", page.wish.describe())
        page.line.press(Key.POWER)
        assertEquals(true, page.wish.on)
        assertFalse("nobody types in a scene", Editor(bulb.copy(text = true, pointer = true)).line.skills.value.let { it.text || it.pointer })
    }

    @Test
    fun `a light scene that is touched again ends`() {
        val lamp = Told(bulb, Doing(on = true, scene = "6"))
        lamp.leave(Choice("6", "Cosy"), Doing(warmth = 3000))
        lamp.leave(Choice("6", "Cosy"), Doing(color = 0xFF0000))
        lamp.leave(Choice("6", "Cosy"), Doing())
        assertEquals("back to what it was, or else to a warm white", listOf("WARMTH 3000", "paint ${0xFF0000}", "WARMTH 2700"), lamp.orders)
        val strip = Told(Skills(switches = true, color = true, choices = listOf(Choice("0", "Solid", "Effects"), Choice("9", "Rainbow", "Effects"))))
        strip.leave(Choice("9", "Rainbow"), Doing())
        assertEquals(listOf("choose 0"), strip.orders)
        val page = Editor(bulb)
        page.line.choose(Choice("6", "Cosy"))
        page.line.leave(Choice("6", "Cosy"), Doing())
        assertEquals("On", page.wish.describe())
    }

    @Test
    fun `buttons apps and the volume of a TV can be part of a scene`() {
        val tv = Skills(setOf(Key.POWER, Key.VOLUME_UP, Key.HDMI, Key.OK), volume = true, links = true, choices = listOf(Choice("yt", "YouTube", "Apps")))
        val page = Editor(tv, Doing(on = true, volume = 20))
        page.line.press(Key.HDMI)
        page.line.press(Key.OK)
        page.line.press(Key.VOLUME_UP)
        assertEquals("a value is worth more than one step", 22, page.wish.volume)
        page.line.choose(Choice("yt", "YouTube", "Apps"))
        page.line.show("https://example.org/film")
        assertEquals(listOf("YouTube", "Volume 22", "“HDMI”", "“OK”", "Plays https://example.org/film"), page.wish.pieces().map { it.first })
        assertEquals(listOf(Key.OK), page.wish.pieces()[2].second.keys)
        assertEquals(page.wish, Wish.fromJson(page.wish.toJson()))
        assertThrows(CannotDo::class.java) { page.line.turn(Dial.POSITION, 90) }
        val blind = Editor(Skills(setOf(Key.POWER)), Doing())
        blind.line.press(Key.POWER)
        assertEquals("nobody can tell what it would do", listOf(Key.POWER), blind.wish.keys)
    }

    @Test
    fun `air conditioners fans and strips are set on their own pages too`() {
        val air = Editor(Skills(setOf(Key.POWER), switches = true, climate = 16..30), Doing(climate = AcState(on = false, temperature = 25)))
        air.line.cool(AcState(temperature = 21, fan = 2, swing = true))
        assertEquals("Cool · 21° · Fan 2 · Swing", air.wish.describe())
        air.line.press(Key.POWER)
        assertEquals("Off", air.wish.describe())
        val fan = Editor(Skills(setOf(Key.POWER), switches = true, speeds = 6))
        fan.line.turn(Dial.SPEED, 3)
        assertEquals("On · Speed 3", fan.wish.describe())
        fan.line.turn(Dial.SPEED, 0)
        assertEquals("Off", fan.wish.describe())
        val strip = Editor(Skills(setOf(Key.POWER), switches = true, parts = listOf(Choice("1", "Left"), Choice("2", "Right"))), Doing(on = true, parts = mapOf("1" to true, "2" to true)))
        strip.line.switch("2", false)
        assertEquals(mapOf("1" to true, "2" to false), strip.wish.parts)
    }

    @Test
    fun `a second touch puts everything back`() {
        val scene = Scene("a", "Film", wishes = listOf(Wish("lamp", "Lamp", on = true, brightness = 20), Wish("tv", "TV", on = true), Wish("fan", "Fan", keys = listOf(Key.POWER)), Wish("plug", "Plug", on = false), Wish("box", "Box", keys = listOf(Key.HDMI))))
        val active = ActiveScene.parse(ActiveScene.write(mapOf("a" to ActiveScene(1_000, listOf(Wish("lamp", "Lamp", on = true, brightness = 90))))), 2_000).getValue("a")
        assertEquals(90, active.back(scene.wishes[0])!!.brightness)
        assertEquals("the scene turned it on", false, active.back(scene.wishes[1])!!.on)
        assertEquals("the same button goes both ways", listOf(Key.POWER), active.back(scene.wishes[2])!!.keys)
        assertNull("nobody knows whether it was on", active.back(scene.wishes[3]))
        assertNull(active.back(scene.wishes[4]))
        assertEquals("the next evening it starts anew", emptyMap<String, ActiveScene>(), ActiveScene.parse(ActiveScene.write(mapOf("a" to active)), 1_000 + ActiveScene.LASTS + 1))
        assertTrue("somebody has turned the lamp on since", Wish("lamp", "Lamp", on = false).isOver(Doing(on = true)))
        assertFalse("a dimmed lamp is still part of the scene", scene.wishes[0].isOver(Doing(on = true, brightness = 5)))
        assertFalse("silence proves nothing", scene.wishes[1].isOver(Doing()))
    }

    @Test
    fun `scenes survive being written down`() {
        val scene = Scene(
            "a", "Film night", SceneLook.FILM,
            listOf(
                Wish("lamp", "Lamp", GadgetKind.LIGHT, on = true, brightness = 20, color = 0x112233, choice = Choice("6", "Cosy", "Scenes"), parts = mapOf("1" to true, "2" to false)), Wish("tv", "TV", GadgetKind.TV, keys = listOf(Key.POWER, Key.HDMI)),
                Wish("air", "Air", GadgetKind.AIR, climate = AcState(temperature = 21)), Wish("fan", "Fan", on = false),
            ),
            AtTime(20 * 60 + 15, setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)), OnArrival("01:02:03:04:05:06", "Home", 17 * 60, 60),
        )
        assertEquals(listOf(scene, Scene("b", "Empty")), Scene.parse(Scene.write(listOf(scene, Scene("b", "Empty")))))
        assertEquals(emptyList<Scene>(), Scene.parse("no list"))
        assertEquals("a broken one does not take the others along", listOf("b"), Scene.parse("""[{"name":"no id"},{"id":"b","look":"SOMETHING NEW","wishes":[{},{"device":"x","keys":["NO_SUCH_KEY"]}],"at":{"minute":99999}}]""").map { it.id })
        assertEquals(2, scene.without("tv").with(Wish("lamp", "Lamp", on = false)).without("air").wishes.size)
    }

    @Test
    fun `the clock starts a scene on the right days`() {
        val berlin = ZoneId.of("Europe/Berlin")
        // A Wednesday.
        val now = ZonedDateTime.of(2025, 1, 15, 20, 0, 0, 0, berlin)
        assertEquals(now.withHour(20).withMinute(30), AtTime(20 * 60 + 30).next(now))
        assertEquals("what is now has already begun", now.plusDays(1), AtTime(20 * 60).next(now))
        assertEquals(now.plusDays(2).withHour(7), AtTime(7 * 60, setOf(DayOfWeek.FRIDAY)).next(now))
        assertEquals("once a week, and today it is too late", now.plusDays(7).withHour(7), AtTime(7 * 60, setOf(DayOfWeek.WEDNESDAY)).next(now))
        val spring = ZonedDateTime.of(2025, 3, 29, 12, 0, 0, 0, berlin)
        assertEquals("half past two does not exist that night", 3, AtTime(2 * 60 + 30).next(spring).hour)
        val scenes = listOf(Scene("a", "A", at = AtTime(21 * 60)), Scene("b", "B", at = AtTime(21 * 60)), Scene("c", "C", at = AtTime(22 * 60)), Scene("d", "D"))
        assertEquals(listOf("a", "b"), Scene.next(scenes, now)!!.second.map { it.id })
        assertNull(Scene.next(listOf(Scene("d", "D")), now))
    }

    @Test
    fun `coming home is more than losing the Wi-Fi for a moment`() {
        val home = setOf("home")
        fun Whereabouts.at(place: String, minute: Long) = moved(home, place, minute * MINUTE)
        val begin = Whereabouts().at("home", 1000)
        assertEquals("the app has only just learned about it", "", begin.first)
        val dropped = begin.second.at("", 1010).second.at("home", 1012)
        assertEquals("", dropped.first)
        val away = dropped.second.at("", 1020).second.at("office", 1100).second
        val back = Whereabouts.parse(away.toJson()).at("home", 1200)
        assertEquals("home", back.first)
        assertEquals("only once", "", back.second.at("home", 1201).first)
        assertEquals("a restart of the phone at home is no arrival", "", Whereabouts.parse(back.second.toJson()).at("home", 5000).first)
        val evening = OnArrival("home", "Home", 17 * 60, 1 * 60)
        assertTrue(evening.isWithin(23 * 60) && evening.isWithin(30) && !evening.isWithin(12 * 60) && !evening.isWithin(60))
        assertTrue(OnArrival("home", "Home").isWithin(6 * 60) && !OnArrival("home", "Home").isWithin(3 * 60))
    }

    @Test
    fun `the outcome names who did not follow`() {
        fun step(title: String, state: SceneStep.State) = SceneStep(title, title, state)
        assertEquals("1 of 2 done", SceneStep.sum(listOf(step("Lamp", SceneStep.State.DONE), step("TV", SceneStep.State.WAITING))))
        assertEquals("All 2 have answered", SceneStep.sum(listOf(step("Lamp", SceneStep.State.DONE), step("Fan", SceneStep.State.DONE))))
        assertEquals("1 of 2 done, but not TV", SceneStep.sum(listOf(step("Lamp", SceneStep.State.DONE), step("TV", SceneStep.State.SILENT))))
        assertEquals("None of them followed", SceneStep.sum(listOf(step("Lamp", SceneStep.State.FAILED), step("TV", SceneStep.State.SILENT))))
        assertEquals("", SceneStep.sum(emptyList()))
    }
}

/** The way to a device by the strength of its signal. */
class HomingTest {
    @Test
    fun `walking towards a device is warmer and away from it colder`() {
        val homing = Homing()
        assertEquals(Homing.Trend.SEARCHING, homing.lead(0).trend)
        var time = 0L
        fun walk(signals: List<Int>) = signals.forEach { homing.hear(it, time).also { time += 500 } }
        // It jumps up and down as it does in a real room.
        walk(List(12) { -85 + listOf(0, 5, -6, 3)[it % 4] })
        val far = homing.lead(time)
        assertEquals(Homing.Trend.STEADY, far.trend)
        walk(List(14) { -85 + it * 2 + listOf(0, 4, -4)[it % 3] })
        val near = homing.lead(time)
        assertEquals(Homing.Trend.WARMER, near.trend)
        assertTrue(near.closeness!! > far.closeness!! + 0.2f)
        walk(List(14) { -57 - it * 2 + listOf(0, 4, -4)[it % 3] })
        assertEquals(Homing.Trend.COLDER, homing.lead(time).trend)
        assertTrue(homing.lead(time).best!! > homing.lead(time).signal!!)
        val lost = homing.lead(time + Homing.SILENCE + 1_000)
        assertEquals(Homing.Trend.LOST, lost.trend)
        assertNull(lost.closeness)
    }

    @Test
    fun `one stray message changes little and nonsense nothing`() {
        val homing = Homing()
        repeat(10) { homing.hear(-80, it * 400L) }
        homing.hear(-45, 4_000)
        assertTrue(homing.lead(4_000).signal!! <= -76)
        homing.hear(127, 4_400)
        homing.hear(-30, 3_000)
        assertEquals(4_000, homing.lead(4_100).heardAt)
    }

    @Test
    fun `the beat gets faster on the way`() {
        val beats = (0..10).map { Homing.rest(it / 10f) }
        assertEquals(beats.sortedDescending(), beats)
        assertTrue(beats.first() in 1_200..1_400 && beats.last() in 90..130)
        assertEquals(0f, Homing.closeness(-120.0))
        assertEquals(1f, Homing.closeness(-20.0))
        assertEquals(4, listOf(0.1f, 0.5f, 0.7f, 0.95f).map(Homing::hint).toSet().size)
    }
}

/** Who comes and who leaves. */
class PresenceTest {
    private val phone = Present("192.168.1.31", "AA:BB:CC:01:02:03", "Phone of Ada", DeviceKind.PHONE)
    private val tv = Present("192.168.1.40", "AA:BB:CC:01:02:04", "TV")
    private var now = 1_000_000_000L
    private var book = PresenceBook().at("home", "Home")

    /** @return what a notification would say */
    private fun look(vararg present: Present, after: Long = 2): List<String> {
        now += after * MINUTE
        val (next, news) = book.look(present.toList(), now)
        book = PresenceBook.parse(next.toJson())
        assertEquals(next, book)
        return news.map { it.title + if (it.isHere) " came" else " left" }
    }

    @Test
    fun `every device that comes or goes is news`() {
        assertEquals("on the first look, everybody is new, which tells nobody anything", emptyList<String>(), look(phone))
        assertEquals(listOf("TV came"), look(phone, tv))
        assertEquals(emptyList<String>(), look(phone, tv))
        val last = now
        assertEquals("a phone that sleeps answers nobody for a while", emptyList<String>(), look(tv) + look(tv) + look(tv))
        assertEquals(listOf("Phone of Ada left"), look(tv))
        assertEquals("it left when it was last heard", last, book.passages.first().time)
        assertEquals(last, book.find("AA:BB:CC:01:02:03")!!.since)
        assertEquals("only once", emptyList<String>(), look(tv))
        assertEquals(listOf("Phone of Ada came"), look(phone, tv))
        assertEquals(3, book.passages.size)
    }

    @Test
    fun `a phone that only sleeps never leaves`() {
        look(phone, tv)
        repeat(20) {
            assertEquals(emptyList<String>(), look(tv) + look(tv) + look(phone, tv))
        }
        assertEquals(emptyList<Any>(), book.passages)
        assertEquals("three looks within a minute are no proof either", emptyList<String>(), look(phone, tv) + look(tv, after = 0) + look(tv, after = 0) + look(tv, after = 1))
    }

    @Test
    fun `nobody is blamed for what happened while nobody was looking`() {
        look(phone, tv)
        assertEquals("the owner was out for a day with this phone", emptyList<String>(), look(tv, Present("192.168.1.50", "AA:BB:CC:01:02:09", "Tablet"), after = 1_440))
        assertFalse(book.passages.first().isSeen)
        assertEquals("the tablet was there to be seen, and the phone was not", listOf("Tablet left"), look(tv) + look(tv) + look(tv) + look(tv))
        val gone = book.find("AA:BB:CC:01:02:03")!!
        assertFalse(gone.isHere)
        assertEquals("nobody knows since when", 0, gone.since)
    }

    @Test
    fun `single devices can be kept quiet and named`() {
        look(phone, tv)
        book = book.edited("AA:BB:CC:01:02:04") { it.copy(tells = false) }.edited("AA:BB:CC:01:02:03") { it.copy(label = "Ada") }
        assertEquals(emptyList<String>(), look() + look() + look())
        assertEquals(listOf("Ada left"), look())
        assertEquals("it is still written down", 2, book.passages.size)
        assertTrue(book.find("AA:BB:CC:01:02:03")!!.isPerson)
        book = book.edited("AA:BB:CC:01:02:03") { it.copy(chosen = false) }
        look(phone)
        assertFalse("the owner knows better", book.find("AA:BB:CC:01:02:03")!!.isPerson)
        book = book.without("AA:BB:CC:01:02:04")
        assertEquals("what is left is about the phone", setOf("AA:BB:CC:01:02:03"), book.passages.map { it.key }.toSet())
    }

    @Test
    fun `a device keeps its entry when its address changes or its hardware address turns up later`() {
        look(phone, tv, Present("192.168.1.60", null, "Lamp"))
        assertEquals(emptyList<String>(), look(phone.copy(ip = "192.168.1.99"), tv.copy(mac = null), Present("192.168.1.60", "AA:BB:CC:01:02:06", "Lamp")))
        assertEquals(setOf("AA:BB:CC:01:02:03", "AA:BB:CC:01:02:04", "AA:BB:CC:01:02:06"), book.residents.map { it.key }.toSet())
        assertEquals("192.168.1.99", book.find("AA:BB:CC:01:02:03")!!.ip)
        val extender = "AA:BB:CC:01:02:0A"
        assertEquals("two behind an extender are still two", 2, look(phone, tv, Present("192.168.1.70", extender, "One"), Present("192.168.1.71", extender, "Two")).size)
    }

    @Test
    fun `an instant watch notices within seconds and learns who only sleeps`() {
        fun tick(vararg present: Present, seconds: Long = 2): List<String> {
            now += seconds * 1_000
            val (next, news) = book.look(present.toList(), now, isInstant = true)
            book = next
            return news.map { it.title + if (it.isHere) " came" else " left" }
        }
        tick(phone, tv)
        assertEquals("one lost answer is nothing", emptyList<String>(), tick(tv) + tick(phone, tv))
        val left = generateSequence { tick(tv) }.takeWhile { it.isEmpty() }.count()
        assertTrue("after $left looks", left * 2 in 6..10)
        assertEquals("nobody waits for this one", listOf("Phone of Ada came"), tick(phone, tv))
        val again = generateSequence { tick(tv) }.takeWhile { it.isEmpty() }.count()
        assertTrue("it was back at once, so it gets longer: $again looks", again > left)
        repeat(20) {
            tick(tv, seconds = 20)
            tick(phone, tv)
        }
        val longest = generateSequence { tick(tv) }.takeWhile { it.isEmpty() }.count()
        assertTrue("but never longer than a minute: $longest looks", longest * 2 <= 62)
        assertEquals(book, PresenceBook.parse(book.toJson()))
    }

    @Test
    fun `the list of neighbours cannot keep a device that has left`() {
        val pulse = Pulse()
        val tv = "192.168.1.40"
        val pc = "192.168.1.41"
        assertEquals(setOf(tv, pc), pulse.round(setOf(tv), setOf(tv, pc), emptySet()))
        assertEquals("it answers pings, so silence counts although the list still has it", setOf(pc), pulse.round(emptySet(), setOf(tv, pc), emptySet()))
        assertEquals("one that never answers them counts as long as it is in the list", setOf(pc), pulse.round(emptySet(), null, emptySet()))
        assertEquals(emptySet<String>(), pulse.round(emptySet(), emptySet(), emptySet()))
        assertEquals("asleep, but its network card has just answered", setOf(tv), pulse.round(emptySet(), setOf(tv), emptySet()))
        assertEquals("it has announced itself", setOf(tv, "192.168.1.50"), pulse.round(setOf(tv), setOf(tv), setOf("192.168.1.50")))
        assertFalse(pulse.isCutOff("192.168.1.1", emptySet()))
        pulse.round(setOf("192.168.1.1"), null, emptySet())
        assertTrue("not even the router answers, so it is this phone that is cut off", pulse.isCutOff("192.168.1.1", emptySet()))
        assertFalse(pulse.isCutOff("192.168.1.1", setOf(tv)))
    }

    @Test
    fun `the timeline shows when somebody was at home`() {
        look(phone, tv)
        val begin = now
        repeat(5) { look(phone, tv, after = 10) }
        val left = now
        repeat(4) { look(tv, after = 10) }
        look(phone, tv, after = 10)
        val back = now
        look(phone, tv, after = 10)
        assertEquals(listOf(begin..left, back..now), book.spans("AA:BB:CC:01:02:03", begin, now))
        assertEquals(listOf(begin..now), book.spans("AA:BB:CC:01:02:04", begin, now))
        assertEquals(emptyList<LongRange>(), book.spans("nobody", begin, now))
    }

    @Test
    fun `each stay tells when it began and how long it was`() {
        val key = "AA:BB:CC:01:02:03"
        look(phone, tv)
        val begin = now
        repeat(6) { look(phone, tv, after = 10) }
        val left = now
        // Gone for an hour.
        repeat(6) { look(tv, after = 10) }
        look(phone, tv, after = 10)
        val back = now
        look(phone, tv, after = 10)
        val (current, before) = book.stays(key)
        assertEquals(Stay(back, null), current)
        assertEquals("it was there when the first look came, so nobody knows since when", Stay(begin, left, isSure = false), before)
        assertEquals(10 * MINUTE, current.length(now))
        assertEquals(60 * MINUTE, before.length(now))
        assertEquals("how long it was away, and how long it was here before that", listOf(back - left, null), book.passages.filter { it.key == key }.map(book::lasted))
        assertEquals("nothing is known from before", listOf(begin - 5 * MINUTE..begin), book.unknown(key, begin - 5 * MINUTE, now))
        assertEquals(listOf(Stay(begin, null, isSure = false)), book.stays("AA:BB:CC:01:02:04"))
    }

    @Test
    fun `a short break does not end a stay and does not fill the history`() {
        val key = "AA:BB:CC:01:02:03"
        fun event(minute: Long, isHere: Boolean) = Passage(key, "Phone", minute * MINUTE, isHere)
        val log = listOf(event(0, true), event(60, false), event(62, true), event(100, false), event(103, true), event(200, false), event(300, true))
        val book = PresenceBook("home", "Home", listOf(Resident(key, "192.168.1.31", "Phone", since = 300 * MINUTE)), log.reversed(), 310 * MINUTE)
        assertEquals(listOf(Stay(300 * MINUTE, null), Stay(0, 200 * MINUTE, breaks = 2)), book.stays(key))
        assertEquals(listOf(300L, 200L, 0L), book.history().map { it.time / MINUTE })
        assertEquals("the list says the same as the page of the device", listOf(100L, 200L, null), book.history().map { book.lasted(it)?.div(MINUTE) })
    }

    @Test
    fun `a day tells apart who was here and what nobody knows`() {
        val zone = ZoneId.of("Asia/Kolkata")
        val key = "AA:BB:CC:01:02:03"
        fun at(day: Int, hour: Int) = ZonedDateTime.of(2025, 1, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()
        val log = listOf(Passage(key, "TV", at(14, 7), true), Passage(key, "TV", at(14, 20), false))
        // Nobody watched from noon to four, while the TV was on before and after.
        val book = PresenceBook("home", "Home", listOf(Resident(key, "192.168.1.31", "TV", isHere = false, since = at(14, 20))), log.reversed(), at(15, 9), at(14, 2), listOf(at(14, 12)..at(14, 16)))
        val line = book.line(key, java.time.LocalDate.of(2025, 1, 14), at(15, 9), zone)
        assertEquals(listOf(at(14, 7)..at(14, 12), at(14, 16)..at(14, 20)), line.here)
        assertEquals(listOf(at(14, 0)..at(14, 2), at(14, 12)..at(14, 16)), line.unknown)
        assertEquals(9L, line.total / (60 * MINUTE))
        assertEquals(at(14, 2)..at(14, 7), line.away(at(14, 5), at(15, 9)))
        assertEquals("the evening goes until midnight", at(14, 20)..at(15, 0), line.away(at(14, 22), at(15, 9)))
        assertEquals(at(14, 0) to at(15, 0), line.from to line.until)
        val next = book.line(key, java.time.LocalDate.of(2025, 1, 15), at(15, 9), zone)
        assertEquals("what is still to come is nothing yet", emptyList<LongRange>() to emptyList<LongRange>(), next.here to next.unknown)
        assertTrue(book.line(key, java.time.LocalDate.of(2025, 1, 13), at(15, 9), zone).isBlank)
    }

    @Test
    fun `the days add up`() {
        val zone = ZoneId.of("Europe/Berlin")
        val key = "AA:BB:CC:01:02:03"
        fun at(day: Int, hour: Int) = ZonedDateTime.of(2025, 1, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()
        val log = listOf(Passage(key, "Phone", at(13, 20), true), Passage(key, "Phone", at(14, 8), false), Passage(key, "Phone", at(14, 18), true))
        val book = PresenceBook("home", "Home", listOf(Resident(key, "192.168.1.31", "Phone", since = at(14, 18))), log.reversed(), at(15, 9), at(13, 12))
        assertEquals(listOf(9L, 14L, 4L), book.days(key, at(15, 9), zone, 3).map { it.second / (60 * MINUTE) })
        assertEquals("2025-01-15", "${book.days(key, at(15, 9), zone, 3).first().first}")
    }

    @Test
    fun `nobody claims to know who is there when nobody looks`() {
        val hour = 3_600_000L
        val (book, _) = PresenceBook("h", "Home").look(listOf(Present("192.168.1.20", "AA:BB:CC:01:02:03", "Phone")), 100 * hour)
        assertTrue(book.isWatched(100 * hour + 5_000))
        assertEquals(100 * hour + 5_000, book.known(100 * hour + 5_000))
        assertTrue(!book.isWatched(103 * hour))
        assertEquals(100 * hour, book.known(103 * hour))
        assertTrue("the time since then is not known", (100 * hour)..(103 * hour) in book.unknown("AA:BB:CC:01:02:03", 90 * hour, 103 * hour))
        assertTrue(!PresenceBook().isWatched(hour))
    }

    @Test
    fun `times without a watch are known as such`() {
        look(phone)
        val last = now
        look(phone, after = 600)
        assertEquals(listOf(last..now), book.unknown("AA:BB:CC:01:02:03", last - MINUTE + MINUTE, now))
        assertEquals(DeviceKind.PHONE, book.residents.first().kind)
        look(phone.copy(kind = DeviceKind.TV))
        assertFalse("it has turned out to be a TV", book.residents.first().isPerson)
    }

    @Test
    fun `a router that restarts is one piece of news`() {
        val many = List(6) { Present("192.168.1.${100 + it}", "AA:BB:CC:01:02:1$it", "Device $it") }
        look(phone)
        book.look(many + phone, now + MINUTE).second.let { news ->
            assertEquals(6, news.size)
            assertEquals(listOf("6 devices have connected"), PresenceBook.tell(news).map { it.first })
            assertEquals(listOf("Device 0 has connected", "Device 1 has connected"), PresenceBook.tell(news.take(2)).map { it.first })
        }
        assertEquals(PresenceBook("other", "Other"), book.at("other", "Other"))
        assertEquals(PresenceBook(), PresenceBook.parse("nonsense"))
    }
}

/** The map of the Wi-Fi in a home. */
class HomeMapTest {
    /** Rooms as a router at this place would reach them through open air. */
    private fun home(router: Pair<Float, Float>, rooms: Map<String, Pair<Float, Float>>, loss: Map<String, Int> = emptyMap()) = HomeMap(
        "a", "Ground floor", "Home", rooms.map { (name, at) -> Spot(at.first, at.second, name, (-62 - 30 * log10(hypot(at.first - router.first, at.second - router.second).coerceAtLeast(0.08f)) - 12).toInt() - (loss[name] ?: 0)) }, router,
    )

    @Test
    fun `the picture agrees with what was measured and lies in between elsewhere`() {
        val map = HomeMap("a", "Home", spots = listOf(Spot(0.1f, 0.5f, "Kitchen", -40), Spot(0.9f, 0.5f, "Bedroom", -80)))
        assertEquals(-40.0, map.signalAt(0.1f, 0.5f)!!, 0.01)
        assertEquals(-60.0, map.signalAt(0.5f, 0.5f)!!, 0.5)
        assertTrue(map.signalAt(0.3f, 0.5f)!! in -60.0..-40.0)
        assertNull(HomeMap("b", "Empty").signalAt(0.5f, 0.5f))
        assertEquals(listOf("Bedroom" to -80, "Kitchen" to -40), map.rooms())
        assertEquals("measured again at the same place", 2, map.with(Spot(0.11f, 0.5f, "Kitchen", -45)).spots.size)
    }

    @Test
    fun `a router in the corner is better off in the middle`() {
        val rooms = mapOf("Hall" to (0.15f to 0.15f), "Kitchen" to (0.5f to 0.2f), "Living room" to (0.5f to 0.5f), "Bath" to (0.2f to 0.8f), "Bedroom" to (0.9f to 0.9f))
        val map = home(0.05f to 0.05f, rooms)
        val advice = map.advice()
        assertTrue(advice.title, advice.title.startsWith("Try the router"))
        assertNotNull(advice.target)
        val (x, y) = advice.target!!
        assertTrue("$x $y is nearer to the bedroom", hypot(x - 0.9f, y - 0.9f) < hypot(0.85f, 0.85f) - 0.2f)
        assertTrue(map.copy(router = null).advice().title.startsWith("Bedroom"))
    }

    @Test
    fun `one room behind thick walls wants an access point and a good home nothing`() {
        val rooms = mapOf("Hall" to (0.45f to 0.5f), "Kitchen" to (0.2f to 0.3f), "Living room" to (0.8f to 0.3f), "Office" to (0.2f to 0.75f), "Cellar" to (0.8f to 0.75f))
        val map = home(0.5f to 0.5f, rooms, loss = mapOf("Cellar" to 25))
        assertEquals("A second access point would help", map.advice().title)
        assertTrue("Cellar" in map.advice().text)
        val good = HomeMap("a", "Home", spots = rooms.map { (name, at) -> Spot(at.first, at.second, name, -52) })
        assertEquals("Your Wi-Fi reaches everywhere", good.advice().title)
        assertEquals("Measure 3 more places", HomeMap("a", "Home", spots = good.spots.take(1)).advice().title)
    }

    @Test
    fun `maps survive being written down`() {
        val map = home(0.25f to 0.5f, mapOf("Hall" to (0.5f to 0.75f))).let { it.copy(spots = it.spots + Spot(0.125f, 0.25f, "", -70, 400, 3.5, "01:02:03:04:05:06", 5)) }
        assertEquals(listOf(map), HomeMap.parse(HomeMap.write(listOf(map))))
        assertEquals(emptyList<HomeMap>(), HomeMap.parse("nonsense"))
        assertEquals(listOf(Reception.STRONG, Reception.GOOD, Reception.WEAK, Reception.POOR), listOf(-50, -60, -70, -80).map(Reception::of))
        assertEquals("Unnamed place", map.rooms().first { it.second == -70 }.first)
    }
}
