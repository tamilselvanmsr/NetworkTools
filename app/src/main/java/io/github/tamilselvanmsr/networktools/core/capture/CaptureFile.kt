package io.github.tamilselvanmsr.networktools.core.capture

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.concurrent.ArrayBlockingQueue
import kotlin.concurrent.thread

enum class CaptureFormat(val label: String, val extension: String, val summary: String) {
    PCAP("PCAP", "pcap", "The classic format, which every tool reads"),
    PCAPNG("PCAPNG", "pcapng", "Also keeps the app of every packet, its direction and the names behind addresses"),
    ;

    companion object {
        fun of(file: File): CaptureFormat = if (file.extension.equals("pcapng", ignoreCase = true)) PCAPNG else PCAP
    }
}

/** How the packets of a file begin. The numbers are those of tcpdump.org's list. */
object LinkType {
    const val NULL = 0
    const val ETHERNET = 1
    const val RAW = 101
    const val LOOP = 108
    const val LINUX = 113
    const val IPV4 = 228
    const val IPV6 = 229
    const val LINUX_2 = 276

    /** Where the IP header starts, or -1 if there is none. */
    fun ipStart(type: Int, data: ByteBuffer, size: Int): Int {
        fun ip(at: Int, kind: Int): Int = if (kind == 0x0800 || kind == 0x86DD) at else -1
        fun kindAt(at: Int): Int = if (at + 2 <= size) data.getShort(at).toInt() and 0xFFFF else 0
        return when (type) {
            // 12 is what some systems wrote for raw packets before it had a number of its own.
            RAW, IPV4, IPV6, 12 -> 0
            NULL, LOOP -> 4
            LINUX -> ip(16, kindAt(14))
            LINUX_2 -> ip(20, kindAt(0))
            ETHERNET -> {
                var at = 12
                while (kindAt(at) == 0x8100 || kindAt(at) == 0x88A8) at += 4
                ip(at + 2, kindAt(at))
            }
            else -> -1
        }.takeIf { it < size } ?: -1
    }
}

/** Where each packet of a capture is, in arrays that grow in steps, so that a long capture stays affordable. */
class PacketIndex(private val capacity: Int = 400_000) {
    private val places = ArrayList<LongArray>()
    private val times = ArrayList<LongArray>()
    private val lengths = ArrayList<IntArray>()
    private val owners = ArrayList<IntArray>()
    private var filled = 0

    /** How many packets are on disk and may be read. */
    @Volatile var size = 0
        private set

    /** Packets beyond [capacity] are in the file but not listed. */
    @Volatile var unlisted = 0
        private set

    /** @param flow the connection's number, 0 for none */
    @Synchronized
    internal fun add(place: Long, micros: Long, length: Int, flow: Int, outgoing: Boolean, link: Int = LinkType.RAW) {
        if (filled == capacity) {
            unlisted++
            return
        }
        val row = filled % STEP
        if (row == 0) {
            places += LongArray(STEP)
            times += LongArray(STEP)
            lengths += IntArray(STEP)
            owners += IntArray(STEP)
        }
        places.last()[row] = place
        times.last()[row] = micros
        lengths.last()[row] = (link shl 20) or minOf(length, 0xFFFFF)
        owners.last()[row] = if (outgoing) flow else -flow
        filled++
    }

    @Synchronized
    internal fun mark(): Int = filled

    /** Everything up to [mark] may be read from now on. */
    internal fun publish(mark: Int) {
        if (mark > size) size = mark
    }

    @Synchronized
    fun place(number: Int): Long = places[number / STEP][number % STEP]

    @Synchronized
    fun micros(number: Int): Long = times[number / STEP][number % STEP]

    @Synchronized
    fun length(number: Int): Int = lengths[number / STEP][number % STEP] and 0xFFFFF

    @Synchronized
    fun link(number: Int): Int = lengths[number / STEP][number % STEP] ushr 20

    @Synchronized
    private fun owner(number: Int): Int = owners[number / STEP][number % STEP]

    fun flow(number: Int): Int = kotlin.math.abs(owner(number))

    fun isOutgoing(number: Int): Boolean = owner(number) >= 0

