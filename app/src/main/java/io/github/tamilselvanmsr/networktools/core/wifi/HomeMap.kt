package io.github.tamilselvanmsr.networktools.core.wifi

import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/**
 * One measurement in a room.
 *
 * @param x from 0 on the left to 1 on the right, [y] from 0 at the top to 1 at the bottom
 * @param signal in dBm
 * @param speed of the link in Mbit/s, or 0
 * @param delay to the router in milliseconds. Null when it has not answered
 * @param point the access point that the phone was connected to, or ""
 */
data class Spot(val x: Float, val y: Float, val room: String, val signal: Int, val speed: Int = 0, val delay: Double? = null, val point: String = "", val time: Long = 0)

/** How good a signal is, in the steps that people notice. */
enum class Reception(val label: String, val meaning: String) {
    STRONG("Strong", "Everything works, also films in 4K"), GOOD("Good", "Films and calls work"), WEAK("Weak", "Pages load slowly, calls may break off"), POOR("Poor", "Hardly works at all");

    companion object {
        fun of(signal: Double): Reception = if (signal >= -57) STRONG else if (signal >= -67) GOOD else if (signal >= -75) WEAK else POOR
        fun of(signal: Int): Reception = of(signal.toDouble())
    }
}

/** What to do about a weak place. */
data class Advice(val title: String, val text: String, /** Where the router might go. Null for no change. */ val target: Pair<Float, Float>? = null)

/** One floor of a home, and how good the Wi-Fi is on it. @param router where it stands, once somebody has said so */
data class HomeMap(val id: String, val name: String, val ssid: String = "", val spots: List<Spot> = emptyList(), val router: Pair<Float, Float>? = null) {
    /** A new measurement takes the place of an old one right there. */
    fun with(spot: Spot): HomeMap = copy(spots = (spots.filterNot { hypot(it.x - spot.x, it.y - spot.y) < NEAR } + spot).takeLast(MOST))
    fun without(spot: Spot): HomeMap = copy(spots = spots - spot)

    /** The signal to expect somewhere between the places that were measured, in dBm. Near ones count for more. */
    fun signalAt(x: Float, y: Float): Double? {
        if (spots.isEmpty()) return null
        var sum = 0.0
        var weights = 0.0
        for (spot in spots) {
            val distance = hypot(x - spot.x, y - spot.y).toDouble()
            if (distance < 0.005) return spot.signal.toDouble()
            val weight = 1 / distance.pow(2.5)
            sum += spot.signal * weight
            weights += weight
        }
        return sum / weights
    }

    /** How far a place is from the nearest measurement, from 0 to about 1.4. Far from all of them, the picture is only a guess. */
    fun doubt(x: Float, y: Float): Float = spots.minOfOrNull { hypot(x - it.x, y - it.y) } ?: 2f

    /** The mean signal of each room, the weakest first. Places without a name count for themselves. */
    fun rooms(): List<Pair<String, Int>> = spots.groupBy { it.room.trim().lowercase() }.flatMap { (name, same) ->
        if (name.isEmpty()) same.map { "Unnamed place" to it.signal } else listOf(same.first().room.trim() to same.map { it.signal }.average().roundToInt())
    }.sortedBy { it.second }

    /** A guess at what would help, from distances alone: this app does not know of walls. */
    fun advice(): Advice {
        if (spots.size < ENOUGH) return Advice("Measure ${ENOUGH - spots.size} more ${if (ENOUGH - spots.size == 1) "place" else "places"}", "Walk to each room and touch the map where you stand.")
        val weak = spots.filter { Reception.of(it.signal) >= Reception.WEAK }
        val (worst, signal) = rooms().first()
        if (weak.isEmpty()) return Advice("Your Wi-Fi reaches everywhere", "Even the weakest place, $worst, has $signal dBm. There is nothing to change.")
        val slope = slope()
        val router = router ?: return Advice("$worst is the weakest place", "Mark where the router stands, and the app can say whether another place would be better.")
        val far = weak.minBy { it.signal }
        val isBlocked = beyondDistance(far, router, slope) >= WALLS
        val best = if (isBlocked) null else better(router, slope)
        if (best != null) return Advice("Try the router ${side(best, router)}", "It would be nearer to $worst. By distance alone, the weakest place could gain about ${gain(router, best, slope)} dB. Walls can change that, so measure again afterwards.", best)
        return Advice(
            "A second access point would help", (if (isBlocked) "$worst is much weaker than its distance explains, so walls or a ceiling are in the way. " else "The router already stands well for most rooms. ") + "A mesh point or an extender about halfway to ${far.room.ifBlank { "the weak place" }} would reach it. Put it where the signal is still good, not in the weak room itself.",
            (router.first + far.x) / 2 to (router.second + far.y) / 2,
        )
    }

