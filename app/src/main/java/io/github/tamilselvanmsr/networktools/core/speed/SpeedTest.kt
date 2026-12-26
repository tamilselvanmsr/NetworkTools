package io.github.tamilselvanmsr.networktools.core.speed

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where to test. Both kinds answer plain HTTPS requests, so nothing has to be installed on the far end. */
sealed interface SpeedServer {
    val label: String
    fun download(bytes: Long): String
    fun upload(): String
    fun ping(): String

    data object Cloudflare : SpeedServer {
        override val label = "Cloudflare"
        override fun download(bytes: Long) = "https://speed.cloudflare.com/__down?bytes=$bytes"
        override fun upload() = "https://speed.cloudflare.com/__up"
        override fun ping() = "https://speed.cloudflare.com/__down?bytes=0"
    }

    /** Any LibreSpeed installation, including one on the local network. */
    data class LibreSpeed(val base: String) : SpeedServer {
        private val root = (if (base.contains("://")) base else "https://$base").trimEnd('/')
        override val label = root.substringAfter("://")
        override fun download(bytes: Long) = "$root/garbage.php?ckSize=${(bytes / 1_048_576).coerceIn(1, 1024)}"
        override fun upload() = "$root/empty.php"
        override fun ping() = "$root/empty.php"
    }
}

enum class SpeedPhase(val label: String) { IDLE("Ready"), LATENCY("Measuring latency"), DOWNLOAD("Testing download"), UPLOAD("Testing upload"), DONE("Finished") }

