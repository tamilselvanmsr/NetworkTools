package io.github.tamilselvanmsr.networktools.core.cell

import java.util.Locale
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** From worst to best. */
enum class Grade(val label: String) { POOR("Poor"), FAIR("Fair"), GOOD("Good"), BEST("Very good") }

/**
 * What a reading can range over, and where on it things begin to work well.
 *
 * @param fair the first value that still is fair
 * @param good the first value that is good
 * @param best the first value that is as good as anybody needs
 */
class Scale(val unit: String, val from: Double, val to: Double, private val fair: Double, private val good: Double, private val best: Double) {
    /** A low bit error rate and a short way are better than high ones. */
    private val isRising = best > fair

    fun gradeOf(value: Double): Grade {
        fun reaches(limit: Double) = if (isRising) value >= limit else value <= limit
        return if (reaches(best)) Grade.BEST else if (reaches(good)) Grade.GOOD else if (reaches(fair)) Grade.FAIR else Grade.POOR
    }

    /** From 0 for the worst to 1 for the best. */
    fun part(value: Double): Double = (if (isRising) (value - from) / (to - from) else (to - value) / (to - from)).coerceIn(0.0, 1.0)

    /** "−85 dBm and better: very good", from the best down. */
    val steps: List<Pair<Grade, String>>
        get() {
            val more = if (isRising) "and more" else "and less"
            return listOf(Grade.BEST to "${text(best)} $more", Grade.GOOD to "${text(good)} $more", Grade.FAIR to "${text(fair)} $more", Grade.POOR to if (isRising) "below ${text(fair)}" else "above ${text(fair)}")
        }

    fun text(value: Double): String = "${if (value % 1 == 0.0) "%d".format(value.toLong()) else String.format(Locale.US, "%.1f", value)} $unit".trim()
}

/** What a word from the world of mobile networks means, in words that need no other explanation. */
class Term(val text: String, val scale: Scale? = null, /** What the number can be, for those that are neither good nor bad. */ val range: String = "")

/** The readings of a cell with what they mean for the person who looks at them. */
object Terms {
    private val strength = Scale("dBm", -140.0, -44.0, -110.0, -100.0, -85.0)
    private val oldStrength = Scale("dBm", -120.0, -51.0, -100.0, -90.0, -75.0)
    private val quality = Scale("dB", -20.0, -3.0, -18.0, -14.0, -10.0)
    private val clearness = Scale("dB", -20.0, 30.0, 0.0, 10.0, 20.0)

    fun strengthOf(radio: Radio): Scale = if (radio == Radio.LTE || radio == Radio.NR) strength else oldStrength

    private const val STRENGTH_TEXT = "How strongly this cell arrives at the phone. The numbers are negative because the power is tiny: 0 dBm would be a thousandth of a watt, and each 10 dB less is a tenth of that. So −80 is better than −100, by a factor of 100."

