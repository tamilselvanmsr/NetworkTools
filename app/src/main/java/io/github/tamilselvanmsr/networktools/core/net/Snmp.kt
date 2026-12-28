package io.github.tamilselvanmsr.networktools.core.net

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** Just enough SNMP v2c to read a device's description, and a router's table of the devices it knows. */
object Snmp {
    data class SystemInfo(val description: String, val name: String, val location: String, val contact: String, val uptimeSeconds: Long?)

    private data class VarBind(val oid: List<Int>, val type: Int, val value: ByteArray)

    private val sysDescr = oid("1.3.6.1.2.1.1.1.0")
    private val sysUpTime = oid("1.3.6.1.2.1.1.3.0")
    private val sysContact = oid("1.3.6.1.2.1.1.4.0")
    private val sysName = oid("1.3.6.1.2.1.1.5.0")
    private val sysLocation = oid("1.3.6.1.2.1.1.6.0")
    private val arpTable = oid("1.3.6.1.2.1.4.22.1.2")
    private val powerStatus = oid("1.3.6.1.2.1.105.1.1.1.6")
    private val neighbourNames = oid("1.0.8802.1.1.2.1.4.1.1.9")
    private val neighbourDescriptions = oid("1.0.8802.1.1.2.1.4.1.1.10")

    /** The state of a port that powers something. */
    private const val DELIVERS = 3

    /** The question sent by the UDP port scan too. */
    val probe: ByteArray = encode(GET, 1, listOf(sysDescr, sysName, sysLocation, sysContact, sysUpTime))

    fun system(address: String, timeoutMs: Int = 800, binder: NetBinder = NetBinder.Default): SystemInfo? = runCatching {
        binder.openUdp(timeoutMs).use { socket ->
            socket.connect(InetAddress.getByName(address), 161)
            parseSystem(exchange(socket, probe))
        }
    }.getOrNull()

    fun parseSystem(reply: ByteArray): SystemInfo? {
        val values = decode(reply).associate { it.oid to it }
        fun text(oid: List<Int>) = values[oid]?.takeIf { it.type == OCTETS }?.value?.let { String(it, Charsets.UTF_8).trim() }.orEmpty()
        val uptime = values[sysUpTime]?.takeIf { it.type == TIME_TICKS }?.value?.fold(0L) { sum, byte -> (sum shl 8) or (byte.toLong() and 0xFF) }
        return SystemInfo(text(sysDescr).lines().joinToString(" ") { it.trim() }, text(sysName), text(sysLocation), text(sysContact), uptime?.div(100))
            .takeIf { it.description.isNotEmpty() || it.name.isNotEmpty() }
    }

    /** Address to MAC for everything in a router's ARP table, when the router allows reading it. */
    fun arpTable(address: String, timeoutMs: Int = 800, limit: Int = 512, binder: NetBinder = NetBinder.Default): Map<String, String> =
        walk(address, arpTable, timeoutMs, limit, binder).filter { (oid, value) -> oid.size >= arpTable.size + 5 && value.size == 6 }.associate { (oid, value) -> oid.takeLast(4).joinToString(".") to Mac.format(value) }

    /** A port of a switch that gives its power to whatever is plugged in. [neighbour] is what a neighbour on a port of the same number calls itself. */
    data class PoweredPort(val number: Int, val neighbour: String = "")

    /** The ports that deliver power over the cable, as far as a switch tells. */
    fun poweredPorts(address: String, timeoutMs: Int = 800, limit: Int = 256, binder: NetBinder = NetBinder.Default, port: Int = 161): List<PoweredPort> {
        val delivering = walk(address, powerStatus, timeoutMs, limit, binder, port).filter { (_, value) -> value.size == 1 && value[0].toInt() == DELIVERS }.map { it.first.last() }.distinct()
        if (delivering.isEmpty()) return emptyList()
        // Rows are numbered by time, port and neighbour.
        fun neighbours(column: List<Int>) = walk(address, column, timeoutMs, limit, binder, port).filter { it.first.size == column.size + 3 }.associate { (oid, value) -> oid[oid.size - 2] to String(value, Charsets.UTF_8).trim().take(60) }.filterValues { it.isNotEmpty() }
        val names = neighbours(neighbourNames)
        val about = if (delivering.all { it in names }) emptyMap() else neighbours(neighbourDescriptions)
        return delivering.map { PoweredPort(it, names[it] ?: about[it].orEmpty()) }
    }

