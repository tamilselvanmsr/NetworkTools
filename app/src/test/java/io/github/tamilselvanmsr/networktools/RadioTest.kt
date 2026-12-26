package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.cell.CellBands
import io.github.tamilselvanmsr.networktools.core.cell.MobileCountries
import io.github.tamilselvanmsr.networktools.core.cell.Radio
import io.github.tamilselvanmsr.networktools.core.cell.Tower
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
}