    /** What each place would get if the router stood somewhere else: what was measured, corrected by the change in distance. */
    private fun weakest(from: Pair<Float, Float>, to: Pair<Float, Float>, slope: Double): Double = spots.minOf { spot ->
        spot.signal - slope * (level(hypot(spot.x - to.first, spot.y - to.second)) - level(hypot(spot.x - from.first, spot.y - from.second)))
    }

    /** By how many dB a place is weaker than others at such a distance would be. */
    private fun beyondDistance(spot: Spot, router: Pair<Float, Float>, slope: Double): Double {
        fun near(one: Spot) = one.signal + slope * level(hypot(one.x - router.first, one.y - router.second))
        return spots.filter { it !== spot }.map(::near).sorted().let { it[it.size / 2] } - near(spot)
    }

    private fun gain(from: Pair<Float, Float>, to: Pair<Float, Float>, slope: Double): Int = (weakest(from, to, slope) - spots.minOf { it.signal }).roundToInt()

    /** Another place that is clearly better for the weakest room, or null. Only places close to a measured one count, since those are inside the home. */
    private fun better(router: Pair<Float, Float>, slope: Double): Pair<Float, Float>? {
        val now = spots.minOf { it.signal }.toDouble()
        val all = (1..<GRID).flatMap { x -> (1..<GRID).map { y -> x / GRID.toFloat() to y / GRID.toFloat() } }.filter { (x, y) -> doubt(x, y) < REACH }
        val best = all.maxByOrNull { weakest(router, it, slope) } ?: return null
        return best.takeIf { weakest(router, it, slope) - now >= WORTH }
    }

    /** By how many dB the signal falls each time the distance grows tenfold. Homes lie between open air and thick walls. */
    private fun slope(): Double {
        val router = router ?: return USUAL
        val points = spots.map { level(hypot(it.x - router.first, it.y - router.second)) to it.signal.toDouble() }
        val meanX = points.map { it.first }.average()
        val meanY = points.map { it.second }.average()
        val spread = points.sumOf { (it.first - meanX).pow(2) }
        if (spread < 0.05) return USUAL
        return (-points.sumOf { (it.first - meanX) * (it.second - meanY) } / spread).coerceIn(15.0, 45.0)
    }

    private fun level(distance: Float): Double = kotlin.math.log10(distance.coerceAtLeast(0.08f).toDouble())

    private fun side(to: Pair<Float, Float>, from: Pair<Float, Float>): String {
        val near = spots.filter { it.room.isNotBlank() }.minByOrNull { hypot(it.x - to.first, it.y - to.second) }?.takeIf { hypot(it.x - to.first, it.y - to.second) < 0.15f }
        if (near != null) return "in or near ${near.room.trim()}"
        val across = to.first - from.first
        val down = to.second - from.second
        val words = listOfNotNull(if (down > 0.1f) "down" else if (down < -0.1f) "up" else null, if (across > 0.1f) "to the right" else if (across < -0.1f) "to the left" else null)
        return "farther ${words.joinToString(" and ").ifEmpty { "along" }} on the map"
    }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("ssid", ssid).put("router", router?.let { JSONArray(listOf(it.first.toDouble(), it.second.toDouble())) })
        .put("spots", JSONArray(spots.map { JSONObject().put("x", it.x.toDouble()).put("y", it.y.toDouble()).put("room", it.room).put("signal", it.signal).put("speed", it.speed).put("delay", it.delay).put("point", it.point).put("time", it.time) }))

    companion object {
        const val ENOUGH = 4
        const val MOST = 80
        private const val NEAR = 0.045f
        private const val GRID = 20
        private const val REACH = 0.18f

        /** In dB. A smaller gain is not worth moving a router for. */
        private const val WORTH = 5
        private const val USUAL = 30.0

        /** In dB. One thick wall or a ceiling takes about this much. */
        private const val WALLS = 12.0

        fun write(maps: List<HomeMap>): String = JSONArray(maps.map { it.toJson() }).toString()

        fun parse(text: String): List<HomeMap> {
            val all = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
            return (0..<all.length()).mapNotNull { index ->
                val json = all.optJSONObject(index) ?: return@mapNotNull null
                val spots = json.optJSONArray("spots") ?: JSONArray()
                fun place(value: Double) = value.toFloat().coerceIn(0f, 1f)
                HomeMap(
                    json.optString("id").ifEmpty { return@mapNotNull null }, json.optString("name"), json.optString("ssid"),
                    (0..<spots.length()).mapNotNull { spots.optJSONObject(it) }.map { spot ->
                        Spot(place(spot.optDouble("x", 0.5)), place(spot.optDouble("y", 0.5)), spot.optString("room"), spot.optInt("signal", -100), spot.optInt("speed"), spot.optDouble("delay").takeIf { !it.isNaN() }, spot.optString("point"), spot.optLong("time"))
                    },
                    json.optJSONArray("router")?.takeIf { it.length() == 2 }?.let { place(it.optDouble(0, 0.5)) to place(it.optDouble(1, 0.5)) },
                )
            }
        }
    }
}
