package io.github.tamilselvanmsr.networktools

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import io.github.tamilselvanmsr.networktools.core.control.Gadget
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.Gatt
import io.github.tamilselvanmsr.networktools.core.control.GattValue
import io.github.tamilselvanmsr.networktools.core.control.Host
import io.github.tamilselvanmsr.networktools.core.control.Identity
import io.github.tamilselvanmsr.networktools.core.control.Way
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

internal const val HERE = "127.0.0.1"
internal fun gadget(way: Way, port: Int = 0, address: String = HERE, details: Map<String, String> = emptyMap(), name: String = "") = Gadget("test", way, GadgetKind.OTHER, address, port, name = name, details = details)
internal fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
internal fun hex(text: String) = text.filterNot { it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

/** The person in front of the phone. */
internal class Person(private val code: String? = null, private val login: Pair<String, String>? = null) : Host {
    val hints = CopyOnWriteArrayList<String>()
    val saved = HashMap<String, String>()
    var questions = 0
    override fun hint(text: String) {
        if (text.isNotEmpty()) hints += text
    }

    override fun code(title: String, text: String, length: Int, isHex: Boolean): String? = code.also { questions++ }
    override fun login(title: String, text: String): Pair<String, String>? = login.also { questions++ }
    override fun get(name: String): String? = saved[name]
    override fun set(name: String, value: String?) {
        if (value == null) saved.remove(name) else saved[name] = value
    }
}

/** TVs sign their certificates themselves, and never have the same one twice. */
internal val fakeIdentity by lazy { Identity.make("A TV") }
internal fun fakeTls(): SSLContext = SSLContext.getInstance("TLS").apply {
    val everybody = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    init(arrayOf(fakeIdentity.keyManager), arrayOf(everybody), null)
}

internal class Asked(val method: String, val path: String, val body: String, val headers: Map<String, String>) {
    override fun toString() = "$method $path $body".trim()
}

internal class Told(val body: String, val status: Int = 200, val headers: Map<String, String> = emptyMap(), val bytes: ByteArray? = null)

/** A device with a web server. [asked] keeps what it was asked. */
internal class FakeWeb(address: String = HERE, port: Int = 0, tls: Boolean = false, answer: (Asked) -> Told) : AutoCloseable {
    val asked = CopyOnWriteArrayList<Asked>()
    private val workers = Executors.newCachedThreadPool()
    private val server = InetSocketAddress(address, port).let { if (tls) HttpsServer.create(it, 0).apply { httpsConfigurator = HttpsConfigurator(fakeTls()) } else HttpServer.create(it, 0) }.apply {
        createContext("/") { exchange: HttpExchange ->
            val question = Asked(exchange.requestMethod, exchange.requestURI.toString(), String(exchange.requestBody.readBytes(), Charsets.ISO_8859_1).let { String(it.toByteArray(Charsets.ISO_8859_1)) }, exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() })
            asked += question
            val told = runCatching { answer(question) }.getOrElse { Told("$it", 500) }
            told.headers.forEach { (name, value) -> exchange.responseHeaders.add(name, value) }
            val body = told.bytes ?: told.body.toByteArray()
            exchange.sendResponseHeaders(told.status, if (body.isEmpty()) -1 else body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        executor = workers
        start()
    }
    val port: Int get() = server.address.port
    val last: String get() = asked.last().toString()
    override fun close() {
        server.stop(0)
        workers.shutdownNow()
    }
}

/** A device that waits for connections. */
internal class FakeLine(address: String = HERE, port: Int = 0, tls: Boolean = false, wantsClient: Boolean = false, serve: (Socket) -> Unit) : AutoCloseable {
    private val door: ServerSocket = if (tls) fakeTls().serverSocketFactory.createServerSocket(port, 5, InetAddress.getByName(address)).also { (it as javax.net.ssl.SSLServerSocket).needClientAuth = wantsClient } else ServerSocket(port, 5, InetAddress.getByName(address))
    val problems = CopyOnWriteArrayList<Throwable>()
    val port: Int get() = door.localPort

    init {
        thread(isDaemon = true) {
            while (!door.isClosed) {
                val socket = runCatching { door.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { socket.use { runCatching { serve(it) }.onFailure(problems::add) } }
            }
        }
    }

    override fun close() = door.close()
}

/** A device that takes single messages. */
internal class FakeUdp(answer: (ByteArray) -> ByteArray?) : AutoCloseable {
    val heard = CopyOnWriteArrayList<ByteArray>()
    private val socket = DatagramSocket(0, InetAddress.getByName(HERE))
    val port: Int get() = socket.localPort

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val packet = DatagramPacket(ByteArray(4096), 4096)
                if (runCatching { socket.receive(packet) }.isFailure) break
                val question = packet.data.copyOf(packet.length)
                heard += question
                answer(question)?.let { socket.send(DatagramPacket(it, it.size, packet.socketAddress)) }
            }
        }
    }

    override fun close() = socket.close()
}

/** The device's side of a web socket. */
internal class FakeSocket(private val socket: Socket) {
    private val input = DataInputStream(socket.getInputStream().buffered())
    val path: String

    init {
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) head.append(input.readUnsignedByte().toChar())
        path = head.toString().substringAfter(' ').substringBefore(' ')
        val key = head.lines().first { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }.substringAfter(':').trim()
        val accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
        socket.getOutputStream().write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
    }

    /** Null at the end. Asks for the mask that every client has to use. */
    fun read(): String? {
        val first = runCatching { input.readUnsignedByte() }.getOrNull() ?: return null
        val second = input.readUnsignedByte()
        check(second and 0x80 != 0) { "The message has no mask" }
        val size = when (val short = second and 0x7F) {
            126 -> input.readUnsignedShort()
            127 -> input.readLong().toInt()
            else -> short
        }
        val mask = ByteArray(4).also(input::readFully)
        val body = ByteArray(size).also(input::readFully)
        for (index in body.indices) body[index] = (body[index].toInt() xor mask[index % 4].toInt()).toByte()
        return if (first and 0x0F == 8) null else String(body)
    }

    @Synchronized
    fun send(text: String) {
        val body = text.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(0x81)
        if (body.size < 126) out.write(body.size) else out.write(byteArrayOf(126, (body.size shr 8).toByte(), body.size.toByte()))
        out.write(body)
        socket.getOutputStream().write(out.toByteArray())
        socket.getOutputStream().flush()
    }
}

/** A small Bluetooth device that keeps whatever is written to it. */
internal class FakeGatt(override val values: List<GattValue>, private val contents: Map<GattValue, ByteArray> = emptyMap(), private val answer: FakeGatt.(ByteArray) -> Unit = {}) : Gatt {
    val written = CopyOnWriteArrayList<Pair<GattValue, String>>()
    val listeners = HashMap<GattValue, (ByteArray) -> Unit>()
    override var isOpen = true
    override fun read(value: GattValue): ByteArray = contents[value] ?: ByteArray(0)
    override fun write(value: GattValue, bytes: ByteArray) {
        written += value to bytes.hex()
        answer(bytes)
    }

    override fun listen(value: GattValue, onChange: (ByteArray) -> Unit) {
        listeners[value] = onChange
    }

    override fun close() {
        isOpen = false
    }
}
