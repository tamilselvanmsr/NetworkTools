package io.github.tamilselvanmsr.networktools.core.capture

import io.github.tamilselvanmsr.networktools.core.net.DnsCodec
import io.github.tamilselvanmsr.networktools.core.net.DnsMessage
import io.github.tamilselvanmsr.networktools.core.net.DnsType
import java.net.InetAddress
import java.nio.ByteBuffer

/** What the first bytes of a connection give away. */
data class Finding(val service: String, val host: String = "", val detail: String = "")

object Inspector {
    /** Longer greetings than this carry nothing new. */
    const val ENOUGH = 8_192
    private val methods = setOf("GET", "POST", "HEAD", "PUT", "DELETE", "OPTIONS", "PATCH", "CONNECT", "TRACE", "NOTIFY", "SUBSCRIBE", "M-SEARCH", "PROPFIND")
    private val banner = Regex("""^(SSH-\d\.\d-\S+|RTSP/\d|BitTorrent protocol)""")

    /** Names that stand in front of an encrypted server name, so they say nothing about it. */
    private val coverNames = setOf("cloudflare-ech.com")

    /** Null while there is too little to tell. An empty service means that nobody knows this protocol. */
    fun read(bytes: ByteArray): Finding? {
        if (bytes.isEmpty()) return null
        if (bytes[0].toInt() == 0x16) return clientHello(bytes)
        val text = String(bytes, 0, minOf(bytes.size, ENOUGH), Charsets.ISO_8859_1)
        banner.find(text)?.let { return Finding(if (it.value.startsWith("SSH")) "ssh" else if (it.value.startsWith("RTSP")) "rtsp" else "bittorrent", detail = it.value) }
        val method = text.substringBefore(' ')
        if (method.length < 12 && method in methods) {
            val head = text.substringBefore("\r\n\r\n")
            val host = head.lineSequence().drop(1).firstOrNull { it.startsWith("Host:", ignoreCase = true) }?.substringAfter(':')?.trim().orEmpty()
            if (host.isEmpty() && head.length == text.length && bytes.size < ENOUGH) return null
            return Finding("http", host.substringBeforeLast(':', host).takeUnless { it.startsWith("[") }.orEmpty().lowercase(), text.substringBefore("\r\n").substringBeforeLast(" HTTP/").take(300))
        }
        return if (bytes.size < 12 && methods.any { it.startsWith(method) }) null else Finding("")
    }

    /** The name of the server that a TLS client asks for (RFC 6066), which travels unencrypted. */
    private fun clientHello(bytes: ByteArray): Finding? {
        val data = ByteBuffer.wrap(bytes)
        if (bytes.size < 9) return null
        if (bytes[1].toInt() != 3 || bytes[5].toInt() != 1) return Finding("")
        // A record may split the greeting. The parts line up again without the record headers.
        val hello = ByteArray(minOf(bytes.size, ENOUGH))
        var filled = 0
        var at = 0
        while (at + 5 <= bytes.size && bytes[at].toInt() == 0x16) {
            val size = data.getShort(at + 3).toInt() and 0xFFFF
            val part = minOf(size, bytes.size - at - 5, hello.size - filled)
            bytes.copyInto(hello, filled, at + 5, at + 5 + part)
            filled += part
            at += 5 + size
        }
        return runCatching { readHello(ByteBuffer.wrap(hello, 0, filled)) }.getOrElse { if (bytes.size >= ENOUGH) Finding("tls") else null }
    }

    /** Throws where the greeting is not complete yet. */
    private fun readHello(data: ByteBuffer): Finding {
        fun skip(count: Int) {
            data.position(data.position() + count)
        }
        fun u8() = data.get().toInt() and 0xFF
        fun u16() = data.getShort().toInt() and 0xFFFF
        skip(4 + 2 + 32)
        skip(u8())
        skip(u16())
        skip(u8())
        val end = data.position() + 2 + u16()
        var host = ""
        var protocols = emptyList<String>()
        var hidden = false
        while (data.position() + 4 <= end) {
            val type = u16()
            val size = u16()
            val next = data.position() + size
            when (type) {
                0 -> {
                    skip(3)
                    val name = ByteArray(u16())
                    data.get(name)
                    host = String(name, Charsets.US_ASCII).lowercase()
                }
                16 -> {
                    skip(2)
                    val list = mutableListOf<String>()
                    while (data.position() < next) list += ByteArray(u8()).also { data.get(it) }.let { String(it, Charsets.US_ASCII) }
                    protocols = list
                }
                0xFE0D -> hidden = true
            }
            data.position(next)
        }
        if (host in coverNames) host = ""
        return Finding(if (protocols.any { it == "h2" || it.startsWith("http/") }) "https" else "tls", host, listOf(if (protocols.isEmpty()) "" else "Offers ${protocols.joinToString()}", if (hidden) "the server's name is encrypted" else "").filter { it.isNotEmpty() }.joinToString("; "))
    }

    fun dns(bytes: ByteArray): DnsMessage? = runCatching { DnsCodec.parse(bytes) }.getOrNull()

    /** "A example.com" for a question. */
    fun questionOf(message: DnsMessage): String = message.questions.firstOrNull()?.let { "${DnsType.nameOf(it.type)} ${it.name}" }.orEmpty()

    /** What an answer says: the records that were asked for, or why there are none. */
    fun outcomeOf(answer: DnsMessage): String {
        val type = answer.questions.firstOrNull()?.type ?: return answer.rcodeName
        val found = answer.answers.filter { it.type == type || type == DnsType.ANY.code }
        return when {
            found.isNotEmpty() -> found.take(4).joinToString { it.data.take(60) }
            answer.rcode == 3 -> "No such name"
            answer.rcode != 0 -> answer.rcodeName
            else -> "No ${DnsType.nameOf(type)} record"
        }
    }

    /** A question, and what came of it if this is the answer: "A example.com → 93.184.216.34". */
    fun describe(message: DnsMessage): String = listOf(questionOf(message), if (message.isResponse) outcomeOf(message) else "").filter { it.isNotEmpty() }.joinToString(" → ")

    /** Says that a name does not exist, without asking anyone. */
    fun denial(query: ByteArray): ByteArray? {
        val question = runCatching { DnsCodec.endOfQuestions(query) }.getOrNull() ?: return null
        return query.copyOf(question).also {
            // An answer (0x80) that keeps the "recursion desired" bit, then "recursion available" with the code for "no such name".
            it[2] = (it[2].toInt() and 0x79 or 0x80).toByte()
            it[3] = 0x83.toByte()
            for (index in 6 until 12) it[index] = 0
        }
    }
}

/** Remembers which name led to which address, as DNS answers go by. */
class NameCache(private val capacity: Int = 10_000) {
    private val names = object : LinkedHashMap<InetAddress, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<InetAddress, String>?): Boolean = size > capacity
    }

    @Synchronized
    fun learn(answer: DnsMessage) {
        val asked = answer.questions.firstOrNull()?.name?.lowercase()?.takeIf { it.isNotEmpty() } ?: return
        for (record in answer.answers) {
            if (record.type != DnsType.A.code && record.type != DnsType.AAAA.code) continue
            names[runCatching { InetAddress.getByName(record.data) }.getOrNull() ?: continue] = asked
        }
    }

    @Synchronized
    internal fun put(address: InetAddress, name: String) {
        if (name.isNotEmpty()) names[address] = name
    }

    @Synchronized
    fun of(address: InetAddress): String = names[address].orEmpty()

    @Synchronized
    fun all(): Map<InetAddress, String> = LinkedHashMap(names)
}
