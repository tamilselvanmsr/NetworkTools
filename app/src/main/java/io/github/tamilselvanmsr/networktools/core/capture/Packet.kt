package io.github.tamilselvanmsr.networktools.core.capture

import java.nio.ByteBuffer

/** Protocol numbers of the IP header. */
object Proto {
    const val ICMP = 1
    const val TCP = 6
    const val UDP = 17
    const val ICMP6 = 58

    fun nameOf(number: Int): String = when (number) {
        ICMP -> "ICMP"
        2 -> "IGMP"
        TCP -> "TCP"
        UDP -> "UDP"
        41 -> "IPv6"
        47 -> "GRE"
        50 -> "ESP"
        51 -> "AH"
        ICMP6 -> "ICMPv6"
        132 -> "SCTP"
        else -> "Protocol $number"
    }
}

object TcpFlag {
    const val FIN = 0x01
    const val SYN = 0x02
    const val RST = 0x04
    const val PSH = 0x08
    const val ACK = 0x10
    const val URG = 0x20

    fun namesOf(flags: Int): List<String> = listOf("FIN" to FIN, "SYN" to SYN, "RST" to RST, "PSH" to PSH, "ACK" to ACK, "URG" to URG).filter { flags and it.second != 0 }.map { it.first }
}

/** The one's complement sum that IP, TCP, UDP and ICMP share. */
internal object Checksum {
    fun add(sum: Long, data: ByteBuffer, from: Int, to: Int): Long {
        var total = sum
        var at = from
        while (at + 8 <= to) {
            val words = data.getLong(at)
            total += (words ushr 32) + (words and 0xFFFFFFFFL)
            at += 8
        }
        if (at + 4 <= to) {
            total += data.getInt(at).toLong() and 0xFFFFFFFFL
            at += 4
        }
        if (at + 2 <= to) {
            total += data.getShort(at).toLong() and 0xFFFF
            at += 2
        }
        if (at < to) total += (data.get(at).toLong() and 0xFF) shl 8
        return total
    }

    fun finish(sum: Long): Int {
        var total = (sum ushr 32) + (sum and 0xFFFFFFFFL)
        while (total ushr 16 != 0L) total = (total ushr 16) + (total and 0xFFFF)
        return total.toInt().inv() and 0xFFFF
    }
}

/** Reads the headers of an IP packet where it lies. One instance serves packet after packet. */
class PacketView {
    lateinit var data: ByteBuffer
        private set
    var start = 0
        private set
    /** Where the captured part ends. */
    var end = 0
        private set
    /** What the packet measures according to its own header, which a capture may have cut short. */
    var length = 0
        private set
    var ipv6 = false
        private set
    var protocol = 0
        private set
    var hopLimit = 0
        private set
    var transport = 0
        private set
    var payload = 0
        private set
    var fragment = false
        private set
    /** For ICMP echoes both ports hold the identifier. */
    var sourcePort = 0
        private set
    var targetPort = 0
        private set
    var sequence = 0
        private set
    var acknowledgment = 0
        private set
    var flags = 0
        private set
    var window = 0
        private set
    val payloadSize: Int get() = end - payload
    /** The payload's full size, even if the capture holds less of it. */
    val payloadLength: Int get() = maxOf(0, start + length - payload)
    val addressSize: Int get() = if (ipv6) 16 else 4
    val sourceAt: Int get() = start + if (ipv6) 8 else 12
    val targetAt: Int get() = start + if (ipv6) 24 else 16

    fun source(): ByteArray = address(sourceAt)

    fun target(): ByteArray = address(targetAt)

    private fun address(at: Int): ByteArray = ByteArray(addressSize) { data.get(at + it) }

