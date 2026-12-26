package io.github.tamilselvanmsr.networktools.core.capture

import io.github.tamilselvanmsr.networktools.core.net.DnsType
import io.github.tamilselvanmsr.networktools.core.net.Mac
import java.net.InetAddress
import java.nio.ByteBuffer

/** One protocol inside a packet, with its fields and the bytes it covers. */
data class Layer(val title: String, val fields: List<Pair<String, String>>, val from: Int, val to: Int)

/** A packet in one line. */
data class PacketSummary(val protocol: String, val source: String, val target: String, val info: String)

/** Explains packets to people. */
object Dissector {
    private class Open(val packet: CapturedPacket) {
        val data: ByteBuffer = ByteBuffer.wrap(packet.bytes)
        val view = PacketView()
        val start = LinkType.ipStart(packet.link, data, packet.bytes.size)
        val isIp = start >= 0 && view.read(data, start, packet.bytes.size)

        fun payload(): ByteArray = packet.bytes.copyOfRange(view.payload, view.end)
    }

    fun summary(packet: CapturedPacket): PacketSummary {
        val open = Open(packet)
        val view = open.view
        if (!open.isIp) return if (isArp(open)) arp(open) else PacketSummary("Other", "", "", "${packet.length} bytes that are no IP packet")
        val source = text(view.source())
        val target = text(view.target())
        fun line(protocol: String, info: String) = PacketSummary(protocol, source, target, info)
        if (view.fragment) return line(if (view.ipv6) "IPv6" else "IPv4", "Part of a larger packet")
        return when (view.protocol) {
            Proto.TCP -> {
                val flags = TcpFlag.namesOf(view.flags)
                val size = view.payloadLength
                val application = if (view.payloadSize > 0) application(open) else null
                application?.let { line(it.first, it.second) } ?: line("TCP", flags.joinToString(" ") + if (size > 0) " · $size bytes" else "")
            }
            Proto.UDP -> application(open)?.let { line(it.first, it.second) } ?: line("UDP", "${view.payloadLength} bytes")
            Proto.ICMP, Proto.ICMP6 -> line(Proto.nameOf(view.protocol), icmpText(view))
            else -> line(Proto.nameOf(view.protocol), "${view.payloadLength} bytes")
        }
    }

