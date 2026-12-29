package io.github.tamilselvanmsr.networktools.core.control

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
 * @param keys buttons to press one after the other, for devices that do not say how they are
 */
data class Wish(
    val device: String, val title: String, val kind: GadgetKind = GadgetKind.OTHER, val on: Boolean? = null, val volume: Int? = null, val brightness: Int? = null, val color: Int? = null, val warmth: Int? = null,
    val speed: Int? = null, val position: Int? = null, val choice: Choice? = null, val parts: Map<String, Boolean> = emptyMap(), val climate: AcState? = null, val keys: List<Key> = emptyList(),
) {
    /** Whether it asks for anything at all. */
    val isEmpty: Boolean get() = on == null && volume == null && brightness == null && color == null && warmth == null && speed == null && position == null && choice == null && parts.isEmpty() && climate == null && keys.isEmpty()

    /** Whether the device has to be awake for it. */
    val wantsOn: Boolean get() = on == true || climate?.on == true

    /** In a few words, such as "On · 40%". */
    fun describe(): String {
        val air = climate
        if (air != null) return if (air.on) "${air.mode.label} · ${air.temperature}°" else "Off"
        if (on == false) return "Off"
        return listOfNotNull(
            "On".takeIf { on == true }, choice?.title, brightness?.let { "$it%" }, "Colour".takeIf { color != null && choice == null }, warmth?.let { "$it K" }.takeIf { choice == null }, speed?.let { "Speed $it" }, position?.let { "Open $it%" },
            volume?.let { "Volume $it" }, parts.takeIf { it.isNotEmpty() }?.let { "${it.values.count { on -> on }} of ${it.size} parts on" }, keys.takeIf { it.isNotEmpty() }?.let { all -> "Press " + all.joinToString(", then ") { "“${it.label}”" } },
        ).joinToString(" · ").ifEmpty { "Nothing yet" }
    }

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
    }

    fun toJson(): JSONObject = JSONObject().put("device", device).put("title", title).put("kind", kind.name).put("on", on).put("volume", volume).put("brightness", brightness).put("color", color).put("warmth", warmth).put("speed", speed).put("position", position)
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
                if (keys == null) emptyList() else (0..<keys.length()).mapNotNull { index -> Key.entries.firstOrNull { it.name == keys.optString(index) } },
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
