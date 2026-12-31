package io.github.tamilselvanmsr.networktools.core.control

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What an infrared lamp does: on and off in turns, in microseconds, beginning with on. While it is on, it flickers at
 * the [carrier]'s frequency, so that receivers can tell it from daylight.
 *
 * @param times has an even length, the last one is the pause until the signal may come again
 */
data class IrSignal(val carrier: Int, val times: List<Int>) {
    val micros: Long get() = times.sumOf { it.toLong() }
}

/** One command of a remote control. */
sealed interface IrCode {
    val carrier: Int

    /** What a short press sends. @param turn counts presses: some remotes flip a bit each time, so that the TV can tell two presses from a long one */
    fun press(turn: Int = 0): IrSignal

    /** What follows as long as the button stays down. */
    fun hold(turn: Int = 0): IrSignal

    /** Like "NEC, address 04, command 08". */
    val summary: String

    /** As a line that [parse] reads. */
    fun write(): String

    companion object {
        fun parse(line: String): IrCode? {
            val parts = line.trim().split(' ')
            return runCatching {
                if (parts[0] == "raw") RawIr(parts[1].toInt(), parts.drop(2).map { it.toInt() }).takeIf { it.isSane }
                else if (parts[0] == "radio") RadioCode(parts[1].toInt(), parts[2])
                else KnownIr(IrProtocol.named(parts[0]) ?: return null, parts[1].toLong(16), parts[2].toLong(16))
            }.getOrNull()
        }
    }
}

/** A command that follows one of the usual schemes, so that two numbers are enough. */
data class KnownIr(val protocol: IrProtocol, val address: Long, val command: Long) : IrCode {
    override val carrier: Int get() = protocol.carrier
    override fun press(turn: Int): IrSignal = protocol.frame(address, command, turn).let { frame -> IrSignal(carrier, List(protocol.least) { frame }.flatten()) }
    override fun hold(turn: Int): IrSignal = IrSignal(carrier, protocol.again ?: protocol.frame(address, command, turn))
    override val summary: String get() = "${protocol.label}, address ${hex(address)}, command ${hex(command)}"
    override fun write(): String = "${protocol.label} ${address.toString(16)} ${command.toString(16)}"
    private fun hex(value: Long) = value.toString(16).uppercase().let { if (it.length % 2 == 0) it else "0$it" }
}

/** A command that was recorded as it is. */
data class RawIr(override val carrier: Int, val times: List<Int>) : IrCode {
    private val even: List<Int> get() = if (times.size % 2 == 0) times else times + PAUSE
    val isSane: Boolean get() = carrier in 10_000..500_000 && times.size in 2..MOST && times.all { it in 1..LONGEST }

    /** Many recordings hold just one short burst, which some devices take for noise. */
    override fun press(turn: Int): IrSignal = IrSignal(carrier, even.let { if (it.last() < PAUSE / 4) it.dropLast(1) + PAUSE else it })
    override fun hold(turn: Int): IrSignal = press(turn)
    override val summary: String get() = "Recorded, ${times.size} changes"
    override fun write(): String = "raw $carrier ${times.joinToString(" ")}"

    /** The two numbers behind the recording, or null where it follows no usual scheme, or holds more than one command. */
    fun known(): KnownIr? = IrProtocol.split(times).map { IrProtocol.recognise(it) ?: return null }.distinct().singleOrNull()?.takeIf { kotlin.math.abs(it.carrier - carrier) < 5_000 }

    private companion object {
        const val PAUSE = 40_000
        const val MOST = 2048
        const val LONGEST = 1_000_000
    }
}

/** A command for a radio remote, as those of doorbells, curtains and ceiling fans. Only a hub that has recorded it can send it. @param data in the hub's own form, as hexadecimal digits */
data class RadioCode(override val carrier: Int, val data: String) : IrCode {
    override fun press(turn: Int): IrSignal = throw CannotDo("This is a radio code. The phone's infrared cannot send it, but the hub can.")
    override fun hold(turn: Int): IrSignal = press(turn)
    override val summary: String get() = "Radio, %.2f MHz".format(carrier / 1_000_000.0)
    override fun write(): String = "radio $carrier $data"
}

/**
 * The schemes that remote controls follow. Numbers are written the way the Flipper Zero writes them, because most
 * collections of codes come in that form.
 *
 * @param least how often a device wants to see the command before it believes it
 */
