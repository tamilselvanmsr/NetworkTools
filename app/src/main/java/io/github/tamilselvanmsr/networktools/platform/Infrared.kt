package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.hardware.ConsumerIrManager
import io.github.tamilselvanmsr.networktools.core.control.Beam
import io.github.tamilselvanmsr.networktools.core.control.IrSignal
import io.github.tamilselvanmsr.networktools.core.control.Journal
import java.io.IOException

/** The infrared lamp that some phones have at their upper edge. It only sends: no phone has the eye that a TV has. */
class Infrared(context: Context) : Beam {
    private val manager = context.getSystemService(ConsumerIrManager::class.java)
    val isThere: Boolean by lazy { runCatching { manager?.hasIrEmitter() == true }.getOrDefault(false) }
    private val ranges: List<IntRange> by lazy { runCatching { manager?.carrierFrequencies?.map { it.minFrequency..it.maxFrequency } }.getOrNull().orEmpty() }

    /** Like "30 to 60 kHz". */
    val reach: String get() = if (ranges.isEmpty()) "" else "${ranges.minOf { it.first } / 1000} to ${ranges.maxOf { it.last } / 1000} kHz"

    /** Returns when the signal has been sent. */
    @Synchronized
    override fun send(signal: IrSignal) {
        if (!isThere) throw IOException("This phone has no infrared lamp. A Broadlink hub on the network can send for it.")
        val carrier = if (ranges.isEmpty() || ranges.any { signal.carrier in it }) signal.carrier else ranges.flatMap { listOf(it.first, it.last) }.minBy { kotlin.math.abs(it - signal.carrier) }
        // Android takes up to two seconds at once.
        var left = LONGEST
        val times = signal.times.takeWhile { time -> (left >= time).also { left -= time } }.let { if (it.size % 2 == 0) it else it.dropLast(1) }
        val start = System.nanoTime()
        Journal.sent("", "Infrared lamp", "$carrier Hz, ${times.size} parts, ${times.sum() / 1000} ms") { (if (carrier == signal.carrier) "" else "The code wants ${signal.carrier} Hz, which this lamp cannot do.\n") + "Mark and space in microseconds: ${times.joinToString(" ")}" }
        try {
            manager!!.transmit(carrier, times.toIntArray())
        } catch (error: RuntimeException) {
            Journal.failed("", "Infrared lamp", "Android did not send the signal", error)
            throw IOException("Android did not send the signal", error)
        }
        // Some phones return at once and forget a signal that comes while the last one is still on its way.
        val rest = times.sum() / 1000 - (System.nanoTime() - start) / 1_000_000
        if (rest > 0) Thread.sleep(rest)
    }

    /** The lamp belongs to everybody and stays. */
    override fun close() = Unit

    private companion object {
        const val LONGEST = 1_900_000
    }
}
