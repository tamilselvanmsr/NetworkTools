package io.github.tamilselvanmsr.networktools.core.net

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
import kotlin.random.Random

enum class DnsType(val code: Int) {
    A(1), NS(2), CNAME(5), SOA(6), PTR(12), MX(15), TXT(16), AAAA(28), SRV(33), NAPTR(35), DS(43), DNSKEY(48), HTTPS(65), CAA(257), ANY(255);

    companion object {
        fun nameOf(code: Int): String = entries.firstOrNull { it.code == code }?.name ?: "TYPE$code"
    }
}

data class DnsRecord(
    val name: String,
    val type: Int,
    val ttl: Long,
    /** Readable form of the record's data. */
    val data: String,
    /** Host this record points to (PTR, SRV, CNAME, NS, MX) or the address (A, AAAA). */
    val target: String = data,
    val port: Int = 0,
    val txt: List<String> = emptyList(),
) {
    val typeName: String get() = DnsType.nameOf(type)
}

data class DnsQuestion(val name: String, val type: Int)

data class DnsMessage(
    val id: Int,
    val flags: Int,
    val questions: List<DnsQuestion>,
    val answers: List<DnsRecord>,
    val authority: List<DnsRecord>,
    val additional: List<DnsRecord>,
) {
    val isResponse: Boolean get() = flags and 0x8000 != 0
    val truncated: Boolean get() = flags and 0x0200 != 0
    val authoritative: Boolean get() = flags and 0x0400 != 0
    val authenticated: Boolean get() = flags and 0x0020 != 0
    val rcode: Int get() = flags and 0xF
    val rcodeName: String
        get() = when (rcode) {
            0 -> "NOERROR"
            1 -> "FORMERR"
            2 -> "SERVFAIL"
            3 -> "NXDOMAIN"
            4 -> "NOTIMP"
            5 -> "REFUSED"
            else -> "RCODE $rcode"
        }
    val all: List<DnsRecord> get() = answers + authority + additional
}

object DnsCodec {
    fun query(id: Int, questions: List<Pair<String, Int>>, recursion: Boolean = true, unicastReply: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        out.u16(id)
        out.u16(if (recursion) 0x0100 else 0)
        out.u16(questions.size)
        repeat(3) { out.u16(0) }
        for ((name, type) in questions) {
            writeName(out, name)
            out.u16(type)
            out.u16(if (unicastReply) 0x8001 else 1)
        }
        return out.toByteArray()
    }

