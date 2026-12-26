package io.github.tamilselvanmsr.networktools.core.wifi

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.pow

enum class WifiBand(val label: String, val range: IntRange) {
    GHZ_2("2.4 GHz", 2400..2500),
    GHZ_5("5 GHz", 5000..5900),
    GHZ_6("6 GHz", 5925..7125),
    ;

    companion object {
        fun of(frequency: Int): WifiBand? = entries.firstOrNull { frequency in it.range }
    }
}

object WifiChannel {
    fun of(frequency: Int): Int = when (frequency) {
        2484 -> 14
        in 2412..2472 -> (frequency - 2407) / 5
        in 5000..5900 -> (frequency - 5000) / 5
        5935 -> 2
        in 5955..7115 -> (frequency - 5950) / 5
        else -> 0
    }

    fun needsRadarCheck(channel: Int, band: WifiBand): Boolean = band == WifiBand.GHZ_5 && channel in 52..144
}

/** One raw information element from a beacon. [extension] is only used by element 255. */
class BeaconElement(val id: Int, val extension: Int, val bytes: ByteArray)

/** What an access point announces about itself, beyond its name and signal. */
data class BeaconDetails(
    val stations: Int? = null,
    val channelUse: Int? = null,
    val country: String = "",
    val apName: String = "",
    val wpsDevice: String = "",
    val wpsManufacturer: String = "",
    val wpsModel: String = "",
    val wpsEnabled: Boolean = false,
    val wpsLocked: Boolean = false,
    val spatialStreams: Int = 0,
    val maxRateMbps: Int = 0,
    val ciphers: Set<String> = emptySet(),
    val keyManagement: Set<String> = emptySet(),
    val managementFrameProtection: String = "",
    val roaming: List<String> = emptyList(),
    val vendorElements: Set<String> = emptySet(),
    val multiLink: Boolean = false,
    val hotspot2: Boolean = false,
)

object BeaconParser {
    fun parse(elements: List<BeaconElement>): BeaconDetails {
        var details = BeaconDetails()
        val roaming = mutableListOf<String>()
        val vendors = linkedSetOf<String>()
        for (element in elements) {
            runCatching {
                val bytes = element.bytes
                when (element.id) {
                    7 -> if (bytes.size >= 2) details = details.copy(country = String(bytes, 0, 2, Charsets.US_ASCII).filter { it.isLetter() })
                    11 -> if (bytes.size >= 3) details = details.copy(stations = u16(bytes, 0), channelUse = u8(bytes, 2) * 100 / 255)
                    45 -> details = details.streams((3..6).count { bytes[it].toInt() != 0 })
                    48 -> details = rsn(bytes, details)
                    54 -> roaming += "802.11r fast roaming"
                    70 -> roaming += "802.11k neighbour reports"
                    127 -> if (bytes.size > 2 && bytes[2].toInt() and 0x08 != 0) roaming += "802.11v steering"
                    133 -> if (bytes.size >= 26) {
                        details = details.copy(apName = String(bytes, 10, 16, Charsets.UTF_8).substringBefore('\u0000').trim())
                        if (bytes.size > 26 && details.stations == null) details = details.copy(stations = u8(bytes, 26))
                    }
                    191 -> if (bytes.size >= 6) details = details.streams(mapStreams(u16(bytes, 4)))
                    221 -> details = vendor(bytes, details, vendors)
                    255 -> when (element.extension) {
                        35 -> if (bytes.size >= 19) details = details.streams(mapStreams(u16(bytes, 17)))
                        107 -> details = details.copy(multiLink = true)
                    }
                }
            }
        }
        return details.copy(roaming = roaming.distinct(), vendorElements = vendors)
    }

    private fun BeaconDetails.streams(count: Int) = copy(spatialStreams = maxOf(spatialStreams, count))

    /** Two bits per stream; 3 means "not supported". */
    private fun mapStreams(map: Int): Int = (0 until 8).count { map ushr (it * 2) and 3 != 3 }

