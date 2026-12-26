package io.github.tamilselvanmsr.networktools.core.cell

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

/** What the phone uses a cell for. */
enum class CellRole(val label: String) { PRIMARY("Main cell"), SECONDARY("Additional cell"), NONE("In range") }

enum class Radio(val label: String, val generation: String) {
    GSM("GSM", "2G"),
    CDMA("CDMA", "3G"),
    WCDMA("WCDMA", "3G"),
    TDSCDMA("TD-SCDMA", "3G"),
    LTE("LTE", "4G"),
    NR("NR", "5G"),
}

data class Tower(
    val radio: Radio,
    /** In use by this phone, as opposed to merely in range. */
    val serving: Boolean,
    val sim: Int = 0,
    val mcc: String = "",
    val mnc: String = "",
    val operator: String = "",
    val areaCode: Int? = null,
    val cellId: Long? = null,
    /** PCI on LTE and NR, PSC on WCDMA, BSIC on GSM. */
    val physicalId: Int? = null,
    val arfcn: Int? = null,
    val bands: List<Int> = emptyList(),
    val bandwidthKhz: Int? = null,
    val dbm: Int? = null,
    val rsrp: Int? = null,
    val rsrq: Int? = null,
    val sinr: Int? = null,
    val rssi: Int? = null,
    val cqi: Int? = null,
    val timingAdvance: Int? = null,
    val ageMs: Long = 0,
    /** Whether the modem uses it as the main cell or beside that one. Null where Android does not say. */
    val role: CellRole? = null,
    /** Other operators that share this cell. */
    val sharedWith: List<String> = emptyList(),
    /** The name or number of a cell that only some phones may use, such as one in a home or a company. */
    val closedGroup: String = "",
    val csiRsrp: Int? = null,
    val csiRsrq: Int? = null,
    val csiSinr: Int? = null,
    /** Signal to noise on 3G, in dB. */
    val ecNo: Int? = null,
    /** Bit error rate on 2G, from 0 to 7. */
    val bitErrors: Int? = null,
    val asu: Int? = null,
    /** Timing advance on 5G, which comes in microseconds for one way. */
    val delayMicros: Int? = null,
    /** All of it, in Android's own words. */
    val raw: String = "",
) {
    /** The mast itself: one eNodeB, gNodeB or RNC runs several cells. */
    val nodeId: Long?
        get() = when (radio) {
            Radio.LTE -> cellId?.shr(8)
            Radio.NR -> cellId?.shr(12)
            Radio.WCDMA -> cellId?.shr(16)?.takeIf { it > 0 }
            else -> null
        }

    val sector: Long?
        get() = when (radio) {
            Radio.LTE -> cellId?.and(0xFF)
            Radio.NR -> cellId?.and(0xFFF)
            Radio.WCDMA -> cellId?.and(0xFFFF)
            else -> null
        }

    val nodeName: String
        get() = when (radio) {
            Radio.LTE -> "eNodeB"
            Radio.NR -> "gNodeB"
            Radio.WCDMA -> "RNC"
            else -> "Site"
        }

    /** Empty when it contradicts the band: some modems report a made-up channel number. */
    val frequencyMhz: Double? get() = arfcn?.let { CellBands.downlinkMhz(radio, it) }?.takeIf { radio != Radio.NR || CellBands.nrFits(it, bands) }

    val band: CellBand? get() = CellBands.of(radio, arfcn, bands)

    val uplinkMhz: Double? get() = frequencyMhz?.let { mhz -> band?.let { CellBands.uplinkMhz(it, mhz) } }

    val bandName: String
        get() {
            val number = bands.firstOrNull() ?: band?.number ?: return ""
            val prefix = if (radio == Radio.NR) "n" else if (radio == Radio.LTE) "B" else ""
            return if (radio == Radio.GSM) CellBands.gsmName(number) else "$prefix$number"
        }

    /** Tells this cell apart from every other one in the world: operator and cell ID. */
    val globalId: String get() = cellId?.takeIf { mcc.isNotEmpty() }?.let { "$mcc-$mnc-$it" }.orEmpty()

    /** The network measures how long signals take to arrive, which gives the distance to the mast in coarse steps. */
    val distanceMeters: Int?
        get() = if (delayMicros != null) (delayMicros * 299.8).toInt() else timingAdvance?.let {
            when (radio) {
                Radio.LTE -> (it * 78.12).toInt()
                Radio.GSM -> (it * 553.5).toInt()
                else -> null
            }
        }

    val key: String get() = listOf(radio, mcc, mnc, areaCode, cellId ?: "$physicalId@$arfcn").joinToString("-")

    val signalLabel: String
        get() {
            val value = dbm ?: return "No signal reading"
            val limits = if (radio == Radio.LTE || radio == Radio.NR) listOf(-85, -100, -110) else listOf(-75, -90, -100)
            return when {
                value >= limits[0] -> "Strong"
                value >= limits[1] -> "Good"
                value >= limits[2] -> "Fair"
                else -> "Weak"
            }
        }
}

data class TowerLocation(val latitude: Double, val longitude: Double, val accuracyMeters: Double)

