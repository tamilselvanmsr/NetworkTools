package io.github.tamilselvanmsr.networktools.core.cell

enum class Duplex(val label: String) {
    FDD("FDD, separate channels for each direction"),
    TDD("TDD, both directions take turns on one channel"),
    SDL("Download only, beside another band"),
}

/** One band of the radio spectrum, in MHz. [up] is null where nothing is sent back. */
class CellBand(val radio: Radio, val number: Int, val down: ClosedFloatingPointRange<Double>, val up: ClosedFloatingPointRange<Double>?, private val alias: String = "") {
    val duplex: Duplex get() = if (up == null) Duplex.SDL else if (up == down) Duplex.TDD else Duplex.FDD

    /** "B3", "n78". */
    val code: String
        get() = when (radio) {
            Radio.NR -> "n$number"
            Radio.LTE -> "B$number"
            else -> "$number"
        }

    /** What people call it: "1800 MHz". */
    val name: String get() = alias.ifEmpty { "${((down.start + 25) / 50).toInt() * 50} MHz" }
}

object CellBands {
    private class Lte(val band: CellBand, val first: Int, val last: Int)

    /** 3GPP TS 36.101 tables 5.5-1 and 5.7.3-1: band, lowest downlink frequency, EARFCN range, lowest uplink frequency (the same for TDD, "-" for download only), usual name. */
    private val lte = """
        1 2110 0 599 1920 2100|2 1930 600 1199 1850 1900|3 1805 1200 1949 1710 1800|4 2110 1950 2399 1710 AWS|5 869 2400 2649 824 850|6 875 2650 2749 830 850|7 2620 2750 3449 2500 2600|8 925 3450 3799 880 900
        9 1844.9 3800 4149 1749.9 1800|10 2110 4150 4749 1710 AWS|11 1475.9 4750 4949 1427.9 1500|12 729 5010 5179 699 700|13 746 5180 5279 777 700|14 758 5280 5379 788 700|17 734 5730 5849 704 700|18 860 5850 5999 815 800
        19 875 6000 6149 830 800|20 791 6150 6449 832 800|21 1495.9 6450 6599 1447.9 1500|22 3510 6600 7399 3410 3500|23 2180 7500 7699 2000 2000|24 1525 7700 8039 1626.5 1600|25 1930 8040 8689 1850 1900|26 859 8690 9039 814 850
        27 852 9040 9209 807 800|28 758 9210 9659 703 700|29 717 9660 9769 - 700|30 2350 9770 9869 2305 2300|31 462.5 9870 9919 452.5 450|32 1452 9920 10359 - 1500|33 1900 36000 36199 1900 1900|34 2010 36200 36349 2010 2000
        35 1850 36350 36949 1850 1900|36 1930 36950 37549 1930 1900|37 1910 37550 37749 1910 1900|38 2570 37750 38249 2570 2600|39 1880 38250 38649 1880 1900|40 2300 38650 39649 2300 2300|41 2496 39650 41589 2496 2500
        42 3400 41590 43589 3400 3500|43 3600 43590 45589 3600 3700|44 703 45590 46589 703 700|46 5150 46790 54539 5150 5000|48 3550 55240 56739 3550 3500|65 2110 65536 66435 1920 2100|66 2110 66436 67335 1710 AWS
        67 738 67336 67535 - 700|68 753 67536 67835 698 700|69 2570 67836 68335 - 2600|70 1995 68336 68585 1695 AWS|71 617 68586 68935 663 600|72 461 68936 68985 451 450|73 460 68986 69035 450 450|74 1475 69036 69465 1427 1500
        85 728 70366 70545 698 700
    """.split('|', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map { row ->
        val (band, low, first, last) = row.split(' ')
        val (up, name) = row.split(' ').drop(4)
        val width = (last.toInt() - first.toInt() + 1) / 10.0
        val down = low.toDouble()
        Lte(CellBand(Radio.LTE, band.toInt(), down..down + width, up.toDoubleOrNull()?.let { it..it + width }, if (name == "AWS") "AWS" else "$name MHz"), first.toInt(), last.toInt())
    }

    /** 3GPP TS 38.104 tables 5.2-1 and 5.2-2: band, downlink, uplink (missing for TDD, "-" for download only), usual name. Overlapping bands are listed with the most widely deployed first. */
    private val nr = """
        78 3300 3800 3500|77 3300 4200 3700|79 4400 5000 4700|41 2496 2690 2500|1 2110 2170 1920 1980 2100|3 1805 1880 1710 1785 1800|28 758 803 703 748 700|8 925 960 880 915 900|7 2620 2690 2500 2570 2600|40 2300 2400 2300
        5 869 894 824 849 850|71 617 652 663 698 600|12 729 746 699 716 700|13 746 756 777 787 700|14 758 768 788 798 700|20 791 821 832 862 800|38 2570 2620 2600|25 1930 1995 1850 1915 1900|2 1930 1990 1850 1910 1900|66 2110 2200 1710 1780 AWS
        18 860 875 815 830 800|26 859 894 814 849 850|30 2350 2360 2305 2315 2300|34 2010 2025 2000|39 1880 1920 1900|48 3550 3700 3500|50 1432 1517 1500|53 2483.5 2495 2400|65 2110 2200 1920 2010 2100|70 1995 2020 1695 1710 AWS|74 1475 1518 1427 1470 1500
        29 717 728 - 700|67 738 758 - 700|75 1432 1517 - 1500|76 1427 1432 - 1400|46 5150 5925 5000|96 5925 7125 6000|258 24250 27500 26000|257 26500 29500 28000|261 27500 28350 28000|260 37000 40000 39000|259 39500 43500 41000
    """.split('|', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map { row ->
        val parts = row.split(' ')
        val down = parts[1].toDouble()..parts[2].toDouble()
        val up = if (parts[3] == "-") null else if (parts.size == 6) parts[3].toDouble()..parts[4].toDouble() else down
        val name = parts.last()
        CellBand(Radio.NR, parts[0].toInt(), down, up, if (name == "AWS") "AWS" else if (name.toInt() >= 24_000) "${name.toInt() / 1000} GHz" else "$name MHz")
    }

    /** 3GPP TS 25.101: band, downlink, distance to the uplink, UARFCN range, offset. */
    private class Wcdma(val band: CellBand, val first: Int, val last: Int, val offset: Double)

    private val wcdma = listOf(
        Wcdma(CellBand(Radio.WCDMA, 1, 2110.0..2170.0, 1920.0..1980.0, "2100 MHz"), 10562, 10838, 0.0), Wcdma(CellBand(Radio.WCDMA, 2, 1930.0..1990.0, 1850.0..1910.0, "1900 MHz"), 9662, 9938, 0.0),
        Wcdma(CellBand(Radio.WCDMA, 3, 1805.0..1880.0, 1710.0..1785.0, "1800 MHz"), 1162, 1513, 1575.0), Wcdma(CellBand(Radio.WCDMA, 4, 2110.0..2155.0, 1710.0..1755.0, "AWS"), 1537, 1738, 1805.0),
        Wcdma(CellBand(Radio.WCDMA, 5, 869.0..894.0, 824.0..849.0, "850 MHz"), 4357, 4458, 0.0), Wcdma(CellBand(Radio.WCDMA, 8, 925.0..960.0, 880.0..915.0, "900 MHz"), 2937, 3088, 340.0),
    )

    private val gsm = listOf(
        CellBand(Radio.GSM, 900, 925.0..960.0, 880.0..915.0, "900 MHz"), CellBand(Radio.GSM, 850, 869.0..894.0, 824.0..849.0, "850 MHz"),
        CellBand(Radio.GSM, 1800, 1805.0..1880.0, 1710.0..1785.0, "1800 MHz"), CellBand(Radio.GSM, 1900, 1930.0..1990.0, 1850.0..1910.0, "1900 MHz"),
    )

    /** The band that a channel number belongs to. On 5G the ranges overlap, so what the network says, in [announced], comes first. */
    fun of(radio: Radio, arfcn: Int?, announced: List<Int> = emptyList()): CellBand? = when (radio) {
        Radio.LTE -> lte.firstOrNull { it.band.number == announced.firstOrNull() }?.band ?: lte.firstOrNull { arfcn != null && arfcn in it.first..it.last }?.band
        Radio.NR -> nr.firstOrNull { it.number == announced.firstOrNull() } ?: arfcn?.let { downlinkMhz(radio, it) }?.let { mhz -> nr.firstOrNull { mhz in it.down } }
        Radio.WCDMA -> wcdma.firstOrNull { arfcn != null && arfcn in it.first..it.last }?.band
        Radio.GSM -> when (arfcn) {
            in 0..124, in 955..1023 -> gsm[0]
            in 128..251 -> gsm[1]
            in 512..885 -> gsm[2]
            else -> null
        }
        else -> null
    }

    fun bandOf(radio: Radio, arfcn: Int): Int? = of(radio, arfcn)?.number

    fun nrFits(mhz: Double, bands: List<Int>): Boolean {
        val ranges = nr.filter { it.number in bands }
        return ranges.isEmpty() || ranges.any { mhz in it.down }
    }

    fun gsmName(band: Int) = "$band MHz"

    fun downlinkMhz(radio: Radio, arfcn: Int): Double? = when (radio) {
        Radio.LTE -> lte.firstOrNull { arfcn in it.first..it.last }?.let { it.band.down.start + 0.1 * (arfcn - it.first) }
        Radio.NR -> when (arfcn) {
            in 1..599_999 -> arfcn * 0.005
            in 600_000..2_016_666 -> 3000 + 0.015 * (arfcn - 600_000)
            in 2_016_667..3_279_165 -> 24_250.08 + 0.06 * (arfcn - 2_016_667)
            else -> null
        }
        Radio.WCDMA -> arfcn / 5.0 + (wcdma.firstOrNull { arfcn in it.first..it.last }?.offset ?: 0.0)
        Radio.GSM -> when (arfcn) {
            in 0..124 -> 935 + 0.2 * arfcn
            in 955..1023 -> 935 + 0.2 * (arfcn - 1024)
            in 128..251 -> 869.2 + 0.2 * (arfcn - 128)
            in 512..885 -> 1805.2 + 0.2 * (arfcn - 512)
            else -> null
        }
        else -> null
    }

    /** Where the phone sends, for a cell that it hears on [downlink]. The distance between the two is fixed for each band. */
    fun uplinkMhz(band: CellBand, downlink: Double): Double? = band.up?.let { downlink - band.down.start + it.start }?.takeIf { it in band.up }

    /** How many blocks of 180 kHz an LTE carrier has to hand out. */
    fun lteBlocks(bandwidthKhz: Int): Int? = mapOf(1400 to 6, 3000 to 15, 5000 to 25, 10_000 to 50, 15_000 to 75, 20_000 to 100)[bandwidthKhz]
}