    /** False if this is no IP packet or its headers are incomplete. [data] must be big-endian. */
    fun read(data: ByteBuffer, start: Int, limit: Int): Boolean {
        this.data = data
        this.start = start
        fragment = false
        sourcePort = 0
        targetPort = 0
        flags = 0
        if (limit - start < 20) return false
        val version = data.get(start).toInt() ushr 4 and 0xF
        if (version == 4) {
            ipv6 = false
            val header = (data.get(start).toInt() and 0xF) * 4
            length = u16(start + 2)
            // Zero stands for "too large to say", as segmentation offloading leaves it.
            if (length == 0) length = limit - start
            if (header < 20 || length < header || start + header > limit) return false
            protocol = u8(start + 9)
            hopLimit = u8(start + 8)
            transport = start + header
            fragment = u16(start + 6) and 0x3FFF != 0
            end = minOf(limit, start + length)
            if (u16(start + 6) and 0x1FFF != 0) {
                payload = transport
                return true
            }
        } else if (version == 6) {
            if (limit - start < 40) return false
            ipv6 = true
            length = 40 + u16(start + 4)
            hopLimit = u8(start + 7)
            end = minOf(limit, start + length)
            var next = u8(start + 6)
            var at = start + 40
            // Options that sit between the header and the transport protocol.
            while (next == 0 || next == 43 || next == 44 || next == 51 || next == 60) {
                if (at + 8 > end) return false
                val following = u8(at)
                if (next == 44) {
                    fragment = true
                    if (u16(at + 2) and 0xFFF8 != 0) {
                        protocol = following
                        transport = at + 8
                        payload = transport
                        return true
                    }
                    at += 8
                } else {
                    at += if (next == 51) (u8(at + 1) + 2) * 4 else (u8(at + 1) + 1) * 8
                }
                next = following
            }
            protocol = next
            transport = at
        } else {
            return false
        }
        payload = transport
        when (protocol) {
            Proto.TCP -> {
                if (transport + 20 > end) return false
                sourcePort = u16(transport)
                targetPort = u16(transport + 2)
                sequence = data.getInt(transport + 4)
                acknowledgment = data.getInt(transport + 8)
                val header = (u8(transport + 12) ushr 4) * 4
                flags = u8(transport + 13)
                window = u16(transport + 14)
                if (header < 20) return false
                payload = minOf(end, transport + header)
            }
            Proto.UDP -> {
                if (transport + 8 > end) return false
                sourcePort = u16(transport)
                targetPort = u16(transport + 2)
                payload = transport + 8
            }
            Proto.ICMP, Proto.ICMP6 -> {
                if (transport + 8 > end) return false
                if (isEcho) {
                    sourcePort = u16(transport + 4)
                    targetPort = sourcePort
                    sequence = u16(transport + 6)
                }
                payload = transport + 8
            }
        }
        return true
    }

    /** The payload, as far as it was captured. */
    fun contents(): ByteArray = ByteArray(payloadSize) { data.get(payload + it) }

    val icmpType: Int get() = u8(transport)
    val icmpCode: Int get() = u8(transport + 1)
    val isEchoRequest: Boolean get() = icmpType == if (protocol == Proto.ICMP) 8 else 128
    private val isEcho: Boolean get() = isEchoRequest || icmpType == if (protocol == Proto.ICMP) 0 else 129

    fun u8(at: Int): Int = data.get(at).toInt() and 0xFF

    fun u16(at: Int): Int = data.getShort(at).toInt() and 0xFFFF

    /** The value of a TCP option, or -1. Only the numbers that a SYN carries are of interest. */
    fun tcpOption(kind: Int): Int {
        var at = transport + 20
        while (at < payload) {
            val found = u8(at)
            if (found == 0) return -1
            if (found == 1) {
                at++
                continue
            }
            if (at + 1 >= payload) return -1
            val size = u8(at + 1)
            if (size < 2 || at + size > payload) return -1
            if (found == kind) return if (size == 3) u8(at + 2) else if (size == 4) u16(at + 2) else 0
            at += size
        }
        return -1
    }

    companion object {
        const val OPTION_SEGMENT_SIZE = 2
        const val OPTION_WINDOW_SCALE = 3
    }
}