enum class IrProtocol(val label: String, val carrier: Int, internal val least: Int, private val addressBits: Int, private val commandBits: Int) {
    NEC("NEC", 38_000, 1, 8, 8),
    NEC_EXT("NECext", 38_000, 1, 16, 16),
    NEC42("NEC42", 38_000, 1, 13, 8),
    NEC42_EXT("NEC42ext", 38_000, 1, 26, 16),
    SAMSUNG("Samsung32", 38_000, 1, 8, 8),
    PIONEER("Pioneer", 40_000, 2, 8, 8),
    RCA("RCA", 56_000, 1, 4, 8),
    JVC("JVC", 38_000, 1, 8, 8),
    KASEIKYO("Kaseikyo", 37_000, 1, 26, 10),
    RC5("RC5", 36_000, 1, 5, 6),
    RC5X("RC5X", 36_000, 1, 5, 6),
    RC6("RC6", 36_000, 1, 8, 8),

    /** Philips' longer form, which the boxes of Sky and Tata Play use. */
    RC6_20("RC6-6-20", 36_000, 1, 12, 8),

    /** Nokia's, in the boxes of Airtel and Canal. Each pause stands for two bits at once. */
    RCMM("RCMM32", 36_000, 1, 24, 8),
    SIRC("SIRC", 40_000, 3, 5, 7),
    SIRC15("SIRC15", 40_000, 3, 8, 7),
    SIRC20("SIRC20", 40_000, 3, 13, 7),
    ;

    /** How many different commands a device can have. */
    internal val room: Int get() = 1 shl commandBits

    /** Whether other programs know it by its name. Files for them have to hold the signal itself otherwise. */
    val isCommon: Boolean get() = this != RC6_20 && this != RCMM

    /** One whole message, with the pause after it. */
    internal fun frame(address: Long, command: Long, turn: Int): List<Int> {
        val a = address and ((1L shl addressBits) - 1)
        val c = command and ((1L shl commandBits) - 1)
        return when (this) {
            NEC -> spaced(NEC_START, low(a, 8) + low(a.inv(), 8) + low(c, 8) + low(c.inv(), 8), 560, 560, 1690, 110_000)
            NEC_EXT -> spaced(NEC_START, low(a, 16) + low(c, 16), 560, 560, 1690, 110_000)
            NEC42 -> spaced(NEC_START, low(a, 13) + low(a.inv(), 13) + low(c, 8) + low(c.inv(), 8), 560, 560, 1690, 110_000)
            NEC42_EXT -> spaced(NEC_START, low(a, 26) + low(c, 16), 560, 560, 1690, 110_000)
            SAMSUNG -> spaced(4500 to 4500, low(a, 8) + low(a, 8) + low(c, 8) + low(c.inv(), 8), 560, 560, 1690, 108_000)
            PIONEER -> spaced(8500 to 4225, low(a, 8) + low(a.inv(), 8) + low(c, 8) + low(c.inv(), 8), 500, 500, 1500, 90_000)
            RCA -> spaced(4000 to 4000, low(a, 4) + low(c, 8) + low(a.inv(), 4) + low(c.inv(), 8), 500, 1000, 2000, 64_000)
            JVC -> spaced(8400 to 4200, low(a, 8) + low(c, 8), 525, 525, 1575, 60_000)
            KASEIKYO -> spaced(3456 to 1728, kaseikyo(a, c), 432, 432, 1296, 130_000)
            RC5 -> halves(listOf(true, true, turn % 2 == 1) + high(a, 5) + high(c, 6), 889, 114_000)
            RC5X -> halves(listOf(true, false, turn % 2 == 1) + high(a, 5) + high(c, 6), 889, 114_000)
            RC6 -> rc6(listOf(true, false, false, false), turn % 2 == 1, high(a, 8) + high(c, 8))
            // These boxes tell two presses apart by the pause alone.
            RC6_20 -> rc6(listOf(true, true, true, false), false, high(a, 12) + high(c, 8))
            RCMM -> rcmm((a and 0x80L.inv()) or (if (turn % 2 == 1) 0x80 else 0), c)
            SIRC, SIRC15, SIRC20 -> widths(low(c, 7) + low(a, addressBits))
        }
    }

    /** What some remotes send instead of the whole message while a button stays down. */
    internal val again: List<Int>?
        get() = when (this) {
            NEC, NEC_EXT, NEC42, NEC42_EXT -> listOf(9000, 2250, 560, 110_000 - 9000 - 2250 - 560)
            else -> null
        }