/** BeaconDB, the open successor of Mozilla Location Service. It needs no key. */
object TowerLocator {
    fun locate(towers: List<Tower>, timeoutMs: Int = 10_000): TowerLocation {
        val cells = JSONArray()
        for (tower in towers) {
            val cellId = tower.cellId ?: continue
            if (tower.mcc.isEmpty() || tower.mnc.isEmpty()) continue
            cells.put(
                JSONObject()
                    .put("radioType", if (tower.radio == Radio.NR) "nr" else tower.radio.name.lowercase())
                    .put("mobileCountryCode", tower.mcc.toInt())
                    .put("mobileNetworkCode", tower.mnc.toInt())
                    .put("locationAreaCode", tower.areaCode ?: 0)
                    .put("cellId", cellId),
            )
        }
        if (cells.length() == 0) throw IOException("The phone has not shared an identified cell yet")
        val request = JSONObject().put("considerIp", false).put("cellTowers", cells).toString()
        val connection = URL("https://api.beacondb.net/v1/geolocate").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("User-Agent", "NetworkTools-Android/1.0")
            connection.outputStream.use { it.write(request.toByteArray()) }
            if (connection.responseCode == 404) throw IOException("This cell is not in the BeaconDB database yet")
            if (connection.responseCode !in 200..299) throw IOException("BeaconDB answered HTTP ${connection.responseCode}")
            return parse(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    internal fun parse(text: String): TowerLocation {
        val json = JSONObject(text)
        val location = json.getJSONObject("location")
        return TowerLocation(location.getDouble("lat"), location.getDouble("lng"), json.optDouble("accuracy", 0.0))
    }
}

object MobileCountries {
    private val names = """
        202 Greece|204 Netherlands|206 Belgium|208 France|212 Monaco|213 Andorra|214 Spain|216 Hungary|218 Bosnia and Herzegovina|219 Croatia|220 Serbia|221 Kosovo|222 Italy
        226 Romania|228 Switzerland|230 Czechia|231 Slovakia|232 Austria|234 United Kingdom|235 United Kingdom|238 Denmark|240 Sweden|242 Norway|244 Finland|246 Lithuania|247 Latvia
        248 Estonia|250 Russia|255 Ukraine|257 Belarus|259 Moldova|260 Poland|262 Germany|266 Gibraltar|268 Portugal|270 Luxembourg|272 Ireland|274 Iceland|276 Albania|278 Malta
        280 Cyprus|282 Georgia|283 Armenia|284 Bulgaria|286 Türkiye|288 Faroe Islands|290 Greenland|292 San Marino|293 Slovenia|294 North Macedonia|295 Liechtenstein|297 Montenegro
        302 Canada|310 United States|311 United States|312 United States|313 United States|316 United States|330 Puerto Rico|334 Mexico|338 Jamaica|340 French Antilles|342 Barbados
        350 Bermuda|363 Aruba|364 Bahamas|368 Cuba|370 Dominican Republic|372 Haiti|374 Trinidad and Tobago|400 Azerbaijan|401 Kazakhstan|402 Bhutan|404 India|405 India|406 India
        410 Pakistan|412 Afghanistan|413 Sri Lanka|414 Myanmar|415 Lebanon|416 Jordan|417 Syria|418 Iraq|419 Kuwait|420 Saudi Arabia|421 Yemen|422 Oman|424 United Arab Emirates|425 Israel
        426 Bahrain|427 Qatar|428 Mongolia|429 Nepal|432 Iran|434 Uzbekistan|436 Tajikistan|437 Kyrgyzstan|438 Turkmenistan|440 Japan|441 Japan|450 South Korea|452 Vietnam|454 Hong Kong
        455 Macau|456 Cambodia|457 Laos|460 China|466 Taiwan|467 North Korea|470 Bangladesh|472 Maldives|502 Malaysia|505 Australia|510 Indonesia|514 Timor-Leste|515 Philippines|520 Thailand
        525 Singapore|528 Brunei|530 New Zealand|537 Papua New Guinea|539 Tonga|541 Vanuatu|542 Fiji|546 New Caledonia|547 French Polynesia|602 Egypt|603 Algeria|604 Morocco|605 Tunisia
        606 Libya|607 Gambia|608 Senegal|609 Mauritania|610 Mali|611 Guinea|612 Ivory Coast|613 Burkina Faso|614 Niger|615 Togo|616 Benin|617 Mauritius|618 Liberia|619 Sierra Leone|620 Ghana
        621 Nigeria|622 Chad|623 Central African Republic|624 Cameroon|625 Cape Verde|628 Gabon|629 Congo|630 DR Congo|631 Angola|634 Sudan|635 Rwanda|636 Ethiopia|637 Somalia|638 Djibouti
        639 Kenya|640 Tanzania|641 Uganda|642 Burundi|643 Mozambique|645 Zambia|646 Madagascar|647 Réunion|648 Zimbabwe|649 Namibia|650 Malawi|651 Lesotho|652 Botswana|653 Eswatini|655 South Africa
        657 Eritrea|659 South Sudan|702 Belize|704 Guatemala|706 El Salvador|708 Honduras|710 Nicaragua|712 Costa Rica|714 Panama|716 Peru|722 Argentina|724 Brazil|730 Chile|732 Colombia
        734 Venezuela|736 Bolivia|738 Guyana|740 Ecuador|744 Paraguay|746 Suriname|748 Uruguay
    """.split('|', '\n').map { it.trim() }.filter { it.isNotEmpty() }.associate { it.substringBefore(' ') to it.substringAfter(' ') }

    fun nameOf(mcc: String): String = names[mcc].orEmpty()
}