    private fun writeName(out: ByteArrayOutputStream, name: String) {
        for (label in splitLabels(name)) {
            val bytes = label.toByteArray(Charsets.UTF_8)
            require(bytes.size in 1..63) { "Each part of a name must be 1 to 63 characters long" }
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
    }

    /** Service instance names may contain dots, escaped as "\.". */
    private fun splitLabels(name: String): List<String> {
        val labels = mutableListOf<String>()
        val current = StringBuilder()
        var index = 0
        while (index < name.length) {
            val char = name[index]
            when {
                char == '\\' && index + 1 < name.length -> current.append(name[++index])
                char == '.' -> {
                    if (current.isNotEmpty()) labels += current.toString()
                    current.clear()
                }
                else -> current.append(char)
            }
            index++
        }
        if (current.isNotEmpty()) labels += current.toString()
        return labels
    }

    fun parse(bytes: ByteArray, length: Int = bytes.size): DnsMessage {
        val reader = Reader(bytes, length)
        val id = reader.u16()
        val flags = reader.u16()
        val counts = IntArray(4) { reader.u16() }
        val questions = List(counts[0]) { DnsQuestion(reader.name(), reader.u16()).also { reader.skip(2) } }
        val sections = List(3) { mutableListOf<DnsRecord>() }
        for (section in 0..2) {
            repeat(counts[section + 1]) { reader.record()?.let { sections[section] += it } }
        }
        return DnsMessage(id, flags, questions, sections[0], sections[1], sections[2])
    }

    /** Where the questions of a message end and the answers begin. */
    fun endOfQuestions(bytes: ByteArray): Int {
        val reader = Reader(bytes, bytes.size)
        reader.skip(4)
        val questions = reader.u16()
        reader.skip(6)
        repeat(questions) {
            reader.name()
            reader.skip(4)
        }
        require(reader.position <= bytes.size) { "Truncated DNS message" }
        return reader.position
    }

    private class Reader(private val bytes: ByteArray, private val length: Int) {
        var position = 0
            private set

        fun u8(): Int {
            if (position >= length) throw IllegalArgumentException("Truncated DNS message")
            return bytes[position++].toInt() and 0xFF
        }

        fun u16(): Int = (u8() shl 8) or u8()

        fun u32(): Long = (u16().toLong() shl 16) or u16().toLong()

        fun skip(count: Int) {
            position += count
        }

        fun name(): String {
            val labels = mutableListOf<String>()
            var cursor = position
            var jumped = false
            var hops = 0
            while (true) {
                if (cursor >= length) throw IllegalArgumentException("Truncated DNS name")
                val size = bytes[cursor].toInt() and 0xFF
                if (size == 0) {
                    cursor++
                    break
                }
                if (size and 0xC0 == 0xC0) {
                    if (cursor + 1 >= length || ++hops > 32) throw IllegalArgumentException("Bad DNS name pointer")
                    val target = ((size and 0x3F) shl 8) or (bytes[cursor + 1].toInt() and 0xFF)
                    if (!jumped) position = cursor + 2
                    jumped = true
                    cursor = target
                } else {
                    if (cursor + 1 + size > length) throw IllegalArgumentException("Truncated DNS label")
                    labels += String(bytes, cursor + 1, size, Charsets.UTF_8).replace("\\", "\\\\").replace(".", "\\.")
                    cursor += 1 + size
                }
            }
            if (!jumped) position = cursor
            return labels.joinToString(".")
        }

        fun record(): DnsRecord? {
            val name = name()
            val type = u16()
            skip(2)
            val ttl = u32()
            val size = u16()
            val end = position + size
            if (end > length) throw IllegalArgumentException("Truncated DNS record")
            val start = position
            val record = runCatching {
                when (type) {
                    DnsType.A.code, DnsType.AAAA.code ->
                        DnsRecord(name, type, ttl, InetAddress.getByAddress(bytes.copyOfRange(start, end)).hostAddress.orEmpty())
                    DnsType.NS.code, DnsType.CNAME.code, DnsType.PTR.code -> DnsRecord(name, type, ttl, name())
                    DnsType.MX.code -> {
                        val priority = u16()
                        val host = name()
                        DnsRecord(name, type, ttl, "$priority $host", target = host)
                    }
                    DnsType.TXT.code -> {
                        val parts = mutableListOf<String>()
                        while (position < end) {
                            val part = u8()
                            if (part > 0) parts += String(bytes, position, minOf(part, end - position), Charsets.UTF_8)
                            position += part
                        }
                        DnsRecord(name, type, ttl, parts.joinToString(" "), txt = parts)
                    }
                    DnsType.SRV.code -> {
                        val priority = u16()
                        val weight = u16()
                        val port = u16()
                        val host = name()
                        DnsRecord(name, type, ttl, "$host:$port (priority $priority, weight $weight)", target = host, port = port)
                    }
                    DnsType.SOA.code -> {
                        val primary = name()
                        val contact = name()
                        val values = List(5) { u32() }
                        DnsRecord(name, type, ttl, "$primary $contact serial ${values[0]}, refresh ${values[1]}, retry ${values[2]}, expire ${values[3]}, minimum ${values[4]}")
                    }
                    DnsType.CAA.code -> {
                        val flags = u8()
                        val tag = String(bytes, position + 1, u8(), Charsets.US_ASCII)
                        position += tag.length
                        DnsRecord(name, type, ttl, "$flags $tag \"${String(bytes, position, end - position, Charsets.US_ASCII)}\"")
                    }
                    DnsType.DS.code -> {
                        val tag = u16()
                        val algorithm = u8()
                        val digestType = u8()
                        DnsRecord(name, type, ttl, "$tag $algorithm $digestType ${hex(position, end)}")
                    }
                    DnsType.HTTPS.code -> {
                        val priority = u16()
                        val host = name().ifEmpty { "." }
                        DnsRecord(name, type, ttl, "$priority $host ${svcParams(end)}".trim())
                    }
                    else -> DnsRecord(name, type, ttl, hex(start, minOf(end, start + 64)))
                }
            }.getOrNull()
            position = end
            return record
        }

        private fun svcParams(end: Int): String {
            val parts = mutableListOf<String>()
            while (position + 4 <= end) {
                val key = u16()
                val size = u16()
                val start = position
                when (key) {
                    1 -> {
                        val protocols = mutableListOf<String>()
                        while (position < start + size) {
                            val part = u8()
                            protocols += String(bytes, position, part, Charsets.US_ASCII)
                            position += part
                        }
                        parts += "alpn=${protocols.joinToString(",")}"
                    }
                    3 -> parts += "port=${u16()}"
                    4 -> parts += "ipv4hint=" + (0 until size / 4).joinToString(",") { Ip.format(Ip.fromBytes(bytes, start + it * 4)) }
                    5 -> parts += "ech"
                    6 -> parts += "ipv6hint=" + (0 until size / 16).joinToString(",") {
                        InetAddress.getByAddress(bytes.copyOfRange(start + it * 16, start + it * 16 + 16)).hostAddress.orEmpty()
                    }
                    else -> parts += "key$key"
                }
                position = start + size
            }
            return parts.joinToString(" ")
        }

        private fun hex(from: Int, to: Int): String = (from until to).joinToString("") { "%02x".format(bytes[it]) }
    }
}

internal fun ByteArrayOutputStream.u16(value: Int) {
    write(value ushr 8 and 0xFF)
    write(value and 0xFF)
}

data class DnsAnswer(val message: DnsMessage, val server: String, val transport: String, val elapsedMs: Double)

object DnsClient {
    /** Asks [server] over UDP and repeats the question over TCP if the answer did not fit. */
    fun query(server: String, name: String, type: Int, timeoutMs: Int = 2500, binder: NetBinder = NetBinder.Default, port: Int = 53): DnsAnswer {
        val id = Random.nextInt(0, 0x10000)
        val request = DnsCodec.query(id, listOf(name to type))
        val address = InetAddress.getByName(server)
        val started = System.nanoTime()
        binder.openUdp(timeoutMs).use { socket ->
            socket.connect(InetSocketAddress(address, port))
            socket.send(DatagramPacket(request, request.size))
            val buffer = ByteArray(4096)
            while (true) {
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                val message = runCatching { DnsCodec.parse(buffer, packet.length) }.getOrNull() ?: continue
                if (message.id != id || !message.isResponse) continue
                if (!message.truncated) return DnsAnswer(message, server, "UDP", elapsedMs(started))
                break
            }
        }
        val retry = System.nanoTime()
        binder.openTcp(server, port, timeoutMs).use { socket ->
            socket.getOutputStream().write(byteArrayOf((request.size ushr 8).toByte(), request.size.toByte()) + request)
            val input = DataInputStream(socket.getInputStream())
            val response = ByteArray(input.readUnsignedShort())
            input.readFully(response)
            return DnsAnswer(DnsCodec.parse(response), server, "TCP", elapsedMs(retry))
        }
    }

    /** DNS over HTTPS (RFC 8484), for networks that intercept ordinary DNS. */
    fun queryHttps(endpoint: String, name: String, type: Int, timeoutMs: Int = 5000): DnsAnswer {
        val request = DnsCodec.query(0, listOf(name to type))
        val started = System.nanoTime()
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/dns-message")
            connection.setRequestProperty("Accept", "application/dns-message")
            connection.outputStream.use { it.write(request) }
            if (connection.responseCode != 200) throw java.io.IOException("The DNS server answered HTTP ${connection.responseCode}")
            val body = connection.inputStream.use { it.readBytes() }
            return DnsAnswer(DnsCodec.parse(body), endpoint.substringAfter("://").substringBefore('/'), "HTTPS", elapsedMs(started))
        } finally {
            connection.disconnect()
        }
    }

    fun reverse(server: String, address: InetAddress, timeoutMs: Int = 1500, binder: NetBinder = NetBinder.Default): String? = runCatching {
        query(server, Ip.reverseName(address), DnsType.PTR.code, timeoutMs, binder).message.answers
            .firstOrNull { it.type == DnsType.PTR.code }?.target?.trimEnd('.')?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun elapsedMs(started: Long): Double = (System.nanoTime() - started) / 1e6
}