    /** The opposite of [frame]: what somebody has recorded. Null if it is something else. @param times without the pause at the end */
    internal fun read(times: List<Int>): KnownIr? = when (this) {
        NEC, NEC_EXT -> if (isFast(times)) null else bits(times, NEC_START, 32, 1100)?.let { bits ->
            val (a, b, c, d) = (0..3).map { number(bits.subList(it * 8, it * 8 + 8)) }
            if (a xor b == 0xFFL && c xor d == 0xFFL) KnownIr(NEC, a, c) else KnownIr(NEC_EXT, a or (b shl 8), c or (d shl 8))
        }
        NEC42, NEC42_EXT -> bits(times, NEC_START, 42, 1100)?.let { bits ->
            val a = number(bits.subList(0, 13))
            val c = number(bits.subList(26, 34))
            if (a xor number(bits.subList(13, 26)) == 0x1FFFL && c xor number(bits.subList(34, 42)) == 0xFFL) KnownIr(NEC42, a, c) else KnownIr(NEC42_EXT, number(bits.subList(0, 26)), number(bits.subList(26, 42)))
        }
        SAMSUNG -> bits(times, 4500 to 4500, 32, 1100)?.let { bits ->
            val (a, b, c, d) = (0..3).map { number(bits.subList(it * 8, it * 8 + 8)) }
            if (a == b && c xor d == 0xFFL) KnownIr(SAMSUNG, a, c) else null
        }
        PIONEER -> if (!isFast(times)) null else bits(times, 8500 to 4225, 32, 1000)?.let { bits ->
            val (a, b, c, d) = (0..3).map { number(bits.subList(it * 8, it * 8 + 8)) }
            if (a xor b == 0xFFL && c xor d == 0xFFL) KnownIr(PIONEER, a, c) else null
        }
        RCA -> bits(times, 4000 to 4000, 24, 1500)?.let { bits ->
            val a = number(bits.subList(0, 4))
            val c = number(bits.subList(4, 12))
            if (a xor number(bits.subList(12, 16)) == 0xFL && c xor number(bits.subList(16, 24)) == 0xFFL) KnownIr(RCA, a, c) else null
        }
        JVC -> bits(times, 8400 to 4200, 16, 1050)?.let { bits -> KnownIr(JVC, number(bits.subList(0, 8)), number(bits.subList(8, 16))) }
        KASEIKYO -> bits(times, 3456 to 1728, 48, 860)?.let { bits ->
            val bytes = bits.chunked(8).map { number(it) }
            val parity = (bytes[0] xor bytes[1]).let { (it xor (it shr 4)) and 0xF }
            if (bytes[2] and 0xF != parity || bytes[2] xor bytes[3] xor bytes[4] != bytes[5]) null
            else KnownIr(KASEIKYO, ((bytes[4] shr 6) shl 24) or (bytes[1] shl 16) or (bytes[0] shl 8) or ((bytes[2] shr 4) shl 4) or (bytes[3] and 0xF), (bytes[3] shr 4) or ((bytes[4] and 0x3F) shl 4))
        }
        RC5, RC5X -> halfBits(times, 889)?.let { bits ->
            if (bits.size != 14 || !bits[0]) null else KnownIr(if (bits[1]) RC5 else RC5X, number(bits.subList(3, 8).reversed()), number(bits.subList(8, 14).reversed()))
        }
        RC6 -> readRc6(times, listOf(true, false, false, false), 16)?.let { KnownIr(RC6, number(it.subList(0, 8).reversed()), number(it.subList(8, 16).reversed())) }
        RC6_20 -> readRc6(times, listOf(true, true, true, false), 20)?.let { KnownIr(RC6_20, number(it.subList(0, 12).reversed()), number(it.subList(12, 20).reversed())) }
        RCMM -> readRcmm(times)
        SIRC, SIRC15, SIRC20 -> readWidths(times)
    }

    private fun kaseikyo(address: Long, command: Long): List<Boolean> {
        val first = (address shr 8) and 0xFF
        val second = (address shr 16) and 0xFF
        val parity = (first xor second).let { (it xor (it shr 4)) and 0xF }
        val third = parity or (((address shr 4) and 0xF) shl 4)
        val fourth = (address and 0xF) or ((command and 0xF) shl 4)
        val fifth = (((address shr 24) and 3) shl 6) or (command shr 4)
        return listOf(first, second, third, fourth, fifth, third xor fourth xor fifth).flatMap { low(it, 8) }
    }