/** Writes packets that look as if they came from [source]. Everything that stays the same between two of them is worked out once. */
internal class Envelope(private val source: ByteArray, private val sourcePort: Int, private val target: ByteArray, private val targetPort: Int, private val protocol: Int) {
    private val ipv6 = source.size == 16
    private val ipHeader = if (ipv6) 40 else 20
    /** How much room to leave in front of the payload. */
    val headers = ipHeader + if (protocol == Proto.TCP) 20 else 8
    private val pseudo: Long = ByteBuffer.wrap(source + target).let { Checksum.add(protocol.toLong(), it, 0, it.capacity()) }
    private var identifier = 0

    /** Completes a TCP packet whose [payload] bytes already sit behind [headers] and the [options]. */
    fun tcp(data: ByteBuffer, sequence: Int, acknowledgment: Int, flags: Int, window: Int, payload: Int, options: ByteArray? = null) {
        val header = 20 + (options?.size ?: 0)
        val at = ipHeader
        data.clear()
        data.putShort(at, sourcePort.toShort()).putShort(at + 2, targetPort.toShort()).putInt(at + 4, sequence).putInt(at + 8, acknowledgment)
        data.put(at + 12, (header / 4 shl 4).toByte()).put(at + 13, flags.toByte()).putShort(at + 14, window.toShort()).putInt(at + 16, 0)
        options?.forEachIndexed { index, byte -> data.put(at + 20 + index, byte) }
        finish(data, header + payload, at + 16)
    }

    fun udp(data: ByteBuffer, payload: Int) {
        val at = ipHeader
        data.clear()
        data.putShort(at, sourcePort.toShort()).putShort(at + 2, targetPort.toShort()).putShort(at + 4, (8 + payload).toShort()).putShort(at + 6, 0)
        finish(data, 8 + payload, at + 6)
    }

    /** [rest] is what follows type, code and checksum: the identifier and sequence number of an echo. */
    fun icmp(data: ByteBuffer, type: Int, code: Int, rest: Int, payload: Int) {
        val at = ipHeader
        data.clear()
        data.put(at, type.toByte()).put(at + 1, code.toByte()).putShort(at + 2, 0).putInt(at + 4, rest)
        finish(data, 8 + payload, at + 2)
    }

    private fun finish(data: ByteBuffer, size: Int, checksumAt: Int) {
        val end = ipHeader + size
        // ICMP for IPv4 is the one that leaves the addresses out.
        val sum = Checksum.finish(Checksum.add(if (protocol == Proto.ICMP) 0 else pseudo + size, data, ipHeader, end))
        data.putShort(checksumAt, (if (sum == 0 && protocol == Proto.UDP) 0xFFFF else sum).toShort())
        if (ipv6) {
            data.putInt(0, 0x60000000).putShort(4, size.toShort()).put(6, protocol.toByte()).put(7, 64)
            for (index in 0 until 16) data.put(8 + index, source[index]).put(24 + index, target[index])
        } else {
            data.putShort(0, 0x4500).putShort(2, end.toShort()).putShort(4, (++identifier).toShort()).putShort(6, 0x4000).put(8, 64).put(9, protocol.toByte()).putShort(10, 0)
            for (index in 0 until 4) data.put(12 + index, source[index]).put(16 + index, target[index])
            data.putShort(10, Checksum.finish(Checksum.add(0, data, 0, 20)).toShort())
        }
        data.position(0).limit(end)
    }

    companion object {
        /** What a router says about a packet that cannot be delivered, so that the app gives up at once instead of waiting. */
        fun unreachable(refused: PacketView, into: ByteBuffer) {
            val quoted = minOf(refused.end - refused.start, 200)
            val envelope = Envelope(refused.target(), 0, refused.source(), 0, if (refused.ipv6) Proto.ICMP6 else Proto.ICMP)
            for (index in 0 until quoted) into.put(envelope.headers + index, refused.data.get(refused.start + index))
            // Behind a port, nobody listens. A ping knows no ports, and "filtered" is what has happened to it.
            val isPing = refused.protocol == Proto.ICMP || refused.protocol == Proto.ICMP6
            if (refused.ipv6) envelope.icmp(into, 1, if (isPing) 1 else 4, 0, quoted) else envelope.icmp(into, 3, if (isPing) 13 else 3, 0, quoted)
        }
    }
}