    /** The packets of some connections, or of all. */
    @Synchronized
    fun select(from: Int = 0, wanted: ((flow: Int) -> Boolean)? = null): IntArray {
        val end = size
        if (wanted == null) return IntArray(maxOf(0, end - from)) { from + it }
        val result = IntArray(maxOf(0, end - from))
        var count = 0
        for (number in from until end) if (wanted(kotlin.math.abs(owners[number / STEP][number % STEP]))) result[count++] = number
        return result.copyOf(count)
    }

    private companion object {
        const val STEP = 4096
    }
}

/** A packet as it lies in a file. [length] is its full size, of which [bytes] may hold less. */
class CapturedPacket(val bytes: ByteArray, val length: Int, val link: Int)

/** Something whose packets can be looked at: a finished file or a capture under way. */
interface PacketSource {
    val packets: PacketIndex

    fun read(number: Int): CapturedPacket?
}

/**
 * Writes packets while they pass by. Filling a block of memory happens on the caller's thread and writing it to the
 * disk on another one, so that a slow disk does not hold up the network.
 *
 * @param snapLength how many bytes to keep of each packet
 * @param limit the size at which the file is full
 */
class CaptureWriter(val file: File, private val format: CaptureFormat, private val snapLength: Int, private val software: String, private val system: String, private val limit: Long) : PacketSink, PacketSource, Closeable {
    private class Block {
        val data: ByteBuffer = ByteBuffer.allocateDirect(BLOCK).order(ByteOrder.LITTLE_ENDIAN)
        var mark = 0
    }

    override val packets = PacketIndex()
    private val output = RandomAccessFile(file, "rw").apply { setLength(0) }
    private val reader = PacketReader(file)
    private val idle = ArrayBlockingQueue<Block>(BLOCKS)
    private val full = ArrayBlockingQueue<Block>(BLOCKS + 1)
    private var block = Block()
    private val apps = HashMap<Int, Int>()
    @Volatile private var problem: IOException? = null
    private var closed = false
    private val worker: Thread

    /** What the file will measure once everything is written. */
    @Volatile var size = 0L
        private set

    /** Packets that came after the file was full. */
    @Volatile var missed = 0
        private set
    val isFull: Boolean get() = missed > 0
    val failure: String? get() = problem?.message

    init {
        repeat(BLOCKS - 1) { idle.put(Block()) }
        val data = block.data
        if (format == CaptureFormat.PCAP) {
            data.putInt(0xA1B2C3D4.toInt()).putShort(2).putShort(4).putInt(0).putInt(0).putInt(0x40000).putInt(LinkType.RAW)
        } else {
            section(0x0A0D0D0A) {
                it.putInt(0x1A2B3C4D).putShort(1).putShort(0).putLong(-1)
                option(it, 3, system.toByteArray())
                option(it, 4, software.toByteArray())
                it.putInt(0)
            }
            describeApp(null)
        }
        size = data.position().toLong()
        worker = thread(name = "capture-writer", isDaemon = true) { writeBlocks() }
    }

    private fun writeBlocks() {
        while (true) {
            val next = full.take()
            if (next.data.limit() == 0) break
            try {
                while (next.data.hasRemaining()) output.channel.write(next.data)
                packets.publish(next.mark)
            } catch (error: IOException) {
                problem = error
            }
            next.data.clear()
            idle.put(next)
        }
        runCatching { output.close() }
    }

    /** Hands the filled block to the other thread. */
    private fun turnOver() {
        if (block.data.position() == 0) return
        block.mark = packets.mark()
        block.data.flip()
        full.put(block)
        block = idle.take()
    }

    /** Makes everything so far readable. */
    @Synchronized
    fun flush() {
        if (!closed) turnOver()
    }

    @Synchronized
    override fun packet(data: ByteBuffer, size: Int, flow: Flow?, outgoing: Boolean, micros: Long) {
        if (closed) return
        if (this.size > limit || problem != null) {
            missed++
            return
        }
        val kept = minOf(size, snapLength)
        if (block.data.remaining() < kept + 1024) turnOver()
        val app = if (format == CaptureFormat.PCAPNG) apps[flow?.app?.uid ?: -1] ?: describeApp(flow?.app) else 0
        val start = block.data.position()
        packets.add(this.size, micros, size, flow?.id ?: 0, outgoing)
        val target = block.data
        if (format == CaptureFormat.PCAP) {
            target.putInt((micros / 1_000_000).toInt()).putInt((micros % 1_000_000).toInt()).putInt(kept).putInt(size)
            copy(data, kept, target)
        } else {
            section(6) {
                it.putInt(app).putInt((micros ushr 32).toInt()).putInt(micros.toInt()).putInt(kept).putInt(size)
                copy(data, kept, it)
                pad(it, kept)
                it.putShort(2).putShort(4).putInt(if (outgoing) 2 else 1).putInt(0)
            }
        }
        this.size += block.data.position() - start
    }

