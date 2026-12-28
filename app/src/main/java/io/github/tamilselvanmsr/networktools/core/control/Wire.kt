package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.net.HttpProbe
import io.github.tamilselvanmsr.networktools.core.net.HttpReply
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.Tls
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.net.openTcp
import io.github.tamilselvanmsr.networktools.core.net.openUdp
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.Base64
import org.json.JSONException
import org.json.JSONObject

/** Google's compact way to write messages: numbered fields, each a number or a string of bytes. */
class ProtoWriter {
    private val out = ByteArrayOutputStream()
    val bytes: ByteArray get() = out.toByteArray()

    fun number(field: Int, value: Long) = apply {
        varint(field.toLong() shl 3)
        varint(value)
    }

    fun number(field: Int, value: Int) = number(field, value.toLong())
    fun data(field: Int, value: ByteArray) = apply {
        varint((field.toLong() shl 3) or 2)
        varint(value.size.toLong())
        out.write(value)
    }

    fun text(field: Int, value: String) = data(field, value.toByteArray())
    fun message(field: Int, fill: ProtoWriter.() -> Unit = {}) = data(field, ProtoWriter().apply(fill).bytes)

    private fun varint(value: Long) {
        var rest = value
        while (rest and 0x7FL.inv() != 0L) {
            out.write(((rest and 0x7F) or 0x80).toInt())
            rest = rest ushr 7
        }
        out.write(rest.toInt())
    }
}

/** The fields of one message. A field that comes several times keeps all its values. */
class ProtoReader(bytes: ByteArray) {
    private val fields = HashMap<Int, MutableList<Any>>()

    init {
        var at = 0
        fun varint(): Long {
            var value = 0L
            var shift = 0
            while (true) {
                if (at >= bytes.size || shift > 63) throw IOException("The message is cut off")
                val byte = bytes[at++].toInt()
                value = value or ((byte and 0x7F).toLong() shl shift)
                if (byte and 0x80 == 0) return value
                shift += 7
            }
        }
        while (at < bytes.size) {
            val tag = varint()
            val value: Any = when ((tag and 7).toInt()) {
                0 -> varint()
                1 -> bytes.piece(at, 8).also { at += 8 }
                2 -> varint().toInt().let { size -> bytes.piece(at, size).also { at += size } }
                5 -> bytes.piece(at, 4).also { at += 4 }
                else -> throw IOException("The message is not readable")
            }
            fields.getOrPut((tag ushr 3).toInt()) { mutableListOf() } += value
        }
    }

    private fun ByteArray.piece(from: Int, size: Int): ByteArray = if (size < 0 || from + size > this.size) throw IOException("The message is cut off") else copyOfRange(from, from + size)
    operator fun contains(field: Int): Boolean = field in fields
    fun number(field: Int): Long = fields[field]?.lastOrNull() as? Long ?: 0
    fun data(field: Int): ByteArray? = fields[field]?.lastOrNull() as? ByteArray
    fun text(field: Int): String = data(field)?.let { String(it) }.orEmpty()
    fun message(field: Int): ProtoReader? = data(field)?.let(::ProtoReader)

    /** For people: "1 = {1 = 622, 2 = "Living room"}". The numbers have no names, because the messages do not carry them. */
    fun describe(): String = fields.toSortedMap().entries.joinToString(", ") { (field, values) ->
        values.joinToString(", ") { value ->
            "$field = " + when (value) {
                is ByteArray -> words(value) ?: runCatching { "{${ProtoReader(value).describe()}}" }.getOrElse { Journal.hex(value, 64) }
                else -> "$value"
            }
        }
    }

    private fun words(value: ByteArray): String? = String(value).takeIf { text -> text.length > 1 && text.all { it in ' '..'~' } }?.let { "\"$it\"" }

    companion object {
        /** What a message says, and the bytes themselves. */
        fun show(bytes: ByteArray): String = (runCatching { ProtoReader(bytes).describe() }.getOrNull()?.let { "$it\n" } ?: "") + "${bytes.size} bytes: ${Journal.hex(bytes)}"
    }
}

/** Messages back and forth over one connection that begins like a web page. Just as much of RFC 6455 as TVs use. */
class WebSocket private constructor(private val socket: Socket, private val host: String) : AutoCloseable {
    private val path = "WebSocket ${socket.port}" + if (socket is javax.net.ssl.SSLSocket) " · TLS" else ""
    private val input = DataInputStream(socket.getInputStream().buffered())
    private val random = SecureRandom()

