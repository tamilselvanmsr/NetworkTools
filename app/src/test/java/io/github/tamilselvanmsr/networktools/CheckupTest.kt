package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.checkup.Delay
import io.github.tamilselvanmsr.networktools.core.checkup.Doctor
import io.github.tamilselvanmsr.networktools.core.checkup.Health
import io.github.tamilselvanmsr.networktools.core.checkup.Medium
import io.github.tamilselvanmsr.networktools.core.checkup.Readings
import io.github.tamilselvanmsr.networktools.core.checkup.Report
import io.github.tamilselvanmsr.networktools.core.checkup.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whether the check-up blames the right link of the chain. */
class CheckupTest {
    private val well = Readings(
        1000, "Home", Medium.WIFI, rssi = -52, frequency = 5180, linkMbps = 866, rivals = 1, router = Delay(25, 25, 4.0, 2.0), internet = Delay(25, 24, 16.0, 3.0), ownDns = 14.0, publicDns = 12.0, sitesUp = 4, sites = 4,
        busyRouter = Delay(20, 20, 8.0, 4.0), busyInternet = Delay(20, 20, 38.0, 9.0), downBps = 180e6, upBps = 40e6,
    )

    private fun look(readings: Readings, earlier: List<Readings> = emptyList()) = Doctor.examine(readings, earlier)
    private fun blame(readings: Readings, earlier: List<Readings> = emptyList()) = look(readings, earlier).main?.let { it.stage to it.health }

    @Test
    fun aHealthyConnectionIsLeftInPeace() {
        val report = look(well)
        assertNull(report.main)
        assertTrue("${report.findings}", report.findings.isEmpty())
        assertEquals("Your connection is healthy", report.headline)
        assertEquals("180 Mbps down, 40 Mbps up, 16 ms to the internet.", report.summary)
        assertEquals(Stage.entries.associateWith { Health.GOOD }, Stage.entries.associateWith(report::healthOf))
        assertNull("One lost packet is normal", blame(well.copy(router = Delay(25, 24, 5.0, 2.0))))
    }

    @Test
    fun theFirstBrokenLinkIsNamed() {
        assertEquals(Stage.PHONE to Health.BAD, blame(Readings()))
        assertEquals(Stage.ROUTER to Health.BAD, blame(well.copy(wantsLogin = true, internet = Delay(25, 0), sitesUp = 0)))
        val cut = well.copy(internet = Delay(25, 0), sitesUp = 0, sitesDown = listOf("Google"), downBps = null, upBps = null, busyRouter = null, busyInternet = null, ownDns = null, ownDnsFails = true, publicDns = null)
        assertEquals("There is no internet behind your router", look(cut).headline)
        assertEquals(Stage.PROVIDER to Health.BAD, blame(cut))
        assertEquals("Nothing else is worth a word then", 1, look(cut).findings.size)
        assertEquals(Stage.ROUTER to Health.BAD, blame(cut.copy(router = Delay(25, 0))))
        assertEquals("Mobile data does not get through", look(cut.copy(medium = Medium.MOBILE, router = null, rssi = null)).headline)
        assertEquals("Nothing gets through the VPN", look(cut.copy(medium = Medium.VPN, router = null, rssi = null)).headline)
    }

    @Test
    fun weakWifiIsNotTheProvidersFault() {
        val weak = look(well.copy(rssi = -82, router = Delay(25, 20, 30.0, 40.0), internet = Delay(25, 17, 60.0, 50.0), downBps = 4e6, linkMbps = 13))
        assertEquals(Stage.WIFI, weak.main?.stage)
        assertEquals("Your Wi-Fi signal is weak here", weak.headline)
        assertFalse("${weak.findings.map { it.title }}", weak.findings.any { it.stage == Stage.PROVIDER })
        assertEquals(Stage.WIFI to Health.FAIR, blame(well.copy(rssi = -72)))
        assertEquals(Stage.WIFI to Health.FAIR, blame(well.copy(frequency = 2437, hasFasterBand = true)))
        assertNull("5 GHz is the fast one", blame(well.copy(hasFasterBand = true)))
        assertEquals("Your Wi-Fi channel is crowded", look(well.copy(rivals = 6)).headline)
        assertEquals("Your Wi-Fi loses data", look(well.copy(router = Delay(25, 21, 5.0, 2.0))).headline)
        assertEquals("The Wi-Fi is what limits your speed", look(well.copy(linkMbps = 72, downBps = 34e6)).headline)
        assertNull("Fast enough all the same", blame(well.copy(linkMbps = 173, downBps = 80e6)))
    }

