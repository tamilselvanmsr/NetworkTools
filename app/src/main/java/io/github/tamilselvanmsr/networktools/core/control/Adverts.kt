package io.github.tamilselvanmsr.networktools.core.control

import java.util.UUID

/** What a Bluetooth device shouts to everybody around, several times a second. */
class Advert(val name: String, val services: Set<Int>, val longServices: Set<UUID>, val makers: Map<Int, ByteArray>, val data: Map<Int, ByteArray>, val appearance: Int) {
    companion object {
        val Empty = Advert("", emptySet(), emptySet(), emptyMap(), emptyMap(), 0)

        /** Each part tells its length and kind. Whatever is cut off gets left out. */
        fun parse(bytes: ByteArray): Advert {
            var name = ""
            val services = mutableSetOf<Int>()
            val longServices = mutableSetOf<UUID>()
            val makers = mutableMapOf<Int, ByteArray>()
            val data = mutableMapOf<Int, ByteArray>()
            var appearance = 0
            fun number(at: Int) = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
            var at = 0
            while (at + 1 < bytes.size) {
                val size = bytes[at].toInt() and 0xFF
                val end = at + 1 + size
                if (size == 0 || end > bytes.size) break
                val start = at + 2
                when (bytes[at + 1].toInt() and 0xFF) {
                    0x02, 0x03 -> for (index in start..end - 2 step 2) services += number(index)
                    0x06, 0x07 -> for (index in start..end - 16 step 16) longServices += uuid(bytes, index)
                    0x08, 0x09 -> String(bytes, start, end - start).trim('\u0000', ' ').let { if (it.length > name.length) name = it }
                    0x16 -> if (size >= 3) data[number(start)] = bytes.copyOfRange(start + 2, end)
                    0x19 -> if (size >= 3) appearance = number(start)
                    0xFF -> if (size >= 3) makers[number(start)] = bytes.copyOfRange(start + 2, end)
                }
                at = end
            }
            return Advert(name.filterNot { it.isISOControl() }, services, longServices, makers, data, appearance)
        }

        private fun uuid(bytes: ByteArray, at: Int): UUID {
            fun part(from: Int) = (0..7).fold(0L) { sum, index -> (sum shl 8) or (bytes[at + from - index].toLong() and 0xFF) }
            return UUID(part(15), part(7))
        }
    }
}

/**
 * Something that is around and sends over Bluetooth.
 *
 * @param signal in dBm. Null for one that the phone only knows from earlier
 * @param hint what one can do about it if this app cannot control it
 */
data class Beacon(
    val address: String, val name: String, val maker: String, val kind: GadgetKind, val signal: Int?, val canConnect: Boolean, val obeys: Boolean, val isPaired: Boolean = false, val isConnected: Boolean = false,
    val readings: List<Pair<String, String>> = emptyList(), val hint: String = "", val details: Map<String, String> = emptyMap(), val seen: Long = 0,
) {
    val title: String get() = name.ifEmpty { if (maker.isEmpty()) "Without a name" else "$maker device" }

    /** Phones, watches and trackers change their address every few minutes, so that nobody can follow them. */
    fun toGadget(): Gadget = Gadget("ble:$address", Way.BLUETOOTH, kind, address, 0, maker, "", name, details)
}

