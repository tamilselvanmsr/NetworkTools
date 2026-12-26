package io.github.tamilselvanmsr.networktools.core.net

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

data class IpInfo(
    val ip: String,
    val city: String,
    val region: String,
    val country: String,
    val countryCode: String,
    val latitude: Double?,
    val longitude: Double?,
    val asn: Int?,
    val organisation: String,
    val isp: String,
    val timezone: String,
) {
    val place: String get() = listOf(city, region, country).filter { it.isNotEmpty() }.distinct().joinToString(", ")
}

object IpInfoClient {
    /** Looks up [ip], or this connection's own public address when it is empty. */
    fun lookup(ip: String = "", timeoutMs: Int = 8000): IpInfo {
        val json = JSONObject(get("https://ipwho.is/$ip", timeoutMs))
        if (!json.optBoolean("success", false)) throw IOException(json.optString("message", "No information about this address"))
        val connection = json.optJSONObject("connection")
        return IpInfo(
            ip = json.optString("ip"),
            city = json.optString("city"),
            region = json.optString("region"),
            country = json.optString("country"),
            countryCode = json.optString("country_code"),
            latitude = json.optDouble("latitude").takeUnless { it.isNaN() },
            longitude = json.optDouble("longitude").takeUnless { it.isNaN() },
            asn = connection?.optInt("asn")?.takeIf { it > 0 },
            organisation = connection?.optString("org").orEmpty(),
            isp = connection?.optString("isp").orEmpty(),
            timezone = json.optJSONObject("timezone")?.optString("id").orEmpty(),
        )
    }

    fun get(url: String, timeoutMs: Int): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode !in 200..299) throw IOException("The service answered HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
