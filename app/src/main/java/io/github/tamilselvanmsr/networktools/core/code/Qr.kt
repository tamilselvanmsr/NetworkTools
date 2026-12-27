package io.github.tamilselvanmsr.networktools.core.code

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** A square of dark and light modules. */
class QrMatrix(val size: Int) {
    private val dark = BooleanArray(size * size)
    operator fun get(x: Int, y: Int): Boolean = dark[y * size + x]
    operator fun set(x: Int, y: Int, value: Boolean) {
        dark[y * size + x] = value
    }
}

/**
 * QR codes after ISO/IEC 18004: writes text as one, and reads one from its modules. [QrReader] finds the modules in a picture. Android's own
 * settings hand out a network's password in this form only.
 */
object QrCode {
    /** How much of a code may be damaged. The number is how it is written into the code. */
    enum class Level(internal val bits: Int) { LOW(1), MEDIUM(0), QUARTILE(3), HIGH(2) }

    private val checksPerBlock = arrayOf(
        intArrayOf(7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
        intArrayOf(10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28),
        intArrayOf(13, 22, 18, 26, 18, 24, 18, 22, 20, 24, 28, 26, 24, 20, 30, 24, 28, 28, 26, 30, 28, 30, 30, 30, 30, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
        intArrayOf(17, 28, 22, 16, 22, 28, 26, 26, 24, 28, 24, 28, 22, 24, 24, 30, 28, 28, 26, 28, 30, 24, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
    )
    private val blocks = arrayOf(
        intArrayOf(1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25),
        intArrayOf(1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49),
        intArrayOf(1, 1, 2, 2, 4, 4, 6, 6, 8, 8, 8, 10, 12, 16, 12, 17, 16, 18, 21, 20, 23, 23, 25, 27, 29, 34, 34, 35, 38, 40, 43, 45, 48, 51, 53, 56, 59, 62, 65, 68),
        intArrayOf(1, 1, 2, 4, 4, 4, 5, 6, 8, 8, 11, 11, 16, 16, 18, 16, 19, 21, 25, 25, 25, 34, 30, 32, 35, 37, 40, 42, 45, 48, 51, 54, 57, 60, 63, 66, 70, 74, 77, 81),
    )

    /** How many modules are left for data and checks once the fixed patterns are in. */
    private fun room(version: Int): Int {
        var modules = (16 * version + 128) * version + 64
        if (version >= 2) {
            val marks = version / 7 + 2
            modules -= (25 * marks - 10) * marks - 55
            if (version >= 7) modules -= 36
        }
        return modules / 8
    }

    private fun dataRoom(version: Int, level: Level) = room(version) - checksPerBlock[level.ordinal][version - 1] * blocks[level.ordinal][version - 1]

    private fun marks(version: Int): IntArray {
        if (version == 1) return IntArray(0)
        val count = version / 7 + 2
        val step = if (version == 32) 26 else (version * 4 + count * 2 + 1) / (count * 2 - 2) * 2
        val size = version * 4 + 17
        return IntArray(count) { index -> if (index == 0) 6 else size - 7 - (count - 1 - index) * step }
    }

    /** The fifteen bits that tell the level and the mask, with their own checks. */
    internal fun format(level: Level, mask: Int): Int {
        val data = (level.bits shl 3) or mask
        var rest = data
        repeat(10) { rest = (rest shl 1) xor ((rest ushr 9) * 0x537) }
        return ((data shl 10) or rest) xor 0x5412
    }

    internal fun versionBits(version: Int): Int {
        var rest = version
        repeat(12) { rest = (rest shl 1) xor ((rest ushr 11) * 0x1F25) }
        return (version shl 12) or rest
    }

    private fun isFlipped(mask: Int, x: Int, y: Int): Boolean = when (mask) {
        0 -> (x + y) % 2
        1 -> y % 2
        2 -> x % 3
        3 -> (x + y) % 3
        4 -> (x / 3 + y / 2) % 2
        5 -> x * y % 2 + x * y % 3
        6 -> (x * y % 2 + x * y % 3) % 2
        else -> ((x + y) % 2 + x * y % 3) % 2
    } == 0

    /** Draws everything that is the same in all codes of a size, and marks where that is. */
    private fun frame(version: Int): Pair<QrMatrix, QrMatrix> {
        val size = version * 4 + 17
        val code = QrMatrix(size)
        val fixed = QrMatrix(size)
        fun put(x: Int, y: Int, isDark: Boolean) {
            if (x !in 0..<size || y !in 0..<size) return
            code[x, y] = isDark
            fixed[x, y] = true
        }
        for (index in 0..<size) {
            put(6, index, index % 2 == 0)
            put(index, 6, index % 2 == 0)
        }
        for ((left, top) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) for (dy in -4..4) for (dx in -4..4) maxOf(abs(dx), abs(dy)).let { ring -> put(left + dx, top + dy, ring != 2 && ring != 4) }
        val marks = marks(version)
        for ((row, y) in marks.withIndex()) for ((column, x) in marks.withIndex()) {
            if (row == 0 && column == 0 || row == 0 && column == marks.lastIndex || row == marks.lastIndex && column == 0) continue
            for (dy in -2..2) for (dx in -2..2) put(x + dx, y + dy, maxOf(abs(dx), abs(dy)) != 1)
        }
        for (index in 0..8) {
            if (index != 6) {
                fixed[8, index] = true
                fixed[index, 8] = true
            }
            if (index < 8) {
                fixed[size - 1 - index, 8] = true
                fixed[8, size - 1 - index] = true
            }
        }
        put(8, size - 8, true)
        if (version >= 7) versionBits(version).let { bits ->
            for (index in 0..<18) {
                val isDark = (bits ushr index) and 1 == 1
                put(size - 11 + index % 3, index / 3, isDark)
                put(index / 3, size - 11 + index % 3, isDark)
            }
        }
        return code to fixed
    }

    /** Where the bits of the format are: the first copy, then the second one. */
    private fun formatSpots(size: Int): List<List<Pair<Int, Int>>> = listOf(
        (0..5).map { 8 to it } + listOf(8 to 7, 8 to 8, 7 to 8) + (9..14).map { 14 - it to 8 },
        (0..7).map { size - 1 - it to 8 } + (8..14).map { 8 to size - 15 + it },
    )

    /** Every place for data, in the order in which the bits go in: up and down in strips of two, from the right. */
    private inline fun walk(fixed: QrMatrix, visit: (x: Int, y: Int) -> Unit) {
        var right = fixed.size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (step in 0..<fixed.size) for (side in 0..1) {
                val x = right - side
                val y = if ((right + 1) and 2 == 0) fixed.size - 1 - step else step
                if (!fixed[x, y]) visit(x, y)
            }
            right -= 2
        }
    }

    /** @throws IllegalArgumentException if the text is longer than a code of a sensible size takes */
    fun write(text: String, level: Level = Level.MEDIUM): QrMatrix {
        val bytes = text.toByteArray()
        val version = (1..25).firstOrNull { bytes.size + (if (it < 10) 2 else 3) <= dataRoom(it, level) } ?: throw IllegalArgumentException("Too long for a code")
        val bits = StringBuilder("0100").append(bytes.size.toString(2).padStart(if (version < 10) 8 else 16, '0'))
        for (byte in bytes) bits.append((byte.toInt() and 0xFF).toString(2).padStart(8, '0'))
        val room = dataRoom(version, level)
        bits.append("0".repeat(minOf(4, room * 8 - bits.length)))
        while (bits.length % 8 != 0) bits.append('0')
        val data = IntArray(room) { index -> if (index * 8 < bits.length) bits.substring(index * 8, index * 8 + 8).toInt(2) else if ((index - bits.length / 8) % 2 == 0) 0xEC else 0x11 }
        val all = weave(data, version, level)
        val (code, fixed) = frame(version)
        var at = 0
        walk(fixed) { x, y ->
            if (at < all.size * 8) code[x, y] = (all[at ushr 3] ushr (7 - (at and 7))) and 1 == 1
            at++
        }
        return (0..7).map { mask -> dressed(code, fixed, level, mask) }.minBy(::penalty)
    }

    private fun dressed(code: QrMatrix, fixed: QrMatrix, level: Level, mask: Int): QrMatrix {
        val done = QrMatrix(code.size)
        for (y in 0..<code.size) for (x in 0..<code.size) done[x, y] = code[x, y] != (!fixed[x, y] && isFlipped(mask, x, y))
        val bits = format(level, mask)
        for (copy in formatSpots(code.size)) copy.forEachIndexed { index, (x, y) -> done[x, y] = (bits ushr index) and 1 == 1 }
        done[8, code.size - 8] = true
        return done
    }

    /** Large patches and what looks like a corner make a code hard to read. */
    private fun penalty(code: QrMatrix): Int {
        var sum = 0
        var dark = 0
        for (line in 0..<code.size) for (isRow in listOf(true, false)) {
            var run = 0
            var last = false
            var recent = 0
            for (index in 0..<code.size) {
                val isDark = if (isRow) code[index, line] else code[line, index]
                if (isRow && isDark) dark++
                run = if (index > 0 && isDark == last) run + 1 else 1
                if (run == 5) sum += 3 else if (run > 5) sum++
                last = isDark
                recent = ((recent shl 1) and 0x7FF) or (if (isDark) 1 else 0)
                if (index >= 10 && (recent == 0b00001011101 || recent == 0b10111010000)) sum += 40
            }
        }
        for (y in 0..<code.size - 1) for (x in 0..<code.size - 1) if (code[x, y] == code[x + 1, y] && code[x, y] == code[x, y + 1] && code[x, y] == code[x + 1, y + 1]) sum += 3
        return sum + abs(dark * 20 / (code.size * code.size) - 10) * 10
    }

    /** Adds the checks to each block, and mixes the blocks so that a scratch hits a little of each. */
    private fun weave(data: IntArray, version: Int, level: Level): IntArray {
        val count = blocks[level.ordinal][version - 1]
        val checks = checksPerBlock[level.ordinal][version - 1]
        val all = room(version)
        val short = count - all % count
        val size = all / count - checks
        val parts = mutableListOf<Pair<IntArray, IntArray>>()
        var from = 0
        for (index in 0..<count) {
            val length = size + if (index < short) 0 else 1
            data.copyOfRange(from, from + length).let { parts += it to Field.checks(it, checks) }
            from += length
        }
        return ((0..size).flatMap { index -> parts.mapNotNull { it.first.getOrNull(index) } } + (0..<checks).flatMap { index -> parts.map { it.second[index] } }).toIntArray()
    }

    /** @return the text, or null if this is no code or too much of it is damaged */
    fun read(code: QrMatrix): String? {
        val version = (code.size - 17) / 4
        if (version !in 1..40 || code.size != version * 4 + 17) return null
        // Up to three wrong bits still leave the right one the nearest.
        val (level, mask) = formatSpots(code.size).flatMap { copy ->
            val bits = copy.foldIndexed(0) { index, sum, (x, y) -> if (code[x, y]) sum or (1 shl index) else sum }
            Level.entries.flatMap { level -> (0..7).map { mask -> Triple(Integer.bitCount(bits xor format(level, mask)), level, mask) } }
        }.minBy { it.first }.takeIf { it.first <= 3 }?.let { it.second to it.third } ?: return null
        val (_, fixed) = frame(version)
        val all = IntArray(room(version))
        var at = 0
        walk(fixed) { x, y ->
            if (at < all.size * 8 && code[x, y] != isFlipped(mask, x, y)) all[at ushr 3] = all[at ushr 3] or (1 shl (7 - (at and 7)))
            at++
        }
        val count = blocks[level.ordinal][version - 1]
        val checks = checksPerBlock[level.ordinal][version - 1]
        val short = count - all.size % count
        val size = all.size / count - checks
        val parts = List(count) { index -> IntArray(size + checks + if (index < short) 0 else 1) }
        var next = 0
        for (index in 0..size) for ((number, part) in parts.withIndex()) if (index < size || number >= short) part[index] = all[next++]
        for (index in 0..<checks) for (part in parts) part[part.size - checks + index] = all[next++]
        val data = parts.flatMap { part -> if (!Field.mend(part, checks)) return null else part.take(part.size - checks) }
        return text(data, version)
    }

    private const val LETTERS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"

    private fun text(data: List<Int>, version: Int): String? {
        var at = 0
        fun left() = data.size * 8 - at
        fun take(count: Int): Int {
            var value = 0
            repeat(count) {
                value = (value shl 1) or ((data[at ushr 3] ushr (7 - (at and 7))) and 1)
                at++
            }
            return value
        }
        val out = java.io.ByteArrayOutputStream()
        val size = if (version < 10) 0 else if (version < 27) 1 else 2
        while (left() >= 4) {
            when (take(4)) {
                0 -> break
                1 -> {
                    var count = take(intArrayOf(10, 12, 14)[size])
                    while (count > 0) {
                        val digits = minOf(3, count)
                        if (left() < digits * 3 + 1) return null
                        out.write(take(digits * 3 + 1).toString().padStart(digits, '0').toByteArray())
                        count -= digits
                    }
                }
                2 -> {
                    var count = take(intArrayOf(9, 11, 13)[size])
                    while (count > 0) {
                        if (left() < if (count > 1) 11 else 6) return null
                        if (count > 1) take(11).let { out.write((LETTERS.getOrElse(it / 45) { '?' }.toString() + LETTERS[it % 45]).toByteArray()) } else out.write(LETTERS.getOrElse(take(6)) { '?' }.code)
                        count -= 2
                    }
                }
                4 -> {
                    val count = take(if (size == 0) 8 else 16)
                    if (left() < count * 8) return null
                    repeat(count) { out.write(take(8)) }
                }
                // Tells the character set, which is UTF-8 nearly always.
                7 -> if (take(1) == 0) take(7) else if (take(1) == 0) take(14) else take(21)
                else -> return null
            }
        }
        return out.toByteArray().toString(Charsets.UTF_8).ifEmpty { null }
    }

    /** Arithmetic in which bytes can be divided by each other, for the checks after Reed and Solomon. */
    internal object Field {
        private val power = IntArray(512)
        private val logarithm = IntArray(256)

        init {
            var value = 1
            for (index in 0..<255) {
                power[index] = value
                power[index + 255] = value
                logarithm[value] = index
                value = value shl 1
                if (value > 255) value = value xor 0x11D
            }
        }

        private fun times(a: Int, b: Int) = if (a == 0 || b == 0) 0 else power[logarithm[a] + logarithm[b]]
        private fun over(a: Int, b: Int) = if (a == 0) 0 else power[logarithm[a] + 255 - logarithm[b]]

        fun checks(data: IntArray, count: Int): IntArray {
            // The product of (x - 2^i), without its leading one.
            val divisor = IntArray(count).also { it[count - 1] = 1 }
            var root = 1
            repeat(count) {
                for (index in divisor.indices) divisor[index] = times(divisor[index], root) xor (divisor.getOrElse(index + 1) { 0 })
                root = times(root, 2)
            }
            val rest = IntArray(count)
            for (value in data) {
                val factor = value xor rest[0]
                rest.copyInto(rest, 0, 1)
                rest[count - 1] = 0
                for (index in rest.indices) rest[index] = rest[index] xor times(divisor[index], factor)
            }
            return rest
        }

        /** Repairs [block] in place. @return false if too much of it is wrong */
        fun mend(block: IntArray, checks: Int): Boolean {
            fun syndromes() = IntArray(checks) { index -> block.fold(0) { sum, value -> times(sum, power[index]) xor value } }
            val signs = syndromes()
            if (signs.all { it == 0 }) return true
            // Berlekamp and Massey: the shortest rule that explains the signs has the places of the errors for its roots.
            var rule = intArrayOf(1)
            var old = intArrayOf(1)
            var length = 0
            var gap = 1
            var before = 1
            for (index in 0..<checks) {
                var miss = signs[index]
                for (step in 1..length) miss = miss xor times(rule.getOrElse(step) { 0 }, signs[index - step])
                if (miss == 0) {
                    gap++
                    continue
                }
                val factor = over(miss, before)
                val next = IntArray(maxOf(rule.size, old.size + gap)) { rule.getOrElse(it) { 0 } xor times(factor, old.getOrElse(it - gap) { 0 }) }
                if (2 * length <= index) {
                    length = index + 1 - length
                    old = rule
                    before = miss
                    gap = 1
                } else gap++
                rule = next
            }
            if (length > checks / 2) return false
            val worth = IntArray(checks) { index -> (0..minOf(index, length)).fold(0) { sum, step -> sum xor times(rule.getOrElse(step) { 0 }, signs[index - step]) } }
            var found = 0
            for (place in block.indices) {
                val inverse = power[(255 - (block.size - 1 - place)) % 255]
                fun at(terms: IntArray) = terms.foldRight(0) { value, sum -> times(sum, inverse) xor value }
                if (at(rule) != 0) continue
                // Only every other term is left of the rule's slope.
                val slope = (1..<rule.size step 2).fold(0) { sum, step -> sum xor times(rule[step], (1..<step).fold(1) { product, _ -> times(product, inverse) }) }
                if (slope == 0) return false
                block[place] = block[place] xor times(power[(block.size - 1 - place) % 255], over(at(worth), slope))
                found++
            }
            return found == length && syndromes().all { it == 0 }
        }
    }
}

/** Finds a QR code in a picture, such as a screenshot or a photo taken straight on. */
object QrReader {
    private class Spot(var x: Float, var y: Float, var module: Float, var votes: Int)

    /** @param light how bright each point is, from 0 to 255, row by row */
    fun read(width: Int, height: Int, light: IntArray): String? {
        for (dark in listOf(byLevel(light), byNeighbours(width, height, light))) {
            find(width, height, dark)?.let { return it }
            // In a dark theme, some draw them the other way round.
            find(width, height, BooleanArray(dark.size) { !dark[it] })?.let { return it }
        }
        return null
    }

    /** One level for the whole picture, between its dark and its light parts. */
    private fun byLevel(light: IntArray): BooleanArray {
        val counts = IntArray(256)
        for (value in light) counts[value.coerceIn(0, 255)]++
        val sum = counts.withIndex().sumOf { (value, count) -> value.toDouble() * count }
        var below = 0.0
        var number = 0.0
        var best = -1.0
        var level = 128
        for (value in 0..254) {
            number += counts[value]
            below += value.toDouble() * counts[value]
            val rest = light.size - number
            if (number == 0.0 || rest == 0.0) continue
            val gap = below / number - (sum - below) / rest
            val worth = number * rest * gap * gap
            if (worth > best) {
                best = worth
                level = value
            }
        }
        return BooleanArray(light.size) { light[it] <= level }
    }

    /** Dark is what is darker than its surroundings. That helps with shadows and coloured pages. */
    private fun byNeighbours(width: Int, height: Int, light: IntArray): BooleanArray {
        val sums = LongArray((width + 1) * (height + 1))
        for (y in 0..<height) {
            var row = 0L
            for (x in 0..<width) {
                row += light[y * width + x]
                sums[(y + 1) * (width + 1) + x + 1] = sums[y * (width + 1) + x + 1] + row
            }
        }
        val reach = maxOf(8, minOf(width, height) / 12)
        return BooleanArray(light.size) { at ->
            val x = at % width
            val y = at / width
            val (left, right) = maxOf(0, x - reach) to minOf(width, x + reach + 1)
            val (top, bottom) = maxOf(0, y - reach) to minOf(height, y + reach + 1)
            val sum = sums[bottom * (width + 1) + right] - sums[top * (width + 1) + right] - sums[bottom * (width + 1) + left] + sums[top * (width + 1) + left]
            light[at] * ((right - left) * (bottom - top)).toLong() < sum * 85 / 100
        }
    }

    /** Dark, light, dark, light and dark again in the widths 1, 1, 3, 1 and 1: only the corners of a code look like that from every side. */
    private fun moduleOf(runs: IntArray): Float {
        val module = runs.sum() / 7f
        if (runs.any { it == 0 } || module < 1f) return 0f
        val slack = module / 2 + 0.5f
        return if (abs(runs[0] - module) < slack && abs(runs[1] - module) < slack && abs(runs[2] - 3 * module) < 3 * slack && abs(runs[3] - module) < slack && abs(runs[4] - module) < slack) module else 0f
    }

    private fun find(width: Int, height: Int, dark: BooleanArray): String? {
        val spots = mutableListOf<Spot>()

        /** The middle of such a pattern through a point, along one direction. NaN if there is none. */
        fun middle(x: Int, y: Int, dx: Int, dy: Int, most: Int): Pair<Float, Float> {
            val runs = IntArray(5)
            fun isDark(step: Int): Boolean? = (x + step * dx).let { px -> (y + step * dy).let { py -> if (px in 0..<width && py in 0..<height) dark[py * width + px] else null } }
            var back = 0
            for (part in 2 downTo 0) while (isDark(back) == (part % 2 == 0) && runs[part] <= most) {
                runs[part]++
                back--
            }
            var ahead = 1
            for (part in 2..4) while (isDark(ahead) == (part % 2 == 0) && runs[part] <= most * 2) {
                runs[part]++
                ahead++
            }
            val module = moduleOf(runs)
            return if (module == 0f) Float.NaN to 0f else (ahead - runs[4] - runs[3] - runs[2] / 2f) to module
        }

        for (y in 0..<height) {
            val runs = IntArray(5)
            var part = 0
            fun check(end: Int) {
                val module = moduleOf(runs)
                if (module == 0f) return
                val x = end - runs[4] - runs[3] - runs[2] / 2f
                val most = (module * 5).roundToInt() + 2
                val (down, tall) = middle(x.toInt(), y, 0, 1, most)
                if (down.isNaN() || abs(tall - module) > module * 0.6f) return
                val centerY = y + down
                val (across, wide) = middle(x.toInt(), centerY.toInt().coerceIn(0, height - 1), 1, 0, most)
                if (across.isNaN()) return
                val centerX = x.toInt() + across
                val size = (tall + wide) / 2
                val known = spots.firstOrNull { abs(it.x - centerX) < size * 2 && abs(it.y - centerY) < size * 2 }
                if (known == null) spots += Spot(centerX, centerY, size, 1) else {
                    known.x = (known.x * known.votes + centerX) / (known.votes + 1)
                    known.y = (known.y * known.votes + centerY) / (known.votes + 1)
                    known.module = (known.module * known.votes + size) / (known.votes + 1)
                    known.votes++
                }
            }
            for (x in 0..<width) {
                val isDark = dark[y * width + x]
                if (isDark == (part % 2 == 0)) runs[part]++ else if (part == 0 && runs[0] == 0) continue else if (part < 4) runs[++part]++ else {
                    check(x)
                    runs.copyInto(runs, 0, 2)
                    runs[3] = 1
                    runs[4] = 0
                    part = 3
                }
            }
            if (part == 4) check(width)
        }
        val best = spots.filter { it.votes >= 2 }.sortedByDescending { it.votes }.take(12)
        val triples = mutableListOf<Pair<Float, List<Spot>>>()
        for (a in best.indices) for (b in a + 1..<best.size) for (c in b + 1..<best.size) {
            val three = listOf(best[a], best[b], best[c])
            val modules = three.map { it.module }
            if (modules.max() > modules.min() * 1.6f) continue
            // The corner opposite the longest side is the one between the other two.
            val corner = three.maxBy { spot -> three.filter { it !== spot }.let { (p, q) -> hypot(p.x - q.x, p.y - q.y) } }
            val (p, q) = three.filter { it !== corner }
            val (first, second) = hypot(p.x - corner.x, p.y - corner.y) to hypot(q.x - corner.x, q.y - corner.y)
            val angle = ((p.x - corner.x) * (q.x - corner.x) + (p.y - corner.y) * (q.y - corner.y)) / (first * second)
            val error = abs(angle) + abs(first - second) / maxOf(first, second)
            if (error > 0.35f || minOf(first, second) < modules.average() * 12) continue
            val isTurned = (p.x - corner.x) * (q.y - corner.y) - (p.y - corner.y) * (q.x - corner.x) < 0
            triples += error to if (isTurned) listOf(corner, q, p) else listOf(corner, p, q)
        }
        for ((_, three) in triples.sortedBy { it.first }.take(6)) {
            val (corner, right, below) = three
            val module = three.map { it.module }.average().toFloat()
            val guess = (hypot(right.x - corner.x, right.y - corner.y) + hypot(below.x - corner.x, below.y - corner.y)) / 2 / module + 7
            val version = ((guess - 17) / 4).roundToInt()
            for (candidate in listOf(version, version - 1, version + 1).filter { it in 1..40 }) {
                val size = candidate * 4 + 17
                val code = QrMatrix(size)
                val span = size - 7f
                for (y in 0..<size) for (x in 0..<size) {
                    val (across, down) = (x - 3f) / span to (y - 3f) / span
                    val px = corner.x + (right.x - corner.x) * across + (below.x - corner.x) * down
                    val py = corner.y + (right.y - corner.y) * across + (below.y - corner.y) * down
                    code[x, y] = dark[py.toInt().coerceIn(0, height - 1) * width + px.toInt().coerceIn(0, width - 1)]
                }
                QrCode.read(code)?.let { return it }
            }
        }
        return null
    }
}