    @Test
    fun troubleBehindTheRouterIsTheProviders() {
        assertEquals("Data gets lost behind your router", look(well.copy(internet = Delay(25, 19, 18.0, 5.0))).headline)
        assertEquals(Stage.PROVIDER to Health.BAD, blame(well.copy(internet = Delay(25, 25, 190.0, 5.0))))
        assertEquals(Stage.PROVIDER to Health.FAIR, blame(well.copy(internet = Delay(25, 25, 95.0, 5.0))))
        assertNull("Mobile networks may take longer", blame(well.copy(medium = Medium.MOBILE, rssi = null, router = null, linkMbps = null, internet = Delay(25, 25, 85.0, 5.0), busyInternet = Delay(20, 20, 120.0, 5.0))))
        assertEquals("Your line is slow", look(well.copy(downBps = 3e6)).headline)
    }

    @Test
    fun namesAndSites() {
        assertEquals("Looking up names fails", look(well.copy(ownDns = null, ownDnsFails = true)).headline)
        assertEquals(Stage.ROUTER to Health.FAIR, blame(well.copy(ownDns = 240.0)))
        assertNull("A public one is no better", blame(well.copy(ownDns = 240.0, publicDns = 200.0)))
        assertEquals("Websites do not open", look(well.copy(sitesUp = 0)).headline)
        val one = look(well.copy(sitesUp = 3, sitesDown = listOf("Google")))
        assertEquals(Stage.INTERNET to Health.FAIR, one.main?.let { it.stage to it.health })
        assertTrue(one.summary.startsWith("Google cannot be reached"))
        assertNull("Networks may drop pings", blame(well.copy(internet = Delay(25, 0), busyInternet = null)))
        assertEquals(Health.UNKNOWN, look(well.copy(internet = Delay(25, 0), busyInternet = null)).healthOf(Stage.PROVIDER))
    }

    @Test
    fun aBusyLineShowsWhoChokes() {
        val router = look(well.copy(busyInternet = Delay(20, 20, 420.0, 90.0)))
        assertEquals("Your router chokes when the line is busy", router.headline)
        assertEquals(Health.BAD, router.health)
        assertEquals("Your Wi-Fi chokes when it is busy", look(well.copy(busyRouter = Delay(20, 20, 160.0, 60.0), busyInternet = Delay(20, 20, 190.0, 60.0))).headline)
        assertEquals("The mobile network chokes when it is busy", look(well.copy(medium = Medium.MOBILE, rssi = null, router = null, busyRouter = null, busyInternet = Delay(20, 20, 190.0, 60.0))).headline)
    }

    @Test
    fun aSlowDayIsToldFromASlowLine() {
        val earlier = List(4) { well.copy(at = 10L + it, downBps = (170 + it) * 1e6) }
        assertEquals("Slower than usual here", look(well.copy(downBps = 40e6), earlier).headline)
        assertNull("Not enough to compare with", blame(well.copy(downBps = 40e6), earlier.take(2)))
        assertNull("Another network", blame(well.copy(downBps = 40e6, network = "Office"), earlier))
    }

    @Test
    fun checkupsAreKeptAndShared() {
        val bare = Readings(5, "Mobile", Medium.MOBILE)
        assertEquals(listOf(well, bare), Readings.parse(Readings.write(listOf(well, bare))))
        assertEquals(emptyList<Readings>(), Readings.parse("not json"))
        assertEquals(Delay(4, 3, 12.0, 2.0), Delay.of(listOf(10.0, null, 12.0, 14.0)))
        assertEquals(Delay(2, 0), Delay.of(listOf(null, null)))
        val text = look(well.copy(rssi = -82)).write("today")
        for (part in listOf("Internet check-up, today", "Wi-Fi: Home", "Your Wi-Fi signal is weak here", "Download: 180 Mbps", "Websites: 4 of 4 answer")) assertTrue("$part in\n$text", part in text)
        assertEquals("4.2 Mbps", Report.speed(4.2e6))
    }
}
