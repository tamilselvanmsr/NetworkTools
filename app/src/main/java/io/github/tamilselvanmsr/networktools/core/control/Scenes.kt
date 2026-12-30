package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import org.json.JSONArray
import org.json.JSONObject

/**
 * How one device is to be in a scene. What is null stays as it is.
 *
 * @param device the id of its [Appliance]
 * @param title what it was called when the scene was made, for the day when it is gone
 * @param on false turns it off and leaves the rest alone
 * @param keys buttons to press one after the other
 * @param link what to play or to open
 */
data class Wish(
    val device: String, val title: String, val kind: GadgetKind = GadgetKind.OTHER, val on: Boolean? = null, val volume: Int? = null, val brightness: Int? = null, val color: Int? = null, val warmth: Int? = null,
    val speed: Int? = null, val position: Int? = null, val choice: Choice? = null, val parts: Map<String, Boolean> = emptyMap(), val climate: AcState? = null, val keys: List<Key> = emptyList(), val link: String = "",
) {
    /** Whether it asks for anything at all. */
    val isEmpty: Boolean get() = on == null && volume == null && brightness == null && color == null && warmth == null && speed == null && position == null && choice == null && parts.isEmpty() && climate == null && keys.isEmpty() && link.isEmpty()

    /** Whether the device has to be awake for it. */
    val wantsOn: Boolean get() = on == true || climate?.on == true

    /** In a few words, such as "On · 40%". */
    fun describe(): String = pieces().joinToString(" · ") { it.first }.ifEmpty { "Nothing yet" }

    /** Everything it asks for in words, each with what is left without it. */
    fun pieces(): List<Pair<String, Wish>> {
        val air = climate
        if (air != null) return listOf((if (air.on) listOfNotNull(air.mode.label, "${air.temperature}°", if (air.fan > 0) "Fan ${air.fan}" else null, if (air.swing) "Swing" else null).joinToString(" · ") else "Off") to copy(climate = null))
        if (on == false) return listOf("Off" to copy(on = null))
        val all = ArrayList<Pair<String, Wish>>()
        if (on == true) all += "On" to copy(on = null)
        choice?.let { all += it.title to copy(choice = null) }
        if (color != null && choice == null) all += "Colour" to copy(color = null)
        if (warmth != null && choice == null) all += "$warmth K" to copy(warmth = null)
        brightness?.let { all += "$it%" to copy(brightness = null) }
        speed?.let { all += "Speed $it" to copy(speed = null) }
        position?.let { all += "Open $it%" to copy(position = null) }
        volume?.let { all += "Volume $it" to copy(volume = null) }
        if (parts.isNotEmpty()) all += "${parts.values.count { it }} of ${parts.size} parts on" to copy(parts = emptyMap())
        keys.forEachIndexed { index, key -> all += "“${key.label}”" to copy(keys = keys.filterIndexed { at, _ -> at != index }) }
        if (link.isNotEmpty()) all += "Plays $link" to copy(link = "")
        return all
    }

    /** Whether the device is certainly not like this any more. Only on and off count: whoever dims a lamp has not ended the scene. */
    fun isOver(doing: Doing): Boolean = if (climate != null) doing.climate?.let { it.on != climate.on } == true else on != null && doing.on != null && on != doing.on

    /** What undoes it when nobody knows how the device was before. Null when nothing does. */
    fun opposite(): Wish? {
        val plain = Wish(device, title, kind)
        return when {
            climate != null -> plain.copy(climate = climate.copy(on = !climate.on))
            wantsOn -> plain.copy(on = false)
            Key.POWER in keys -> plain.copy(keys = listOf(Key.POWER))
            Key.POWER_ON in keys -> plain.copy(keys = listOf(Key.POWER_OFF))
            Key.POWER_OFF in keys -> plain.copy(keys = listOf(Key.POWER_ON))
            else -> null
        }
    }

    /** How the device looks to its page once this has been done. @param now how it is */
    fun over(now: Doing): Doing = now.copy(
        on = on ?: now.on, volume = volume ?: now.volume, brightness = brightness ?: now.brightness, color = if (warmth != null || choice != null) null else color ?: now.color, warmth = if (color != null || choice != null) null else warmth ?: now.warmth,
        speed = if (on == false) 0 else speed ?: now.speed, position = position ?: now.position, scene = if (choice != null) choice.id else if (color != null || warmth != null) "" else now.scene, source = choice?.title ?: now.source, parts = now.parts + parts,
        climate = climate ?: now.climate,
    )

    /** Makes the device be like this. It asks for less than it could where that is safer: nothing is pressed that could do the opposite. */
    fun perform(line: Line) {
        val skills = line.skills.value
        if (climate != null && skills.climate != null) return line.cool(climate.copy(temperature = climate.temperature.coerceIn(skills.climate)))
        if (on != null) turn(line, on)
        if (on == false) return
        if (warmth != null && skills.warmth != null) line.turn(Dial.WARMTH, warmth.coerceIn(skills.warmth)) else if (color != null && skills.color) line.paint(color)
        if (brightness != null && skills.brightness) line.turn(Dial.BRIGHTNESS, brightness.coerceIn(1, 100))
        if (speed != null && skills.speeds > 0) line.turn(Dial.SPEED, speed.coerceIn(1, skills.speeds))
        if (position != null && skills.position) line.turn(Dial.POSITION, position.coerceIn(0, 100))
        for ((part, isOn) in parts) if (skills.parts.any { it.id == part }) line.switch(part, isOn)
        // An effect ends as soon as a light gets a colour, and another input may bring a volume of its own.
        if (choice != null) line.choose(skills.choices.firstOrNull { it.id == choice.id } ?: choice)
        if (volume != null && skills.volume) line.turn(Dial.VOLUME, volume.coerceIn(0, 100))
        keys.forEachIndexed { index, key ->
            if (index > 0) Thread.sleep(BETWEEN)
            line.press(key)
        }
        if (link.isNotEmpty()) line.show(link)
    }

    fun toJson(): JSONObject = JSONObject().put("device", device).put("link", link.ifEmpty { null }).put("title", title).put("kind", kind.name).put("on", on).put("volume", volume).put("brightness", brightness).put("color", color).put("warmth", warmth).put("speed", speed).put("position", position)
        .put("choice", choice?.let { JSONObject().put("id", it.id).put("title", it.title).put("group", it.group) }).put("climate", climate?.write())
        .put("parts", if (parts.isEmpty()) null else JSONObject(parts)).put("keys", if (keys.isEmpty()) null else JSONArray(keys.map { it.name }))

    companion object {
        private const val BETWEEN = 350L

        fun fromJson(json: JSONObject): Wish? {
            fun number(name: String) = if (json.has(name)) json.optInt(name) else null
            val parts = json.optJSONObject("parts")
            val keys = json.optJSONArray("keys")
            return Wish(
                json.optString("device").ifEmpty { return null }, json.optString("title"), GadgetKind.entries.firstOrNull { it.name == json.optString("kind") } ?: GadgetKind.OTHER, if (json.has("on")) json.optBoolean("on") else null,
                number("volume"), number("brightness"), number("color"), number("warmth"), number("speed"), number("position"), json.optJSONObject("choice")?.let { Choice(it.optString("id"), it.optString("title"), it.optString("group")) },
                parts?.keys()?.asSequence()?.associateWith { parts.optBoolean(it) }.orEmpty(), AcState.parse(json.optString("climate")),
                if (keys == null) emptyList() else (0..<keys.length()).mapNotNull { index -> Key.entries.firstOrNull { it.name == keys.optString(index) } }, json.optString("link"),
            )
        }

        /** Whether a device can be turned on and off so that it is sure to end up as wanted. */
        fun canTurn(skills: Skills, doing: Doing): Boolean = skills.switches || skills.climate != null || Key.POWER_ON in skills.keys && Key.POWER_OFF in skills.keys || Key.POWER in skills.keys && (doing.on ?: doing.climate?.on) != null

        private fun turn(line: Line, wanted: Boolean) {
            val skills = line.skills.value
            val on = line.state.value.on ?: line.state.value.climate?.on
            val key = if (wanted) Key.POWER_ON else Key.POWER_OFF
            when {
                skills.switches -> line.power(wanted)
                key in skills.keys -> line.press(key)
                on == wanted -> Unit
                on != null -> line.press(Key.POWER)
                else -> throw CannotDo("It does not say whether it is on, so the scene left it alone")
            }
        }

        /** A device as it is right now. Null when it does not say enough. */
        fun capture(appliance: Appliance, doing: Doing, skills: Skills): Wish? {
            val plain = Wish(appliance.id, appliance.title, appliance.kind)
            if (doing.climate != null && skills.climate != null) return plain.copy(climate = doing.climate)
            if (doing.on == false) return if (canTurn(skills, doing)) plain.copy(on = false) else null
            val choice = skills.choices.firstOrNull { it.id == doing.scene && doing.scene.isNotEmpty() } ?: skills.choices.firstOrNull { it.title == doing.source && doing.source.isNotEmpty() }
            // For a player, the position is the second that it is at, which nobody wants to have again.
            val isPlayer = skills.volume || skills.links
            val isMixed = doing.parts.size > 1 && doing.parts.values.toSet().size > 1
            return plain.copy(
                on = true.takeIf { doing.on == true && !isMixed && canTurn(skills, doing) }, volume = doing.volume.takeIf { skills.volume }, brightness = doing.brightness.takeIf { skills.brightness && doing.on != false },
                color = doing.color.takeIf { skills.color && doing.warmth == null }, warmth = doing.warmth.takeIf { skills.warmth != null }, speed = doing.speed.takeIf { skills.speeds > 0 && it != null && it > 0 },
                position = doing.position.takeIf { skills.position && !isPlayer }, choice = choice, parts = if (isMixed) doing.parts else emptyMap(),
            ).takeIf { !it.isEmpty }
        }
    }
}