    private val terms: Map<String, Term> = mapOf(
        "Strength" to Term(STRENGTH_TEXT, strength),
        "RSRP" to Term("The power of the signals that the mast sends all the time so that phones can measure it. Phones show it as bars, and choose their cell by it. $STRENGTH_TEXT", strength),
        "SS-RSRP" to Term("The power of the 5G signals that the mast sends all the time so that phones can measure it. $STRENGTH_TEXT", strength),
        "CSI-RSRP" to Term("The power of signals that a 5G mast aims at this phone alone, once it is connected. With beams, it is often better than SS-RSRP.", strength),
        "RSRQ" to Term("How much of all that the phone hears comes from this cell. It falls when the cell is busy or when others disturb it, even if the strength stays the same.", quality),
        "SS-RSRQ" to Term("How much of all that the phone hears comes from this 5G cell. It falls when the cell is busy or when others disturb it.", quality),
        "CSI-RSRQ" to Term("The same as SS-RSRQ, measured on the signals that are aimed at this phone alone.", quality),
        "SINR" to Term("How far the signal stands out from noise and from other cells. This decides the speed more than the strength does: with a high value, each radio wave carries more bits.", clearness),
        "SINR (RSSNR)" to Term("How far the signal stands out from noise and from other cells. This decides the speed more than the strength does: with a high value, each radio wave carries more bits.", clearness),
        "SS-SINR" to Term("How far the 5G signal stands out from noise and from other cells. This decides the speed more than the strength does.", clearness),
        "CSI-SINR" to Term("How far the signals that are aimed at this phone stand out from noise.", clearness),
        "RSSI" to Term("Everything that the antenna receives on this channel together: this cell, other cells and noise. A high value with a low RSRQ means that the air is crowded.", Scale("dBm", -113.0, -51.0, -95.0, -85.0, -70.0)),
        "Ec/No" to Term("How far this 3G cell stands out from everything else on the same frequency. All 3G cells share one, so this falls when many people are using it.", Scale("dB", -24.0, 0.0, -16.0, -12.0, -8.0)),
        "Channel quality (CQI)" to Term("The mark that the phone gives the connection, many times a second. The mast chooses by it how many bits to pack into each radio wave. 15 is the highest.", Scale("", 0.0, 15.0, 4.0, 7.0, 11.0)),
        "Bit error class" to Term("How many bits of a 2G call arrive wrong. 0 means hardly any, 7 means more than one in ten.", Scale("", 0.0, 7.0, 5.0, 3.0, 1.0)),
        "ASU" to Term("The strength once more, counted in steps from 0. Android uses it for its bars. For 4G and 5G it goes up to 97, for 2G to 31.", range = "0 to 97 on 4G and 5G"),
        "Signal in percent" to Term("The strength on a scale that everybody knows: 0% is where the phone loses the cell, 100% is right next to the mast."),
        "Received power" to Term("The strength in watts, or rather in millionths of a millionth of a watt (pW) and less. It is astonishing how little a phone gets by with: a light bulb takes about ten million million times as much."),
        "Noise and interference" to Term("What the phone hears besides this cell: other masts and the noise of its own electronics. Worked out from the strength and the SINR. The lower, the quieter."),
        "Cell is busy" to Term("How much of the cell's capacity seems to be in use, estimated from the RSRQ. Other cells on the same frequency make it look busier than it is, so take it as a hint."),
        "Fastest this cell can do" to Term("The most that one phone could get here with perfect reception and nobody else around, worked out from the bandwidth. Real speeds are far lower, because everybody in the cell shares it."),
        "Likely with this signal" to Term("What the present signal allows if the cell had nothing else to do. Other people, the phone's plan and the way behind the mast make it less."),
        "Lowest, average, highest" to Term("What the strength has been while this page was open. Walk around with the phone to find the best spot.", strength),
        "To the mast" to Term("How far away the mast is, from the time that the signal needs. Light travels 300 m in a millionth of a second. Reflections make the way look longer than it is."),
        "Distance to mast" to Term("How far away the mast is, from the time that the signal needs. Reflections make the way look longer than it is."),
        "Timing advance" to Term("How much earlier the phone has to send so that its signal arrives at the mast at the right moment. One step is 78 m on 4G and 554 m on 2G.", range = "0 to 1282 on 4G, 0 to 63 on 2G"),
        "Operator" to Term("Who runs this cell. Phones with another provider's SIM may be guests here."),
        "Technology" to Term("The kind of mobile network. Each generation packs more data into the same frequencies: 2G carries calls and texts, 3G a few Mbps, 4G up to some hundred, 5G beyond a thousand."),
        "Use" to Term("What the phone does with this cell. The main cell looks after the connection. Additional cells carry data beside it, and those in range are only measured, in case the phone moves."),
        "Network code (PLMN)" to Term("The number of the country and of the operator in it. It is the same all over the operator's network, and every SIM carries the one of its home network.", range = "Three digits for the country, two or three for the operator"),
        "Network code" to Term("The number of the country and of the operator in it. It is the same all over the operator's network."),
        "Cell ID" to Term("The number of this cell in its operator's network. The front part names the mast, the end one of its sectors. No other cell of the operator has the same.", range = "0 to 268,435,455 on 4G"),
        "5G cell ID" to Term("The number of this 5G cell in its operator's network. The front part names the mast, the end one of its sectors.", range = "36 bits, up to 68,719,476,735"),
        "Global cell ID" to Term("Country, operator and cell in one. It names this cell among all in the world, and databases of masts are sorted by it."),
        "eNodeB" to Term("The number of the 4G mast. All cells with the same one hang on the same mast.", range = "0 to 1,048,575"),
        "gNodeB" to Term("The number of the 5G mast. All cells with the same one hang on the same mast. The operator chooses how many digits belong to it, so this is the most common reading.", range = "22 to 32 bits"),
        "gNodeB if it has 22 / 28 / 32 bits" to Term("Only the operator knows where the mast's number ends and the cell's begins. These are the readings for the usual lengths."),
        "RNC" to Term("The controller that looks after many 3G masts at once.", range = "0 to 4,095"),
        "Cell in the RNC" to Term("The number of this cell at its 3G controller.", range = "0 to 65,535"),
        "Sector" to Term("Which of the mast's antennas this is. Most masts have three, each looking after a third of the circle, and often one more number for each frequency.", range = "0 to 255 on 4G"),
        "Tracking area" to Term("A group of cells. While the phone moves within it, it need not report to the network, which saves power. Calls are announced in all of its cells at once.", range = "0 to 65,535 on 4G, to 16,777,215 on 5G"),
        "Location area" to Term("A group of cells. While the phone moves within it, it need not report to the network, which saves power.", range = "0 to 65,535"),
        "Physical cell ID" to Term("The short number by which phones tell neighbouring cells on the same frequency apart. It repeats far away, where nobody can hear both.", range = "0 to 503 on 4G, 0 to 1,007 on 5G"),
        "PCI modulo 3 / 6 / 30" to Term("What remains when the physical cell ID is divided by 3, 6 and 30. Neighbours with the same first number send their measuring signals at the same moment and disturb each other. Planners look at this."),
        "Sync signals (PSS / SSS)" to Term("The two signals that a phone looks for when it is switched on. Together they make up the physical cell ID."),
        "Scrambling code" to Term("The number that tells 3G cells on the same frequency apart.", range = "0 to 511"),
        "BSIC" to Term("The number that tells 2G cells on the same channel apart.", range = "0 to 63"),
        "Base station code (BSIC)" to Term("The number that tells 2G cells on the same channel apart. Its first part stands for the network, the second for the station.", range = "0 to 63"),
        "Shared with" to Term("Other operators whose customers use this cell as well. They share the mast to save money."),
        "Closed group" to Term("A cell that only some phones may use, such as one that a company has put up for itself."),
        "Band" to Term("The stretch of radio frequencies that the cell uses. Every band has a number that is the same all over the world."),
        "Good at" to Term("Low frequencies go far and through walls, but have little room. High ones carry much more data and reach less far."),
        "Also in bands" to Term("The same frequency belongs to several bands. Phones that know only one of them can use the cell all the same."),
        "Duplex" to Term("How phone and mast avoid talking over each other. With FDD each has a frequency of its own. With TDD they take turns on the same one, many times a second."),
        "Download frequency" to Term("Where the mast sends and the phone listens."),
        "Upload frequency" to Term("Where the phone sends. It is the lower one, because low frequencies need less power from the battery."),
        "Frequency" to Term("Where on the radio dial the cell sends. Low frequencies go far and through walls, high ones carry more data."),
        "Channel number" to Term("The frequency as a number that phones and masts use among themselves. 4G calls it EARFCN, 5G NR-ARFCN, 3G UARFCN and 2G ARFCN."),
        "Bandwidth" to Term("How wide the lane is that the cell sends on. Twice the width gives twice the speed. A 4G lane has 20 MHz at most, a 5G lane 100 MHz below 7 GHz and 400 MHz above.", Scale("MHz", 1.4, 20.0, 5.0, 10.0, 15.0)),
        "Carriers in use" to Term("The lanes that the phone uses at the same time. More than one is called carrier aggregation, and their speeds add up."),
        "Combined carriers" to Term("The lanes that the phone uses at the same time. Their speeds add up."),
        "Band covers, download" to Term("The whole stretch that belongs to this band. Each operator owns a part of it."),
        "Band covers, upload" to Term("The whole stretch that belongs to this band for sending. Each operator owns a part of it."),
        "Frequency range" to Term("5G uses two worlds: FR1 below 7 GHz for most places, and FR2 with millimetre waves for very high speeds within a few hundred metres."),
        "Wavelength" to Term("How long one radio wave is. A good antenna has a quarter to a half of that. Things that are larger than a wave cast a shadow."),
        "State" to Term("Whether the phone is logged in to a network. With \"emergency calls only\", there is a network, but not for this SIM."),
        "Data over" to Term("The network that carries internet traffic right now."),
        "Calls over" to Term("The network that carries calls. Many phones fall back to 3G or 2G for them, unless the operator offers calls over 4G (VoLTE) or 5G."),
        "Shown in the status bar as" to Term("What the phone displays. Some show 5G as soon as the 4G cell could offer it, even while it is not in use."),
        "Network chosen" to Term("Whether the phone picks the network by itself, or somebody has picked one in the settings."),
        "Roaming" to Term("Whether the phone is a guest in another operator's network, where data may cost extra."),
        "5G connection" to Term("Whether data goes over 5G at this moment. Phones let go of it while little is going on, to save power."),
        "5G frequencies" to Term("Low bands reach far, middle ones are the usual mix, and those above 6 GHz are very fast over very short distances."),
        "5G offered by this cell" to Term("Whether the 4G cell in use says that there is 5G beside it."),
        "5G beside 4G (EN-DC)" to Term("The most common kind of 5G: a 4G cell looks after the connection, and 5G carries data beside it."),
        "5G beside 4G restricted" to Term("Whether the network keeps this SIM from using 5G here."),
        "Carrier aggregation" to Term("Whether the phone uses several lanes at the same time."),
        "Emergency calls only" to Term("Whether the phone may only make emergency calls here."),
        "Switched on" to Term("Whether mobile data is turned on in the settings."),
        "Connection" to Term("Whether there is a connection to the internet over the mobile network. It pauses during calls on old networks."),
        "Radio" to Term("What the radio does at this moment. It falls asleep between two packets, because it is one of the phone's most hungry parts."),
        "Data while roaming" to Term("Whether the phone may use data in other operators' networks. That can be expensive."),
        "Calls and data at once" to Term("Whether data goes on during a call."),
        "Interface" to Term("The name that Android gives this connection."),
        "Addresses" to Term("The addresses that the operator has given this phone. Most share one public IPv4 address among many customers."),
        "DNS servers" to Term("Who turns names such as example.org into addresses. Here it is usually the operator."),
        "Largest packet (MTU)" to Term("How much fits into one packet. Longer data is split."),
        "Estimated download" to Term("What Android expects of this connection. It is a guess from the kind of network and the signal, not a measurement."),
        "Estimated upload" to Term("What Android expects of this connection. It is a guess, not a measurement."),
        "Provider" to Term("Who has issued the SIM."),
        "Provider code" to Term("The country and network that the SIM calls its home."),
        "Carrier" to Term("The provider's name in Android's own list."),
        "SIMs at the same time" to Term("How many SIMs can be reachable at once, and how many the phone could do."),
        "Data" to Term("Whether the cell lets phones start data connections. An overloaded cell keeps some of them waiting."),
        "Calls" to Term("Whether the cell lets phones start calls."),
        "Emergency calls" to Term("Whether the cell takes emergency calls from everybody."),
    )