    private fun copy(from: ByteBuffer, size: Int, to: ByteBuffer) {
        val part = from.duplicate()
        part.limit(size).position(0)
        to.put(part)
    }

    /** Pcapng has no field for an app, but one for the interface a packet came from. Wireshark shows it as a column. */
    private fun describeApp(app: FlowApp?): Int {
        val number = apps.size
        apps[app?.uid ?: -1] = number
        val start = block.data.position()
        section(1) {
            it.putShort(LinkType.RAW.toShort()).putShort(0).putInt(0x40000)
            option(it, 2, (app?.packageName?.ifEmpty { app.label } ?: "unknown").toByteArray())
            option(it, 3, (app?.label ?: "Unknown app").toByteArray())
            it.putShort(9).putShort(1).put(6).put(0).put(0).put(0)
            it.putInt(0)
        }
        size += block.data.position() - start
        return number
    }

    private fun section(type: Int, content: (ByteBuffer) -> Unit) {
        val data = block.data
        val start = data.position()
        data.putInt(type).putInt(0)
        content(data)
        val length = data.position() - start + 4
        data.putInt(length)
        data.putInt(start + 4, length)
    }

    private fun option(data: ByteBuffer, code: Int, value: ByteArray) {
        val kept = value.copyOf(minOf(value.size, 200))
        data.putShort(code.toShort()).putShort(kept.size.toShort()).put(kept)
        pad(data, kept.size)
    }

    private fun pad(data: ByteBuffer, size: Int) = repeat(-size and 3) { data.put(0) }

    override fun read(number: Int): CapturedPacket? = if (number < packets.size) reader.read(packets.place(number), packets.link(number)) else null

    override fun close() = finish(emptyMap())

    /** Completes the file. Pcapng also takes the [names] behind addresses. */
    @Synchronized
    fun finish(names: Map<InetAddress, String>) {
        if (closed) return
        if (format == CaptureFormat.PCAPNG && names.isNotEmpty()) {
            for (group in names.entries.chunked(200)) {
                if (block.data.remaining() < 200 * 300) turnOver()
                val start = block.data.position()
                section(4) {
                    for ((address, name) in group) {
                        val bytes = address.address
                        val text = name.toByteArray().let { long -> long.copyOf(minOf(long.size, 255)) }
                        it.putShort(if (bytes.size == 4) 1 else 2).putShort((bytes.size + text.size + 1).toShort()).put(bytes).put(text).put(0)
                        pad(it, bytes.size + text.size + 1)
                    }
                    it.putInt(0)
                }
                size += block.data.position() - start
            }
        }
        turnOver()
        closed = true
        // An empty block tells the other thread to stop.
        full.put(Block().apply { data.limit(0) })
        worker.join(5_000)
    }

    private companion object {
        const val BLOCK = 256 * 1024
        const val BLOCKS = 6
    }
}

/** Reads single packets out of a file, which may still be growing. */
class PacketReader(private val file: File) : Closeable {
    private var input: RandomAccessFile? = null
    private val isNew = CaptureFormat.of(file) == CaptureFormat.PCAPNG
    private var order: ByteOrder = ByteOrder.LITTLE_ENDIAN
    private var modern = isNew

    /** For files from elsewhere, whose name and byte order may differ from what this app writes. */
    internal fun assume(modern: Boolean, order: ByteOrder) {
        this.modern = modern
        this.order = order
    }

    @Synchronized
    fun read(place: Long, link: Int): CapturedPacket? = runCatching {
        val source = input ?: RandomAccessFile(file, "r").also { input = it }
        val header = ByteArray(if (modern) 28 else 16)
        source.seek(place)
        source.readFully(header)
        val fields = ByteBuffer.wrap(header).order(order)
        val simple = modern && fields.getInt(0) == 3
        val captured = if (!modern) fields.getInt(8) else if (simple) minOf(fields.getInt(8), fields.getInt(4) - 16) else fields.getInt(20)
        val length = if (!modern) fields.getInt(12) else if (simple) fields.getInt(8) else fields.getInt(24)
        if (simple) source.seek(place + 12)
        if (captured < 0 || captured > MAX_PACKET) return null
        CapturedPacket(ByteArray(captured).also { source.readFully(it) }, length, link)
    }.getOrNull()

