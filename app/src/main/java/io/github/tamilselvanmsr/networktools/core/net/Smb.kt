package io.github.tamilselvanmsr.networktools.core.net

import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads what a Windows or Samba host says about itself while a session is being negotiated: its name, domain,
 * OS build and SMB version. It stops before authenticating, so it never logs in or tries a password.
 */
object Smb {
    data class Info(val dialect: String, val signingRequired: Boolean, val computer: String, val domain: String, val dnsName: String, val osVersion: String)

    fun probe(host: String, port: Int = 445, timeoutMs: Int = 2000, binder: NetBinder = NetBinder.Default): Info? = runCatching {
        binder.openTcp(host, port, timeoutMs).use { socket ->
            val input = DataInputStream(socket.getInputStream())
            socket.getOutputStream().write(frame(header(0, 0) + negotiate()))
            val first = read(input)
            if (first.size < 72 || first[0] != 0xFE.toByte()) return null
            val answer = ByteBuffer.wrap(first).order(ByteOrder.LITTLE_ENDIAN)
            val security = answer.getShort(66).toInt()
            val dialect = when (val code = answer.getShort(68).toInt() and 0xFFFF) {
                0x0202 -> "SMB 2.0.2"
                0x0210 -> "SMB 2.1"
                0x0300 -> "SMB 3.0"
                // The newest one this probe offers; servers with 3.1.1 settle for it too.
                0x0302 -> "SMB 3.0.2 or newer"
                0x0311 -> "SMB 3.1.1"
                else -> "SMB 0x%04x".format(code)
            }
            socket.getOutputStream().write(frame(header(1, 1) + sessionSetup()))
            val challenge = parseChallenge(runCatching { read(input) }.getOrDefault(ByteArray(0)))
            Info(dialect, security and 2 != 0, challenge[1].orEmpty(), challenge[2].orEmpty(), challenge[3].orEmpty(), challenge[0].orEmpty())
        }
    }.getOrNull()

    private fun frame(body: ByteArray) = byteArrayOf(0, (body.size ushr 16).toByte(), (body.size ushr 8).toByte(), body.size.toByte()) + body

    private fun read(input: DataInputStream): ByteArray {
        val size = input.readInt() and 0xFFFFFF
        require(size in 1..65_536)
        return ByteArray(size).also { input.readFully(it) }
    }

    private fun header(command: Int, messageId: Long): ByteArray = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).apply {
        put(byteArrayOf(0xFE.toByte(), 'S'.code.toByte(), 'M'.code.toByte(), 'B'.code.toByte()))
        putShort(64)
        putShort(1)
        putInt(0)
        putShort(command.toShort())
        putShort(31)
        putInt(0)
        putInt(0)
        putLong(messageId)
    }.array()

    private fun negotiate(): ByteArray {
        val dialects = shortArrayOf(0x0202, 0x0210, 0x0300, 0x0302)
        return ByteBuffer.allocate(36 + dialects.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(36)
            putShort(dialects.size.toShort())
            putShort(1)
            putShort(0)
            putInt(0)
            val id = java.util.UUID.randomUUID()
            putLong(id.mostSignificantBits)
            putLong(id.leastSignificantBits)
            putLong(0)
            dialects.forEach { putShort(it) }
        }.array()
    }

    private fun sessionSetup(): ByteArray {
        val ntlm = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("NTLMSSP\u0000".toByteArray())
            putInt(1)
            putInt(0xE2088297.toInt())
        }.array()
        val mechanism = byteArrayOf(0x2B, 6, 1, 4, 1, 0x82.toByte(), 0x37, 2, 2, 0x0A)
        val spnego = byteArrayOf(0x2B, 6, 1, 5, 5, 2)
        val inner = Snmp.tlv(0x30, Snmp.tlv(0xA0, Snmp.tlv(0x30, Snmp.tlv(6, mechanism))) + Snmp.tlv(0xA2, Snmp.tlv(4, ntlm)))
        val token = Snmp.tlv(0x60, Snmp.tlv(6, spnego) + Snmp.tlv(0xA0, inner))
        return ByteBuffer.allocate(24 + token.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(25)
            put(0)
            put(1)
            putInt(0)
            putInt(0)
            putShort((64 + 24).toShort())
            putShort(token.size.toShort())
            putLong(0)
            put(token)
        }.array()
    }

    /** Keys 1..3 are the computer, domain and DNS names of the NTLM challenge; key 0 is the OS version. */
    internal fun parseChallenge(bytes: ByteArray): Map<Int, String> {
        val marker = "NTLMSSP\u0000".toByteArray()
        val start = (0..bytes.size - marker.size).firstOrNull { offset -> marker.indices.all { bytes[offset + it] == marker[it] } } ?: return emptyMap()
        val data = ByteBuffer.wrap(bytes, start, bytes.size - start).slice().order(ByteOrder.LITTLE_ENDIAN)
        if (data.remaining() < 56 || data.getInt(8) != 2) return emptyMap()
        val result = HashMap<Int, String>()
        val major = data.get(48).toInt() and 0xFF
        val build = data.getShort(50).toInt() and 0xFFFF
        if (major > 0) result[0] = "$major.${data.get(49).toInt() and 0xFF}.$build"
        var offset = data.getInt(44)
        val end = minOf(offset + (data.getShort(40).toInt() and 0xFFFF), data.limit())
        while (offset + 4 <= end) {
            val id = data.getShort(offset).toInt()
            val size = data.getShort(offset + 2).toInt() and 0xFFFF
            if (id == 0 || offset + 4 + size > end) break
            if (id in 1..4) {
                val text = ByteArray(size) { data.get(offset + 4 + it) }
                result[if (id == 4) 5 else id] = String(text, Charsets.UTF_16LE)
            }
            offset += 4 + size
        }
        return result
    }

    /** Windows reports 10.0 for both 10 and 11; only the build number tells them apart. Samba reports 6.1 build 0. */
    fun osName(version: String): String {
        val build = version.substringAfterLast('.').toIntOrNull() ?: return ""
        return when {
            version.startsWith("6.1") && build == 0 -> "Linux or NAS (Samba)"
            build >= 22000 -> "Windows 11 or Server 2025 (build $build)"
            build in setOf(14393, 17763, 20348) -> "Windows 10 or Server (build $build)"
            build >= 10240 -> "Windows 10 (build $build)"
            build in 9200..9600 -> "Windows 8 or Server 2012 (build $build)"
            build in 7600..7601 -> "Windows 7 or Server 2008 R2 (build $build)"
            else -> "Windows (version $version)"
        }
    }
}