    private val more = mapOf(
        "5G cell ID (NCI)" to "5G cell ID", "Cell ID (ECI)" to "Cell ID", "Cell ID (UCI)" to "Cell ID", "Global cell ID (NCGI)" to "Global cell ID", "Global cell ID (ECGI)" to "Global cell ID", "Tracking area (TAC)" to "Tracking area", "Location area (LAC)" to "Location area",
        "Physical cell ID (PCI)" to "Physical cell ID", "Scrambling code (PSC)" to "Scrambling code",
    )

    fun of(label: String): Term? = terms[label] ?: more[label]?.let(terms::get) ?: if (label.startsWith("Channel number")) terms["Channel number"] else null

    /** The number that a value begins with. */
    fun numberIn(value: String): Double? = Regex("""^[−-]?\d+(\.\d+)?""").find(value)?.value?.replace('−', '-')?.toDoubleOrNull()

    /** "-95 dBm · Good". Without a scale, only the value. */
    fun graded(label: String, value: Int?, scale: Scale? = of(label)?.scale): String? = value?.let { number -> scale?.let { "${it.text(number.toDouble())} · ${it.gradeOf(number.toDouble()).label}" } ?: "$number" }

    /** The share of the way from losing the cell to standing next to the mast. */
    fun percent(tower: Tower): Int? = tower.dbm?.let { ((it + 120) * 100.0 / 50).roundToInt().coerceIn(0, 100) }