    /** Protocol and meaning of the payload, where they are known. */
    private fun application(open: Open): Pair<String, String>? {
        val view = open.view
        val bytes = open.payload()
        fun on(vararg ports: Int) = view.sourcePort in ports || view.targetPort in ports
        if (view.protocol == Proto.UDP) {
            if (on(53, 5353, 5355)) {
                val message = Inspector.dns(bytes) ?: return null
                val name = if (on(53)) "DNS" else if (on(5353)) "mDNS" else "LLMNR"
                val question = Inspector.questionOf(message)
                if (!message.isResponse) return name to "Asks for $question"
                val answers = message.answers.take(3).joinToString { it.data.take(60) }
                return name to listOf(question.ifEmpty { "Announces" }, answers.ifEmpty { Inspector.outcomeOf(message) }).joinToString(" → ")
            }
            if (on(443, 80, 8443) && bytes.isNotEmpty()) return "QUIC" to quicText(bytes)
            if (on(1900)) return "SSDP" to String(bytes, Charsets.ISO_8859_1).substringBefore("\r\n").take(80)
            if (on(123)) return "NTP" to if (view.targetPort == 123) "Asks for the time" else "Tells the time"
            if (on(67, 68)) return "DHCP" to "Address assignment"
            return null
        }
        tlsText(bytes)?.let { return "TLS" to it }
        val first = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1).substringBefore("\r\n")
        if (first.startsWith("HTTP/1.") || Regex("^[A-Z-]{3,9} \\S+ HTTP/1").containsMatchIn(first)) return "HTTP" to first.take(120)
        if (first.startsWith("SSH-")) return "SSH" to first
        return null
    }

    private fun quicText(bytes: ByteArray): String {
        val first = bytes[0].toInt() and 0xFF
        if (first and 0x80 == 0) return "Encrypted · ${bytes.size} bytes"
        val second = bytes.size > 5 && ByteBuffer.wrap(bytes).getInt(1) == 0x6b3343cf
        val kinds = if (second) listOf("Retry", "Initial", "0-RTT", "Handshake") else listOf("Initial", "0-RTT", "Handshake", "Retry")
        return "${kinds[first ushr 4 and 3]} · ${bytes.size} bytes"
    }

    private val handshakes = mapOf(1 to "Client hello", 2 to "Server hello", 4 to "New session ticket", 8 to "Encrypted extensions", 11 to "Certificate", 12 to "Server key exchange", 14 to "Server hello done", 15 to "Certificate verify", 16 to "Client key exchange", 20 to "Finished")

    /** Null if these bytes do not start with a TLS record. */
    private fun tlsText(bytes: ByteArray): String? {
        if (bytes.size < 6 || bytes[1].toInt() != 3 || bytes[2] !in 0..4) return null
        return when (bytes[0].toInt()) {
            20 -> "Change cipher spec"
            21 -> "Alert"
            22 -> {
                val name = handshakes[bytes[5].toInt()] ?: "Encrypted handshake"
                val host = if (bytes[5].toInt() == 1) Inspector.read(bytes)?.host.orEmpty() else ""
                name + if (host.isNotEmpty()) " · $host" else ""
            }
            23 -> "Application data · ${bytes.size} bytes"
            else -> null
        }
    }

    private fun icmpText(view: PacketView): String {
        val type = view.icmpType
        val code = view.icmpCode
        val echo = "#${view.u16(view.transport + 6)}"
        return if (view.protocol == Proto.ICMP) when (type) {
            0 -> "Ping reply $echo"
            3 -> "Unreachable: " + (listOf("network", "host", "protocol", "port", "packet too large", "source route").getOrNull(code) ?: if (code == 13) "blocked by a filter" else "code $code")
            5 -> "Redirect"
            8 -> "Ping request $echo"
            11 -> "Hop limit reached"
            else -> "Type $type, code $code"
        } else when (type) {
            1 -> "Unreachable: " + (listOf("no route", "blocked by a filter", "beyond scope", "address", "port").getOrNull(code) ?: "code $code")
            2 -> "Packet too large"
            3 -> "Hop limit reached"
            128 -> "Ping request $echo"
            129 -> "Ping reply $echo"
            133 -> "Looks for routers"
            134 -> "Router announces itself"
            135 -> "Looks for a neighbour"
            136 -> "Neighbour answers"
            143 -> "Joins multicast groups"
            else -> "Type $type, code $code"
        }
    }

    /** From the outermost protocol inwards. */
    fun layers(packet: CapturedPacket): List<Layer> {
        val open = Open(packet)
        val view = open.view
        val layers = mutableListOf<Layer>()
        if (open.start > 0) layers += linkLayer(open)
        if (!open.isIp) return if (isArp(open)) layers + arpLayer(open) else layers
        layers += ipLayer(view)
        if (view.fragment && view.payload == view.transport) return layers
        when (view.protocol) {
            Proto.TCP -> layers += tcpLayer(view)
            Proto.UDP -> layers += Layer("User Datagram Protocol", listOf("Source port" to "${view.sourcePort}", "Destination port" to "${view.targetPort}", "Length" to "${view.u16(view.transport + 4)} bytes", "Checksum" to hex(view.u16(view.transport + 6))), view.transport, view.payload)
            Proto.ICMP, Proto.ICMP6 -> layers += Layer(
                if (view.ipv6) "Internet Control Message Protocol v6" else "Internet Control Message Protocol",
                listOf("Meaning" to icmpText(view), "Type" to "${view.icmpType}", "Code" to "${view.icmpCode}", "Checksum" to hex(view.u16(view.transport + 2))) + if (view.sourcePort > 0) listOf("Identifier" to "${view.sourcePort}") else emptyList(),
                view.transport, view.payload,
            )
        }
        if (view.payloadSize > 0) layers += payloadLayer(open)
        return layers
    }

    private fun linkLayer(open: Open): Layer {
        val bytes = open.packet.bytes
        val title = when (open.packet.link) {
            LinkType.ETHERNET -> "Ethernet"
            LinkType.LINUX, LinkType.LINUX_2 -> "Linux cooked capture"
            else -> "Link layer"
        }
        val fields = if (open.packet.link == LinkType.ETHERNET && bytes.size >= 14) listOf("Destination" to Mac.format(bytes, 0), "Source" to Mac.format(bytes, 6), "Type" to hex(open.data.getShort(open.start - 2).toInt() and 0xFFFF)) else emptyList()
        return Layer(title, fields, 0, open.start)
    }

    private fun isArp(open: Open): Boolean = open.packet.link == LinkType.ETHERNET && open.packet.bytes.size >= 42 && open.data.getShort(12).toInt() == 0x0806

    private fun arp(open: Open): PacketSummary {
        val bytes = open.packet.bytes
        val sender = text(bytes.copyOfRange(28, 32))
        val target = text(bytes.copyOfRange(38, 42))
        return PacketSummary("ARP", sender, target, if (bytes[21].toInt() == 1) "Who has $target?" else "$sender is at ${Mac.format(bytes, 22)}")
    }

    private fun arpLayer(open: Open): Layer {
        val bytes = open.packet.bytes
        return Layer(
            "Address Resolution Protocol",
            listOf("Kind" to if (bytes[21].toInt() == 1) "Request" else "Reply", "Sender" to "${text(bytes.copyOfRange(28, 32))} (${Mac.format(bytes, 22)})", "Target" to "${text(bytes.copyOfRange(38, 42))} (${Mac.format(bytes, 32)})"), 14, 42,
        )
    }

    private fun ipLayer(view: PacketView): Layer {
        val common = listOf("Source" to text(view.source()), "Destination" to text(view.target()), "Protocol" to "${Proto.nameOf(view.protocol)} (${view.protocol})", "Total length" to "${view.length} bytes")
        val fields = if (view.ipv6) {
            common + listOf("Hop limit" to "${view.hopLimit}", "Traffic class" to hex((view.data.getInt(view.start) ushr 20) and 0xFF, 2), "Flow label" to hex(view.data.getInt(view.start) and 0xFFFFF, 5))
        } else {
            val fragments = view.u16(view.start + 6)
            val marks = listOf(if (fragments and 0x4000 != 0) "Do not fragment" else "", if (fragments and 0x2000 != 0) "More fragments follow" else "", if (fragments and 0x1FFF != 0) "Starts at byte ${(fragments and 0x1FFF) * 8}" else "").filter { it.isNotEmpty() }
            common + listOf("Time to live" to "${view.hopLimit}", "Type of service" to hex(view.u8(view.start + 1), 2), "Identification" to hex(view.u16(view.start + 4)), "Fragmentation" to marks.joinToString().ifEmpty { "Allowed" }, "Header checksum" to hex(view.u16(view.start + 10)))
        }
        return Layer(if (view.ipv6) "Internet Protocol version 6" else "Internet Protocol version 4", fields, view.start, view.transport)
    }

    private fun tcpLayer(view: PacketView): Layer {
        val options = buildList {
            view.tcpOption(PacketView.OPTION_SEGMENT_SIZE).takeIf { it >= 0 }?.let { add("Largest segment $it bytes") }
            view.tcpOption(PacketView.OPTION_WINDOW_SCALE).takeIf { it >= 0 }?.let { add("Window scale ${1 shl it.coerceAtMost(14)}×") }
            if (view.tcpOption(4) >= 0) add("Selective receipts allowed")
            if (view.tcpOption(5) >= 0) add("Selective receipt")
            if (view.tcpOption(8) >= 0) add("Timestamps")
        }
        return Layer(
            "Transmission Control Protocol",
            listOfNotNull(
                "Source port" to "${view.sourcePort}", "Destination port" to "${view.targetPort}", "Flags" to TcpFlag.namesOf(view.flags).joinToString(), "Sequence number" to unsigned(view.sequence),
                ("Receipt number" to unsigned(view.acknowledgment)).takeIf { view.flags and TcpFlag.ACK != 0 }, "Window" to "${view.window}", "Checksum" to hex(view.u16(view.transport + 16)),
                ("Options" to options.joinToString("\n")).takeIf { options.isNotEmpty() }, "Contents" to "${view.payloadLength} bytes",
            ),
            view.transport, view.payload,
        )
    }

    private fun payloadLayer(open: Open): Layer {
        val view = open.view
        val bytes = open.payload()
        val kind = application(open)
        val fields = when (kind?.first) {
            "DNS", "mDNS", "LLMNR" -> Inspector.dns(bytes)?.let { message ->
                listOf("Kind" to if (message.isResponse) "Answer" else "Question", "Number" to hex(message.id), "Result" to if (message.isResponse) message.rcodeName else "") +
                    message.questions.map { "Question" to "${DnsType.nameOf(it.type)} ${it.name}" } + message.all.take(24).map { it.typeName to "${it.name}\n${it.data.take(300)}" }
            }.orEmpty()
            "TLS" -> listOf("Record" to kind.second, "Version" to "TLS 1.${maxOf(0, bytes[2] - 1)} record") + (if (bytes[0].toInt() == 22 && bytes[5].toInt() == 1) Inspector.read(bytes)?.let { listOf("Server name" to it.host, "Details" to it.detail) } else null).orEmpty()
            "HTTP" -> String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1).substringBefore("\r\n\r\n").split("\r\n").mapIndexed { index, line -> if (index == 0) "Start" to line else line.substringBefore(':') to line.substringAfter(':', "").trim() }
            "QUIC" -> listOf("Packet" to kind.second) + if (bytes.size > 6 && bytes[0].toInt() and 0x80 != 0) listOf("Version" to hex(open.data.getInt(view.payload + 1), 8), "Connection" to idText(bytes, 5)) else emptyList()
            else -> kind?.let { listOf("Contents" to it.second) } ?: listOf("Size" to "${view.payloadLength} bytes")
        }
        return Layer(kind?.first ?: "Contents", fields.filter { it.second.isNotEmpty() }, view.payload, view.end)
    }

    private fun idText(bytes: ByteArray, at: Int): String {
        val size = minOf(bytes[at].toInt() and 0xFF, bytes.size - at - 1, 20)
        return (0 until size).joinToString("") { "%02x".format(bytes[at + 1 + it]) }
    }

    private fun text(address: ByteArray): String = InetAddress.getByAddress(address).hostAddress.orEmpty()

    private fun hex(value: Int, digits: Int = 4): String = "0x%0${digits}x".format(value)

    private fun unsigned(value: Int): String = (value.toLong() and 0xFFFFFFFFL).toString()
}

/** Rows of a hex view: position, bytes and what they are as text. */
fun ByteArray.hexRow(row: Int, width: Int): Triple<String, String, String> {
    val from = row * width
    val part = copyOfRange(from, minOf(size, from + width))
    return Triple("%04x".format(from), part.joinToString(" ") { "%02x".format(it) }.padEnd(width * 3 - 1), part.map { byte -> (byte.toInt() and 0xFF).let { if (it in 0x20..0x7E) it.toChar() else '·' } }.joinToString(""))
}
