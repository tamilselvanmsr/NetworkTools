package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.cell.CellBands
import io.github.tamilselvanmsr.networktools.core.cell.CellRole
import io.github.tamilselvanmsr.networktools.core.cell.MobileCountries
import io.github.tamilselvanmsr.networktools.core.cell.Radio
import io.github.tamilselvanmsr.networktools.core.cell.Tower
import io.github.tamilselvanmsr.networktools.core.cell.TowerFacts
import io.github.tamilselvanmsr.networktools.core.cell.TowerLocator
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconDetails
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconElement
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconParser
import io.github.tamilselvanmsr.networktools.core.wifi.ChannelAdvisor
import io.github.tamilselvanmsr.networktools.core.wifi.WifiBand
import io.github.tamilselvanmsr.networktools.core.wifi.WifiChannel
import io.github.tamilselvanmsr.networktools.core.wifi.WifiNetwork
import io.github.tamilselvanmsr.networktools.core.wifi.WifiSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioTest {
    private fun hex(text: String) = text.filter { !it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun field(id: Int, text: String) = byteArrayOf((id ushr 8).toByte(), id.toByte(), 0, text.length.toByte()) + text.toByteArray()

    @Test
    fun mapsWifiChannels() {
        for ((frequency, channel) in mapOf(2412 to 1, 2437 to 6, 2484 to 14, 5180 to 36, 5825 to 165, 5955 to 1, 6115 to 33, 7115 to 233)) assertEquals(channel, WifiChannel.of(frequency))
        assertEquals(WifiBand.GHZ_6, WifiBand.of(6115))
    }

    @Test
    fun readsBeacons() {
        val details = BeaconParser.parse(
            listOf(
                BeaconElement(11, 0, hex("0700 80 0000")),
                BeaconElement(7, 0, "IN ".toByteArray()),
                // WPA2/WPA3 with CCMP, PSK + SAE, management frame protection optional.
                BeaconElement(48, 0, hex("0100 000fac04 0100 000fac04 0200 000fac02 000fac08 8000")),
                BeaconElement(221, 0, hex("0050f204") + field(0x1011, "Archer") + field(0x1021, "TP-Link") + field(0x1023, "AX55")),
                BeaconElement(45, 0, hex("ef09 17 ffff0000") + ByteArray(19)),
                BeaconElement(54, 0, hex("112200")),
                // Malformed elements must not spoil the rest.
                BeaconElement(48, 0, hex("0100")),
                BeaconElement(221, 0, hex("00")),
            ),
        )
        assertEquals(7, details.stations)
        assertEquals(50, details.channelUse)
        assertEquals("IN", details.country)
        assertEquals(setOf("AES-CCMP"), details.ciphers)
        assertEquals(setOf("Pre-shared key", "SAE (WPA3)"), details.keyManagement)
        assertEquals("Optional", details.managementFrameProtection)
        assertEquals("TP-Link", details.wpsManufacturer)
        assertEquals("AX55", details.wpsModel)
        assertEquals(2, details.spatialStreams)
        assertEquals(1, details.roaming.size)
    }

    @Test
    fun readsSecurity() {
        assertEquals(WifiSecurity.WPA2, WifiSecurity.of("[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]"))
        assertEquals(WifiSecurity.WPA3, WifiSecurity.of("[RSN-SAE-CCMP][ESS]"))
        assertEquals(WifiSecurity.WPA2_WPA3, WifiSecurity.of("[RSN-PSK+SAE-CCMP][ESS]"))
        assertEquals(WifiSecurity.OPEN, WifiSecurity.of("[ESS]"))
        assertEquals(WifiSecurity.ENTERPRISE, WifiSecurity.of("[WPA2-EAP/SHA1-CCMP][ESS]"))
        assertEquals(WifiSecurity.ENHANCED_OPEN, WifiSecurity.of("[RSN-OWE-CCMP][ESS]"))
        assertEquals(WifiSecurity.WEP, WifiSecurity.of("[WEP][ESS]"))
    }

    @Test
    fun recommendsTheQuietChannel() {
        fun network(channel: Int, rssi: Int) = WifiNetwork("n", "b", rssi, 2407 + channel * 5, 20, 2407 + channel * 5, "", "", null, BeaconDetails())
        val ratings = ChannelAdvisor.rate(listOf(network(1, -40), network(2, -60), network(6, -80)), WifiBand.GHZ_2)
        assertEquals(listOf(11, 6, 1), ratings.map { it.channel })
        assertEquals(0, ratings.first().networks)
    }

    @Test
    fun decodesCellIdentities() {
        val lte = Tower(Radio.LTE, true, cellId = 0x1A2B3C5, arfcn = 1300, timingAdvance = 10, dbm = -95)
        assertEquals(0x1A2B3L, lte.nodeId)
        assertEquals(0xC5L, lte.sector)
        assertEquals("B3", lte.bandName)
        assertEquals(1815.0, lte.frequencyMhz!!, 0.001)
        assertEquals(781, lte.distanceMeters)
        assertEquals("Good", lte.signalLabel)
        assertEquals("n78", Tower(Radio.NR, true, arfcn = 632_628).bandName)
        assertEquals("n28", Tower(Radio.NR, true, arfcn = 156_100).bandName)
        assertEquals(null, Tower(Radio.NR, true, arfcn = 9000, bands = listOf(41)).frequencyMhz)
        assertEquals(2600.0, Tower(Radio.NR, true, arfcn = 520_000, bands = listOf(41)).frequencyMhz!!, 0.001)
    }

    @Test
    fun convertsChannelNumbers() {
        assertEquals(3489.42, CellBands.downlinkMhz(Radio.NR, 632_628)!!, 0.001)
        assertEquals(2350.0, CellBands.downlinkMhz(Radio.LTE, 39_150)!!, 0.001)
        assertEquals(40, CellBands.bandOf(Radio.LTE, 39_150))
        assertEquals(942.4, CellBands.downlinkMhz(Radio.WCDMA, 3012)!!, 0.001)
        assertEquals(935.2, CellBands.downlinkMhz(Radio.GSM, 1)!!, 0.001)
        assertEquals("India", MobileCountries.nameOf("404"))
        val location = TowerLocator.parse("""{"location":{"lat":13.05,"lng":80.21},"accuracy":1200.0}""")
        assertTrue(location.latitude == 13.05 && location.accuracyMeters == 1200.0)
    }

    @Test
    fun `knows where a band sends and receives`() {
        val lte = Tower(Radio.LTE, true, arfcn = 1300)
        assertEquals(1815.0, lte.frequencyMhz!!, 0.001)
        assertEquals(1720.0, lte.uplinkMhz!!, 0.001)
        assertEquals("B3 1800 MHz FDD", lte.band!!.run { "$code $name $duplex" })
        // 700 MHz in Asia and Europe, where the uplink lies below, and in America, where band 13 has it above.
        assertEquals(703.0, Tower(Radio.LTE, true, arfcn = 9210).uplinkMhz!!, 0.001)
        assertEquals(777.0, Tower(Radio.LTE, true, arfcn = 5180).uplinkMhz!!, 0.001)
        assertEquals("n78 3500 MHz TDD", Tower(Radio.NR, true, arfcn = 632_628).band!!.run { "$code $name $duplex" })
        assertEquals("n258 26 GHz TDD", Tower(Radio.NR, true, arfcn = 2_024_999, bands = listOf(258)).band!!.run { "$code $name $duplex" })
        assertEquals("B32 1500 MHz SDL", Tower(Radio.LTE, true, arfcn = 10_000).band!!.run { "$code $name $duplex" })
        assertEquals(890.2, Tower(Radio.GSM, true, arfcn = 1).uplinkMhz!!, 0.001)
        assertEquals(100, CellBands.lteBlocks(20_000))
    }

    @Test
    fun `tells everything about a 5G cell`() {
        val tower = Tower(
            Radio.NR, true, mcc = "001", mnc = "01", operator = "Test", areaCode = 4660, cellId = 0x123456789, physicalId = 500, arfcn = 632_628, bands = listOf(78), dbm = -88, rsrp = -88, rsrq = -11, sinr = 14,
            role = CellRole.SECONDARY, sharedWith = listOf("001-02"), delayMicros = 3,
        )
        val facts = TowerFacts.of(tower).flatMap { it.facts }.toMap()
        assertEquals("4886718345 (0x123456789)", facts["5G cell ID (NCI)"])
        assertEquals("001-01-4886718345", facts["Global cell ID (NCGI)"])
        assertEquals("1193046 (0x123456)", facts["gNodeB"])
        assertEquals("298261 / 19088743 / 305419896", facts["gNodeB if it has 22 / 28 / 32 bits"])
        assertEquals("2 / 2 / 20", facts["PCI modulo 3 / 6 / 30"])
        assertEquals("2 / 166", facts["Sync signals (PSS / SSS)"])
        assertEquals("3489.42 MHz", facts["Download frequency"])
        assertEquals("Both directions share one channel, so there is no second frequency", null, facts["Upload frequency"])
        assertEquals("FR1, below 7 GHz", facts["Frequency range"])
        assertEquals("8.6 cm", facts["Wavelength"])
        assertEquals("Additional cell", facts["Use"])
        assertEquals("About 899 m", facts["To the mast"])
        assertEquals("5G n78 · gNodeB 1193046/1929 · PCI 500", TowerFacts.brief(tower))
        val neighbour = TowerFacts.of(Tower(Radio.LTE, false, physicalId = 7, arfcn = 1300, dbm = -101))
        assertEquals(listOf("Identity", "Frequency", "Signal"), neighbour.map { it.title })
    }

    @Test
    fun `reads what Android writes about 5G`() {
        val state = "{mVoiceRegState=0(IN_SERVICE), mChannelNumber=1300, mIsEmergencyOnly=false, mNrFrequencyRange=3, mIsUsingCarrierAggregation=true, DataSpecificRegistrationInfo :{ maxDataCalls = 16 isDcNrRestricted = false isNrAvailable = true isEnDcAvailable = true mLteAttachResultType = 0 } nrState=NOT_RESTRICTED rRplmn=00101 isUsingCarrierAggregation=true}"
        val facts = TowerFacts.hidden(state).toMap()
        assertEquals("Available, not in use", facts["5G connection"])
        assertEquals("3–6 GHz", facts["5G frequencies"])
        assertEquals("Yes", facts["5G beside 4G (EN-DC)"])
        assertEquals("Yes", facts["Carrier aggregation"])
        assertEquals("No", facts["Emergency calls only"])
        assertTrue(TowerFacts.hidden("nrState=NONE").isEmpty())
        val alone = TowerFacts.hidden("{getRilDataRadioTechnology=20(NR_SA), isUsingCarrierAggregation=false, isNrAvailable = false isEnDcAvailable = false}").toMap()
        assertEquals("A 5G cell is not asked whether it offers 5G", setOf("Carrier aggregation"), alone.keys)
    }
}