    /** "0.32 pW" */
    fun watts(dbm: Int): String {
        val picowatts = 10.0.pow((dbm + 90) / 10.0)
        return when {
            picowatts >= 1000 -> String.format(Locale.US, "%.1f nW", picowatts / 1000)
            picowatts >= 1 -> String.format(Locale.US, "%.1f pW", picowatts)
            picowatts >= 0.001 -> String.format(Locale.US, "%.1f fW", picowatts * 1000)
            else -> String.format(Locale.US, "%.1f aW", picowatts * 1_000_000)
        }
    }

    /**
     * How busy a 4G cell seems, in percent. Two of twelve subcarriers always carry measuring signals, so an idle cell has an RSRQ of −3 dB, and one that
     * sends on all of them −10.8 dB.
     */
    fun load(rsrq: Int): Int = ((10.0.pow(-rsrq / 10.0) / 12 - 1 / 6.0) / (5 / 6.0) * 100).roundToInt().coerceIn(0, 100)

    /** Bits per second for each hertz, by 3GPP TS 36.213 table 7.2.3-1. */
    private val efficiency = listOf(0.0, 0.1523, 0.2344, 0.3770, 0.6016, 0.8770, 1.1758, 1.4766, 1.9141, 2.4063, 2.7305, 3.3223, 3.9023, 4.5234, 5.1152, 5.5547)

