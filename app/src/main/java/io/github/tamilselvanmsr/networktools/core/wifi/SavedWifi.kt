package io.github.tamilselvanmsr.networktools.core.wifi

import org.json.JSONArray
import org.json.JSONObject

/** How a network lets people in. The names after WIFI: are what a QR code calls it. */
enum class WifiLock(val label: String, val code: String, val needsPassword: Boolean) {
    OPEN("Open", "nopass", false),
    OWE("Enhanced Open", "OWE", false),
    WEP("WEP", "WEP", true),
    WPA("WPA2 Personal", "WPA", true),
    SAE("WPA3 Personal", "SAE", true),
    ENTERPRISE("Enterprise", "WPA2-EAP", true),
    UNKNOWN("Unknown", "", true),
    ;

    companion object {
        /** From a name such as "WPA2 Personal", from what a network says about itself, or from what Android calls a key. */
        fun of(text: String): WifiLock = text.uppercase().let { name ->
            when {
                name.isEmpty() -> UNKNOWN
                "EAP" in name || "ENTERPRISE" in name -> ENTERPRISE
                "OWE" in name || "ENHANCED OPEN" in name -> OWE
                // A network that takes both is best remembered under the older one, which more devices know.
                "PSK" in name || "WPA2" in name || name == "WPA" || "WPA/" in name || "WPA PERSONAL" in name -> WPA
                "SAE" in name || "WPA3" in name -> SAE
                "WEP" in name -> WEP
                "OPEN" in name || name == "NOPASS" || name == "NONE" -> OPEN
                else -> UNKNOWN
            }
        }
    }
}

/** What a Wi-Fi QR code holds. */
data class WifiCode(val ssid: String, val password: String, val lock: WifiLock, val isHidden: Boolean = false) {
    fun write(): String = buildString {
        append("WIFI:T:").append(lock.code.ifEmpty { "WPA" }).append(";S:").append(escaped(ssid)).append(';')
        if (password.isNotEmpty()) append("P:").append(escaped(password)).append(';')
        if (isHidden) append("H:true;")
        append(';')
    }

    companion object {
        private fun escaped(text: String) = text.replace(Regex("""([\\;,:"])"""), """\\$1""")

        /** @return null if [text] is about something else */
        fun parse(text: String): WifiCode? {
            val clean = text.trim()
            if (!clean.startsWith("WIFI:", ignoreCase = true)) return null
            val fields = HashMap<String, String>()
            var name = StringBuilder()
            var value: StringBuilder? = null
            var at = 5
            while (at < clean.length) {
                val char = clean[at++]
                when {
                    char == '\\' && at < clean.length -> (value ?: name).append(clean[at++])
                    char == ':' && value == null -> value = StringBuilder()
                    char == ';' -> {
                        if (value != null) fields.putIfAbsent(name.toString().uppercase(), value.toString())
                        name = StringBuilder()
                        value = null
                    }
                    else -> (value ?: name).append(char)
                }
            }
            if (value != null) fields.putIfAbsent(name.toString().uppercase(), value.toString())
            // Quotes only say that a name made of digits is not to be taken for hexadecimal numbers.
            fun field(key: String) = fields[key].orEmpty().let { if (it.length >= 2 && it.startsWith('"') && it.endsWith('"')) it.substring(1, it.length - 1) else it }
            val ssid = field("S").ifEmpty { return null }
            val password = field("P")
            val kind = fields["T"].orEmpty()
            return WifiCode(ssid, password, if (kind.isEmpty()) (if (password.isEmpty()) WifiLock.OPEN else WifiLock.WPA) else WifiLock.of(kind), fields["H"].equals("true", ignoreCase = true))
        }
    }
}

/** One of the radios that make up a network. */
data class SavedPoint(val bssid: String, val frequency: Int, val rssi: Int, val last: Long)

/** What a connection looks like right now, as far as it is worth remembering. */
data class WifiNow(
    val ssid: String, val bssid: String, val rssi: Int, val frequency: Int, val downMbps: Int, val upMbps: Int, val mostMbps: Int, val generation: String, val security: String,
    val ipv4: String, val prefix: Int, val ipv6: List<String>, val gateway: String, val dns: List<String>, val dhcp: String, val domains: String, val mac: String, val hasInternet: Boolean,
)

/**
 * A Wi-Fi network that somebody has used or written down. The times are in milliseconds since 1970, and 0 if it has not been used since the
 * app is there.
 *
 * @param secret the password, encrypted. "" if the app does not know it
 * @param began when the latest connection began
 * @param last when the phone was last seen on it
 * @param used how long the phone was on it altogether while the app was running
 * @param origin where the app knows it from
 */