data class SpeedState(
    val phase: SpeedPhase = SpeedPhase.IDLE,
    val fraction: Float = 0f,
    val currentBps: Double = 0.0,
    val latencyMs: Double? = null,
    val jitterMs: Double? = null,
    val downloadBps: Double? = null,
    val uploadBps: Double? = null,
    val downloadLatencyMs: Double? = null,
    val uploadLatencyMs: Double? = null,
    val downloadBytes: Long = 0,
    val uploadBytes: Long = 0,
    val downloadSeries: List<Double> = emptyList(),
    val uploadSeries: List<Double> = emptyList(),
    val serverPlace: String = "",
) {
    /** How much slower everything else gets while the line is busy ("bufferbloat"). */
    val addedLatencyMs: Double?
        get() {
            val idle = latencyMs ?: return null
            val loaded = listOfNotNull(downloadLatencyMs, uploadLatencyMs).maxOrNull() ?: return null
            return maxOf(0.0, loaded - idle)
        }

    val grade: String?
        get() = addedLatencyMs?.let {
            when {
                it < 5 -> "A+"
                it < 30 -> "A"
                it < 60 -> "B"
                it < 200 -> "C"
                it < 400 -> "D"
                else -> "F"
            }
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SpeedTest(private val server: SpeedServer, private val connections: Int, private val seconds: Int, private val onState: (SpeedState) -> Unit) {
    private var state = SpeedState()
    private val open = ConcurrentHashMap.newKeySet<HttpURLConnection>()
    private val io = Dispatchers.IO.limitedParallelism(connections + 6)

    private fun set(next: SpeedState) {
        state = next
        onState(next)
    }

    suspend fun run(download: Boolean = true, upload: Boolean = true): SpeedState = coroutineScope {
        val watcher = launch(Dispatchers.IO) {
            try {
                awaitCancellation()
            } finally {
                open.forEach { it.disconnect() }
            }
        }
        try {
            set(SpeedState(SpeedPhase.LATENCY))
            val times = withContext(io) { idleLatency() }
            val jitter = times.zipWithNext { a, b -> kotlin.math.abs(a - b) }.average().takeUnless { it.isNaN() } ?: 0.0
            set(state.copy(latencyMs = median(times), jitterMs = jitter, serverPlace = withContext(io) { place() }))
            if (download) {
                set(state.copy(phase = SpeedPhase.DOWNLOAD, currentBps = 0.0))
                val result = measure(::downloadOnce) { fraction, bps, series -> set(state.copy(fraction = fraction, currentBps = bps, downloadSeries = series)) }
                set(state.copy(downloadBps = result.bps, downloadBytes = result.bytes, downloadLatencyMs = result.latency))
            }
            if (upload) {
                set(state.copy(phase = SpeedPhase.UPLOAD, fraction = 0f, currentBps = 0.0))
                val result = measure(::uploadOnce) { fraction, bps, series -> set(state.copy(fraction = fraction, currentBps = bps, uploadSeries = series)) }
                set(state.copy(uploadBps = result.bps, uploadBytes = result.bytes, uploadLatencyMs = result.latency))
            }
            set(state.copy(phase = SpeedPhase.DONE, fraction = 1f, currentBps = 0.0))
            state
        } finally {
            watcher.cancel()
        }
    }

    private class Measured(val bps: Double, val bytes: Long, val latency: Double?)

    private suspend fun measure(transfer: (AtomicLong, () -> Boolean) -> Unit, report: (Float, Double, List<Double>) -> Unit): Measured = coroutineScope {
        val bytes = AtomicLong()
        val loaded = java.util.Collections.synchronizedList(mutableListOf<Double>())
        val running = AtomicBoolean(true)
        var failure: IOException? = null
        val workers = List(connections) {
            launch(io) {
                while (running.get() && isActive) {
                    try {
                        transfer(bytes) { running.get() && isActive }
                    } catch (error: IOException) {
                        if (!running.get() || !isActive) break
                        failure = error
                        delay(300)
                    }
                }
            }
        }
        val pinger = launch(io) {
            delay(1200)
            while (running.get() && isActive) {
                runCatching { pingOnce() }.getOrNull()?.let { loaded += it }
                delay(350)
            }
        }
        val started = System.nanoTime()
        val samples = mutableListOf(started to 0L)
        val series = mutableListOf<Double>()
        while (true) {
            delay(200)
            val now = System.nanoTime()
            samples += now to bytes.get()
            val from = samples.last { it.first <= now - 1_000_000_000 || it === samples.first() }
            val speed = (samples.last().second - from.second) * 8e9 / (now - from.first)
            series += speed
            val elapsed = (now - started) / 1e9
            report((elapsed / seconds).toFloat().coerceAtMost(1f), speed, series.toList())
            if (elapsed >= seconds) break
            if (elapsed > 6 && bytes.get() == 0L) throw failure ?: IOException("The test server is not answering")
        }
        // The first moments are spent opening connections and ramping up, which says nothing about the line.
        val warm = samples.first { it.first >= started + seconds * 250_000_000L }
        val speed = (samples.last().second - warm.second) * 8e9 / (samples.last().first - warm.first)
        running.set(false)
        pinger.cancel()
        open.toList().forEach { it.disconnect() }
        workers.forEach { it.cancel() }
        Measured(speed, bytes.get(), loaded.toList().takeIf { it.isNotEmpty() }?.let(::median))
    }

    private fun connect(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 6000
        readTimeout = 10_000
        useCaches = false
        setRequestProperty("Accept-Encoding", "identity")
        open += this
    }

    private fun downloadOnce(counter: AtomicLong, active: () -> Boolean) {
        val connection = connect(server.download(25_000_000))
        try {
            if (connection.responseCode == 429) throw IOException("The test server is limiting requests. Wait a few minutes and try again")
            if (connection.responseCode != 200) throw IOException("The test server answered HTTP ${connection.responseCode}")
            val buffer = ByteArray(65_536)
            connection.inputStream.use { input ->
                while (active()) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    counter.addAndGet(count.toLong())
                }
            }
        } finally {
            open -= connection
            if (!active()) connection.disconnect()
        }
    }

    private fun uploadOnce(counter: AtomicLong, active: () -> Boolean) {
        val size = 10_000_000
        val connection = connect(server.upload())
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.setFixedLengthStreamingMode(size)
            val block = ByteArray(32_768).also { java.util.Random().nextBytes(it) }
            connection.outputStream.use { output ->
                var left = size
                while (left > 0) {
                    if (!active()) {
                        connection.disconnect()
                        return
                    }
                    val count = minOf(left, block.size)
                    output.write(block, 0, count)
                    counter.addAndGet(count.toLong())
                    left -= count
                }
            }
            if (connection.responseCode == 429) throw IOException("The test server is limiting requests. Wait a few minutes and try again")
            connection.inputStream.use { it.readBytes() }
        } finally {
            open -= connection
        }
    }

    private fun pingOnce(): Double {
        val connection = connect(server.ping())
        try {
            val started = System.nanoTime()
            connection.responseCode
            val elapsed = (System.nanoTime() - started) / 1e6
            connection.inputStream.use { it.readBytes() }
            // Leave out the time the server says it spent thinking.
            val thinking = connection.getHeaderField("Server-Timing")?.let { Regex("""cfRequestDuration;dur=([\d.]+)""").find(it)?.groupValues?.get(1)?.toDoubleOrNull() } ?: 0.0
            return maxOf(0.1, elapsed - thinking)
        } finally {
            open -= connection
        }
    }

    private fun idleLatency(): List<Double> {
        // The first request also pays for DNS and the TLS handshake.
        pingOnce()
        return List(12) { pingOnce() }
    }

    private fun place(): String = if (server != SpeedServer.Cloudflare) "" else runCatching {
        val connection = connect("https://speed.cloudflare.com/cdn-cgi/trace")
        val text = connection.inputStream.bufferedReader().use { it.readText() }
        open -= connection
        text.lineSequence().first { it.startsWith("colo=") }.substringAfter('=')
    }.getOrDefault("")

    private fun median(values: List<Double>): Double = values.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
}