    private fun rsn(bytes: ByteArray, details: BeaconDetails): BeaconDetails {
        var position = 2
        val ciphers = linkedSetOf<String>()
        val keys = linkedSetOf<String>()
        position += 4
        val pairwise = u16(bytes, position)
        position += 2
        repeat(pairwise) {
            ciphers += when (u8(bytes, position + 3)) {
                1, 5 -> "WEP"
                2 -> "TKIP"
                4 -> "AES-CCMP"
                8 -> "GCMP-128"
                9 -> "GCMP-256"
                10 -> "CCMP-256"
                else -> "Other"
            }
            position += 4
        }
        val suites = u16(bytes, position)
        position += 2
        repeat(suites) {
            keys += when (u8(bytes, position + 3)) {
                1, 5 -> "802.1X"
                2, 6 -> "Pre-shared key"
                3 -> "802.1X with fast roaming"
                4 -> "Pre-shared key with fast roaming"
                8, 24 -> "SAE (WPA3)"
                9, 25 -> "SAE with fast roaming"
                11, 12, 13 -> "802.1X Suite B"
                18 -> "Enhanced Open"
                else -> "Other"
            }
            position += 4
        }
        val capabilities = if (position + 1 < bytes.size) u16(bytes, position) else 0
        val protection = when {
            capabilities and 0x40 != 0 -> "Required"
            capabilities and 0x80 != 0 -> "Optional"
            else -> "Off"
        }
        return details.copy(ciphers = details.ciphers + ciphers, keyManagement = details.keyManagement + keys, managementFrameProtection = protection)
    }

    private fun vendor(bytes: ByteArray, details: BeaconDetails, vendors: MutableSet<String>): BeaconDetails {
        if (bytes.size < 4) return details
        val oui = (u8(bytes, 0) shl 16) or (u8(bytes, 1) shl 8) or u8(bytes, 2)
        val type = u8(bytes, 3)
        when (oui) {
            0x0050F2 -> if (type == 4) return wps(bytes, details)
            0x506F9A -> if (type == 0x10) return details.copy(hotspot2 = true)
            0x000B86 -> {
                vendors += "Aruba"
                if (type == 1 && bytes.size > 6 && u8(bytes, 4) == 3) return details.copy(apName = String(bytes, 6, bytes.size - 6, Charsets.UTF_8).trim())
            }
            0x00904C -> vendors += "Broadcom"
            0x001018 -> vendors += "Broadcom"
            0x00037F -> vendors += "Qualcomm Atheros"
            0x8CFDF0 -> vendors += "Qualcomm"
            0x000CE7 -> vendors += "MediaTek"
            0x000C43 -> vendors += "Ralink (MediaTek)"
            0x00E04C -> vendors += "Realtek"
            0x001374, 0x00156D -> vendors += if (oui == 0x00156D) "Ubiquiti" else "Atheros"
            0x000C42 -> vendors += "MikroTik"
            0x001392 -> vendors += "Ruckus"
            0x001977 -> vendors += "Aerohive"
            0x00180A -> vendors += "Cisco Meraki"
            0x004096 -> vendors += "Cisco Aironet"
            0x0017F2 -> vendors += "Apple"
            0xF4F5E8 -> vendors += "Google"
        }
        return details
    }

    /** Wi-Fi Protected Setup data often names the router's exact model. */
    private fun wps(bytes: ByteArray, details: BeaconDetails): BeaconDetails {
        val data = ByteBuffer.wrap(bytes, 4, bytes.size - 4).order(ByteOrder.BIG_ENDIAN)
        val fields = HashMap<Int, ByteArray>()
        while (data.remaining() >= 4) {
            val id = data.short.toInt() and 0xFFFF
            val size = data.short.toInt() and 0xFFFF
            if (size > data.remaining()) break
            fields[id] = ByteArray(size).also { data.get(it) }
        }
        fun text(id: Int) = fields[id]?.let { String(it, Charsets.UTF_8).trim { char -> char <= ' ' } }.orEmpty()
        return details.copy(
            wpsEnabled = true,
            wpsLocked = fields[0x1057]?.firstOrNull()?.toInt() == 1,
            wpsDevice = text(0x1011),
            wpsManufacturer = text(0x1021),
            wpsModel = listOf(text(0x1023), text(0x1024)).filter { it.isNotEmpty() }.distinct().joinToString(" "),
        )
    }

