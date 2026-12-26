package io.github.tamilselvanmsr.networktools.platform

import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.net.openTcp
import io.github.tamilselvanmsr.networktools.core.ping.PingParser
import io.github.tamilselvanmsr.networktools.core.ping.PingReply
import io.github.tamilselvanmsr.networktools.core.runClosing
import java.io.IOException
import java.net.ConnectException
import java.net.Inet6Address
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

object PingCommand {
    /** Runs the system's ping until [count] replies are in, or forever when it is zero. */
    suspend fun icmp(target: InetAddress, count: Int, intervalMs: Int, size: Int, ttl: Int, timeoutMs: Int, onReply: (PingReply) -> Unit) {
        val command = buildList {
            add(if (target is Inet6Address) "/system/bin/ping6" else "/system/bin/ping")
            addAll(listOf("-n", "-O", "-i", "%.1f".format(java.util.Locale.ROOT, maxOf(200, intervalMs) / 1000.0), "-s", "$size", "-t", "$ttl", "-W", "${maxOf(1, timeoutMs / 1000)}"))
            if (count > 0) addAll(listOf("-c", "$count"))
            add(target.hostAddress.orEmpty())
        }
        val process = withContext(Dispatchers.IO) { ProcessBuilder(command).redirectErrorStream(true).start() }
        runClosing({ process.destroy() }) {
            var highest = 0
            process.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    when (val parsed = PingParser.parse(line)) {
                        is PingParser.Line.Reply -> {
                            highest = maxOf(highest, parsed.reply.sequence)
                            onReply(parsed.reply)
                        }
                        is PingParser.Line.Failure -> throw IOException(parsed.message)
                        else -> Unit
                    }
                }
            }
            // The last request is never reported as lost, because ping exits instead.
            if (count in 1..<Int.MAX_VALUE) for (sequence in highest + 1..count) onReply(PingReply(sequence, null, problem = "Timed out"))
        }
    }

    /** Times a TCP handshake, for hosts that ignore ICMP. A refused connection is still a reply. */
    suspend fun tcp(target: InetAddress, port: Int, count: Int, intervalMs: Int, timeoutMs: Int, onReply: (PingReply) -> Unit) = withContext(Dispatchers.IO) {
        var sequence = 0
        while (isActive && (count == 0 || sequence < count)) {
            sequence++
            val started = System.nanoTime()
            val address = target.hostAddress.orEmpty()
            val reply = try {
                NetBinder.Default.openTcp(address, port, timeoutMs).closeQuietly()
                PingReply(sequence, (System.nanoTime() - started) / 1e6, from = address)
            } catch (error: ConnectException) {
                val refused = error.message.orEmpty().contains("refused", ignoreCase = true)
                PingReply(sequence, if (refused) (System.nanoTime() - started) / 1e6 else null, from = address, problem = if (refused) "Port closed" else "Unreachable")
            } catch (_: IOException) {
                PingReply(sequence, null, problem = "Timed out")
            }
            onReply(reply)
            if (count == 0 || sequence < count) delay(maxOf(0L, intervalMs - (System.nanoTime() - started) / 1_000_000))
        }
    }
}
