package io.github.tamilselvanmsr.networktools.core.wifi

import java.util.Locale
import kotlin.math.abs

/** One part of what an access point announces: in words, and as it came. */
class BeaconPart(val title: String, val facts: List<Pair<String, String>>, val element: BeaconElement) {
    /** The gist in one line. Empty for parts that only the raw bytes describe. */
    val summary: String get() = facts.take(3).joinToString(" · ") { (label, value) -> if (value == YES) label else if (label in PLAIN) value else "$label: $value" }

    companion object {
        /** The value of a fact that is just there. */
        const val YES = "Yes"
        private val PLAIN = setOf("Name", "Country", "Maker", "Rates", "Purpose", "Kind of network", "Text", "Encryption", "Access point")
    }
}

/** Puts every element of a beacon into words, as far as the 802.11 standard and the Wi-Fi Alliance tell what it means. */
object BeaconContent {
    /** @param maker tells who owns the first three bytes of a hardware address */
    fun read(elements: List<BeaconElement>, maker: (String) -> String? = { null }): List<BeaconPart> = elements.map { element ->
        val facts = Facts()
        // What a broken element tells before it breaks off still counts.
        runCatching { facts.describe(element, maker) }
        BeaconPart(title(element), facts.list, element)
    }

    private class Facts {
        val list = mutableListOf<Pair<String, String>>()

        fun add(label: String, value: String?) {
            if (!value.isNullOrBlank()) list += label to value
        }

        fun flag(label: String, isSet: Boolean) {
            if (isSet) list += label to BeaconPart.YES
        }
    }

    private fun title(element: BeaconElement): String = when (element.id) {
        221 -> vendorTitle(element.bytes)
        255 -> extended[element.extension] ?: "Extension ${element.extension}"
        else -> titles[element.id] ?: "Element ${element.id}"
    }

    private val titles = mapOf(
        0 to "Network name", 1 to "Speeds", 3 to "Channel", 5 to "Waiting traffic", 7 to "Country and power limits", 11 to "Load", 32 to "Power reduction", 33 to "Power range", 35 to "Transmit power", 36 to "Supported channels",
        37 to "Channel switch", 42 to "Older devices", 45 to "Wi-Fi 4 abilities", 46 to "Priorities", 48 to "Security (RSN)", 50 to "More speeds", 54 to "Fast roaming domain", 59 to "Channel classes", 60 to "Channel switch", 61 to "Wi-Fi 4 channel",
        62 to "Second channel", 67 to "Free capacity", 70 to "Measurements", 71 to "Several networks in one", 72 to "20/40 MHz coexistence", 74 to "Neighbour scan settings", 76 to "Own neighbour list", 107 to "Connection to other networks", 108 to "Questions before joining",
        111 to "Roaming partners", 113 to "Mesh settings", 114 to "Mesh name", 127 to "Further abilities", 133 to "Cisco: access point", 150 to "Cisco: transmit power", 191 to "Wi-Fi 5 abilities", 192 to "Wi-Fi 5 channel", 195 to "Power limit by width",
        201 to "Neighbouring access points", 244 to "Security, continued",
    )

    private val extended = mapOf(
        35 to "Wi-Fi 6 abilities", 36 to "Wi-Fi 6 settings", 37 to "Random access", 38 to "Priorities for many at once", 39 to "Sharing the channel", 41 to "Quiet time", 55 to "Several networks: settings", 56 to "Not inherited", 59 to "Wi-Fi 6 abilities at 6 GHz",
        92 to "Short name", 106 to "Wi-Fi 7 settings", 107 to "Multi-link", 108 to "Wi-Fi 7 abilities", 109 to "Traffic by link",
    )

