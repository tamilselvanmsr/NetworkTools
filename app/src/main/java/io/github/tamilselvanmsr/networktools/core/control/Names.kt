package io.github.tamilselvanmsr.networktools.core.control

import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray

/**
 * The official numbers of Bluetooth and what they stand for, from the collection that Nordic Semiconductor keeps on GitHub.
 *
 * @param companies by their number in the advertisements
 * @param services and [values] by the four digits that they go by
 * @param looks what devices say that they are, such as "Door Lock"
 */
class NameLibrary(val companies: Map<Int, String> = emptyMap(), val services: Map<Int, String> = emptyMap(), val values: Map<Int, String> = emptyMap(), val looks: Map<Int, String> = emptyMap()) {
    val size: Int get() = companies.size + services.size + values.size + looks.size

    companion object {
        fun companies(text: String): Map<Int, String> = buildMap { for (item in JSONArray(text).objects()) item.optString("name").takeIf { it.isNotEmpty() }?.let { put(item.getInt("code"), tidy(it)) } }

        /** Those that a single maker has thought up have long numbers, and stay out. */
        fun numbers(text: String): Map<Int, String> = buildMap { for (item in JSONArray(text).objects()) item.optString("uuid").takeIf { it.length == 4 }?.toIntOrNull(16)?.let { put(it, item.optString("name")) } }

        fun looks(text: String): Map<Int, String> = buildMap {
            for (item in JSONArray(text).objects()) {
                val category = item.getInt("category")
                if (category == 0) continue
                put(category shl 6, item.optString("name"))
                for (finer in (item.optJSONArray("subcategory") ?: continue).objects()) put((category shl 6) or finer.getInt("value"), finer.optString("name"))
            }
        }

        private fun JSONArray.objects() = (0..<length()).asSequence().mapNotNull(::optJSONObject)

        private val legal = Regex(""",?\s*\(?\b(inc|incorporated|corp|corporation|co|company|ltd|limited|llc|gmbh|ag|ab|as|a/s|oy|bv|b\.v|n\.v|s\.a|sa|srl|s\.r\.l|s\.p\.a|spa|plc|pty|pvt|kg|kk|k\.k)\b\.?\)?""", RegexOption.IGNORE_CASE)

        /** "Apple, Inc." becomes "Apple". */
        fun tidy(name: String): String {
            var short = name.trim()
            // Only from the end, as in "Foo Co., Ltd.": a name may begin with such a word.
            while (true) {
                val last = legal.findAll(short).lastOrNull()?.takeIf { it.range.last >= short.length - 1 && it.range.first > 1 } ?: break
                short = short.substring(0, last.range.first).trim(' ', ',', '.', '&')
            }
            return short.ifEmpty { name }
        }
    }
}

/** The numbers of the makers of USB devices and of their products, from the list that Linux uses. Keyboards and mice have them over Bluetooth too. */
object UsbNames {
    /** @return the maker and the product, each "" when the list does not know it */
    fun find(lines: Sequence<String>, vendor: Int, product: Int): Pair<String, String> {
        val (wanted, item) = "%04x".format(vendor) to "%04x".format(product)
        var maker = ""
        for (line in lines) {
            if (line.isEmpty() || line[0] == '#') continue
            if (maker.isEmpty()) {
                if (line.startsWith(wanted, ignoreCase = true) && line.length > 6) maker = line.substring(4).trim()
            } else {
                // What the maker has made stands below it, behind one tab.
                if (line[0] != '\t') break
                if (line.getOrNull(1) != '\t' && line.startsWith(item, 1, ignoreCase = true)) return NameLibrary.tidy(maker) to line.substring(5).trim()
            }
        }
        return (if (maker.isEmpty()) "" else NameLibrary.tidy(maker)) to ""
    }

    fun count(lines: Sequence<String>): Int = lines.count { it.length > 6 && it[0] == '\t' && it[1] != '\t' }
}

/** What the app knows by heart comes first, and then what somebody has fetched from the web. */
object Names {
    @Volatile
    var library: NameLibrary = NameLibrary()

    /** Looks a model up in the list of USB devices. It is long, so it stays in its file. */
    @Volatile
    var usb: (vendor: Int, product: Int) -> Pair<String, String> = { _, _ -> "" to "" }
    private val models = ConcurrentHashMap<Pair<Int, Int>, String>()

    fun company(number: Int): String? = library.companies[number]
    fun service(number: Int): String? = library.services[number]?.takeIf { number != 0x1800 && number != 0x1801 }
    fun value(number: Int): String? = library.values[number]
    fun look(number: Int): String = if (number == 0) "" else library.looks[number].orEmpty()

    /** Reads a file the first time. "" if nobody knows it. */
    fun model(vendor: Int, product: Int): String {
        if (vendor == 0) return ""
        return Inputs.modelOf(vendor, product).ifEmpty { models.getOrPut(vendor to product) { usb(if (vendor == 0x004C) 0x05AC else vendor, product).let { (maker, name) -> if (name.isEmpty()) "" else if (name.contains(maker, ignoreCase = true)) name else "$maker $name" } } }
    }

    fun forget() = models.clear()

    /** Reads what a device says about its model: who has given the number of the maker, that number, the product and the version. */
    fun ofModel(bytes: ByteArray): String? {
        if (bytes.size < 7) return null
        fun number(at: Int) = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
        val (vendor, product) = number(1) to number(3)
        val isUsb = bytes[0].toInt() == 2
        val name = if (isUsb || vendor == 0x004C) model(vendor, product) else ""
        val maker = if (isUsb) Inputs.makerOf(vendor) else company(vendor).orEmpty()
        return listOf(name.ifEmpty { maker }, "%04X:%04X".format(vendor, product), "version %x.%02x".format(bytes[6], bytes[5])).filter { it.isNotEmpty() }.joinToString(" · ")
    }
}
