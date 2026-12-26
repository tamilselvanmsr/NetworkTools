package io.github.tamilselvanmsr.networktools.core.cell

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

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

    val bandName: String
        get() {
            val number = bands.firstOrNull() ?: arfcn?.let { CellBands.bandOf(radio, it) } ?: return ""
            val prefix = if (radio == Radio.NR) "n" else if (radio == Radio.LTE) "B" else ""
            return if (radio == Radio.GSM) CellBands.gsmName(number) else "$prefix$number"
        }

    /** The network measures how long signals take to arrive, which gives the distance to the mast in coarse steps. */
    val distanceMeters: Int?
        get() = timingAdvance?.let {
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

object CellBands {
    private class Lte(val band: Int, val low: Double, val first: Int, val last: Int)

    /** 3GPP TS 36.101 table 5.7.3-1: band, lowest downlink frequency, EARFCN range. */
    private val lte = """
        1 2110 0 599|2 1930 600 1199|3 1805 1200 1949|4 2110 1950 2399|5 869 2400 2649|6 875 2650 2749|7 2620 2750 3449|8 925 3450 3799|9 1844.9 3800 4149
        10 2110 4150 4749|11 1475.9 4750 4949|12 729 5010 5179|13 746 5180 5279|14 758 5280 5379|17 734 5730 5849|18 860 5850 5999|19 875 6000 6149|20 791 6150 6449
        21 1495.9 6450 6599|22 3510 6600 7399|23 2180 7500 7699|24 1525 7700 8039|25 1930 8040 8689|26 859 8690 9039|27 852 9040 9209|28 758 9210 9659|29 717 9660 9769
        30 2350 9770 9869|31 462.5 9870 9919|32 1452 9920 10359|33 1900 36000 36199|34 2010 36200 36349|35 1850 36350 36949|36 1930 36950 37549|37 1910 37550 37749
        38 2570 37750 38249|39 1880 38250 38649|40 2300 38650 39649|41 2496 39650 41589|42 3400 41590 43589|43 3600 43590 45589|44 703 45590 46589|46 5150 46790 54539
        48 3550 55240 56739|65 2110 65536 66435|66 2110 66436 67335|67 738 67336 67535|68 753 67536 67835|69 2570 67836 68335|70 1995 68336 68585|71 617 68586 68935
        72 461 68936 68985|73 460 68986 69035|74 1475 69036 69465|85 728 70366 70545
    """.split('|', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map { row ->
        val (band, low, first, last) = row.split(' ')
        Lte(band.toInt(), low.toDouble(), first.toInt(), last.toInt())
    }

    /** 3GPP TS 38.104 downlink ranges in MHz. Overlapping bands are listed with the most widely deployed first. */
    private val nr = listOf(
        78 to 3300.0..3800.0, 77 to 3300.0..4200.0, 79 to 4400.0..5000.0, 41 to 2496.0..2690.0, 1 to 2110.0..2170.0, 3 to 1805.0..1880.0, 28 to 758.0..803.0, 8 to 925.0..960.0,
        7 to 2620.0..2690.0, 40 to 2300.0..2400.0, 5 to 869.0..894.0, 71 to 617.0..652.0, 12 to 729.0..746.0, 13 to 746.0..756.0, 20 to 791.0..821.0, 25 to 1930.0..1995.0, 66 to 2110.0..2200.0,
        75 to 1432.0..1517.0, 258 to 24250.0..27500.0, 257 to 26500.0..29500.0, 261 to 27500.0..28350.0, 260 to 37000.0..40000.0,
    )

    fun bandOf(radio: Radio, arfcn: Int): Int? = when (radio) {
        Radio.LTE -> lte.firstOrNull { arfcn in it.first..it.last }?.band
        Radio.NR -> downlinkMhz(radio, arfcn)?.let { mhz -> nr.firstOrNull { mhz in it.second }?.first }
        Radio.WCDMA -> when (arfcn) {
            in 10562..10838 -> 1
            in 9662..9938 -> 2
            in 1162..1513 -> 3
            in 1537..1738 -> 4
            in 4357..4458 -> 5
            in 2937..3088 -> 8
            else -> null
        }
        Radio.GSM -> when (arfcn) {
            in 0..124, in 955..1023 -> 900
            in 128..251 -> 850
            in 512..885 -> 1800
            else -> null
        }
        else -> null
    }

    fun nrFits(mhz: Double, bands: List<Int>): Boolean {
        val ranges = nr.filter { it.first in bands }
        return ranges.isEmpty() || ranges.any { mhz in it.second }
    }

    fun gsmName(band: Int) = "$band MHz"

    fun downlinkMhz(radio: Radio, arfcn: Int): Double? = when (radio) {
        Radio.LTE -> lte.firstOrNull { arfcn in it.first..it.last }?.let { it.low + 0.1 * (arfcn - it.first) }
        Radio.NR -> when (arfcn) {
            in 1..599_999 -> arfcn * 0.005
            in 600_000..2_016_666 -> 3000 + 0.015 * (arfcn - 600_000)
            in 2_016_667..3_279_165 -> 24_250.08 + 0.06 * (arfcn - 2_016_667)
            else -> null
        }
        Radio.WCDMA -> when (arfcn) {
            in 1162..1513 -> 1575 + arfcn / 5.0
            in 1537..1738 -> 1805 + arfcn / 5.0
            in 2937..3088 -> 340 + arfcn / 5.0
            else -> arfcn / 5.0
        }
        Radio.GSM -> when (arfcn) {
            in 0..124 -> 935 + 0.2 * arfcn
            in 955..1023 -> 935 + 0.2 * (arfcn - 1024)
            in 128..251 -> 869.2 + 0.2 * (arfcn - 128)
            in 512..885 -> 1805.2 + 0.2 * (arfcn - 512)
            else -> null
        }
        else -> null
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
