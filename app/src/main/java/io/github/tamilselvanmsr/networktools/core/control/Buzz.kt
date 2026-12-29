package io.github.tamilselvanmsr.networktools.core.control

/**
 * How the phone vibrates for what happens. A longer one stands for more: a button is a click, a device that connects is felt twice.
 *
 * @param steps milliseconds of rest and of vibration in turns, beginning with rest
 * @param strengths from 0 to 255, one for each step
 */
enum class Buzz(val steps: List<Long>, val strengths: List<Int>) {
    /** One notch of a slider or a dial. */
    NOTCH(listOf(0, 12), listOf(0, 90)),

    /** A button. */
    KEY(listOf(0, 28), listOf(0, 170)),

    /** On and off, and the ends of a slider. */
    STRONG(listOf(0, 50), listOf(0, 255)),

    /** Short, then long: something has begun. */
    CONNECTED(listOf(0, 60, 80, 200), listOf(0, 160, 0, 255)),

    /** Once, and shorter than [CONNECTED]: something is over. */
    DISCONNECTED(listOf(0, 130), listOf(0, 200)),

    /** Three short ones: it has not worked, or the connection is lost. */
    FAILED(listOf(0, 45, 70, 45, 70, 45), listOf(0, 220, 0, 220, 0, 220)),
    ;

    val length: Long get() = steps.sum()

    /** Whether it tells of an event instead of answering a finger. */
    val isEvent: Boolean get() = this >= CONNECTED

    companion object {
        /** How many notches a slider has from one end to the other. More would blur into a hum. */
        const val NOTCHES = 20

        /** What a slider that moves from one place to another, both from 0 to 1, lets the finger feel. Null for nothing. */
        fun between(before: Float, after: Float): Buzz? = when {
            before == after -> null
            after <= 0f || after >= 1f -> STRONG
            (before * NOTCHES).toInt() != (after * NOTCHES).toInt() -> NOTCH
            else -> null
        }
    }
}