    private fun Facts.describe(element: BeaconElement, maker: (String) -> String?) {
        val bytes = element.bytes
        fun u8(at: Int) = bytes[at].toInt() and 0xFF
        fun u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
        fun bit(number: Int) = number / 8 < bytes.size && u8(number / 8) shr (number % 8) and 1 == 1
        when (element.id) {
            0 -> add("Name", if (bytes.all { it.toInt() == 0 }) "Hidden" + if (bytes.isEmpty()) "" else ", ${bytes.size} characters long" else String(bytes, Charsets.UTF_8))
            1, 50 -> {
                val rates = bytes.map { it.toInt() and 0xFF }
                // The highest numbers are no speeds, but tell who may join.
                add("Rates", rates.filter { it and 0x7F < 121 }.joinToString(transform = ::rate) + " Mbps")
                add("Everyone needs", rates.filter { it and 0x80 != 0 && it and 0x7F < 121 }.joinToString(transform = ::rate).takeIf { it.isNotEmpty() }?.let { "$it Mbps" })
                for (selector in rates.map { it and 0x7F }.filter { it >= 121 }) add("Only for", mapOf(121 to "Wi-Fi 7", 127 to "Wi-Fi 4 and later", 126 to "Wi-Fi 5 and later", 123 to "WPA3 with hash-to-element", 122 to "Wi-Fi 6 and later")[selector])
            }
            3 -> add("Channel", "${u8(0)}")
            5 -> add("Sleeping devices wake up", if (u8(1) == 1) "At every beacon" else "At every ${ordinal(u8(1))} beacon")
            7 -> country(bytes)
            11 -> {
                add("Connected devices", "${u16(0)}")
                add("Channel in use", "${u8(2) * 100 / 255}%")
                if (bytes.size >= 5 && u16(3) > 0) add("Free airtime for calls", "${u16(3) * 32 / 10_000}%")
            }
            32 -> add("Devices send weaker by", "${u8(0)} dB")
            33 -> add("From", "${bytes[0]} to ${bytes[1]} dBm")
            35 -> add("Sends with", "${bytes[0]} dBm")
            42 -> {
                flag("Very old devices (802.11b) around", bit(0))
                flag("Slows down to protect them", bit(1))
                if (list.isEmpty()) add("Very old devices around", "No")
            }
            45 -> {
                add("Widest channel", if (bit(1)) "40 MHz" else "20 MHz")
                add("Antenna streams", "${(3..6).count { bytes[it].toInt() != 0 }}")
                flag("Short pauses", bit(5) || bit(6))
                flag("Sends copies for safety", bit(7))
            }
            48 -> {
                val details = BeaconParser.parse(listOf(element))
                add("Encryption", details.ciphers.joinToString())
                add("Sign-in", details.keyManagement.joinToString())
                add("Protected management", details.managementFrameProtection)
                add("For everybody at once", cipher(u8(5)))
            }
            54 -> {
                add("Domain", "%04X".format(u16(0)))
                add("Changes over", if (bit(16)) "The cable" else "The air")
            }
            59 -> add("Class in use", "${u8(0)}" + (operatingBand(u8(0))?.let { " ($it)" } ?: ""))
            61 -> {
                add("Channel", "${u8(0)}")
                add("Second channel", when (u8(1) and 3) { 1 -> "Above"; 3 -> "Below"; else -> "None" })
            }
            62 -> add("Second channel", when (u8(0)) { 1 -> "Above"; 3 -> "Below"; else -> "None" })
            70 -> {
                flag("Tells its neighbours (802.11k)", bit(1))
                flag("Asks devices what they hear", bit(4) || bit(5) || bit(6))
                flag("Measures the link", bit(0))
            }
            71 -> add("Up to", "${1 shl u8(0)} networks")
            107 -> {
                add("Kind of network", accessKinds[u8(0) and 0x0F])
                add("Leads to the internet", if (bit(4)) BeaconPart.YES else "Not promised")
                if (bytes.size == 3 || bytes.size == 9) add("Place", venues[u8(1)])
                if (bytes.size >= 7) add("Group address", mac(bytes, bytes.size - 6))
            }
            108 -> add("Purpose", if (bytes.size > 1 && u8(1) == 0) "Devices can ask about the network before they join (ANQP)" else "Devices can ask about the network before they join")
            111 -> {
                val first = u8(1) and 0x0F
                val second = u8(1) shr 4
                fun partner(from: Int, size: Int) = (from until from + size).joinToString("") { "%02X".format(u8(it)) }
                add("Partners", listOf(partner(2, first), partner(2 + first, second), partner(2 + first + second, bytes.size - 2 - first - second)).filter { it.isNotEmpty() }.joinToString())
                if (u8(0) > 0) add("More on request", "${u8(0)}")
            }
            114 -> add("Name", String(bytes, Charsets.UTF_8).ifEmpty { "None" })
            127 -> {
                flag("Steers devices (802.11v)", bit(19))
                flag("Measures distances (FTM)", bit(70))
                flag("Wake-up times (TWT)", bit(78))
                flag("Several networks in one beacon", bit(22))
                flag("Answers for sleeping devices", bit(12))
                flag("Long sleep", bit(17))
                flag("Direct links forbidden (TDLS)", bit(38))
                flag("Protected beacons", bit(84))
                flag("Name in UTF-8", bit(48))
            }
            133 -> BeaconParser.parse(listOf(element)).let {
                add("Access point", it.apName)
                add("Connected devices", it.stations?.toString())
            }
            150 -> if (bytes.size >= 5 && u8(0) == 0 && u8(1) == 0x40 && u8(2) == 0x96) add("Sends with", "${bytes[4]} dBm")
            191 -> {
                add("Widest channel", when (u8(0) shr 2 and 3) { 0 -> "80 MHz"; 1 -> "160 MHz"; else -> "160 or 80+80 MHz" })
                add("Antenna streams", "${streams(u16(4))}")
                flag("Aims at devices", bit(11))
                flag("Aims at several at once", bit(19))
                if (u16(6) and 0x1FFF > 0) add("Fastest", "${u16(6) and 0x1FFF} Mbps")
            }
            192 -> {
                val isWide = u8(0) != 0
                val second = u8(2)
                add("Width", if (!isWide) "20 or 40 MHz" else if (second == 0) "80 MHz" else if (abs(second - u8(1)) == 8) "160 MHz" else "80+80 MHz")
                if (isWide) add("Middle", "Channel ${if (second != 0 && abs(second - u8(1)) == 8) second else u8(1)}")
            }
            195 -> {
                val isDensity = u8(0) shr 3 and 7 in setOf(1, 3)
                if (!isDensity) bytes.drop(1).take((u8(0) and 7) + 1).forEachIndexed { index, limit -> add("At ${20 shl index} MHz", "${half(limit.toInt())} dBm") }
            }
            201 -> neighbours(bytes)
            221 -> vendor(bytes, maker)
            244 -> {
                flag("WPA3 with hash-to-element", bit(5))
                flag("Protected wake-up times", bit(4))
            }
            255 -> when (element.extension) {
                35 -> {
                    val widths = u8(6)
                    add("Widest channel", if (widths and 0x18 != 0) "160 MHz" else if (widths and 0x04 != 0) "80 MHz" else if (widths and 0x02 != 0) "40 MHz" else "20 MHz")
                    add("Antenna streams", "${streams(u16(17))}")
                    flag("Wake-up times (TWT)", bit(2))
                }
                36 -> add("Colour", if (u8(3) and 0x80 != 0) "Off" else "${u8(3) and 0x3F}")
                92 -> add("Short name", (3 downTo 0).joinToString("") { "%02X".format(u8(it)) })
                // The basic form starts with the address that all its links share.
                107 -> if (u16(0) and 7 == 0) add("Shared address", mac(bytes, 3))
            }
        }
    }

