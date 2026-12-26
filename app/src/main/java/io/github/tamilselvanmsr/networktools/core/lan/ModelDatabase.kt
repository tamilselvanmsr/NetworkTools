package io.github.tamilselvanmsr.networktools.core.lan

/** What a model code such as RMX3853 is sold as. */
data class Product(val code: String, val brand: String, val marketingName: String) {
    /** "realme GT 6T" and "Samsung Galaxy S23 Ultra": many names already start with the brand. */
    val name: String get() = if (marketingName.startsWith(brand, ignoreCase = true) || brand.contains(marketingName.substringBefore(' '), ignoreCase = true)) marketingName else "$brand $marketingName"
}

/** Google Play's list of Android devices, packed by tools/build_models.py. Searched in place, since it is large and rarely needed. */
class ModelDatabase(private val bytes: ByteArray) {
    /** Finds a model code anywhere in [text], as in "Homedroid RMX3853" or "Dalvik/2.1.0 (Linux; Android 14; SM-S918B Build/UP1A)". */
    fun find(text: String): Product? {
        if (bytes.isEmpty() || text.length < 5) return null
        lookup(text)?.let { return it }
        for (word in words.findAll(text).map { it.value }) {
            if (isCode(word)) lookup(word)?.let { return it }
            if (word.contains('_')) for (part in word.split('_')) if (isCode(part)) lookup(part)?.let { return it }
        }
        return null
    }

    /** Short words and plain numbers appear in the list too, but matching those would name the wrong device. */
    private fun isCode(word: String) = word.length >= 5 && word.any { it.isLetter() } && word.count { it.isDigit() } >= 2

    fun lookup(code: String): Product? {
        val key = code.trim().uppercase().toByteArray()
        if (key.isEmpty()) return null
        var low = 0
        var high = bytes.size
        while (low < high) {
            var start = (low + high) ushr 1
            while (start > low && bytes[start - 1] != NEW_LINE) start--
            var end = start
            while (end < bytes.size && bytes[end] != NEW_LINE) end++
            val order = compare(key, start)
            when {
                order == 0 -> return String(bytes, start, end - start).split('\t').let { Product(it[0], it[1], it[2]) }
                order < 0 -> high = start
                else -> low = end + 1
            }
        }
        return null
    }

    private fun compare(key: ByteArray, start: Int): Int {
        for (index in key.indices) {
            val other = bytes[start + index]
            if (other == TAB) return 1
            val difference = (key[index].toInt() and 0xFF) - (other.toInt() and 0xFF)
            if (difference != 0) return difference
        }
        return if (bytes[start + key.size] == TAB) 0 else -1
    }

    companion object {
        private const val NEW_LINE = '\n'.code.toByte()
        private const val TAB = '\t'.code.toByte()
        private val words = Regex("[A-Za-z0-9][A-Za-z0-9_-]{4,}")
        val Empty = ModelDatabase(ByteArray(0))
    }
}
