package io.github.tamilselvanmsr.networktools.ui.components

import android.text.format.DateUtils
import io.github.tamilselvanmsr.networktools.platform.Transfer
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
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

/** "40.0 Mbps" as "40 Mbps", for scales, whose steps are round anyway. */
fun String.withoutTrailingZeros(): String = replace(Regex("""(\.\d*?)0+(?!\d)"""), "$1").replace(Regex("""\.(?!\d)"""), "")

/** Lets a long address wrap between its groups instead of in the middle of one. */
fun String.breakable(): String = replace(Regex("[:.]"), "$0\u200B")

/** "2:07" or "1:02:07". */
fun stopwatch(millis: Long): String = (millis / 1000).let { seconds -> (if (seconds >= 3600) "${seconds / 3600}:%02d".format(seconds / 60 % 60) else "${seconds / 60}") + ":%02d".format(seconds % 60) }

/** Keeps a number and its unit on one line. */
fun String.unbroken(): String = replace(' ', '\u00A0')

fun bytesText(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format(Locale.US, "%.2f GB", bytes / 1e9)
    bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1e6)
    bytes >= 1_000 -> String.format(Locale.US, "%.0f KB", bytes / 1e3)
    else -> "$bytes B"
}

/** Bytes per second, as downloads show it. One byte is eight bits, so 80 Mbps are 10 MB/s. */
fun byteRate(bytesPerSecond: Double): Pair<String, String> = when {
    bytesPerSecond >= 1e9 -> decimals(bytesPerSecond / 1e9) to "GB/s"
    bytesPerSecond >= 1e6 -> decimals(bytesPerSecond / 1e6) to "MB/s"
    bytesPerSecond >= 1e3 -> String.format(Locale.US, "%.0f", bytesPerSecond / 1e3) to "KB/s"
    else -> String.format(Locale.US, "%.0f", bytesPerSecond) to "B/s"
}

fun byteRateText(bytesPerSecond: Double): String = byteRate(bytesPerSecond).let { "${it.first} ${it.second}" }

/** Always in megabytes, so that amounts can be compared. */
fun megabytes(bytes: Double): String = String.format(Locale.US, if (bytes >= 1e8) "%,.0f" else if (bytes >= 1e6) "%,.1f" else "%.2f", bytes / 1e6)

/** "just now", "12 min ago", "yesterday", then the date. */
fun ago(time: Long, now: Long = System.currentTimeMillis()): String {
    val minutes = (now - time) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes\u00A0min ago"
        minutes < 24 * 60 -> "${minutes / 60}\u00A0h ago"
        minutes < 48 * 60 -> "yesterday"
        minutes < 14 * 24 * 60 -> "${minutes / (24 * 60)}\u00A0days ago"
        else -> "on ${date(time)}"
    }
}

fun millis(value: Double): String = String.format(Locale.US, if (value >= 100) "%.0f" else if (value >= 1) "%.1f" else "%.2f", value)

fun millisText(value: Double?): String = if (value == null) "–" else "${millis(value)} ms"

fun percent(value: Double): String = String.format(Locale.US, if (value == 0.0 || value >= 10) "%.0f%%" else "%.1f%%", value)

fun metersText(meters: Double): String = if (meters >= 1000) String.format(Locale.US, "%.1f km", meters / 1000) else String.format(Locale.US, if (meters < 10) "%.1f m" else "%.0f m", meters)

fun dateTime(time: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))

/** The time for something from today, and the date for anything earlier. For places where both do not fit. */
fun shortly(time: Long): String = if (DateUtils.isToday(time)) DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(time)) else DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(time))

/** The time of day as this phone writes it everywhere else: "7:54 am" or "07:54". */
fun timeOfDay(time: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(time))

/** "Today", "Yesterday", or "Mon, 29 Dec". */
fun dayName(day: LocalDate, today: LocalDate = LocalDate.now()): String = when (day) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> dayFormat.format(day)
}

private val dayFormat = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

/** The time for something from today, and the day in front of it for anything earlier. */
fun timeAndDay(time: Long): String = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().let { day -> if (day == LocalDate.now()) timeOfDay(time) else "${dayName(day)}, ${timeOfDay(time)}" }

/** The same within a sentence: "at 7:54 am", "yesterday at 7:54 am", "on Mon, 29 Dec at 7:54 am". */
fun atTime(time: Long): String {
    val day = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
    return when (day) {
        LocalDate.now() -> ""
        LocalDate.now().minusDays(1) -> "yesterday "
        else -> "on ${dayName(day)} "
    } + "at ${timeOfDay(time)}"
}

/** A length of time for people, who do not count the seconds: "6 min", "1 h 58 min", "2 days 4 h". */
fun howLong(millis: Long): String {
    val minutes = millis / 60_000
    return when {
        minutes < 1 -> "less than a minute"
        minutes < 60 -> "$minutes min"
        minutes < 48 * 60 -> "${minutes / 60} h" + if (minutes % 60 > 0) " ${minutes % 60} min" else ""
        else -> "${minutes / 1440} days" + if (minutes / 60 % 24 > 0) " ${minutes / 60 % 24} h" else ""
    }.unbroken()
}

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm:ss")
private val exactClockFormat = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

/** The time of day. [exact] adds the milliseconds. */
fun clock(time: Long, exact: Boolean = false): String = (if (exact) exactClockFormat else clockFormat).format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))

/** How long something took: "40 ms", "2.5 s", "2 min 5 s", "3 h 12 min". */
fun duration(millis: Long): String {
    val seconds = millis / 1000
    return when {
        millis < 1000 -> "$millis ms"
        millis < 10_000 -> String.format(Locale.US, "%.1f s", millis / 1000.0)
        seconds < 60 -> "$seconds s"
        seconds < 3600 -> "${seconds / 60} min ${seconds % 60} s"
        seconds < 48 * 3600 -> "${seconds / 3600} h ${seconds / 60 % 60} min"
        else -> "${seconds / 86400} days ${seconds / 3600 % 24} h"
    }
}

/** How much of all these transfers is done, from 0 to 1. Null while nobody knows. */
fun partOf(transfers: List<Transfer>): Float? = transfers.mapNotNull { it.total }.takeIf { it.size == transfers.size }?.sum()?.takeIf { it > 0 }?.let { total -> (transfers.sumOf { it.done }.toFloat() / total).coerceIn(0f, 1f) }

/** "45%  ·  5.2 MB/s  ·  12 s left" for everything that is on its way, or "" while nothing has begun. */
fun progressText(transfers: List<Transfer>): String {
    val speed = transfers.sumOf { it.speed }
    val part = partOf(transfers)
    if (speed < 1 && (part ?: 0f) == 0f) return ""
    val left = if (part != null && speed > 1) (transfers.sumOf { (it.total ?: 0) - it.done } / speed * 1000).toLong() else null
    return listOfNotNull(part?.let { "${(it * 100).toInt()}%" }, byteRateText(speed), left?.let(::leftText)).joinToString("  ·  ")
}

/** "12 s left", "2 min 5 s left". */
fun leftText(millis: Long): String = if (millis < 1000) "nearly done" else if (millis > 48 * 3_600_000L) "days left" else (if (millis < 10_000) "${millis / 1000} s" else duration(millis)) + " left"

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