    private fun Facts.country(bytes: ByteArray) {
        add("Country", String(bytes, 0, 2, Charsets.US_ASCII))
        add("Meant for", when (bytes[2].toInt().toChar()) { 'O' -> "Outdoors"; 'I' -> "Indoors"; else -> null })
        for (at in 3..bytes.size - 3 step 3) {
            val (first, count, power) = (0..2).map { bytes[at + it].toInt() and 0xFF }
            // From 201 on, the first byte announces a table of classes instead of a channel.
            if (first == 0 || first >= 201 || count == 0) continue
            val last = first + (count - 1) * if (first > 14) 4 else 1
            add(if (last == first) "Channel $first" else "Channels $first–$last", "Up to $power dBm")
        }
    }

    /** Where else this router, or its neighbours, can be found. 6 GHz networks are mostly found this way. */
    private fun Facts.neighbours(bytes: ByteArray) {
        fun u8(at: Int) = bytes[at].toInt() and 0xFF
        var at = 0
        while (at + 4 <= bytes.size) {
            val count = (u8(at) shr 4) + 1
            val size = u8(at + 1)
            val place = "Channel ${u8(at + 3)}" + (operatingBand(u8(at + 2))?.let { " ($it)" } ?: "")
            at += 4
            repeat(count) {
                if (at + size > bytes.size) return
                add(place, if (size >= 7 && size != 10) mac(bytes, at + 1) else "Without an address")
                at += size
            }
        }
    }

