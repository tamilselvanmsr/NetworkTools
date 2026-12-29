package io.github.tamilselvanmsr.networktools.core.control

import org.json.JSONArray
import org.json.JSONObject

/** How often the phone looks around by itself. */
enum class Pace(val label: String, val ms: Long) {
    /** Looks often while things change and seldom while they do not. */
    AUTO("Auto", 30_000),
    TEN_SECONDS("10 s", 10_000),
    HALF_MINUTE("30 s", 30_000),
    MINUTE("60 s", 60_000),
    FIVE_MINUTES("5 min", 300_000),
    TEN_MINUTES("10 min", 600_000),
    ;

    /**
     * How long to wait for the next look. A phone in a pocket would be empty by noon if it looked around every few seconds.
     *
     * @param calm how many looks in a row have found everything as it was
     * @param isSaving whether the phone's battery saver is on
     */
    fun pause(isScreenOn: Boolean, calm: Int = 0, isSaving: Boolean = false): Long {
        val wanted = if (this != AUTO) ms else if (calm < 4) ms else if (calm < 8) MINUTE.ms else if (calm < 14) 2 * MINUTE.ms else FIVE_MINUTES.ms
        val least = if (isSaving || !isScreenOn && this == AUTO && calm >= 8) TEN_MINUTES.ms else if (isScreenOn) 0 else FIVE_MINUTES.ms
        return maxOf(wanted, least)
    }
}

/**
 * Somebody new, found while the phone was looking around by itself.
 *
 * @param key tells it apart from the others: its hardware address, or the one it has on its network
 * @param lines what is known about it, the most telling first
 * @param place the name of the network, or "" for Bluetooth
 * @param appliance how to control it. Null when nobody can
 */
data class Sighting(val key: String, val title: String, val kind: GadgetKind, val lines: List<String>, val address: String, val place: String, val time: Long, val isBluetooth: Boolean, val isPaired: Boolean = false, val appliance: Appliance? = null) {
    val summary: String get() = lines.take(2).joinToString(" · ")

    fun toJson(): JSONObject = JSONObject().put("key", key).put("title", title).put("kind", kind.name).put("lines", JSONArray(lines)).put("address", address).put("place", place).put("time", time).put("bluetooth", isBluetooth).put("paired", isPaired).putOpt("appliance", appliance?.toJson())

    companion object {
        fun fromJson(json: JSONObject): Sighting? {
            val lines = json.optJSONArray("lines") ?: JSONArray()
            return Sighting(
                json.optString("key").ifEmpty { return null }, json.optString("title"), GadgetKind.entries.firstOrNull { it.name == json.optString("kind") } ?: GadgetKind.OTHER, (0..<lines.length()).map(lines::optString), json.optString("address"), json.optString("place"), json.optLong("time"),
                json.optBoolean("bluetooth"), json.optBoolean("paired"), json.optJSONObject("appliance")?.let(Appliance::fromJson),
            )
        }
    }
}

/** The latest newcomers, the newest first. */
class SightingLog(val all: List<Sighting> = emptyList()) {
    operator fun plus(fresh: List<Sighting>): SightingLog = SightingLog((fresh + all.filter { old -> fresh.none { it.key == old.key } }).sortedByDescending { it.time }.take(MOST))
    operator fun minus(key: String): SightingLog = SightingLog(all.filterNot { it.key == key })
    fun appliance(id: String): Appliance? = all.firstNotNullOfOrNull { sighting -> sighting.appliance?.takeIf { it.id == id } }
    fun toJson(): String = JSONArray(all.map { it.toJson() }).toString()

    companion object {
        private const val MOST = 30

        fun parse(text: String): SightingLog = runCatching { JSONArray(text).let { array -> SightingLog((0..<array.length()).mapNotNull { index -> array.optJSONObject(index)?.let(Sighting::fromJson) }) } }.getOrDefault(SightingLog())
    }
}

/**
 * Who has been on which network, for telling newcomers from others. It is apart from the list of devices that the person looks at: whoever
 * turns up there while the app is open is still worth a word.
 */
class KnownHere(private val places: Map<String, List<String>> = emptyMap()) {
    fun isKnown(place: String): Boolean = place in places

    /**
     * @param present the addresses on the network, each with its hardware address where Android tells it
     * @return the addresses of those that have not been at this place before
     */
    fun newAmong(place: String, present: Map<String, String?>): Set<String> {
        val known = places[place].orEmpty().toHashSet()
        // The hardware address may only have become known since the last time.
        return present.filterTo(LinkedHashMap()) { (ip, mac) -> ip !in known && (mac == null || mac !in known) }.keys
    }

    fun plus(place: String, keys: Collection<String>): KnownHere {
        val before = places[place]
        val all = (keys.toList() + before.orEmpty()).distinct().take(MOST_DEVICES)
        if (before != null && all.size == before.size && all.toSet() == before.toSet()) return this
        // The place that was used last stays the longest.
        return KnownHere(((places - place).entries.toList().takeLast(MOST_PLACES - 1).associate { it.key to it.value }) + (place to all))
    }

    fun toJson(): String = JSONObject(places.mapValues { JSONArray(it.value) }).toString()

    companion object {
        private const val MOST_PLACES = 16
        private const val MOST_DEVICES = 600

        fun parse(text: String): KnownHere = runCatching { JSONObject(text).let { json -> KnownHere(json.keys().asSequence().associateWith { place -> json.getJSONArray(place).let { list -> (0..<list.length()).map(list::getString) } }) } }.getOrDefault(KnownHere())
    }
}
