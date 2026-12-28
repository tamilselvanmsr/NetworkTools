package io.github.tamilselvanmsr.networktools.core.net

/**
 * Reads Apple's binary property lists: numbers, texts, bytes, lists and tables. The bytes come from strangers, so every length and every
 * reference is checked, and both the depth and the number of values have a limit.
 */
object BinaryPlist {
    private const val DEEPEST = 16
    private const val MOST_VALUES = 20_000

    /** The outermost value: usually a Map. Null if [bytes] are no property list or a damaged one. */
    fun parse(bytes: ByteArray): Any? = runCatching { Reader(bytes).read() }.getOrNull()

    private class Reader(private val bytes: ByteArray) {
        private val end = bytes.size - 32
        private val offsetSize: Int
        private val referenceSize: Int
        private val count: Int
        private val top: Int
        private val table: Int
        private var left = MOST_VALUES

        init {
            require(end >= 9 && String(bytes, 0, 7, Charsets.ISO_8859_1) == "bplist0")
            offsetSize = u8(end + 6)
            referenceSize = u8(end + 7)
            require(offsetSize in 1..8 && referenceSize in 1..8)
            count = place(number(end + 8, 8))
            top = place(number(end + 16, 8))
            table = place(number(end + 24, 8))
            require(top < count && table + count.toLong() * offsetSize <= end)
        }

        fun read(): Any? = value(top, 0)

        private fun u8(at: Int) = bytes[at].toInt() and 0xFF

        private fun number(at: Int, size: Int): Long = (at until at + size).fold(0L) { sum, index -> (sum shl 8) or u8(index).toLong() }

        /** Nothing in the file can be further along, or longer, than the file itself. */
        private fun place(number: Long): Int = number.also { require(it in 0..bytes.size) }.toInt()

        private fun value(index: Int, depth: Int): Any? {
            require(index < count && depth <= DEEPEST && left-- > 0)
            val at = place(number(table + index * offsetSize, offsetSize))
            require(at in 8 until table)
            val kind = u8(at) shr 4
            val low = u8(at) and 0x0F
            if (kind == 0) return if (low == 8 || low == 9) low == 9 else null
            if (kind in 1..3) {
                val size = 1 shl low
                require(size <= 16 && at + 1 + size <= table)
                // Whole numbers of 16 bytes only occur for unsigned ones, whose first half is empty.
                val raw = number(at + 1 + maxOf(0, size - 8), minOf(size, 8))
                return if (kind == 1) raw else if (size == 4) Float.fromBits(raw.toInt()).toDouble() else Double.fromBits(raw)
            }
            if (kind == 8) {
                require(low < 8 && at + 2 + low <= table)
                return number(at + 1, low + 1)
            }
            var start = at + 1
            var length = low
            if (low == 0x0F) {
                require(u8(start) shr 4 == 1 && u8(start) and 0x0F <= 3)
                val size = 1 shl (u8(start) and 0x0F)
                length = place(number(start + 1, size))
                start += 1 + size
            }
            fun reach(size: Int) = require(start + length.toLong() * size <= table)
            fun item(position: Int): Any? = value(place(number(start + position * referenceSize, referenceSize)), depth + 1)
            return when (kind) {
                4 -> reach(1).let { bytes.copyOfRange(start, start + length) }
                5 -> reach(1).let { String(bytes, start, length, Charsets.US_ASCII) }
                6 -> reach(2).let { String(bytes, start, length * 2, Charsets.UTF_16BE) }
                0x0A, 0x0C -> reach(referenceSize).let { List(length) { item(it) } }
                0x0D -> reach(referenceSize * 2).let { (0 until length).associate { item(it).toString() to item(length + it) } }
                else -> throw IllegalArgumentException()
            }
        }
    }
}