    @Volatile
    var isOpen = true
        private set

    fun send(text: String) {
        Journal.sent(host, path, "Message, ${text.length} characters") { text }
        send(1, text.toByteArray())
    }

    @Synchronized
    private fun send(kind: Int, body: ByteArray) {
        val frame = ByteArrayOutputStream()
        frame.write(0x80 or kind)
        when {
            body.size < 126 -> frame.write(0x80 or body.size)
            body.size < 65536 -> frame.write(byteArrayOf((0x80 or 126).toByte(), (body.size shr 8).toByte(), body.size.toByte()))
            else -> frame.write(byteArrayOf((0x80 or 127).toByte(), 0, 0, 0, 0, (body.size shr 24).toByte(), (body.size shr 16).toByte(), (body.size shr 8).toByte(), body.size.toByte()))
        }
        val mask = ByteArray(4).also(random::nextBytes)
        frame.write(mask)
        frame.write(ByteArray(body.size) { (body[it].toInt() xor mask[it % 4].toInt()).toByte() })
        try {
            socket.getOutputStream().write(frame.toByteArray())
            socket.getOutputStream().flush()
        } catch (error: IOException) {
            close()
            throw error
        }
    }

    /** The next message. Null when none comes in time. */
    fun receive(timeoutMs: Int): String? {
        val whole = ByteArrayOutputStream()
        val end = System.nanoTime() + timeoutMs * 1_000_000L
        while (true) {
            val left = ((end - System.nanoTime()) / 1_000_000).toInt()
            if (left <= 0) return null
            val first = try {
                socket.soTimeout = left
                input.readUnsignedByte()
            } catch (_: SocketTimeoutException) {
                return null
            } catch (error: IOException) {
                close()
                throw error
            }
            try {
                socket.soTimeout = 5000
                val second = input.readUnsignedByte()
                val size = when (val short = second and 0x7F) {
                    126 -> input.readUnsignedShort()
                    127 -> input.readLong().also { if (it !in 0..MOST) throw IOException("The message is too long") }.toInt()
                    else -> short
                }
                val mask = if (second and 0x80 != 0) ByteArray(4).also(input::readFully) else null
                val body = ByteArray(size).also(input::readFully)
                if (mask != null) for (index in body.indices) body[index] = (body[index].toInt() xor mask[index % 4].toInt()).toByte()
                when (first and 0x0F) {
                    8 -> {
                        Journal.step(host, path, "The device has closed the connection") { if (body.size >= 2) "Reason ${((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)} ${String(body, 2, body.size - 2)}" else "" }
                        throw EOFException("The device has closed the connection")
                    }
                    9 -> send(10, body)
                    10 -> Unit
                    else -> {
                        whole.write(body)
                        if (whole.size() > MOST) throw IOException("The message is too long")
                        if (first and 0x80 != 0) return whole.toString("UTF-8").also { text -> Journal.heard(host, path, "Message, ${text.length} characters") { text } }
                    }
                }
            } catch (error: IOException) {
                close()
                throw error
            }
        }
    }

    override fun close() {
        isOpen = false
        socket.closeQuietly()
    }

    companion object {
        private const val MOST = 4L * 1024 * 1024

        fun open(host: String, port: Int, path: String, tls: Boolean, binder: NetBinder, timeoutMs: Int = Line.PATIENCE): WebSocket {
            val way = "WebSocket $port" + if (tls) " · TLS" else ""
            Journal.step(host, way, "Opening ${if (tls) "wss" else "ws"}://$host:$port$path")
            val plain = try {
                binder.openTcp(host, port, timeoutMs)
            } catch (error: IOException) {
                Journal.failed(host, way, "No connection", error)
                throw error
            }
            try {
                val socket = if (tls) Tls.wrap(plain, host, port, timeoutMs) else plain
                val key = Base64.getEncoder().encodeToString(ByteArray(16).also(SecureRandom()::nextBytes))
                socket.getOutputStream().write("GET $path HTTP/1.1\r\nHost: $host:$port\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n".toByteArray())
                socket.getOutputStream().flush()
                // Byte by byte, so that nothing of the first message is lost.
                val head = readHead(socket.getInputStream())
                val status = head.lineSequence().first().split(' ').getOrNull(1)?.toIntOrNull()
                Journal.heard(host, way, if (status == 101) "Connection accepted" else "Connection refused (${status ?: "no HTTP"})") { head.trim() }
                if (status != 101) throw IOException("The device refuses the connection (${status ?: "no HTTP"})")
                return WebSocket(socket, host)
            } catch (error: IOException) {
                plain.closeQuietly()
                Journal.failed(host, way, "No connection", error)
                throw error
            }
        }

        private fun readHead(input: InputStream): String {
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) {
                val byte = input.read()
                if (byte < 0 || head.length > 16_384) throw IOException("The device has closed the connection")
                head.append(byte.toChar())
            }
            return head.toString()
        }
    }
}