    private fun vendorTitle(bytes: ByteArray): String {
        if (bytes.size < 4) return "Maker's own"
        val type = bytes[3].toInt() and 0xFF
        return when (oui(bytes)) {
            0x0050F2 -> when (type) { 1 -> "Security (WPA)"; 2 -> "Priorities (WMM)"; 4 -> "Setup by button (WPS)"; else -> "Microsoft, number $type" }
            0x506F9A -> when (type) { 0x09 -> "Wi-Fi Direct"; 0x0A -> "Wireless display"; 0x10 -> "Passpoint"; 0x12 -> "Passpoint security"; 0x16 -> "Better roaming (MBO)"; 0x1B -> "Mesh (EasyMesh)"; 0x1C -> "Encrypted twin of an open network"; else -> "Wi-Fi Alliance, number $type" }
            else -> "Maker's own"
        }
    }

    private fun Facts.vendor(bytes: ByteArray, maker: (String) -> String?) {
        val oui = oui(bytes)
        val type = bytes[3].toInt() and 0xFF
        when {
            oui == 0x0050F2 && type == 4 -> {
                val fields = BeaconParser.wpsFields(bytes)
                fun text(id: Int) = fields[id]?.let { String(it, Charsets.UTF_8).trim { char -> char <= ' ' } }
                add("Name", text(0x1011))
                add("Maker", text(0x1021))
                add("Model", listOfNotNull(text(0x1023), text(0x1024)).filter { it.isNotEmpty() }.distinct().joinToString(" "))
                add("Serial", text(0x1042))
                add("State", when (fields[0x1044]?.firstOrNull()?.toInt()) { 1 -> "Not set up yet"; 2 -> "Set up"; else -> null })
                add("Setup", if (fields[0x1057]?.firstOrNull()?.toInt() == 1) "Locked after wrong PINs" else "Open to a PIN or a button")
                add("Identifier", fields[0x1047]?.joinToString("") { "%02x".format(it) })
            }
            oui == 0x0050F2 && type == 1 -> add("Encryption", cipher(bytes[15].toInt() and 0xFF))
            oui == 0x0050F2 && type == 2 -> add("Purpose", "Calls and video go first")
            oui == 0x506F9A && type == 0x1C && bytes.size > 11 -> {
                add("Name", String(bytes, 11, minOf(bytes[10].toInt() and 0xFF, bytes.size - 11), Charsets.UTF_8))
                add("Address", mac(bytes, 4))
            }
            oui == 0x506F9A && type == 0x10 && bytes.size > 4 -> add("Release", "${((bytes[4].toInt() and 0xF0) shr 4) + 1}")
            else -> {
                if (oui != 0x506F9A) add("Maker", BeaconParser.chipMakers[oui] ?: maker(mac(bytes + ByteArray(6), 0)) ?: mac(bytes + ByteArray(6), 0).take(8))
                add("Number", "$type")
                // Many put the name of the access point here, in a form of their own.
                add("Text", Regex("[\\x20-\\x7E]{5,}").findAll(String(bytes, 3, bytes.size - 3, Charsets.ISO_8859_1)).map { it.value.trim() }.filter { text -> text.count { it.isLetterOrDigit() } >= 4 }.joinToString().ifEmpty { null })
            }
        }
    }

    private fun oui(bytes: ByteArray) = (0..2).fold(0) { sum, at -> (sum shl 8) or (bytes[at].toInt() and 0xFF) }
    private fun mac(bytes: ByteArray, from: Int) = (from until from + 6).joinToString(":") { "%02X".format(bytes[it]) }

    private fun half(number: Int): String = "%.1f".format(Locale.US, number / 2.0).removeSuffix(".0")

    /** Speeds come in halves of a megabit, with the highest bit for those that everyone must know. */
    private fun rate(number: Int): String = half(number and 0x7F)