    /** Every value below [root], one question at a time. Ends at the first one that lies elsewhere or does not move on. */
    private fun walk(address: String, root: List<Int>, timeoutMs: Int, limit: Int, binder: NetBinder, port: Int = 161): List<Pair<List<Int>, ByteArray>> {
        val result = mutableListOf<Pair<List<Int>, ByteArray>>()
        runCatching {
            binder.openUdp(timeoutMs).use { socket ->
                socket.connect(InetAddress.getByName(address), port)
                val seen = HashSet<List<Int>>()
                var next = root
                for (step in 1..limit) {
                    val bind = decode(exchange(socket, encode(GET_NEXT, step, listOf(next)))).firstOrNull() ?: break
                    if (bind.oid.size <= root.size || bind.oid.subList(0, root.size) != root || !seen.add(bind.oid) || bind.type and 0x80 != 0) break
                    result += bind.oid to bind.value
                    next = bind.oid
                }
            }
        }
        return result
    }

    private fun exchange(socket: DatagramSocket, request: ByteArray): ByteArray {
        socket.send(DatagramPacket(request, request.size))
        val buffer = ByteArray(4096)
        val packet = DatagramPacket(buffer, buffer.size)
        socket.receive(packet)
        return buffer.copyOf(packet.length)
    }

    private fun oid(text: String) = text.split('.').map { it.toInt() }

    private const val GET = 0xA0
    private const val GET_NEXT = 0xA1
    private const val OCTETS = 0x04
    private const val TIME_TICKS = 0x43

    private fun encode(kind: Int, requestId: Int, oids: List<List<Int>>): ByteArray {
        val binds = oids.fold(ByteArray(0)) { all, oid -> all + tlv(0x30, tlv(0x06, encodeOid(oid)) + byteArrayOf(5, 0)) }
        val pdu = tlv(kind, integer(requestId) + integer(0) + integer(0) + tlv(0x30, binds))
        return tlv(0x30, integer(1) + tlv(OCTETS, "public".toByteArray()) + pdu)
    }

    private fun integer(value: Int) = tlv(0x02, java.math.BigInteger.valueOf(value.toLong()).toByteArray())

    private fun encodeOid(oid: List<Int>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(oid[0] * 40 + oid[1])
        for (part in oid.drop(2)) {
            var shift = 28
            while (shift > 0 && part ushr shift == 0) shift -= 7
            while (shift >= 0) {
                out.write((part ushr shift and 0x7F) or if (shift > 0) 0x80 else 0)
                shift -= 7
            }
        }
        return out.toByteArray()
    }

    internal fun tlv(tag: Int, value: ByteArray): ByteArray {
        val header = when {
            value.size < 0x80 -> byteArrayOf(tag.toByte(), value.size.toByte())
            value.size < 0x100 -> byteArrayOf(tag.toByte(), 0x81.toByte(), value.size.toByte())
            else -> byteArrayOf(tag.toByte(), 0x82.toByte(), (value.size ushr 8).toByte(), value.size.toByte())
        }
        return header + value
    }

    private class Ber(val bytes: ByteArray, var position: Int, val end: Int) {
        fun next(): Triple<Int, Int, Int> {
            val tag = bytes[position++].toInt() and 0xFF
            var length = bytes[position++].toInt() and 0xFF
            if (length and 0x80 != 0) {
                val count = length and 0x7F
                length = 0
                repeat(count) { length = (length shl 8) or (bytes[position++].toInt() and 0xFF) }
            }
            val start = position
            position += length
            require(length >= 0 && position <= end)
            return Triple(tag, start, position)
        }

        fun enter(): Ber = next().let { Ber(bytes, it.second, it.third) }
    }

    private fun decode(bytes: ByteArray): List<VarBind> {
        val message = Ber(bytes, 0, bytes.size).enter()
        message.next()
        message.next()
        val pdu = message.enter()
        pdu.next()
        val status = pdu.next().let { bytes[it.second].toInt() }
        pdu.next()
        if (status != 0) return emptyList()
        val list = pdu.enter()
        val result = mutableListOf<VarBind>()
        while (list.position < list.end) {
            val bind = list.enter()
            val name = bind.next()
            val value = bind.next()
            result += VarBind(decodeOid(bytes, name.second, name.third), value.first, bytes.copyOfRange(value.second, value.third))
        }
        return result
    }

    private fun decodeOid(bytes: ByteArray, start: Int, end: Int): List<Int> {
        val first = bytes[start].toInt() and 0xFF
        val result = mutableListOf(first / 40, first % 40)
        var value = 0
        for (index in start + 1 until end) {
            val byte = bytes[index].toInt() and 0xFF
            value = (value shl 7) or (byte and 0x7F)
            if (byte and 0x80 == 0) {
                result += value
                value = 0
            }
        }
        return result
    }
}
