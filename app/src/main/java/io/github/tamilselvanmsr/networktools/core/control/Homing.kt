package io.github.tamilselvanmsr.networktools.core.control

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Leads to a device by how strong its signal is. Walls, pockets and hands make a signal jump by ten and more from one message to the next,
 * so what counts is the middle of the last seconds and where it is heading.
 */
class Homing {
    /** @param closeness from 0, at the end of what Bluetooth reaches, to 1, in the hand. Null while nothing is heard */
    data class Lead(val closeness: Float?, val trend: Trend, val signal: Int?, /** When it was last heard. 0 for never. */ val heardAt: Long, /** The strongest so far. */ val best: Int?)

    enum class Trend(val label: String) { WARMER("Getting closer"), COLDER("Getting farther away"), STEADY("Keep walking"), SEARCHING("Listening…"), LOST("Lost the signal") }

    private class Sample(val time: Long, val signal: Int)

    private val samples = ArrayDeque<Sample>()
    private var smooth = 0.0
    private val course = ArrayDeque<Pair<Long, Double>>()
    private var best: Int? = null

    /** @param time in milliseconds, of a clock that only goes ahead */
    fun hear(signal: Int, time: Long) {
        val last = samples.lastOrNull()
        // Android passes on what it already had, and 127 stands for "unknown".
        if (signal !in -127..20 || last != null && time <= last.time) return
        samples += Sample(time, signal)
        while (samples.size > 1 && time - samples.first().time > WINDOW) samples.removeFirst()
        val middle = samples.map { it.signal }.sorted().let { all -> (all[(all.size - 1) / 2] + all[all.size / 2]) / 2.0 }
        // After a silence, what was before no longer counts.
        smooth = if (last == null || time - last.time > SILENCE) middle else smooth + (middle - smooth) * (1 - exp(-(time - last.time) / SETTLING))
        course += time to smooth
        while (course.size > 1 && time - course.first().first > 2 * LOOK_BACK) course.removeFirst()
        best = maxOf(best ?: -127, smooth.toInt())
    }

    fun lead(now: Long): Lead {
        val last = samples.lastOrNull() ?: return Lead(null, Trend.SEARCHING, null, 0, null)
        if (now - last.time > SILENCE) return Lead(null, Trend.LOST, null, last.time, best)
        val before = course.lastOrNull { last.time - it.first >= LOOK_BACK } ?: course.first().takeIf { last.time - it.first >= LOOK_BACK / 2 }
        val change = if (before == null) 0.0 else smooth - before.second
        return Lead(closeness(smooth), if (abs(change) < STEP) Trend.STEADY else if (change > 0) Trend.WARMER else Trend.COLDER, smooth.toInt(), last.time, best)
    }

    companion object {
        private const val WINDOW = 2_500L
        private const val SETTLING = 900.0
        private const val LOOK_BACK = 3_000L

        /** Most devices speak up every second or two. A watch that saves power takes longer. */
        const val SILENCE = 8_000L

        /** In dB. Less than this happens without anybody moving. */
        private const val STEP = 3.0
        private const val FAR = -95.0
        private const val NEAR = -42.0

        fun closeness(signal: Double): Float = ((signal - FAR) / (NEAR - FAR)).coerceIn(0.0, 1.0).toFloat()

        /** The rest between two beats, in milliseconds: like a heart that beats faster the closer one gets. */
        fun rest(closeness: Float): Long = (1_300 * (110.0 / 1_300).pow(closeness.coerceIn(0f, 1f).toDouble())).roundToLong()

        /** What to do now, in words. */
        fun hint(closeness: Float?): String = when {
            closeness == null -> "Walk slowly from room to room"
            closeness > 0.85f -> "Right here. Look under and behind things"
            closeness > 0.6f -> "In this room, a few steps away"
            closeness > 0.35f -> "Close, perhaps in the next room"
            else -> "Far away, or behind walls"
        }
    }
}
