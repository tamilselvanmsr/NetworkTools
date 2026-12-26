package io.github.tamilselvanmsr.networktools.core.ping

import kotlin.math.abs
import kotlin.math.sqrt

data class PingReply(val sequence: Int, val rttMs: Double?, val ttl: Int? = null, val from: String = "", val problem: String = "") {
    val received: Boolean get() = rttMs != null
}

data class PingStats(val sent: Int, val received: Int, val min: Double, val avg: Double, val max: Double, val jitter: Double, val deviation: Double, val p95: Double) {
    val lossPercent: Double get() = if (sent == 0) 0.0 else 100.0 * (sent - received) / sent

    companion object {
        fun of(replies: List<PingReply>): PingStats {
            val times = replies.mapNotNull { it.rttMs }
            if (times.isEmpty()) return PingStats(replies.size, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
            val average = times.average()
            val sorted = times.sorted()
            return PingStats(
                sent = replies.size,
                received = times.size,
                min = sorted.first(),
                avg = average,
                max = sorted.last(),
                jitter = if (times.size < 2) 0.0 else times.zipWithNext { a, b -> abs(a - b) }.average(),
                deviation = sqrt(times.sumOf { (it - average) * (it - average) } / times.size),
                p95 = sorted[((sorted.size - 1) * 0.95).toInt()],
            )
        }
    }
}

/** Reads the output of the system's ping command, which may use ICMP without the app being root. */
object PingParser {
    sealed interface Line {
        data class Header(val host: String, val address: String) : Line
        data class Reply(val reply: PingReply) : Line
        data class Failure(val message: String) : Line
    }

    private val header = Regex("""^PING (\S+?)\s?\((\S+?)\)""")
    private val success = Regex("""bytes from (.+?): icmp_seq=(\d+)(?: ttl=(\d+))?.*?time[=<]([\d.]+) ?ms""")
    private val silence = Regex("""no answer yet for icmp_seq=(\d+)""")
    private val error = Regex("""^From (\S+?):?(?: \((\S+?)\):?)? icmp_seq=(\d+) (.+)$""")

    fun parse(line: String): Line? {
        success.find(line)?.let { match ->
            val (from, sequence, ttl, time) = match.destructured
            return Line.Reply(PingReply(sequence.toInt(), time.toDouble(), ttl.toIntOrNull(), addressIn(from)))
        }
        silence.find(line)?.let { return Line.Reply(PingReply(it.groupValues[1].toInt(), null, problem = "Timed out")) }
        error.find(line)?.let { match ->
            val (from, address, sequence, message) = match.destructured
            return Line.Reply(PingReply(sequence.toInt(), null, from = address.ifEmpty { from }, problem = message.trim().replace("Time to live exceeded", "Hop limit reached")))
        }
        header.find(line)?.let { return Line.Header(it.groupValues[1], it.groupValues[2]) }
        val message = line.trim()
        return when {
            message.contains("unknown host") || message.contains("Name or service not known") || message.contains("No address associated") -> Line.Failure("That host name was not found")
            message.contains("Network is unreachable") -> Line.Failure("There is no route to that address")
            message.contains("Operation not permitted") -> Line.Failure("The system did not allow this ping")
            message.startsWith("ping:") -> Line.Failure(message.removePrefix("ping:").trim())
            else -> null
        }
    }

    private fun addressIn(text: String) = Regex("""\((\S+?)\)""").find(text)?.groupValues?.get(1) ?: text
}