object Beacons {
    private val companies = mapOf(
        0x0001 to "Nokia", 0x0006 to "Microsoft", 0x004C to "Apple", 0x0059 to "Nordic", 0x0075 to "Samsung", 0x0087 to "Garmin", 0x008A to "Jawbone", 0x009E to "Bose", 0x00C4 to "LG", 0x00CD to "Microchip", 0x00D2 to "AMS", 0x00E0 to "Google", 0x0100 to "TomTom", 0x0103 to "Bang & Olufsen",
        0x012D to "Sony", 0x0157 to "Huami", 0x0171 to "Amazon", 0x01A9 to "Canon", 0x01AB to "Meta", 0x01D1 to "Polar", 0x01DA to "Logitech", 0x01DD to "Philips", 0x027D to "Huawei", 0x02E5 to "Espressif", 0x02FF to "Silicon Labs", 0x038F to "Xiaomi", 0x03C1 to "Ember", 0x0494 to "Sennheiser", 0x0499 to "Ruuvi",
        0x04D8 to "Harman", 0x0553 to "Nintendo", 0x0583 to "Oppo", 0x05A7 to "Sonos", 0x060F to "Signify", 0x067C to "Tile", 0x072F to "OnePlus", 0x0757 to "Vivo", 0x07D0 to "Tuya", 0x08A4 to "Realme", 0x0969 to "SwitchBot", 0x0A78 to "Tuya", 0x8801 to "Govee", 0x8802 to "Govee", 0xEC88 to "Govee", 0x0057 to "Harman", 0x0310 to "SGL",
    )
    private val members = mapOf(
        0xFE2C to "Google", 0xFEAA to "Google", 0xFEF3 to "Google", 0xFCF1 to "Google", 0xFD6F to "Exposure notification", 0xFE95 to "Xiaomi", 0xFDAA to "Xiaomi", 0xFD5A to "Samsung", 0xFD69 to "Samsung", 0xFEED to "Tile", 0xFEEC to "Tile", 0xFE0F to "Signify", 0xFE9F to "Google", 0xFEB8 to "Meta", 0xFD3D to "SwitchBot", 0xFD50 to "Tuya", 0xFE07 to "Sonos",
        0xFEBE to "Bose", 0xFDD2 to "Bose", 0xFE59 to "Nordic", 0xFE00 to "Amazon", 0xFE03 to "Amazon", 0xFE15 to "Amazon", 0xFFF6 to "Matter", 0xFCB2 to "Apple",
    )

    /** What the Bluetooth of old says about a device: a major class and a finer one below it. */
    fun kindOf(deviceClass: Int): GadgetKind = when (deviceClass and 0x1FFC) {
        0x043C, 0x0438, 0x0444 -> GadgetKind.TV
        0x0424, 0x042C, 0x0430 -> GadgetKind.BOX
        else -> when (deviceClass and 0x1F00) {
            0x0100 -> GadgetKind.COMPUTER
            0x0400 -> GadgetKind.SPEAKER
            else -> GadgetKind.OTHER
        }
    }

    private fun kindOf(name: String, advert: Advert): GadgetKind = when {
        BleTongue.isLight(name) || advert.appearance shr 6 in listOf(0x15, 0x16, 0x1F) -> GadgetKind.LIGHT
        Regex("""\b(tv|bravia|viera)\b|\[TV]""", RegexOption.IGNORE_CASE).containsMatchIn(name) || advert.appearance shr 6 == 5 -> GadgetKind.TV
        advert.appearance shr 6 in listOf(0x21, 0x25) || Regex("speaker|soundbar|buds|headphone|earphone|airpods|jbl|bose|boat |soundcore|\\bWH-|\\bWF-", RegexOption.IGNORE_CASE).containsMatchIn(name) -> GadgetKind.SPEAKER
        advert.appearance shr 6 == 2 -> GadgetKind.COMPUTER
        Regex("plug|socket|switch", RegexOption.IGNORE_CASE).containsMatchIn(name) -> GadgetKind.PLUG
        Regex("\\bfan\\b", RegexOption.IGNORE_CASE).containsMatchIn(name) -> GadgetKind.FAN
        Regex("vacuum|roborock", RegexOption.IGNORE_CASE).containsMatchIn(name) -> GadgetKind.VACUUM
        else -> GadgetKind.OTHER
    }

    fun read(address: String, name: String, advert: Advert, signal: Int, canConnect: Boolean, seen: Long): Beacon {
        val called = name.ifEmpty { advert.name }
        val maker = advert.makers.keys.firstNotNullOfOrNull(companies::get) ?: (advert.services + advert.data.keys).firstNotNullOfOrNull(members::get).orEmpty()
        val bot = (advert.data[0xFD3D] ?: advert.data[0x0D00])?.firstOrNull()?.toInt()?.and(0x7F)?.toChar()?.takeIf { maker == "SwitchBot" || advert.data.containsKey(0x0D00) }
        val kind = when (bot) {
            'g', 'j' -> GadgetKind.PLUG
            'u', 'r' -> GadgetKind.LIGHT
            'H', 'c', '{' -> GadgetKind.OTHER
            else -> kindOf(called, advert)
        }
        val obeys = canConnect && (kind == GadgetKind.LIGHT && maker !in listOf("Tuya", "Xiaomi") || bot != null && bot in "Hc{gj" || 0xFE0F in advert.services)
        val hint = when {
            obeys -> ""
            maker == "Tuya" -> "It only obeys who knows its secret key, and that lies with the maker (apps Smart Life, Tuya and others)."
            maker == "Apple" && 0x12 == advert.makers[0x4C]?.firstOrNull()?.toInt() -> "An AirTag or something else that Apple's network looks for."
            maker == "Tile" -> "A tracker. It only answers its owner's app."
            maker == "Matter" || 0xFFF6 in advert.data -> "It waits to be set up, for instance with Google Home."
            else -> ""
        }
        return Beacon(address, called, maker, kind, signal, canConnect, obeys, readings = readings(advert), hint = hint, details = if (bot == null) emptyMap() else mapOf("bot" to "$bot"), seen = seen)
    }

