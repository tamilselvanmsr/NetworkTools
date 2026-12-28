package io.github.tamilselvanmsr.networktools.core.net

import java.net.DatagramPacket
import java.net.InetAddress
import java.net.SocketTimeoutException

/** The question that Ubiquiti's access points, radios and switches answer with their name and model. Asking changes nothing on them. */
object Ubiquiti {
    data class Reply(val address: String, val mac: String? = null, val name: String = "", val model: String = "", val firmware: String = "", val ssid: String = "") {
        private val code: String get() = model.uppercase()
        val isCamera: Boolean get() = code.startsWith("UVC")
        val isSwitch: Boolean get() = switches.containsMatchIn(code)
        val isAccessPoint: Boolean get() = access.containsMatchIn(code)

        /** Whether this model is sold with no other way to get its power. Those for the wall socket have a plug of their own. */
        val needsPoe: Boolean get() = isAccessPoint && !plugged.containsMatchIn(code)
    }

    private val access = Regex("^(UAP|U[0-9]|UK-?ULTRA|UWB|UXSDM|UHDIW|UFLHD|UBB|UDMB|E7)|NANOSTATION|NANOBEAM|LITEBEAM|LITEAP|POWERBEAM|ROCKET|BULLET|AIRGRID|NANOBRIDGE")
    private val switches = Regex("^(USW|USF|USL|USC|US-?[0-9]|ES-?[0-9]|EDGESWITCH)")
    private val plugged = Regex("BEACON|EXTENDER|UDMB|EXT$")

    private const val PORT = 10001
    private val questions = listOf(byteArrayOf(1, 0, 0, 0), byteArrayOf(2, 8, 0, 0))

    fun discover(addresses: Collection<InetAddress>, durationMs: Long, binder: NetBinder = NetBinder.Default, port: Int = PORT, isActive: () -> Boolean = { true }, onFound: (Reply) -> Unit) {
        runCatching {
            binder.openUdp(200).use { socket ->
                socket.broadcast = true
                for (address in addresses) for (question in questions) runCatching { socket.send(DatagramPacket(question, question.size, address, port)) }
                val deadline = System.nanoTime() + durationMs * 1_000_000
                val buffer = ByteArray(2048)
                while (System.nanoTime() < deadline && isActive()) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    } catch (_: java.io.IOException) {
                        continue
                    }
                    parse(packet.address.hostAddress.orEmpty(), buffer.copyOf(packet.length))?.let(onFound)
                }
            }
        }
    }

    /** Null for anything that is not a complete reply, such as the question itself. */
    fun parse(address: String, bytes: ByteArray): Reply? {
        if (bytes.size < 8) return null
        fun u8(at: Int) = bytes[at].toInt() and 0xFF
        fun u16(at: Int) = (u8(at) shl 8) or u8(at + 1)
        val isKnown = u8(0) == 1 && u8(1) == 0 || u8(0) == 2 && u8(1) in setOf(6, 9, 11)
        if (!isKnown || u16(2) != bytes.size - 4) return null
        val fields = HashMap<Int, ByteArray>()
        var at = 4
        while (at + 3 <= bytes.size) {
            val (type, size) = u8(at) to u16(at + 1)
            at += 3
            if (at + size > bytes.size) break
            fields.putIfAbsent(type, bytes.copyOfRange(at, at + size))
            at += size
        }
        fun text(type: Int) = fields[type]?.let { String(it, Charsets.UTF_8).trim { char -> char <= ' ' } }.orEmpty()
        val mac = listOf(1, 2).firstNotNullOfOrNull { type -> fields[type]?.takeIf { it.size >= 6 }?.let { Mac.format(it) }?.takeIf(Mac::isUsable) }
        val model = listOf(0x14, 0x15, 0x0C).map(::text).firstOrNull { it.isNotEmpty() }.orEmpty()
        return Reply(address, mac, text(0x0B), model, text(0x16).ifEmpty { text(0x03) }, text(0x0D)).takeIf { it.mac != null || it.name.isNotEmpty() || it.model.isNotEmpty() }
    }
}