/**
 * Stands in for a device while somebody sets what it does in a scene. It has all the buttons and sliders of the device itself, and writes down
 * what they do.
 *
 * @param known what the device can do
 * @param current how it is
 * @param live passes the same on to the device, so that one sees what one gets. It does nothing when nobody wants that
 */
class WishLine(gadget: Gadget, private val known: Skills, before: Wish, private val current: Doing, private val onChange: (Wish) -> Unit, private val live: ((Line) -> Unit) -> Unit = {}) : Line(gadget, NetBinder.Default) {
    private var wish = before
    private val canTurn = Wish.canTurn(known, current)
    private val isLight = known.brightness || known.color

    init {
        // Text and a pointer only make sense while somebody watches the screen.
        can(known.copy(text = false, pointer = false, voice = false))
        now { before.over(current) }
    }

    override val pace: Long get() = 120
    override fun open(host: Host) = Unit

    /** Takes over what was changed elsewhere, such as in the list of what has been set so far. */
    fun take(next: Wish) = set(next)

    private fun set(next: Wish) {
        wish = next
        now { next.over(current) }
        onChange(next)
    }

    /** Whoever sets a brightness wants to see it. */
    private fun lit(edit: (Wish) -> Wish) = set(edit(wish).copy(on = if (canTurn) true else wish.on))

