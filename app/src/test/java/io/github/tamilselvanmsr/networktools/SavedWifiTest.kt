package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.wifi.ConfigStore
import io.github.tamilselvanmsr.networktools.core.wifi.SavedWifi
import io.github.tamilselvanmsr.networktools.core.wifi.WifiBand
import io.github.tamilselvanmsr.networktools.core.wifi.WifiBook
import io.github.tamilselvanmsr.networktools.core.wifi.WifiCode
import io.github.tamilselvanmsr.networktools.core.wifi.WifiLock
import io.github.tamilselvanmsr.networktools.core.wifi.WifiNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedWifiTest {
    private fun now(ssid: String = "Home", bssid: String = "aa:00", rssi: Int = -50, frequency: Int = 5180, down: Int = 400, security: String = "WPA2 Personal") =
        WifiNow(ssid, bssid, rssi, frequency, down, 300, 1200, "Wi-Fi 6", security, "192.168.1.4", 24, listOf("fe80::1"), "192.168.1.1", listOf("1.1.1.1"), "192.168.1.1", "lan", "02:00", true)

    @Test
    fun `reads and writes the codes that phones share`() {
        assertEquals(WifiCode("Home", "secret12", WifiLock.WPA), WifiCode.parse("WIFI:S:Home;T:WPA;P:secret12;;"))
        assertEquals("Android writes this", WifiCode("Home", "secret12", WifiLock.SAE), WifiCode.parse("WIFI:T:SAE;S:Home;P:secret12;H:false;;"))
        assertEquals(WifiCode("Guests", "", WifiLock.OPEN), WifiCode.parse("wifi:T:nopass;S:Guests;;"))
        assertEquals(WifiCode("Guests", "", WifiLock.OPEN), WifiCode.parse("WIFI:S:Guests;;"))
        assertEquals("Without an end", WifiCode("Home", "x", WifiLock.WEP, isHidden = true), WifiCode.parse("WIFI:T:WEP;H:true;S:Home;P:x"))
        assertEquals("Digits in quotes are a name", "1234", WifiCode.parse("""WIFI:S:"1234";T:WPA;P:abcdefgh;;""")?.ssid)
        for (text in listOf("https://example.com", "", "WIFI:", "WIFI:T:WPA;P:abc;;")) assertNull(text, WifiCode.parse(text))
        // Signs that mean something in the code itself.
        val odd = WifiCode("""Caf\é; "5:G", ,""", """p;a:s,s\w"d""", WifiLock.WPA, isHidden = true)
        assertEquals(odd, WifiCode.parse(odd.write()))
        assertEquals("WIFI:T:WPA;S:Home;P:secret12;;", WifiCode("Home", "secret12", WifiLock.WPA).write())
    }

    @Test
    fun `understands how a network is locked`() {
        val expected = mapOf(
            "WPA2 Personal" to WifiLock.WPA, "WPA3 Personal" to WifiLock.SAE, "WPA2/WPA3 Personal" to WifiLock.WPA, "WPA_PSK" to WifiLock.WPA, "SAE" to WifiLock.SAE, "Open" to WifiLock.OPEN, "NONE" to WifiLock.OPEN, "Enhanced Open" to WifiLock.OWE, "OWE" to WifiLock.OWE,
            "WPA2 Enterprise" to WifiLock.ENTERPRISE, "WPA_EAP" to WifiLock.ENTERPRISE, "WEP" to WifiLock.WEP, "" to WifiLock.UNKNOWN, "?" to WifiLock.UNKNOWN,
        )
        assertEquals(expected, expected.mapValues { WifiLock.of(it.key) })
    }

    @Test
    fun `counts connections and the time on them`() {
        val minute = 60_000L
        var book = WifiBook().record(now(), 100 * minute).record(now(rssi = -60), 102 * minute).record(now(bssid = "aa:01", frequency = 2437, down = 90), 104 * minute)
        val home = book.find("Home")!!
        assertEquals(listOf(1L, 4 * minute, 100 * minute, 104 * minute), listOf(home.times.toLong(), home.used, home.began, home.last))
        assertEquals("The one used now comes first", listOf("aa:01", "aa:00"), home.points.map { it.bssid })
        assertEquals(listOf(WifiBand.GHZ_2, WifiBand.GHZ_5), home.bands)
        assertEquals("The best that there was", 400, home.downMbps)
        assertEquals(WifiLock.WPA, home.lock)
        // Away for an hour.
        book = book.record(now(), 170 * minute)
        assertEquals(2 to 170 * minute, book.find("Home")!!.let { it.times to it.began })
        assertEquals("Nobody knows about the hour between", 4 * minute, book.find("Home")!!.used)
        assertEquals(100 * minute, book.find("Home")!!.first)
        assertEquals("No name, no entry", 1, book.record(now(ssid = ""), 180 * minute).all.size)
        book = book.record(now("Office"), 200 * minute)
        assertEquals(listOf("Office", "Home"), book.all.map { it.ssid })
        assertEquals(book.all, WifiBook.parse(book.toJson()).all)
        assertEquals(0, WifiBook.parse("?").all.size)
    }

    @Test
    fun `adds what somebody knows to what the app has seen`() {
        var book = WifiBook().record(now(), 1000).add(WifiCode("Home", "secret12", WifiLock.SAE), "encrypted", SavedWifi.Origin.CODE, 2000)
        val home = book.find("Home")!!
        assertEquals(SavedWifi.Origin.USED to "encrypted", home.origin to home.secret)
        assertEquals(WifiLock.SAE, home.lock)
        assertNotNull(home.latest)
        book = book.add(WifiCode("Home", "", WifiLock.UNKNOWN), "", SavedWifi.Origin.ANDROID, 3000).add(WifiCode("Café", "", WifiLock.OPEN), "", SavedWifi.Origin.ANDROID, 3000)
        assertEquals("A password is not lost to a list without it", "encrypted" to WifiLock.SAE, book.find("Home")!!.let { it.secret to it.lock })
        assertEquals(SavedWifi.Origin.ANDROID to 0L, book.find("Café")!!.let { it.origin to it.last })
        assertEquals(listOf("Café"), book.without("Home").all.map { it.ssid })
    }

    @Test
    fun `reads the list that Android keeps`() {
        val xml = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <WifiConfigStoreData><NetworkList>
            <Network><WifiConfiguration>
            <string name="ConfigKey">&quot;Tom &amp; Ann&quot;WPA_PSK</string>
            <string name="SSID">&quot;Tom &amp; Ann&quot;</string>
            <string name="PreSharedKey">&quot;a&lt;b&quot;c12&quot;</string>
            <null name="WEPKeys" />
            <boolean name="HiddenSSID" value="true" />
            </WifiConfiguration></Network>
            <Network><WifiConfiguration>
            <string name="ConfigKey">&quot;Guests&quot;NONE</string>
            <string name="SSID">&quot;Guests&quot;</string>
            <null name="PreSharedKey" />
            <boolean name="HiddenSSID" value="false" />
            </WifiConfiguration></Network>
            <Network><WifiConfiguration>
            <string name="ConfigKey">436166c3a9SAE</string>
            <string name="SSID">436166c3a9</string>
            <string name="PreSharedKey">&quot;12345678&quot;</string>
            </WifiConfiguration></Network>
            <Network><WifiConfiguration>
            <string name="ConfigKey">&quot;Old&quot;WEP</string>
            <string name="SSID">&quot;Old&quot;</string>
            <string-array name="WEPKeys" num="4"><item value="&quot;abcde&quot;" /><item value="" /></string-array>
            </WifiConfiguration></Network>
            </NetworkList></WifiConfigStoreData>
        """.trimIndent()
        assertEquals(listOf(WifiCode("Tom & Ann", "a<b\"c12", WifiLock.WPA, isHidden = true), WifiCode("Guests", "", WifiLock.OPEN), WifiCode("Café", "12345678", WifiLock.SAE), WifiCode("Old", "abcde", WifiLock.WEP)), ConfigStore.parse(xml))
        val older = "ctrl_interface=/data\n\nnetwork={\n\tssid=\"Home\"\n\tpsk=\"secret12\"\n\tkey_mgmt=WPA-PSK\n\tscan_ssid=1\n}\n\nnetwork={\n\tssid=436166c3a9\n\tkey_mgmt=NONE\n}\n"
        assertEquals(listOf(WifiCode("Home", "secret12", WifiLock.WPA, isHidden = true), WifiCode("Café", "", WifiLock.OPEN)), ConfigStore.parse(older))
        assertTrue(ConfigStore.parse("").isEmpty())
    }
}