data class SavedWifi(
    val ssid: String, val lock: WifiLock = WifiLock.UNKNOWN, val secret: String = "", val isHidden: Boolean = false, val origin: Origin = Origin.USED, val first: Long = 0, val began: Long = 0, val last: Long = 0, val times: Int = 0, val used: Long = 0,
    val points: List<SavedPoint> = emptyList(), val generation: String = "", val downMbps: Int = 0, val upMbps: Int = 0, val mostMbps: Int = 0, val latest: WifiNow? = null, /** When somebody last changed it by hand. */ val written: Long = 0,
) {
    enum class Origin(val label: String) { USED("Used on this phone"), WRITTEN("Entered by you"), CODE("Read from a QR code"), ANDROID("Android's own list") }

    val bands: List<WifiBand> get() = points.mapNotNull { WifiBand.of(it.frequency) }.distinct().sorted()

    fun toJson(): JSONObject = JSONObject().put("ssid", ssid).put("lock", lock.name).put("secret", secret).put("hidden", isHidden).put("origin", origin.name).put("first", first).put("began", began).put("last", last).put("times", times).put("used", used)
        .put("points", JSONArray(points.map { JSONObject().put("b", it.bssid).put("f", it.frequency).put("r", it.rssi).put("t", it.last) })).put("generation", generation).put("down", downMbps).put("up", upMbps).put("most", mostMbps).put("written", written)
        .putOpt("latest", latest?.let {
            JSONObject().put("bssid", it.bssid).put("rssi", it.rssi).put("frequency", it.frequency).put("down", it.downMbps).put("up", it.upMbps).put("most", it.mostMbps).put("generation", it.generation).put("security", it.security).put("ipv4", it.ipv4).put("prefix", it.prefix)
                .put("ipv6", JSONArray(it.ipv6)).put("gateway", it.gateway).put("dns", JSONArray(it.dns)).put("dhcp", it.dhcp).put("domains", it.domains).put("mac", it.mac).put("internet", it.hasInternet)
        })

    companion object {
        fun fromJson(json: JSONObject): SavedWifi? {
            fun strings(from: JSONObject, name: String) = from.optJSONArray(name)?.let { all -> (0..<all.length()).map(all::optString) }.orEmpty()
            val ssid = json.optString("ssid").ifEmpty { return null }
            return SavedWifi(
                ssid, WifiLock.entries.firstOrNull { it.name == json.optString("lock") } ?: WifiLock.UNKNOWN, json.optString("secret"), json.optBoolean("hidden"), Origin.entries.firstOrNull { it.name == json.optString("origin") } ?: Origin.USED, json.optLong("first"), json.optLong("began"),
                json.optLong("last"), json.optInt("times"), json.optLong("used"),
                json.optJSONArray("points")?.let { all -> (0..<all.length()).mapNotNull(all::optJSONObject).map { SavedPoint(it.optString("b"), it.optInt("f"), it.optInt("r"), it.optLong("t")) } }.orEmpty(), json.optString("generation"), json.optInt("down"), json.optInt("up"), json.optInt("most"),
                json.optJSONObject("latest")?.let {
                    WifiNow(
                        ssid, it.optString("bssid"), it.optInt("rssi"), it.optInt("frequency"), it.optInt("down"), it.optInt("up"), it.optInt("most"), it.optString("generation"), it.optString("security"), it.optString("ipv4"), it.optInt("prefix"), strings(it, "ipv6"), it.optString("gateway"),
                        strings(it, "dns"), it.optString("dhcp"), it.optString("domains"), it.optString("mac"), it.optBoolean("internet"),
                    )
                },
                json.optLong("written"),
            )
        }
    }
}

/** The networks that the app knows, the one used last first. */
class WifiBook(networks: List<SavedWifi> = emptyList()) {
    val all: List<SavedWifi> = networks.distinctBy { it.ssid }.sortedWith(compareByDescending<SavedWifi> { it.last }.thenByDescending { it.written }.thenBy { it.ssid.lowercase() })

    fun find(ssid: String): SavedWifi? = all.firstOrNull { it.ssid == ssid }

    /** The phone is on a network now. Called with every change and once in a while. */
    fun record(seen: WifiNow, now: Long): WifiBook {
        if (seen.ssid.isEmpty()) return this
        val old = find(seen.ssid) ?: SavedWifi(seen.ssid)
        // Without a word for a few minutes, the phone has been elsewhere, or the app has not been running. Either way, the count starts over.
        val isSame = old.last > 0 && now - old.last < PAUSE
        val point = SavedPoint(seen.bssid, seen.frequency, seen.rssi, now)
        val lock = WifiLock.of(seen.security).takeIf { it != WifiLock.UNKNOWN } ?: old.lock
        val next = old.copy(
            lock = lock, first = if (old.first == 0L) now else old.first, began = if (isSame) old.began else now, last = maxOf(now, old.last), times = if (isSame) old.times else old.times + 1, used = old.used + if (isSame) maxOf(0, now - old.last) else 0,
            points = if (seen.bssid.isEmpty()) old.points else (listOf(point) + old.points.filter { it.bssid != seen.bssid }).take(MOST_POINTS), generation = seen.generation.ifEmpty { old.generation },
            downMbps = maxOf(old.downMbps, seen.downMbps), upMbps = maxOf(old.upMbps, seen.upMbps), mostMbps = maxOf(old.mostMbps, seen.mostMbps), latest = seen,
        )
        return with(next)
    }