    /** Its first bits are ordinary ones. The one that flips with each press takes twice as long. */
    private fun rc6(mode: List<Boolean>, isFlipped: Boolean, data: List<Boolean>): List<Int> {
        val levels = mutableListOf<Pair<Boolean, Int>>()
        fun add(bit: Boolean, unit: Int) {
            levels += bit to unit
            levels += !bit to unit
        }
        for (bit in mode) add(bit, 444)
        add(isFlipped, 888)
        for (bit in data) add(bit, 444)
        return finished(listOf(2666, 889) + merged(levels), 107_000)
    }

    private fun readRc6(times: List<Int>, mode: List<Boolean>, count: Int): List<Boolean>? {
        if (times.size < 10 || !near(times[0], 2666) || !near(times[1], 889)) return null
        // In half bits: true for each one that is lit.
        val units = mutableListOf<Boolean>()
        for ((index, time) in times.drop(2).withIndex()) repeat((time / 444.0).roundToInt().also { if (it !in 1..4) return null }) { units += index % 2 == 0 }
        // Four bits, the long one, and the data.
        val size = 12 + 2 * count
        while (units.size < size) units += false
        if (units.size > size) return null
        fun bit(at: Int): Boolean? = if (units[at] != units[at + 1]) units[at] else null
        if (mode.indices.any { bit(it * 2) != mode[it] } || units[8] != units[9] || units[10] != units[11] || units[8] == units[10]) return null
        return (12..<size step 2).map { bit(it) ?: return null }
    }

    private fun rcmm(address: Long, command: Long): List<Int> {
        val pairs = high((address shl 8) or command, 32).chunked(2).map { (first, second) -> (if (first) 2 else 0) + (if (second) 1 else 0) }
        return finished(listOf(417, 278) + pairs.flatMap { listOf(167, 278 + 167 * it) } + 167, 100_000)
    }

    private fun readRcmm(times: List<Int>): KnownIr? {
        if (times.size != 35 || times[0] !in 320..520 || times[1] !in 190..370) return null
        if (times.drop(2).filterIndexed { index, _ -> index % 2 == 0 }.any { it !in 80..270 }) return null
        val value = times.drop(3).filterIndexed { index, _ -> index % 2 == 0 }.fold(0L) { sum, pause -> (sum shl 2) or ((pause - 278) / 167.0).roundToInt().also { if (it !in 0..3) return null }.toLong() }
        // The bit that flips with each press is no part of the address.
        return KnownIr(RCMM, (value shr 8) and 0x80L.inv(), value and 0xFF)
    }

    /** Sony's: here the light itself is short or long. */
    private fun widths(bits: List<Boolean>): List<Int> = finished(listOf(2400, 600) + bits.flatMap { listOf(if (it) 1200 else 600, 600) }.dropLast(1), 45_000)

    private fun readWidths(times: List<Int>): KnownIr? {
        if (times.size < 25 || !near(times[0], 2400) || !near(times[1], 600)) return null
        val lights = times.drop(2).filterIndexed { index, _ -> index % 2 == 0 }
        if (times.drop(3).filterIndexed { index, _ -> index % 2 == 0 }.any { !near(it, 600) } || lights.any { !near(it, 600) && !near(it, 1200) }) return null
        val bits = lights.map { it > 900 }
        val kind = when (bits.size) {
            12 -> SIRC
            15 -> SIRC15
            20 -> SIRC20
            else -> return null
        }
        return KnownIr(kind, number(bits.drop(7)), number(bits.take(7)))
    }