    @Synchronized
    override fun close() {
        input?.close()
        input = null
    }

    internal companion object {
        const val MAX_PACKET = 1 shl 20
    }
}

/** A capture file with its connections worked out. Files of other programs work too, as long as they hold IP packets. */
class CaptureFile private constructor(val file: File, override val packets: PacketIndex, val flows: List<Flow>, private val reader: PacketReader) : PacketSource, Closeable {
    override fun read(number: Int): CapturedPacket? = if (number in 0 until packets.size) reader.read(packets.place(number), packets.link(number)) else null

    override fun close() = reader.close()

    companion object {
        /** @param isActive asked now and then whether anybody still wants the result */
        fun open(file: File, isActive: () -> Boolean = { true }, onProgress: (Float) -> Unit = {}): CaptureFile = RandomAccessFile(file, "r").use { input ->
            val loader = Loader(input.channel, isActive, onProgress)
            loader.load()
            loader.index.publish(loader.index.mark())
            CaptureFile(file, loader.index, loader.finish(), PacketReader(file).apply { assume(loader.modern, loader.order) })
        }
    }

    private class Loader(private val channel: FileChannel, private val isActive: () -> Boolean, private val onProgress: (Float) -> Unit) {
        val index = PacketIndex()
        var modern = false
            private set
        var order: ByteOrder = ByteOrder.LITTLE_ENDIAN
            private set

        private class Interface(val link: Int, val app: FlowApp?, /** What to multiply times with to get microseconds. */ val scale: Double)

        private class Conversation(private val bytes: ByteArray) {
            override fun hashCode(): Int = bytes.contentHashCode()

            override fun equals(other: Any?): Boolean = other is Conversation && other.bytes.contentEquals(bytes)
        }

        private val total = channel.size()
        private val window: ByteBuffer = ByteBuffer.allocate(PacketReader.MAX_PACKET + 64 * 1024)
        private var windowAt = 0L
        private val interfaces = ArrayList<Interface>()
        private val conversations = HashMap<Conversation, Flow>()
        private val names = NameCache()
        private val view = PacketView()

        init {
            window.limit(0)
        }

        /** Makes [size] bytes at [place] available and returns where in [window] they start. -1 at the end of the file. */
        private fun need(place: Long, size: Int): Int {
            if (size < 0 || size > window.capacity() || place + size > total) return -1
            if (place < windowAt || place + size > windowAt + window.limit()) {
                window.clear()
                while (window.hasRemaining()) if (channel.read(window, place + window.position()) < 0) break
                window.flip()
                windowAt = place
                if (window.limit() < size) return -1
            }
            return (place - windowAt).toInt()
        }

        fun load() {
            if (need(0, 24) < 0) throw IOException("This file is too short to be a capture.")
            window.order(ByteOrder.LITTLE_ENDIAN)
            when (val magic = window.getInt(0)) {
                0x0A0D0D0A -> {
                    modern = true
                    loadModern()
                }
                0xA1B2C3D4.toInt(), 0xA1B23C4D.toInt() -> loadClassic(if (magic == 0xA1B2C3D4.toInt()) 1.0 else 0.001)
                0xD4C3B2A1.toInt(), 0x4D3CB2A1 -> {
                    order = ByteOrder.BIG_ENDIAN
                    loadClassic(if (magic == 0xD4C3B2A1.toInt()) 1.0 else 0.001)
                }
                else -> throw IOException("This is not a PCAP or PCAPNG file.")
            }
        }

        private fun report(place: Long) {
            if (index.mark() % 2048 != 0) return
            if (!isActive()) throw java.util.concurrent.CancellationException()
            onProgress((place.toDouble() / total).toFloat())
        }

