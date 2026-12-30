package io.github.tamilselvanmsr.networktools.core.control

import kotlin.math.sqrt

/** Finds out by the loudness when somebody has finished speaking, so that nobody has to press a button for that. */
class Speech {
    private var floor = 1f
    private var spoken = 0L
    private var quiet = 0L
    private var total = 0L

    /** @param level from 0 to 1 @param length of this piece in milliseconds @return whether to go on listening */
    fun hear(level: Float, length: Long): Boolean {
        total += length
        // The quietest moment tells how loud the room itself is. It rises slowly, in case a fan has just started.
        floor = minOf(level, floor * 1.02f + 0.0002f)
        if (level > maxOf(floor * 2.5f, LEAST)) {
            spoken += length
            quiet = 0
        } else quiet += length
        return total < LONGEST && quiet < if (spoken >= WORD) PAUSE else PATIENCE
    }

    companion object {
        /** All in milliseconds: a pause that ends a sentence, how long to wait for the first word, the shortest word, and the longest sentence. */
        const val PAUSE = 1_400L
        const val PATIENCE = 6_000L
        private const val WORD = 200L
        const val LONGEST = 15_000L
        private const val LEAST = 0.012f

        /** How loud a piece of 16 bit sound is, from 0 to 1. */
        fun level(sound: ByteArray, size: Int = sound.size): Float {
            if (size < 2) return 0f
            var sum = 0.0
            for (at in 0..<size / 2) ((sound[2 * at].toInt() and 0xFF) or (sound[2 * at + 1].toInt() shl 8)).let { sum += it.toDouble() * it }
            return (sqrt(sum / (size / 2)) / 32_768).toFloat()
        }
    }
}
