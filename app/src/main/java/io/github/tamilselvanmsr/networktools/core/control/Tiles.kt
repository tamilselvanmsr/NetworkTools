package io.github.tamilselvanmsr.networktools.core.control

import org.json.JSONObject

/** What the app has last known about a device, for a widget that shows it without a connection. */
data class LastState(val text: String, val isOn: Boolean?, val time: Long, val isTrouble: Boolean = false) {
    fun toJson(): JSONObject = JSONObject().put("text", text).put("on", isOn).put("time", time).put("trouble", isTrouble)

    companion object {
        fun fromJson(json: JSONObject) = LastState(json.optString("text"), if (json.has("on") && !json.isNull("on")) json.optBoolean("on") else null, json.optLong("time"), json.optBoolean("trouble"))
    }
}

/**
 * One line of the widget with all devices.
 *
 * @param id where the app finds the page of the device: of an appliance, or "" for one that only Bluetooth knows
 * @param address of a Bluetooth device, or ""
 * @param links whether its button connects or disconnects it, instead of giving it orders
 * @param isAvailable whether it could be used right now, although it is not connected
 */
data class Tile(
    val id: String, val title: String, val kind: GadgetKind, val text: String, val isOn: Boolean, val isConnected: Boolean, val quick: List<Quick> = emptyList(), val address: String = "", val links: Boolean = false, val isAvailable: Boolean = false,
)

/** Decides what a widget shows, and in which order. */
object Tiles {
    /** A state that is older than this may be wrong by now, in milliseconds. */
    private const val STALE = 6 * 3_600_000L

    /** Whoever was heard over Bluetooth within this time counts as around. The widget looks every half an hour. */
    private const val AROUND = 35 * 60_000L

    /**
     * Whoever is connected comes first, then what is available: the person's own devices with the last used in front, and others nearby. Those that
     * do not answer or are away come last.
     *
     * @param held devices that the app keeps connected, with how they are
     * @param states what was last known about the others, by id
     * @param used when each has last been used, by id
     * @param found others on the network that take orders
     * @param heard whom Bluetooth has heard lately, for the time after a restart of the app
     */
    fun of(held: List<Pair<Appliance, Doing>>, roster: Roster, mine: List<Appliance>, states: Map<String, LastState>, used: Map<String, Long>, now: Long, found: List<Appliance> = emptyList(), heard: List<SeenDevice> = emptyList()): List<Tile> {
        val first = held.map { (appliance, doing) -> Tile(appliance.id, appliance.title, appliance.kind, doing.brief().ifEmpty { "Connected" }, doing.on ?: doing.climate?.on ?: true, true, Quick.few(appliance.best)) }
        val linked = roster.connected.map { beacon ->
            val sound = beacon.kind.isSound
            val text = listOfNotNull(beacon.battery?.let { "Battery $it %" } ?: "Connected", beacon.kind.label.takeIf { !sound && beacon.kind != GadgetKind.OTHER && !beacon.title.contains(it, ignoreCase = true) }).joinToString(" · ")
            Tile(if (sound) "sound:${beacon.address}" else "", beacon.title, beacon.kind, text, true, true, if (sound) Quick.few(beacon.toSound()) else emptyList(), beacon.address, links = !sound)
        }
        // A speaker, for instance, that is on the network and connected over Bluetooth too. Two lamps with the same name are still two lamps.
        fun isAmong(title: String, others: List<Tile>) = others.any { it.title.equals(title, ignoreCase = true) }
        val own = mine.filter { one -> held.none { it.first.id == one.id } && !isAmong(one.title, linked) }.sortedByDescending { used[it.id] ?: 0 }.map { appliance ->
            val state = states[appliance.id]?.takeIf { now - it.time < STALE }
            // Infrared needs no answer, so there is nothing to wait for.
            val isReady = appliance.best.way == Way.INFRARED || state != null && !state.isTrouble
            val text = if (state?.isTrouble == true && appliance.best.way != Way.INFRARED) "Does not answer" else state?.text?.takeIf { it.isNotEmpty() && !state.isTrouble } ?: if (isReady) "Available" else appliance.best.way.label
            Tile(appliance.id, appliance.title, appliance.kind, text, isReady && state?.isOn == true, false, Quick.few(appliance.best), isAvailable = isReady)
        }
        val above = first + linked + own
        val others = found.filter { one -> mine.none { it.meets(one) } && held.none { it.first.meets(one) } && !isAmong(one.title, above) }.map { Tile(it.id, it.title, it.kind, "On your network", false, false, isAvailable = true) }
        val near = roster.available.map { beacon -> Tile("", beacon.title, beacon.kind, if (beacon.isPaired) "In range, not connected" else "In range", false, false, address = beacon.address, links = beacon.isPaired, isAvailable = true) }.filterNot { isAmong(it.title, above + others) }
        val known = (roster.connected + roster.available + roster.paired).flatMapTo(HashSet()) { listOf(it.address, it.twin) }
        val lately = heard.filter { now - it.last < AROUND && it.name.isNotEmpty() && it.address !in known }.sortedByDescending { it.last }.map { Tile("", it.title, it.kind, "In range", false, false, address = it.address, isAvailable = true) }.filterNot { isAmong(it.title, above + others + near) }
        val away = roster.paired.map { beacon -> Tile("", beacon.title, beacon.kind, "Paired, not connected", false, false, address = beacon.address, links = true) }
        val (ready, silent) = own.partition { it.isAvailable }
        return first + linked.filterNot { isAmong(it.title, first) } + ready + others + near + lately + silent + away.filterNot { isAmong(it.title, above + others) }
    }

    /** "2 connected · 5 available". What does not answer, or is paired but away, does not count as available. */
    fun headline(tiles: List<Tile>): String = "${tiles.count { it.isConnected }} connected · ${tiles.count { it.isAvailable }} available"

    /** What the widget for one device shows when it has room for [lines] lines of buttons. */
    fun pad(gadget: Gadget, lines: Int): List<List<Quick?>> {
        val whole = Quick.pad(gadget)
        if (whole.size <= lines) return whole
        val few = Quick.few(gadget)
        // The cross for the direction needs all of its lines, so with less room there are the keys that work alone.
        val more = whole.flatten().filterNotNull().filter { it !in few && it !in setOf(Quick.UP, Quick.DOWN, Quick.LEFT, Quick.RIGHT, Quick.OK) }
        return (listOf(few) + more.chunked(5)).filter { it.isNotEmpty() }.take(lines)
    }

    /**
     * The same lines with as many places each, so that a button is as wide in one line as in the next. A single button stands in the middle.
     *
     * @param least so many places, also when there are fewer buttons
     */
    fun even(lines: List<List<Quick?>>, least: Int = 3): List<List<Quick?>> {
        val places = maxOf(least, lines.maxOfOrNull { it.size } ?: 0)
        return lines.map { line ->
            val missing = places - line.size
            List<Quick?>(missing / 2) { null } + line + List<Quick?>(missing - missing / 2) { null }
        }
    }

    /** How many lines fit. @param height of the whole widget @param head of what is above the lines, with the edges @param line of one line */
    fun lines(height: Int, head: Int, line: Int): Int = ((height - head) / line).coerceIn(1, 12)

    /** How many buttons a line has room for, beside a name that can still be read. */
    fun buttons(width: Int): Int = if (width < 190) 1 else if (width < 250) 2 else 3
}
