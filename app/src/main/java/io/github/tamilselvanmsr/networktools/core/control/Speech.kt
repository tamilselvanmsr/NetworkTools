package io.github.tamilselvanmsr.networktools.core.control

import kotlin.math.sqrt

/** Finds out by the loudness when somebody has finished speaking, so that nobody has to press a button for that. */
class Speech {
    private var floor = 1f
    private var spoken = 0L
    private var quiet = 0L
    private var total = 0L

    /** The loudest so far. A microphone that Android has blocked gives nothing but silence. */
    var loudest = 0f
        private set

    /** @param level from 0 to 1 @param length of this piece in milliseconds @return whether to go on listening */
    fun hear(level: Float, length: Long): Boolean {
        total += length
        // The touch on the button and its vibration are no words.
        if (total <= TOUCH) return true
        loudest = maxOf(loudest, level)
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
        const val PAUSE = 2_200L
        const val PATIENCE = 8_000L
        private const val WORD = 300L
        const val LONGEST = 20_000L
        private const val TOUCH = 400L
        private const val LEAST = 0.006f

        /** How loud a piece of 16 bit sound is, from 0 to 1. */
        fun level(sound: ByteArray, size: Int = sound.size): Float {
            if (size < 2) return 0f
            var sum = 0.0
            for (at in 0..<size / 2) ((sound[2 * at].toInt() and 0xFF) or (sound[2 * at + 1].toInt() shl 8)).let { sum += it.toDouble() * it }
            return (sqrt(sum / (size / 2)) / 32_768).toFloat()
        }
    }
}
