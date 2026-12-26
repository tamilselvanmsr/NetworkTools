package io.github.tamilselvanmsr.networktools.core.cell

import java.util.Locale

/** Facts that belong together, as label and value. */
data class FactGroup(val title: String, val facts: List<Pair<String, String>>)

/** Everything there is to say about a cell, from the numbers that the modem reports. */
object TowerFacts {
    private fun mhz(value: Double) = String.format(Locale.US, if (value * 100 % 10 > 0.01) "%.2f MHz" else "%.1f MHz", value)
    private fun range(value: ClosedFloatingPointRange<Double>) = String.format(Locale.US, "%.0f–%.0f MHz", value.start, value.endInclusive)
    private fun hex(value: Long) = "$value (0x${value.toString(16).uppercase()})"

    private fun group(title: String, vararg facts: Pair<String, Any?>) = FactGroup(title, facts.mapNotNull { (label, value) -> value?.toString()?.takeIf { it.isNotBlank() }?.let { label to it } })

    fun of(tower: Tower): List<FactGroup> = listOf(identity(tower), frequency(tower), signal(tower), distance(tower)).filter { it.facts.isNotEmpty() }

    private fun identity(tower: Tower): FactGroup {
        val id = tower.cellId
        val country = MobileCountries.nameOf(tower.mcc)
        val facts = mutableListOf<Pair<String, Any?>>(
            "Operator" to tower.operator,
            "Use" to (tower.role?.label ?: if (tower.serving) CellRole.PRIMARY.label else CellRole.NONE.label),
            "Network code (PLMN)" to listOf(tower.mcc, tower.mnc).filter { it.isNotEmpty() }.joinToString("-") + if (country.isEmpty()) "" else " · $country",
        )
        when (tower.radio) {
            Radio.NR -> {
                facts += "5G cell ID (NCI)" to id?.let(::hex)
                facts += "gNodeB" to tower.nodeId?.let(::hex)
                facts += "Sector" to tower.sector
                facts += "Global cell ID (NCGI)" to tower.globalId
                // Only the operator knows how many of the 36 bits number the site.
                facts += "gNodeB if it has 22 / 28 / 32 bits" to id?.let { nci -> listOf(22, 28, 32).joinToString(" / ") { bits -> "${nci shr (36 - bits)}" } }
            }
            Radio.LTE -> {
                facts += "Cell ID (ECI)" to id?.let(::hex)
                facts += "eNodeB" to tower.nodeId?.let(::hex)
                facts += "Sector" to tower.sector
                facts += "Global cell ID (ECGI)" to tower.globalId
            }
            Radio.WCDMA -> {
                facts += "Cell ID (UCI)" to id?.let(::hex)
                facts += "RNC" to tower.nodeId?.let(::hex)
                facts += "Cell in the RNC" to tower.sector
                facts += "Global cell ID" to tower.globalId
            }
            else -> {
                facts += "Cell ID" to id?.let(::hex)
                facts += "Global cell ID" to tower.globalId
            }
        }
        facts += (if (tower.radio == Radio.LTE || tower.radio == Radio.NR) "Tracking area (TAC)" else "Location area (LAC)") to tower.areaCode?.let { hex(it.toLong()) }
        val physical = tower.physicalId
        when (tower.radio) {
            Radio.LTE, Radio.NR -> {
                facts += "Physical cell ID (PCI)" to physical
                // Neighbours that share the first remainder disturb each other.
                facts += "PCI modulo 3 / 6 / 30" to physical?.let { "${it % 3} / ${it % 6} / ${it % 30}" }
                facts += "Sync signals (PSS / SSS)" to physical?.let { "${it % 3} / ${it / 3}" }
            }
            Radio.GSM -> facts += "Base station code (BSIC)" to physical?.let { "$it (network ${it shr 3}, station ${it and 7})" }
            else -> facts += "Scrambling code (PSC)" to physical
        }
        facts += "Shared with" to tower.sharedWith.joinToString()
        facts += "Closed group" to tower.closedGroup
        return group("Identity", *facts.toTypedArray())
    }

    private fun frequency(tower: Tower): FactGroup {
        val band = tower.band
        val down = tower.frequencyMhz
        val channel = when (tower.radio) {
            Radio.NR -> "NR-ARFCN"
            Radio.LTE -> "EARFCN"
            Radio.WCDMA, Radio.TDSCDMA -> "UARFCN"
            else -> "ARFCN"
        }
        return group(
            "Frequency",
            "Band" to if (band == null) tower.bandName else if (tower.radio == Radio.GSM) band.name else "${band.code} · ${band.name}",
            "Also in bands" to tower.bands.drop(1).joinToString { if (tower.radio == Radio.NR) "n$it" else "B$it" },
            "Duplex" to band?.duplex?.label,
            "Download frequency" to down?.let(::mhz),
            "Upload frequency" to tower.uplinkMhz?.takeIf { band?.duplex == Duplex.FDD }?.let(::mhz),
            "Channel number ($channel)" to tower.arfcn,
            "Bandwidth" to tower.bandwidthKhz?.let { "${it / 1000.0} MHz" + (CellBands.lteBlocks(it)?.takeIf { tower.radio == Radio.LTE }?.let { blocks -> " · $blocks resource blocks" }.orEmpty()) },
            "Band covers, download" to band?.down?.let(::range),
            "Band covers, upload" to band?.up?.takeIf { band.duplex == Duplex.FDD }?.let(::range),
            "Frequency range" to down?.takeIf { tower.radio == Radio.NR }?.let { if (it < 7125) "FR1, below 7 GHz" else "FR2, millimetre waves" },
            "Wavelength" to down?.let { String.format(Locale.US, "%.1f cm", 29_979.2458 / it) },
        )
    }