    override fun power(on: Boolean) {
        val air = wish.climate ?: current.climate
        if (known.climate != null) set(Wish(wish.device, wish.title, wish.kind, climate = (air ?: AcState()).copy(on = on)))
        else set(if (on) wish.copy(on = true, parts = emptyMap()) else Wish(wish.device, wish.title, wish.kind, on = false))
        val step = wish
        live { Wish(step.device, step.title, on = step.on, climate = step.climate).perform(it) }
    }

    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        val isPower = key == Key.POWER || key == Key.POWER_ON || key == Key.POWER_OFF
        when {
            isPower && canTurn -> return power(if (key == Key.POWER) (state.value.climate?.on ?: state.value.on) != true else key == Key.POWER_ON)
            // How loud it was before nobody knows by then, so a value is worth more than one step.
            known.volume && (key == Key.VOLUME_UP || key == Key.VOLUME_DOWN) -> return turn(Dial.VOLUME, ((state.value.volume ?: 30) + if (key == Key.VOLUME_UP) 2 else -2).coerceIn(0, 100))
            wish.keys.size >= MOST_KEYS -> throw CannotDo("A scene presses at most $MOST_KEYS buttons of one device")
        }
        set((if (wish.on == false) wish.copy(on = null) else wish).let { it.copy(keys = it.keys + key) })
        live { it.press(key) }
    }

    override fun turn(dial: Dial, value: Int) {
        when (dial) {
            Dial.VOLUME -> set(wish.copy(volume = value, on = if (wish.on == false) null else wish.on))
            Dial.BRIGHTNESS -> lit { it.copy(brightness = value) }
            Dial.WARMTH -> lit { it.copy(warmth = value, color = null, choice = null) }
            Dial.SPEED -> if (value == 0) return power(false) else lit { it.copy(speed = value) }
            Dial.POSITION -> if (known.volume || known.links) throw CannotDo("A scene cannot jump to a place in a film or a song") else set(wish.copy(position = value))
            Dial.SATURATION -> throw CannotDo()
        }
        live { it.turn(dial, value) }
    }

    override fun paint(rgb: Int) {
        lit { it.copy(color = rgb, warmth = null, choice = null) }
        live { it.paint(rgb) }
    }

    /** The same one again takes it away. */
    override fun choose(choice: Choice) {
        if (wish.choice?.id == choice.id) return set(wish.copy(choice = null))
        if (isLight) lit { it.copy(choice = choice, color = null, warmth = null) } else set(wish.copy(choice = choice, on = if (wish.on == false) null else wish.on))
        live { it.choose(choice) }
    }

    override fun leave(choice: Choice, before: Doing) {
        set(wish.copy(choice = null))
        live { it.leave(choice, before) }
    }

    override fun switch(part: String, on: Boolean) {
        set(wish.copy(on = null, parts = known.parts.associate { it.id to (state.value.parts[it.id] == true) } + (part to on)))
        live { it.switch(part, on) }
    }

    override fun cool(state: AcState) {
        set(wish.copy(on = null, climate = state))
        live { it.cool(state) }
    }

    override fun show(link: String) {
        set(wish.copy(link = link, on = if (wish.on == false) null else wish.on))
        live { it.show(link) }
    }

    companion object {
        const val MOST_KEYS = 20
    }
}