        private fun loadClassic(scale: Double) {
            window.order(order)
            val link = window.getInt(20) and 0xFFFF
            var place = 24L
            while (true) {
                val at = need(place, 16)
                if (at < 0) return
                val micros = (window.getInt(at).toLong() and 0xFFFFFFFFL) * 1_000_000 + ((window.getInt(at + 4).toLong() and 0xFFFFFFFFL) * scale).toLong()
                val captured = window.getInt(at + 8)
                val length = window.getInt(at + 12)
                val body = if (captured in 0..PacketReader.MAX_PACKET) need(place + 16, captured) else -1
                if (body < 0) return
                add(place, micros, body, captured, length, link, null, null)
                place += 16 + captured
                report(place)
            }
        }

        private fun loadModern() {
            var place = 0L
            while (true) {
                var at = need(place, 12)
                if (at < 0) return
                if (window.getInt(at) == 0x0A0D0D0A) {
                    order = if (window.getInt(at + 8) == 0x1A2B3C4D) window.order() else if (window.order() == ByteOrder.LITTLE_ENDIAN) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
                    window.order(order)
                    interfaces.clear()
                }
                val type = window.getInt(at)
                val length = window.getInt(at + 4)
                if (length < 12 || length % 4 != 0) return
                at = need(place, length)
                if (at < 0) {
                    // Something large that is no packet, or a file cut short.
                    if (place + length > total) return
                    place += length
                    continue
                }
                when (type) {
                    1 -> interfaces += describe(at + 8, at + length - 4)
                    3 -> if (length >= 16) {
                        val full = window.getInt(at + 8)
                        add(place, 0, at + 12, minOf(full, length - 16), full, interfaces.firstOrNull()?.link ?: LinkType.ETHERNET, interfaces.firstOrNull()?.app, null)
                    }
                    4 -> learn(at + 8, at + length - 4)
                    6 -> if (length >= 32) {
                        val source = interfaces.getOrNull(window.getInt(at + 8))
                        val ticks = (window.getInt(at + 12).toLong() shl 32) or (window.getInt(at + 16).toLong() and 0xFFFFFFFFL)
                        val captured = window.getInt(at + 20)
                        if (captured in 0..length - 32) {
                            val direction = option(at + 28 + (captured + 3 and 3.inv()), at + length - 4, 2)?.let { window.getInt(it.first) and 3 }
                            add(place, (ticks * (source?.scale ?: 1.0)).toLong(), at + 28, captured, window.getInt(at + 24), source?.link ?: LinkType.ETHERNET, source?.app, direction?.takeIf { it != 0 }?.let { it == 2 })
                        }
                    }
                }
                place += length
                report(place)
            }
        }

        /** Position and size of an option's value. */
        private fun option(from: Int, to: Int, code: Int): Pair<Int, Int>? {
            var at = from
            while (at + 4 <= to) {
                val found = window.getShort(at).toInt() and 0xFFFF
                val size = window.getShort(at + 2).toInt() and 0xFFFF
                if (found == 0 || at + 4 + size > to) return null
                if (found == code) return at + 4 to size
                at += 4 + (size + 3 and 3.inv())
            }
            return null
        }

        private fun text(place: Pair<Int, Int>?): String = place?.let { (at, size) -> String(window.array(), at, size, Charsets.UTF_8).trimEnd('\u0000') }.orEmpty()

        private fun describe(from: Int, to: Int): Interface {
            val link = window.getShort(from).toInt() and 0xFFFF
            val packageName = text(option(from + 8, to, 2))
            val label = text(option(from + 8, to, 3))
            val resolution = option(from + 8, to, 9)?.let { window.get(it.first).toInt() } ?: 6
            val scale = if (resolution and 0x80 != 0) 1e6 / Math.pow(2.0, (resolution and 0x7F).toDouble()) else 1e6 / Math.pow(10.0, resolution.toDouble())
            // Other programs put a network card here, which has a name but is no app.
            val app = if (link == LinkType.RAW && label.isNotEmpty() && packageName != "unknown") FlowApp(-1, label, packageName) else null
            return Interface(link, app, scale)
        }

        private fun learn(from: Int, to: Int) {
            var at = from
            while (at + 4 <= to) {
                val type = window.getShort(at).toInt() and 0xFFFF
                val size = window.getShort(at + 2).toInt() and 0xFFFF
                if (type == 0 || at + 4 + size > to) return
                val length = if (type == 1) 4 else if (type == 2) 16 else size
                if (length < size) names.put(InetAddress.getByAddress(window.array().copyOfRange(at + 4, at + 4 + length)), text(at + 4 + length to size - length).substringBefore('\u0000'))
                at += 4 + (size + 3 and 3.inv())
            }
        }