    private fun u8(bytes: ByteArray, offset: Int) = bytes[offset].toInt() and 0xFF
    private fun u16(bytes: ByteArray, offset: Int) = u8(bytes, offset) or (u8(bytes, offset + 1) shl 8)
}

data class WifiNetwork(
    val ssid: String,
    val bssid: String,
    val rssi: Int,
    val frequency: Int,
    val widthMhz: Int,
    /** Middle of the whole channel, which for wide channels is not where the main 20 MHz sits. */
    val centerFrequency: Int,
    val capabilities: String,
    val generation: String,
    val vendor: String?,
    val details: BeaconDetails,
    val connected: Boolean = false,
    val ageMs: Long = 0,
    val history: List<Int> = emptyList(),
) {
    val band: WifiBand? get() = WifiBand.of(frequency)
    val channel: Int get() = WifiChannel.of(frequency)
    val hidden: Boolean get() = ssid.isBlank()
    val security: WifiSecurity get() = WifiSecurity.of(capabilities)

    /** Rough free-space estimate; walls make real distances shorter than this. */
    val distanceMeters: Double get() = distance(rssi, frequency)

    companion object {
        fun distance(rssi: Int, frequency: Int): Double = 10.0.pow((27.55 - 20 * log10(frequency.toDouble()) + kotlin.math.abs(rssi)) / 20.0)
    }
}

enum class WifiSecurity(val label: String, val secure: Boolean) {
    OPEN("Open", false),
    ENHANCED_OPEN("Enhanced Open", true),
    WEP("WEP", false),
    WPA("WPA", false),
    WPA2("WPA2", true),
    WPA2_WPA3("WPA2/WPA3", true),
    WPA3("WPA3", true),
    ENTERPRISE("Enterprise", true),
    ;

    companion object {
        fun of(capabilities: String): WifiSecurity = when {
            capabilities.contains("EAP") -> ENTERPRISE
            capabilities.contains("SAE") && capabilities.contains("PSK") -> WPA2_WPA3
            capabilities.contains("SAE") -> WPA3
            capabilities.contains("RSN") || capabilities.contains("WPA2") -> if (capabilities.contains("OWE")) ENHANCED_OPEN else WPA2
            capabilities.contains("OWE") -> ENHANCED_OPEN
            capabilities.contains("WPA") -> WPA
            capabilities.contains("WEP") -> WEP
            else -> OPEN
        }
    }
}

data class ChannelRating(val channel: Int, val networks: Int, val strongest: Int?, val load: Double, val radar: Boolean)

object ChannelAdvisor {
    private val candidates = mapOf(
        WifiBand.GHZ_2 to listOf(1, 6, 11),
        WifiBand.GHZ_5 to listOf(36, 40, 44, 48, 52, 56, 60, 64, 100, 104, 108, 112, 116, 120, 124, 128, 132, 136, 140, 149, 153, 157, 161, 165),
        WifiBand.GHZ_6 to (5..229 step 16).toList(),
    )

    private fun frequency(band: WifiBand, channel: Int) = when (band) {
        WifiBand.GHZ_2 -> 2407 + channel * 5
        WifiBand.GHZ_5 -> 5000 + channel * 5
        WifiBand.GHZ_6 -> 5950 + channel * 5
    }

    /** Orders channels from quietest to busiest, by the total signal power that would overlap a 20 MHz channel there. */
    fun rate(networks: List<WifiNetwork>, band: WifiBand): List<ChannelRating> {
        val nearby = networks.filter { it.band == band }
        return candidates.getValue(band).map { channel ->
            val center = frequency(band, channel)
            val overlapping = nearby.filter { network ->
                val from = network.centerFrequency - network.widthMhz / 2
                val to = network.centerFrequency + network.widthMhz / 2
                center + 10 > from && center - 10 < to
            }
            ChannelRating(channel, overlapping.size, overlapping.maxOfOrNull { it.rssi }, overlapping.sumOf { 10.0.pow(it.rssi / 10.0) }, WifiChannel.needsRadarCheck(channel, band))
        }.sortedWith(compareBy({ it.load }, { it.radar }, { it.channel }))
    }
}