/**
 * A scene that is on, and how its devices were before.
 *
 * @param since when it was started, in milliseconds since 1970
 */
data class ActiveScene(val since: Long, val before: List<Wish>) {
    fun toJson(): JSONObject = JSONObject().put("since", since).put("before", JSONArray(before.map { it.toJson() }))

    /** What puts a device back. Null when nobody can tell. */
    fun back(wish: Wish): Wish? = before.firstOrNull { it.device == wish.device } ?: wish.opposite()

    companion object {
        /** In milliseconds. The next evening, a touch means the scene and not its end. */
        const val LASTS = 16 * 3_600_000L

        fun write(all: Map<String, ActiveScene>): String = JSONObject(all.mapValues { it.value.toJson() }).toString()

        fun parse(text: String, now: Long): Map<String, ActiveScene> = runCatching {
            val json = JSONObject(text)
            json.keys().asSequence().associateWith { id ->
                val one = json.getJSONObject(id)
                val before = one.optJSONArray("before") ?: JSONArray()
                ActiveScene(one.optLong("since"), (0..<before.length()).mapNotNull { index -> before.optJSONObject(index)?.let(Wish::fromJson) })
            }.filterValues { now - it.since in 0..LASTS }
        }.getOrDefault(emptyMap())
    }
}

/** What stands for a scene on its button. */
enum class SceneLook(val label: String) { HOME("Home"), AWAY("Away"), NIGHT("Night"), MORNING("Morning"), FILM("Film"), MUSIC("Music"), WORK("Work"), MEAL("Meal"), STAR("Star") }

/** Starts a scene by itself at a time of the day. @param days none means every day */
data class AtTime(val minute: Int, val days: Set<DayOfWeek> = emptySet()) {
    val time: LocalTime get() = LocalTime.of(minute / 60, minute % 60)

    /** The first time after [now]. */
    fun next(now: ZonedDateTime): ZonedDateTime {
        for (ahead in 0L..7L) {
            val day = now.toLocalDate().plusDays(ahead)
            if (days.isNotEmpty() && day.dayOfWeek !in days) continue
            // Where the clocks jump ahead, the time that is left out becomes the one right after.
            val at = day.atTime(time).atZone(now.zone)
            if (at.isAfter(now)) return at
        }
        return now.plusDays(7)
    }
}

/**
 * Starts a scene by itself when the phone comes home.
 *
 * @param place what the network is known by
 * @param from and [until] in minutes of the day. A scene that turns the lights on is no fun at night
 */
data class OnArrival(val place: String, val name: String, val from: Int = 6 * 60, val until: Int = 23 * 60) {
    fun isWithin(minute: Int): Boolean = if (from <= until) minute in from..<until else minute >= from || minute < until
}