    /** Many thermometers tell everybody what they measure. */
    internal fun readings(advert: Advert): List<Pair<String, String>> {
        fun byte(data: ByteArray, at: Int) = data[at].toInt() and 0xFF
        fun high(data: ByteArray, at: Int) = (data[at].toInt() shl 8) or byte(data, at + 1)
        fun low(data: ByteArray, at: Int) = (data[at + 1].toInt() shl 8) or byte(data, at)
        fun climate(temperature: Double?, humidity: Double?, battery: Int?) = listOfNotNull(temperature?.let { "Temperature" to "%.1f °C".format(it) }, humidity?.let { "Humidity" to "%.0f %%".format(it) }, battery?.let { "Battery" to "$it %" })
        // Govee: temperature and humidity share a number.
        advert.makers[0xEC88]?.takeIf { it.size >= 5 }?.let { data ->
            val both = (byte(data, 1) shl 16) or (byte(data, 2) shl 8) or byte(data, 3)
            val value = both and 0x7FFFFF
            return climate(value / 1000 / 10.0 * if (both and 0x800000 != 0) -1 else 1, value % 1000 / 10.0, byte(data, 4) and 0x7F)
        }
        // Ruuvi's fifth format.
        advert.makers[0x0499]?.takeIf { it.size >= 7 && it[0].toInt() == 5 }?.let { data -> return climate(high(data, 1) * 0.005, (high(data, 3) and 0xFFFF) * 0.0025, null) + ("Air pressure" to "%.0f hPa".format(((high(data, 5) and 0xFFFF) + 50_000) / 100.0)) }
        // Xiaomi's thermometers with software of the open kind.
        advert.data[0x181A]?.let { data ->
            if (data.size == 13) return climate(high(data, 6) / 10.0, byte(data, 8).toDouble(), byte(data, 9))
            if (data.size == 15) return climate(low(data, 6) / 100.0, (low(data, 8) and 0xFFFF) / 100.0, byte(data, 12))
        }
        // SwitchBot's meters.
        (advert.data[0xFD3D] ?: advert.data[0x0D00])?.takeIf { it.size >= 6 && (it[0].toInt() and 0x7F).toChar() in "Ti" }?.let { data ->
            val degrees = (byte(data, 4) and 0x7F) + (byte(data, 3) and 0x0F) / 10.0
            return climate(if (byte(data, 4) and 0x80 == 0) -degrees else degrees, (byte(data, 5) and 0x7F).toDouble(), byte(data, 2) and 0x7F)
        }
        // BTHome, an open form for sensors that people build.
        advert.data[0xFCD2]?.takeIf { it.isNotEmpty() && it[0].toInt() and 1 == 0 }?.let { data ->
            val found = mutableListOf<Pair<String, String>>()
            var at = 1
            while (at + 1 < data.size) {
                val kind = byte(data, at++)
                val size = when (kind) {
                    0x00, 0x01, 0x2E, 0x2F, in 0x0F..0x11, in 0x15..0x2D -> 1
                    0x02, 0x03, 0x0C, 0x45, 0x12, 0x14 -> 2
                    0x04, 0x05, 0x0A, 0x0B -> 3
                    else -> break
                }
                if (at + size > data.size) break
                fun value() = low(data, at)
                when (kind) {
                    0x01 -> found += "Battery" to "${byte(data, at)} %"
                    0x02 -> found += "Temperature" to "%.1f °C".format(value() / 100.0)
                    0x45 -> found += "Temperature" to "%.1f °C".format(value() / 10.0)
                    0x03 -> found += "Humidity" to "%.0f %%".format((value() and 0xFFFF) / 100.0)
                    0x2E -> found += "Humidity" to "${byte(data, at)} %"
                    0x12 -> found += "CO₂" to "${value() and 0xFFFF} ppm"
                    0x04 -> found += "Air pressure" to "%.0f hPa".format((((byte(data, at + 2) shl 16) or (value() and 0xFFFF))) / 100.0)
                }
                at += size
            }
            return found
        }
        return emptyList()
    }
}