    private fun signal(tower: Tower): FactGroup {
        val isNr = tower.radio == Radio.NR
        return group(
            "Signal",
            "Strength" to tower.dbm?.let { "$it dBm · ${tower.signalLabel.lowercase()}" },
            (if (isNr) "SS-RSRP" else "RSRP") to tower.rsrp?.let { "$it dBm" },
            (if (isNr) "SS-RSRQ" else "RSRQ") to tower.rsrq?.let { "$it dB" },
            (if (isNr) "SS-SINR" else "SINR (RSSNR)") to tower.sinr?.let { "$it dB" },
            "CSI-RSRP" to tower.csiRsrp?.let { "$it dBm" }, "CSI-RSRQ" to tower.csiRsrq?.let { "$it dB" }, "CSI-SINR" to tower.csiSinr?.let { "$it dB" },
            "RSSI" to tower.rssi?.let { "$it dBm" },
            "Ec/No" to tower.ecNo?.let { "$it dB" },
            "Channel quality (CQI)" to tower.cqi?.let { cqi -> "$cqi of 15" + modulation(cqi).let { if (it.isEmpty()) "" else " · $it" } },
            "Bit error class" to tower.bitErrors?.let { "$it of 7" },
            "ASU" to tower.asu,
        )
    }

    /** What the reported quality allows, by 3GPP TS 36.213 table 7.2.3-1. */
    private fun modulation(cqi: Int): String = when (cqi) {
        in 1..6 -> "QPSK"
        in 7..9 -> "16-QAM"
        in 10..15 -> "64-QAM or better"
        else -> ""
    }

    private fun distance(tower: Tower) = group(
        "Distance",
        "To the mast" to tower.distanceMeters?.let { if (it == 0) "Under 80 m" else if (it < 1000) "About $it m" else String.format(Locale.US, "About %.1f km", it / 1000.0) },
        "Timing advance" to (tower.delayMicros?.let { "$it µs one way" } ?: tower.timingAdvance),
    )

    /** One line for a list or a log: "5G n78 · gNodeB 1234 · PCI 56". */
    fun brief(tower: Tower): String = listOfNotNull(
        "${tower.radio.generation} ${tower.bandName}".trim(), tower.nodeId?.let { "${tower.nodeName} $it" + (tower.sector?.let { sector -> "/$sector" }.orEmpty()) } ?: tower.cellId?.let { "Cell $it" },
        tower.physicalId?.let { (if (tower.radio == Radio.LTE || tower.radio == Radio.NR) "PCI" else if (tower.radio == Radio.GSM) "BSIC" else "PSC") + " $it" },
    ).joinToString(" · ")

    /** What a service state says between the lines. Android keeps some of it from apps, but not from this text. */
    fun hidden(state: String): List<Pair<String, String>> {
        fun value(vararg names: String): String? = names.firstNotNullOfOrNull { name -> Regex("""\b$name\s*=\s*([A-Za-z0-9_-]+)""").find(state)?.groupValues?.get(1) }?.takeUnless { it.equals("null", true) || it == "NONE" || it == "UNKNOWN" }
        fun yes(text: String?): String? = when (text?.lowercase()) {
            "true", "1", "yes" -> "Yes"
            "false", "0", "no" -> "No"
            else -> null
        }
        val connected = value("nrState", "mNrState")
        val range = when (value("mNrFrequencyRange", "nrFrequencyRange")) {
            "1", "LOW" -> "Below 1 GHz"
            "2", "MID" -> "1–3 GHz"
            "3", "HIGH" -> "3–6 GHz"
            "4", "MMWAVE" -> "Above 6 GHz (millimetre waves)"
            else -> null
        }
        // On a 5G core there is no 4G cell that could offer 5G beside itself.
        val standsAlone = "(NR_SA)" in state
        return listOf(
            "5G connection" to when (connected) {
                "CONNECTED" -> "Connected"
                "NOT_RESTRICTED" -> "Available, not in use"
                "RESTRICTED" -> "Not allowed here"
                else -> connected
            },
            "5G frequencies" to range,
            "5G offered by this cell" to yes(value("isNrAvailable")).takeUnless { standsAlone },
            "5G beside 4G (EN-DC)" to yes(value("isEnDcAvailable")).takeUnless { standsAlone },
            "5G beside 4G restricted" to yes(value("isDcNrRestricted")).takeUnless { standsAlone },
            "Carrier aggregation" to yes(value("isUsingCarrierAggregation", "mIsUsingCarrierAggregation")),
            "Emergency calls only" to yes(value("mIsEmergencyOnly", "isEmergencyOnly")),
        ).mapNotNull { (label, text) -> text?.let { label to it } }
    }
}