/** Several devices that one touch puts into the state that somebody likes. */
data class Scene(val id: String, val name: String, val look: SceneLook = SceneLook.STAR, val wishes: List<Wish> = emptyList(), val at: AtTime? = null, val arrival: OnArrival? = null) {
    fun with(wish: Wish): Scene = copy(wishes = if (wishes.any { it.device == wish.device }) wishes.map { if (it.device == wish.device) wish else it } else wishes + wish)
    fun without(device: String): Scene = copy(wishes = wishes.filterNot { it.device == device })

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("look", look.name).put("wishes", JSONArray(wishes.map { it.toJson() }))
        .put("at", at?.let { JSONObject().put("minute", it.minute).put("days", JSONArray(it.days.sorted().map { day -> day.value })) })
        .put("arrival", arrival?.let { JSONObject().put("place", it.place).put("name", it.name).put("from", it.from).put("until", it.until) })

    companion object {
        const val MOST = 24
        private const val DAY = 24 * 60

        fun write(scenes: List<Scene>): String = JSONArray(scenes.map { it.toJson() }).toString()

        fun parse(text: String): List<Scene> {
            val all = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
            return (0..<all.length()).mapNotNull { index -> all.optJSONObject(index)?.let(::fromJson) }
        }

        private fun fromJson(json: JSONObject): Scene? {
            val wishes = json.optJSONArray("wishes") ?: JSONArray()
            return Scene(
                json.optString("id").ifEmpty { return null }, json.optString("name"), SceneLook.entries.firstOrNull { it.name == json.optString("look") } ?: SceneLook.STAR,
                (0..<wishes.length()).mapNotNull { index -> wishes.optJSONObject(index)?.let(Wish::fromJson) },
                json.optJSONObject("at")?.let { at ->
                    val days = at.optJSONArray("days") ?: JSONArray()
                    AtTime(at.optInt("minute").coerceIn(0, DAY - 1), (0..<days.length()).mapNotNull { days.optInt(it).takeIf { day -> day in 1..7 }?.let(DayOfWeek::of) }.toSet())
                },
                json.optJSONObject("arrival")?.let { OnArrival(it.optString("place"), it.optString("name"), it.optInt("from").coerceIn(0, DAY), it.optInt("until").coerceIn(0, DAY)) }?.takeIf { it.place.isNotEmpty() },
            )
        }

        /** The next scene that a clock starts, and when. */
        fun next(scenes: List<Scene>, now: ZonedDateTime): Pair<ZonedDateTime, List<Scene>>? {
            val due = scenes.mapNotNull { scene -> scene.at?.next(now)?.let { it to scene } }
            val first = due.minOfOrNull { it.first } ?: return null
            return first to due.filter { it.first == first }.map { it.second }
        }
    }
}

/** What has become of a scene at one device. */
data class SceneStep(val device: String, val title: String, val state: State, val text: String = "") {
    enum class State { WAITING, DONE, SILENT, FAILED }

    companion object {
        /** In one sentence. "" while nothing has begun. */
        fun sum(steps: List<SceneStep>): String {
            val done = steps.count { it.state == State.DONE }
            val missing = steps.filter { it.state == State.SILENT || it.state == State.FAILED }.map { it.title }
            return when {
                steps.isEmpty() -> ""
                steps.any { it.state == State.WAITING } -> "$done of ${steps.size} done"
                missing.isEmpty() -> if (steps.size == 1) "Done" else "All ${steps.size} have answered"
                done == 0 -> if (steps.size == 1) "${missing[0]} did not follow" else "None of them followed"
                else -> "$done of ${steps.size} done, but not ${Roster.some(missing)}"
            }
        }
    }
}

/**
 * Whether the phone is at home, so that coming home can be told from only losing the Wi-Fi for a moment.
 *
 * @param left when it left each place, in milliseconds since 1970. 0 while it is there
 */
data class Whereabouts(val left: Map<String, Long> = emptyMap()) {
    /** Where the phone has just arrived after having been away for a while, or "", and what to remember. */
    fun moved(places: Set<String>, here: String, now: Long): Pair<String, Whereabouts> {
        var arrived = ""
        val next = places.associateWith { place ->
            val before = left[place]
            if (place == here) {
                if (before != null && before > 0 && now - before >= AWAY) arrived = place
                0L
            } else if (before == null || before == 0L) now else before
        }
        return arrived to Whereabouts(next)
    }

    fun toJson(): String = JSONObject(left).toString()

    companion object {
        /** Whoever only takes out the rubbish has not been away. */
        const val AWAY = 15 * 60_000L

        fun parse(text: String): Whereabouts = Whereabouts(runCatching { JSONObject(text).let { json -> json.keys().asSequence().associateWith(json::optLong) } }.getOrDefault(emptyMap()))
    }
}
