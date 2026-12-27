package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.cell.CellBands
import io.github.tamilselvanmsr.networktools.core.cell.CellRole
import io.github.tamilselvanmsr.networktools.core.cell.Grade
import io.github.tamilselvanmsr.networktools.core.cell.MobileCountries
import io.github.tamilselvanmsr.networktools.core.cell.Radio
import io.github.tamilselvanmsr.networktools.core.cell.Terms
import io.github.tamilselvanmsr.networktools.core.cell.Tower
import io.github.tamilselvanmsr.networktools.core.cell.TowerFacts
import io.github.tamilselvanmsr.networktools.core.cell.TowerLocator
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconContent
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconDetails
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconElement
import io.github.tamilselvanmsr.networktools.core.wifi.BeaconParser
import io.github.tamilselvanmsr.networktools.core.wifi.ChannelAdvisor
import io.github.tamilselvanmsr.networktools.core.wifi.WifiBand
import io.github.tamilselvanmsr.networktools.core.wifi.WifiChannel
import io.github.tamilselvanmsr.networktools.core.wifi.WifiGroup
import io.github.tamilselvanmsr.networktools.core.wifi.WifiNetwork
import io.github.tamilselvanmsr.networktools.core.wifi.WifiSecurity
import io.github.tamilselvanmsr.networktools.core.wifi.WifiSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    private fun part(id: Int, bytes: ByteArray, extension: Int = 0) = BeaconContent.read(listOf(BeaconElement(id, extension, bytes))).single()
    private fun facts(id: Int, bytes: String, extension: Int = 0) = part(id, hex(bytes), extension).facts

    @Test
    fun `puts the content of a beacon into words`() {
        assertEquals(listOf("Name" to "Café"), part(0, "Café".toByteArray()).facts)
        assertEquals(listOf("Name" to "Hidden, 4 characters long"), facts(0, "00000000"))
        // 1, 2, 5.5 and 11 Mbps for everyone, then 9 and 54, and a number that is no speed.
        assertEquals(listOf("Rates" to "1, 2, 5.5, 11, 9, 54 Mbps", "Everyone needs" to "1, 2, 5.5, 11 Mbps", "Only for" to "WPA3 with hash-to-element"), facts(1, "82848b96 126c fb"))
        assertEquals("At every 3rd beacon", facts(5, "00030000").single().second)
        assertEquals(listOf("Connected devices" to "7", "Channel in use" to "50%", "Free airtime for calls" to "100%"), facts(11, "0700 80 127a"))
        assertEquals("20 dBm", facts(35, "1400").single().second)
        assertEquals(listOf("Encryption" to "AES-CCMP", "Sign-in" to "Pre-shared key, SAE (WPA3)", "Protected management" to "Optional", "For everybody at once" to "TKIP"), facts(48, "0100 000fac02 0100 000fac04 0200 000fac02 000fac08 8000"))
        assertEquals(listOf("Domain" to "2211", "Changes over" to "The cable"), facts(54, "112201"))
        assertEquals(listOf("Channel" to "36", "Second channel" to "Above"), facts(61, "24 05 0000 0000") )
        assertEquals("160 MHz", facts(192, "01 2a 32 0000").first().second)
        assertEquals("80 MHz", facts(192, "01 2a 00 0000").first().second)
        assertEquals(listOf("At 20 MHz" to "17.5 dBm", "At 40 MHz" to "20 dBm"), facts(195, "01 23 28"))
        assertEquals("BSS colour", "11", facts(255, "000000 0b fcff", 36).single().second)
        assertEquals("Off", facts(255, "000000 8b fcff", 36).single().second)
        assertEquals("AA:BB:CC:00:11:22", facts(255, "0000 09 aabbcc001122 0100", 107).single().second)
        assertTrue("What the standard does not name is still shown", part(199, hex("01")).run { title == "Element 199" && facts.isEmpty() && element.bytes.size == 1 })
    }

    @Test
    fun `reads countries and the power they allow`() {
        assertEquals(listOf("Country" to "IN", "Meant for" to "Indoors", "Channels 36–48" to "Up to 23 dBm", "Channel 165" to "Up to 30 dBm"), facts(7, "494e 49 24 04 17 a5 01 1e"))
        assertEquals("Channels 1–13", facts(7, "4445 20 01 0d 14 00").last().first)
    }

    @Test
    fun `finds the neighbours an access point names`() {
        // One 6 GHz neighbour with its address, then two on 5 GHz of which only the time is told.
        val found = facts(201, "00 0d 83 25 ff aabbccddeeff 01020304 40 00" + "10 01 73 24 ff ff")
        assertEquals(listOf("Channel 37 (6 GHz)" to "AA:BB:CC:DD:EE:FF", "Channel 36 (5 GHz)" to "Without an address", "Channel 36 (5 GHz)" to "Without an address"), found)
    }

    @Test
    fun `reads what makers add to a beacon`() {
        val wps = part(221, hex("0050f204") + field(0x1011, "Archer") + field(0x1021, "TP-Link") + field(0x1023, "AX55") + hex("1044 0001 02") + hex("1057 0001 01"))
        assertEquals("Setup by button (WPS)", wps.title)
        assertEquals(listOf("Name" to "Archer", "Maker" to "TP-Link", "Model" to "AX55", "State" to "Set up", "Setup" to "Locked after wrong PINs"), wps.facts)
        assertEquals("Archer · TP-Link · Model: AX55", wps.summary)
        assertEquals(listOf("Encryption" to "TKIP"), facts(221, "0050f201 0100 0050f202 0100 0050f202 0100 0050f202"))
        assertEquals(listOf("Name" to "Cafe", "Address" to "02:11:22:33:44:55"), facts(221, "506f9a1c 021122334455 04 43616665"))
        val named = BeaconContent.read(listOf(BeaconElement(221, 0, hex("112233 05 0001") + "Lobby-AP1".toByteArray()))) { if (it.startsWith("11:22:33")) "Example" else null }.single()
        assertEquals(listOf("Maker" to "Example", "Number" to "5", "Text" to "Lobby-AP1"), named.facts)
    }

    @Test
    fun `survives broken beacons`() {
        for (id in 0..255) for (size in 0..24) for (extension in if (id == 255) 0..110 else 0..0) for (filling in listOf(0, 0x5A, 0xFF)) {
            val part = part(id, ByteArray(size) { filling.toByte() }, extension)
            assertTrue(part.title.isNotEmpty() && part.summary.length < 2000)
        }
        assertEquals("What came before the break counts", listOf("Connected devices" to "7"), facts(11, "0700"))
    }

    @Test
    fun `groups access points by name`() {
        fun network(ssid: String, bssid: String, rssi: Int, frequency: Int = 2412, capabilities: String = "[RSN-PSK-CCMP]", stations: Int? = null, connected: Boolean = false) =
            WifiNetwork(ssid, bssid, rssi, frequency, 20, frequency, capabilities, "", null, BeaconDetails(stations = stations), connected)
        val groups = WifiGroup.of(
            listOf(
                network("Cafe", "A0:00:00:00:00:01", -40), network("Home", "B0:00:00:00:00:01", -60, stations = 3), network("", "C0:00:00:00:00:01", -70), network("Home", "B0:00:00:00:00:02", -72, 5180, stations = 4, connected = true),
                network("Cafe", "D0:00:00:00:00:01", -50, capabilities = "[ESS]"),
            ),
        )
        assertEquals("The network in use comes first", listOf("Home", "Cafe", ""), groups.map { it.ssid })
        assertEquals("B0:00:00:00:00:02", groups[0].main.bssid)
        assertEquals(7, groups[0].stations)
        assertEquals(listOf(WifiBand.GHZ_2, WifiBand.GHZ_5), groups[0].bands)
        assertEquals(listOf(false, true, false), groups.map { it.hasOpenTwin })
        assertTrue(WifiGroup.isSameRouter("50:C7:BF:11:22:33", "52:C7:BF:11:22:34"))
        assertTrue(listOf("50:C7:BF:11:22:33", "50:C7:BF:11:22:63", "50:C7:BF:12:22:33", "").none { WifiGroup.isSameRouter("50:C7:BF:11:22:33", it) })
    }

    @Test
    fun `works out the highest speed`() {
        assertEquals(1201, WifiSpeed.fastest("Wi-Fi 6", 80, 2))
        assertEquals(866, WifiSpeed.fastest("Wi-Fi 5", 80, 2))
        assertEquals(null, WifiSpeed.fastest("802.11a/b/g", 20, 1))
        assertEquals(null, WifiSpeed.fastest("Wi-Fi 6", 80, 0))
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
        assertEquals("What matters to people comes first", listOf("Signal", "Frequency", "Identity"), neighbour.map { it.title })
        assertEquals("-88 dBm · Good", facts["Strength"])
        assertEquals("64%", facts["Signal in percent"])
        assertEquals("1.6 pW", facts["Received power"])
        assertEquals("-102 dBm", facts["Noise and interference"])
        assertEquals("Speed, over shorter distances", facts["Good at"])
        // Whatever is shown can be asked about.
        val unexplained = (TowerFacts.of(tower) + neighbour + TowerFacts.of(Tower(Radio.GSM, true, cellId = 77, areaCode = 5, physicalId = 9, arfcn = 1, dbm = -70)) + TowerFacts.of(Tower(Radio.WCDMA, true, cellId = 77, areaCode = 5, physicalId = 9, arfcn = 3012, dbm = -70, ecNo = -8))).flatMap { it.facts }.map { it.first }.filter { Terms.of(it) == null }
        assertEquals(emptyList<String>(), unexplained.distinct())
    }

    @Test
    fun `says whether a reading is good`() {
        assertEquals(listOf(Grade.POOR, Grade.FAIR, Grade.GOOD, Grade.BEST), listOf(-115, -105, -95, -80).map { Terms.strengthOf(Radio.LTE).gradeOf(it.toDouble()) })
        assertEquals("Older networks are measured over a wider channel, so their numbers are higher", Grade.FAIR, Terms.strengthOf(Radio.GSM).gradeOf(-95.0))
        assertEquals(0.0 to 1.0, Terms.strengthOf(Radio.NR).run { part(-200.0) to part(0.0) })
        assertEquals("-85 dBm and more", Terms.strengthOf(Radio.LTE).steps.first().second)
        assertEquals("below -110 dBm", Terms.strengthOf(Radio.LTE).steps.last().second)
        assertEquals(listOf(0, 100), listOf(-140, -44).map { Terms.percent(Tower(Radio.LTE, true, dbm = it)) })
        assertEquals("1.0 pW", Terms.watts(-90))
        assertEquals("10.0 nW", Terms.watts(-50))
        assertEquals("An empty 4G cell and a full one", listOf(0, 100), listOf(Terms.load(-3), Terms.load(-11)))
        assertEquals(-95.0, Terms.numberIn("−95 dBm · Good")!!, 0.0)
        assertNull(Terms.numberIn("B3"))
        // 20 MHz of 4G with a very clear signal, and with a poor one.
        val clear = Tower(Radio.LTE, true, arfcn = 1300, bandwidthKhz = 20_000, dbm = -70, sinr = 25)
        assertEquals(195.5, Terms.fastest(clear)!!, 0.1)
        assertTrue(Terms.likely(clear)!! in 100.0..195.5)
        assertTrue(Terms.likely(clear.copy(sinr = -2))!! < 15)
        assertNull("Nothing is made up without a bandwidth", Terms.likely(clear.copy(bandwidthKhz = null)))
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