    /** The most that a 4G cell can give one phone with two antennas and 256-QAM, in Mbps. The known figures are 195 for 20 MHz and in proportion for others. */
    fun fastest(tower: Tower): Double? = tower.bandwidthKhz?.takeIf { tower.radio == Radio.LTE }?.let { CellBands.lteBlocks(it) }?.let { it * 1.955 }

    /** What the signal allows on both antennas, in Mbps, or null when the phone says too little. */
    fun likely(tower: Tower): Double? {
        val blocks = tower.bandwidthKhz?.takeIf { tower.radio == Radio.LTE }?.let { CellBands.lteBlocks(it) } ?: return null
        val bits = tower.cqi?.let(efficiency::getOrNull) ?: tower.sinr?.let { minOf(5.5547, 0.6 * log2(1 + 10.0.pow(it / 10.0))) } ?: return null
        // 180 kHz a block, a quarter of which carries no data. The second antenna only helps when the signal is clear.
        val antennas = if ((tower.sinr ?: 10) >= 10) 2.0 else 1.0
        return minOf(blocks * 0.18 * 0.75 * bits * antennas, fastest(tower) ?: Double.MAX_VALUE)
    }

    /** What a frequency is good for. */
    fun goodAt(mhz: Double): String = when {
        mhz < 1000 -> "Reach: far, and into buildings"
        mhz < 2700 -> "Balance of reach and speed"
        mhz < 7125 -> "Speed, over shorter distances"
        else -> "Very high speed, within sight only"
    }
}