    /** Adds what somebody has written, scanned or found in Android's list. What the app has seen for itself stays. */
    fun add(code: WifiCode, secret: String, origin: SavedWifi.Origin, now: Long): WifiBook {
        val old = find(code.ssid)
        return with((old ?: SavedWifi(code.ssid, origin = origin)).copy(lock = if (code.lock == WifiLock.UNKNOWN) old?.lock ?: code.lock else code.lock, secret = secret.ifEmpty { old?.secret.orEmpty() }, isHidden = code.isHidden || old?.isHidden == true, written = now))
    }

    fun with(network: SavedWifi): WifiBook = WifiBook((listOf(network) + all.filter { it.ssid != network.ssid }).take(MOST))
    fun without(ssid: String): WifiBook = WifiBook(all.filterNot { it.ssid == ssid })
    fun toJson(): String = JSONArray(all.map { it.toJson() }).toString()

    companion object {
        private const val PAUSE = 5 * 60_000L
        private const val MOST = 300
        private const val MOST_POINTS = 24

        fun parse(text: String): WifiBook = runCatching { JSONArray(text).let { array -> WifiBook((0..<array.length()).mapNotNull { index -> array.optJSONObject(index)?.let(SavedWifi::fromJson) }) } }.getOrDefault(WifiBook())
    }
}

/** Android's own file with the saved networks. Only root can read it. */
object ConfigStore {
    /** Where it has been since Android 8, the newest place first. */
    val places = listOf("/data/misc/apexdata/com.android.wifi/WifiConfigStore.xml", "/data/misc/wifi/WifiConfigStore.xml", "/data/misc/wifi/wpa_supplicant.conf")

    /** @return the networks with their passwords. A password is "" where Android has encrypted it */
    fun parse(text: String): List<WifiCode> = (if ("<WifiConfiguration>" in text) xml(text) else supplicant(text)).distinctBy { it.ssid }

    private fun plain(text: String) = text.replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&apos;", "'").replace(Regex("&#(\\d+);")) { it.groupValues[1].toInt().toChar().toString() }.replace("&amp;", "&")

    /** Names are in quotes, or else in hexadecimal digits. */
    private fun name(text: String): String = if (text.length >= 2 && text.startsWith('"') && text.endsWith('"')) text.substring(1, text.length - 1) else if (text.length % 2 == 0 && text.isNotEmpty() && text.all { it in "0123456789abcdefABCDEF" }) String(text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()) else text

    private fun xml(text: String): List<WifiCode> = Regex("<WifiConfiguration>(.*?)</WifiConfiguration>", RegexOption.DOT_MATCHES_ALL).findAll(text).mapNotNull { block ->
        fun string(field: String) = Regex("<string name=\"$field\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL).find(block.value)?.groupValues?.get(1)?.let(::plain).orEmpty()
        val ssid = name(string("SSID")).ifEmpty { return@mapNotNull null }
        val kind = string("ConfigKey").substringAfterLast('"')
        val wep = Regex("<item value=\"(.*?)\"").find(block.value.substringAfter("name=\"WEPKeys\"", "").substringBefore("</string-array>"))?.groupValues?.get(1)?.let(::plain).orEmpty()
        val password = string("PreSharedKey").ifEmpty { wep }.let { if (it.startsWith('"')) name(it) else it }
        WifiCode(ssid, password, WifiLock.of(kind).takeIf { it != WifiLock.UNKNOWN } ?: if (password.isEmpty()) WifiLock.OPEN else WifiLock.WPA, "<boolean name=\"HiddenSSID\" value=\"true\"" in block.value)
    }.toList()

    private fun supplicant(text: String): List<WifiCode> = Regex("network=\\{(.*?)\\n\\}", RegexOption.DOT_MATCHES_ALL).findAll(text).mapNotNull { block ->
        val fields = block.groupValues[1].lines().map { it.trim() }.filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        val ssid = name(fields["ssid"].orEmpty()).ifEmpty { return@mapNotNull null }
        val password = (fields["psk"] ?: fields["wep_key0"]).orEmpty().removeSurrounding("\"")
        WifiCode(ssid, password, if ("wep_key0" in fields) WifiLock.WEP else WifiLock.of(fields["key_mgmt"].orEmpty()), fields["scan_ssid"] == "1")
    }.toList()
}