    companion object {
        private val NEC_START = 9000 to 4500

        /** Also by the names that other programs use. */
        fun named(name: String): IrProtocol? = entries.firstOrNull { it.label.equals(name, ignoreCase = true) } ?: when (name.lowercase()) {
            "necx", "necx2", "nec1", "nec2" -> NEC_EXT
            "samsung" -> SAMSUNG
            "panasonic" -> KASEIKYO
            "sony", "sony12" -> SIRC
            "sony15" -> SIRC15
            "sony20" -> SIRC20
            else -> null
        }

        /** What a recording means. It may hold the message several times. */
        fun recognise(times: List<Int>): KnownIr? {
            for (part in split(times)) for (protocol in entries) protocol.read(part)?.let { return it }
            return null
        }

        /** The messages between the long pauses. */
        internal fun split(times: List<Int>): List<List<Int>> {
            val parts = mutableListOf(mutableListOf<Int>())
            for ((index, time) in times.withIndex()) if (index % 2 == 1 && time > 9000) parts += mutableListOf<Int>() else parts.last() += time
            return parts.filter { it.size > 4 }
        }

        /** The last digit first. */
        private fun low(value: Long, bits: Int): List<Boolean> = List(bits) { (value shr it) and 1L == 1L }
        private fun high(value: Long, bits: Int): List<Boolean> = low(value, bits).reversed()
        private fun number(bits: List<Boolean>): Long = bits.foldIndexed(0L) { index, sum, bit -> if (bit) sum or (1L shl index) else sum }

        /** Pioneer's scheme differs from NEC's only in being a little faster: the ones take 2 ms instead of 2.25. */
        private fun isFast(times: List<Int>): Boolean = (3..<times.size - 1 step 2).map { times[it - 1] + times[it] }.filter { it > 1600 }.let { it.isNotEmpty() && it.average() < 2125 }
        private fun near(time: Int, wanted: Int): Boolean = abs(time - wanted) <= maxOf(wanted * 3 / 10, 200)

        /** The pause fills up what is missing until the next message may come. */
        private fun finished(times: List<Int>, period: Int): List<Int> = times + (period - times.sum()).coerceAtLeast(15_000)

        /** The length of each pause tells the bit. */
        private fun spaced(start: Pair<Int, Int>, bits: List<Boolean>, light: Int, zero: Int, one: Int, period: Int): List<Int> =
            finished(listOf(start.first, start.second) + bits.flatMap { listOf(light, if (it) one else zero) } + light, period)

        private fun bits(times: List<Int>, start: Pair<Int, Int>, count: Int, middle: Int): List<Boolean>? {
            if (times.size != count * 2 + 3 || !near(times[0], start.first) || !near(times[1], start.second)) return null
            if (times.drop(2).filterIndexed { index, _ -> index % 2 == 0 }.any { it > 900 } || times.drop(3).any { it > middle * 2.4 }) return null
            return List(count) { times[3 + it * 2] > middle }
        }

        /** Philips': each bit is a change in its middle. It begins after half a bit without light, which nobody sees. */
        private fun halves(bits: List<Boolean>, unit: Int, period: Int): List<Int> = finished(merged(bits.flatMap { listOf(!it to unit, it to unit) }.drop(1)), period)

        private fun halfBits(times: List<Int>, unit: Int): List<Boolean>? {
            val units = mutableListOf(false)
            for ((index, time) in times.withIndex()) repeat(if (near(time, unit)) 1 else if (near(time, unit * 2)) 2 else return null) { units += index % 2 == 0 }
            if (units.size % 2 == 1) units += false
            return units.chunked(2).map { (first, second) -> if (first == second) return null else second }
        }

        /** Joins neighbours that are alike, and leaves out the dark at the end. */
        private fun merged(levels: List<Pair<Boolean, Int>>): List<Int> {
            val times = mutableListOf<Int>()
            var last = false
            for ((isLit, unit) in levels.dropLastWhile { !it.first }) if (times.isNotEmpty() && isLit == last) times[times.lastIndex] += unit else {
                times += unit
                last = isLit
            }
            return times
        }
    }
}

/** Pronto's way to write a code, which most collections on the web use: groups of four digits. */
object Pronto {
    private const val UNIT = 0.241246

    fun looksLike(text: String): Boolean = Regex("""\s*0[01]0[0-9](\s+[0-9A-Fa-f]{4}){5,}\s*""").matches(text)

    fun parse(text: String): RawIr? {
        val words = text.trim().split(Regex("\\s+")).map { it.toIntOrNull(16) ?: return null }
        if (words.size < 6 || words[0] != 0 && words[0] != 0x100 || words[1] == 0) return null
        val cycle = words[1] * UNIT
        val once = words[2] * 2
        val again = words[3] * 2
        if (words.size < 4 + once + again) return null
        // Some codes have only the part for a button that stays down.
        val chosen = words.subList(4, 4 + once).ifEmpty { words.subList(4, 4 + again) }
        return RawIr((1_000_000 / cycle).roundToInt(), chosen.map { (it * cycle).roundToInt().coerceAtLeast(1) }).takeIf { it.isSane }
    }

    fun write(code: IrCode): String {
        val signal = code.press()
        val unit = (1_000_000 / (signal.carrier * UNIT)).roundToInt()
        val words = listOf(0, unit, signal.times.size / 2, 0) + signal.times.map { (it / (unit * UNIT)).roundToInt().coerceIn(1, 0xFFFF) }
        return words.joinToString(" ") { "%04X".format(it) }
    }
}
