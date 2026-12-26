package io.github.tamilselvanmsr.networktools.ui.components

import java.text.DateFormat
import java.util.Date
import java.util.Locale

fun bitRate(bps: Double): Pair<String, String> = when {
    bps >= 1e9 -> decimals(bps / 1e9) to "Gbps"
    bps >= 1e6 -> decimals(bps / 1e6) to "Mbps"
    bps >= 1e3 -> decimals(bps / 1e3) to "Kbps"
    else -> "0" to "Mbps"
}

fun bitRateText(bps: Double): String = bitRate(bps).let { "${it.first} ${it.second}" }

private fun decimals(value: Double): String = String.format(Locale.US, if (value >= 100) "%.0f" else if (value >= 10) "%.1f" else "%.2f", value)

fun bytesText(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format(Locale.US, "%.2f GB", bytes / 1e9)
    bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1e6)
    bytes >= 1_000 -> String.format(Locale.US, "%.0f KB", bytes / 1e3)
    else -> "$bytes B"
}

fun millis(value: Double): String = String.format(Locale.US, if (value >= 100) "%.0f" else if (value >= 1) "%.1f" else "%.2f", value)

fun millisText(value: Double?): String = if (value == null) "–" else "${millis(value)} ms"

fun percent(value: Double): String = String.format(Locale.US, if (value == 0.0 || value >= 10) "%.0f%%" else "%.1f%%", value)

fun metersText(meters: Double): String = if (meters >= 1000) String.format(Locale.US, "%.1f km", meters / 1000) else String.format(Locale.US, if (meters < 10) "%.1f m" else "%.0f m", meters)

fun dateTime(time: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))

fun date(time: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(time))

fun count(number: Int, one: String, many: String = one + "s"): String = "$number ${if (number == 1) one else many}"

/** Turns a failure into something a person can act on. */
fun Throwable.friendly(): String = when (this) {
    is java.net.UnknownHostException -> "That host name was not found. Check the spelling and your connection."
    is java.net.SocketTimeoutException -> "No answer in time."
    is java.net.NoRouteToHostException -> "There is no route to that address."
    is java.net.ConnectException -> if (message.orEmpty().contains("refused", ignoreCase = true)) "The connection was refused." else "Could not connect."
    is javax.net.ssl.SSLException -> "A secure connection could not be made."
    else -> message?.takeIf { it.isNotBlank() } ?: "Something went wrong."
}