        /** @param outgoing null if the file does not say */
        private fun add(place: Long, micros: Long, at: Int, captured: Int, length: Int, link: Int, app: FlowApp?, outgoing: Boolean?) {
            // Network protocols are big-endian, which is what a slice starts out as.
            val part = window.duplicate().apply { limit(at + captured).position(at) }.slice()
            val start = LinkType.ipStart(link, part, captured)
            if (start < 0 || !view.read(part, start, captured) || view.protocol != Proto.TCP && view.protocol != Proto.UDP && view.sourcePort == 0) return index.add(place, micros, length, 0, outgoing ?: true, link)
            val source = view.source()
            val target = view.target()
            val forth = key(source, view.sourcePort, target, view.targetPort)
            var sent = true
            val flow = conversations[forth] ?: conversations[key(target, view.targetPort, source, view.sourcePort)]?.also { sent = false } ?: run {
                // Without a direction, whoever speaks first is taken for the app, unless the port says otherwise.
                val away = outgoing ?: !(view.sourcePort < 1024 && view.targetPort >= 1024)
                sent = away
                val flow = if (away) Flow(conversations.size + 1, view.protocol, InetAddress.getByAddress(source), view.sourcePort, InetAddress.getByAddress(target), view.targetPort, micros / 1000)
                else Flow(conversations.size + 1, view.protocol, InetAddress.getByAddress(target), view.targetPort, InetAddress.getByAddress(source), view.sourcePort, micros / 1000)
                conversations[if (away) forth else key(target, view.targetPort, source, view.sourcePort)] = flow
                flow.app = app
                flow
            }
            flow.count(length, sent, micros / 1000)
            examine(flow, sent)
            index.add(place, micros, length, flow.id, sent, link)
        }

        private fun key(near: ByteArray, nearPort: Int, far: ByteArray, farPort: Int): Conversation =
            Conversation(byteArrayOf(view.protocol.toByte(), (nearPort ushr 8).toByte(), nearPort.toByte(), (farPort ushr 8).toByte(), farPort.toByte()) + near + far)

        private fun examine(flow: Flow, sent: Boolean) {
            if (flow.protocol == Proto.TCP) {
                when {
                    view.flags and TcpFlag.RST != 0 -> if (flow.state.isActive) breakOff(flow, sent)
                    view.flags and TcpFlag.FIN != 0 -> flow.state = FlowState.CLOSED
                    flow.state == FlowState.WAITING && view.flags and TcpFlag.SYN == 0 -> flow.state = FlowState.OPEN
                }
            }
            if (view.payloadSize <= 0) return
            if (flow.protocol == Proto.UDP && flow.remotePort == 53) {
                val message = Inspector.dns(view.contents()) ?: return
                flow.host = message.questions.firstOrNull()?.name.orEmpty()
                flow.detail = Inspector.describe(message)
                if (message.isResponse) names.learn(message)
            } else if (flow.protocol == Proto.TCP && sent && flow.detail.isEmpty() && flow.sentPackets < 6) {
                val found = Inspector.read(view.contents()) ?: return
                flow.host = found.host.ifEmpty { flow.host }
                flow.detail = found.detail
                if (found.service.isNotEmpty() && (found.service != "tls" || flow.service.isEmpty())) flow.detected = found.service
            }
        }

        /** Tells the ways in which a connection can break apart, in the words that the tunnel has for them. */
        private fun breakOff(flow: Flow, byApp: Boolean) {
            val isRefusal = !byApp && flow.state == FlowState.WAITING && flow.receivedPackets == 1
            flow.note = if (isRefusal) "The server refused the connection" else if (byApp) "The app broke off the connection" else "The server broke off the connection"
            // Many apps end a connection that has done its work like this.
            flow.state = if (isRefusal) FlowState.FAILED else if (byApp && flow.state == FlowState.OPEN) FlowState.CLOSED else FlowState.RESET
        }

        fun finish(): List<Flow> = conversations.values.sortedBy { it.id }.onEach { flow ->
            if (flow.host.isEmpty()) flow.host = names.of(flow.remote)
            if (flow.state.isActive) flow.state = FlowState.CLOSED
        }
    }
}