    /** Two bits per stream; 3 means "not supported". */
    private fun streams(map: Int): Int = (0 until 8).count { map ushr (it * 2) and 3 != 3 }

    private fun ordinal(number: Int) = "$number" + when { number % 100 in 11..13 -> "th"; number % 10 == 1 -> "st"; number % 10 == 2 -> "nd"; number % 10 == 3 -> "rd"; else -> "th" }

    private fun operatingBand(number: Int): String? = when (number) {
        in 81..84 -> "2.4 GHz"
        in 115..130 -> "5 GHz"
        in 131..137 -> "6 GHz"
        else -> null
    }

    internal fun cipher(number: Int): String = when (number) {
        1, 5 -> "WEP"
        2 -> "TKIP"
        4 -> "AES-CCMP"
        7 -> "Not allowed"
        8 -> "GCMP-128"
        9 -> "GCMP-256"
        10 -> "CCMP-256"
        else -> "Other"
    }

    private val accessKinds = mapOf(0 to "Private", 1 to "Private, with guests", 2 to "Public, for money", 3 to "Public, free", 4 to "Personal device", 5 to "For emergencies only", 14 to "Test", 15 to "Any")
    private val venues = mapOf(1 to "Meeting place", 2 to "Office", 3 to "School", 4 to "Factory", 5 to "Hospital or care home", 6 to "Shop", 7 to "Hotel or home", 8 to "Storage", 9 to "Utility building", 10 to "Vehicle", 11 to "Outdoors")
}

/** What a network could reach at best, going by its generation, width and antennas. */
object WifiSpeed {
    private val perStream = mapOf(
        "Wi-Fi 4" to mapOf(20 to 72.2, 40 to 150.0),
        "Wi-Fi 5" to mapOf(20 to 86.7, 40 to 200.0, 80 to 433.3, 160 to 866.7),
        "Wi-Fi 6" to mapOf(20 to 143.4, 40 to 286.8, 80 to 600.5, 160 to 1201.0),
        "Wi-Fi 7" to mapOf(20 to 172.1, 40 to 344.1, 80 to 720.6, 160 to 1441.2, 320 to 2882.4),
    )

    fun fastest(generation: String, widthMhz: Int, streams: Int): Int? = perStream[generation]?.get(widthMhz)?.takeIf { streams > 0 }?.let { (it * streams).toInt() }
}

/** Everything that goes by one name: often one router on several bands, or several access points. */
data class WifiGroup(val ssid: String, val networks: List<WifiNetwork>) {
    /** The one in use, or else the strongest. */
    val main: WifiNetwork get() = networks.first()
    val isConnected: Boolean get() = networks.any { it.connected }
    val bands: List<WifiBand> get() = WifiBand.entries.filter { band -> networks.any { it.band == band } }

    /** How many devices its access points count together. Null if none of them tells. */
    val stations: Int? get() = networks.mapNotNull { it.details.stations }.takeIf { it.isNotEmpty() }?.sum()

    /** The same name with and without a password: either careless, or somebody setting a trap. */
    val hasOpenTwin: Boolean get() = ssid.isNotEmpty() && networks.any { it.security == WifiSecurity.OPEN } && networks.any { it.security != WifiSecurity.OPEN && it.security != WifiSecurity.ENHANCED_OPEN }

    companion object {
        /** The network in use comes first, then by strength. Those without a name share one group. */
        fun of(networks: List<WifiNetwork>): List<WifiGroup> = networks.groupBy { it.ssid.trim { char -> char <= ' ' } }
            .map { (name, members) -> WifiGroup(name, members.sortedWith(compareByDescending<WifiNetwork> { it.connected }.thenByDescending { it.rssi })) }
            .sortedWith(compareByDescending<WifiGroup> { it.isConnected }.thenByDescending { group -> group.networks.maxOf { it.rssi } })

        /** Routers give each of their networks an address of its own, made from the same one. */
        fun isSameRouter(one: String, other: String): Boolean {
            val (first, second) = listOf(one, other).map { address -> address.split(':').mapNotNull { it.toIntOrNull(16) } }
            return first.size == 6 && second.size == 6 && first != second && first.subList(1, 5) == second.subList(1, 5) && abs(first[5] - second[5]) < 16
        }
    }
}