/** One question, one answer. */
internal object Talk {
    /** Asks up to three times, because Wi-Fi loses messages without a connection now and then. */
    fun udp(address: String, port: Int, question: ByteArray, binder: NetBinder, timeoutMs: Int = 900, tries: Int = 3, fits: (ByteArray) -> Boolean = { true }): ByteArray {
        binder.openUdp(timeoutMs).use { socket ->
            val to = InetAddress.getByName(address)
            repeat(tries) { count ->
                Journal.sent(address, "UDP $port", if (count == 0) "Question, ${question.size} bytes" else "The same question again, number ${count + 1}") { if (count == 0) Journal.show(question) else "" }
                socket.send(DatagramPacket(question, question.size, to, port))
                val end = System.nanoTime() + timeoutMs * 1_000_000L
                while (true) {
                    socket.soTimeout = ((end - System.nanoTime()) / 1_000_000).toInt().coerceAtLeast(1)
                    val packet = DatagramPacket(ByteArray(8192), 8192)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                    val answer = packet.data.copyOf(packet.length)
                    val isRight = packet.address == to && fits(answer)
                    Journal.heard(address, "UDP $port", if (isRight) "Answer, ${answer.size} bytes" else "Something else, ${answer.size} bytes from ${packet.address.hostAddress}") { Journal.show(answer) }
                    if (isRight) return answer
                    if (System.nanoTime() > end) break
                }
            }
        }
        Journal.failed(address, "UDP $port", "No answer after $tries tries of $timeoutMs ms")
        throw IOException("The device does not answer")
    }

    fun tell(address: String, port: Int, message: ByteArray, binder: NetBinder) = binder.openUdp().use {
        Journal.sent(address, "UDP $port", "Order, ${message.size} bytes, without waiting for an answer") { Journal.show(message) }
        it.send(DatagramPacket(message, message.size, InetAddress.getByName(address), port))
    }

    fun http(address: String, port: Int, path: String, binder: NetBinder, method: String = "GET", body: String = "", type: String = "application/json", tls: Boolean = false, headers: Map<String, String> = emptyMap(), timeoutMs: Int = Line.PATIENCE): HttpReply {
        val way = if (tls) "HTTPS $port" else "HTTP $port"
        val all = (if (body.isEmpty()) emptyMap() else mapOf("Content-Type" to type)) + (if (body.isEmpty() && method != "GET") mapOf("Content-Length" to "0") else emptyMap()) + headers
        Journal.sent(address, way, "$method $path") { (all.map { (name, value) -> "$name: $value" } + body).filter { it.isNotEmpty() }.joinToString("\n") }
        val reply = try {
            HttpProbe.fetch(address, port, tls, path, timeoutMs, binder, maxBytes = 1024 * 1024, method = method, headers = all, content = body.toByteArray())
        } catch (error: IOException) {
            Journal.failed(address, way, "No answer to $method $path", error)
            throw error
        }
        Journal.heard(address, way, "${reply.status} ${reply.reason}".trim()) { (reply.headers.filter { (name) -> name.lowercase() in listOf("content-type", "content-length", "server", "set-cookie", "www-authenticate") }.map { (name, value) -> "$name: $value" } + reply.body.trim()).filter { it.isNotEmpty() }.joinToString("\n") }
        return reply
    }

    fun HttpReply.good(): HttpReply = apply { if (status !in 200..299) throw IOException(if (status == 401 || status == 403) "The device wants a login" else "The device says no ($status)") }

    fun json(text: String): JSONObject = try {
        JSONObject(text)
    } catch (error: JSONException) {
        throw IOException("The device gave an answer that makes no sense", error)
    }
}
