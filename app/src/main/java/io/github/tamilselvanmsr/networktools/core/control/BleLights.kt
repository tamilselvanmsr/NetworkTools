package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import java.io.IOException
import java.util.UUID

/** A value that a Bluetooth device offers, with what one may do with it. */
data class GattValue(val service: UUID, val id: UUID, val canRead: Boolean, val canWrite: Boolean, val canWriteBlind: Boolean, val canListen: Boolean)

/** An open connection to a Bluetooth Low Energy device. The functions wait. */
interface Gatt : AutoCloseable {
    val values: List<GattValue>
    val isOpen: Boolean
    fun read(value: GattValue): ByteArray
    fun write(value: GattValue, bytes: ByteArray)
    fun listen(value: GattValue, onChange: (ByteArray) -> Unit)
}

/** The 16-bit number of an identifier from the Bluetooth standard's range, or null. */
val UUID.short: Int? get() = if (leastSignificantBits == BLUETOOTH_LOW && mostSignificantBits and 0xFFFF_0000_FFFF_FFFFuL.toLong() == 0x1000L) (mostSignificantBits ushr 32).toInt() and 0xFFFF else null
private const val BLUETOOTH_LOW = -0x7FFFFF7FA064CB05L
fun bluetoothUuid(short: Int): UUID = UUID((short.toLong() shl 32) or 0x1000L, BLUETOOTH_LOW)

/** What the cheap lights understand. Each family has its own short messages, and none of them asks who is there. */
internal sealed interface BleTongue {
    val label: String
    val hasColor: Boolean get() = true
    val warmth: IntRange? get() = null
    val effects: List<Pair<Int, String>> get() = emptyList()

    fun power(on: Boolean): List<ByteArray>

    /** @param level from 1 to 100 @param rgb the current colour, for those whose colour holds the brightness */
    fun brightness(level: Int, rgb: Int): List<ByteArray>
    fun color(rgb: Int, level: Int): List<ByteArray>
    fun white(kelvin: Int, level: Int): List<ByteArray> = color(Paint.white(kelvin), level)
    fun effect(id: Int): List<ByteArray> = throw CannotDo()

    /** Asks for the state, for those that tell it. */
    val question: ByteArray? get() = null
    fun answer(bytes: ByteArray): Doing? = null

    /** Has to be sent every now and then, or the light hangs up. */
    val sign: ByteArray? get() = null

    /** By far the most common strips: ELK-BLEDOM, MELK, LEDBLE and many without a name, for the apps Lotus Lantern and duoCo. */
    data object Lotus : BleTongue {
        override val label = "Lotus Lantern"
        override val warmth = 2700..6500
        override val effects = listOf(
            0x8A to "Seven colours fading", 0x89 to "Three colours fading", 0x88 to "Seven colours jumping", 0x87 to "Three colours jumping", 0x8B to "Red breathing", 0x8C to "Green breathing", 0x8D to "Blue breathing", 0x8E to "Yellow breathing", 0x8F to "Cyan breathing", 0x90 to "Purple breathing", 0x91 to "White breathing",
            0x92 to "Red and green fading", 0x93 to "Red and blue fading", 0x94 to "Green and blue fading", 0x95 to "Seven colours blinking", 0x96 to "Red blinking", 0x97 to "Green blinking", 0x98 to "Blue blinking", 0x99 to "Yellow blinking", 0x9A to "Cyan blinking", 0x9B to "Purple blinking", 0x9C to "White blinking",
        )

        override fun power(on: Boolean) = one(0x7E, 0x04, 0x04, if (on) 0xF0 else 0, 0, if (on) 1 else 0, 0xFF, 0, 0xEF)
        override fun brightness(level: Int, rgb: Int) = one(0x7E, 0x04, 0x01, level, 0xFF, 0, 0xFF, 0, 0xEF)
        override fun color(rgb: Int, level: Int) = one(0x7E, 0x07, 0x05, 0x03, Paint.red(rgb), Paint.green(rgb), Paint.blue(rgb), 0x10, 0xEF)
        override fun white(kelvin: Int, level: Int): List<ByteArray> = ((kelvin - warmth.first) * 100 / (warmth.last - warmth.first)).let { cold -> one(0x7E, 0x07, 0x05, 0x02, 100 - cold, cold, 0xFF, 0x08, 0xEF) }
        override fun effect(id: Int) = one(0x7E, 0x05, 0x03, id, 0x03, 0xFF, 0xFF, 0, 0xEF)
    }

    /** Triones, Happy Lighting, Magic Blue. */
    data object Triones : BleTongue {
        override val label = "Triones"
        override val effects = MagicHomeLine.effects.mapIndexed { index, name -> 0x25 + index to name }
        override fun power(on: Boolean) = one(0xCC, if (on) 0x23 else 0x24, 0x33)
        override fun brightness(level: Int, rgb: Int) = color(rgb, level)
        override fun color(rgb: Int, level: Int) = one(0x56, Paint.red(rgb) * level / 100, Paint.green(rgb) * level / 100, Paint.blue(rgb) * level / 100, 0, 0xF0, 0xAA)
        override fun white(kelvin: Int, level: Int) = one(0x56, 0, 0, 0, level * 255 / 100, 0x0F, 0xAA)
        override val warmth = 2700..2701
        override fun effect(id: Int) = one(0xBB, id, 0x10, 0x44)
        override val question = one(0xEF, 0x01, 0x77).first()
        override fun answer(bytes: ByteArray): Doing? {
            val state = bytes.map { it.toInt() and 0xFF }
            if (state.size < 12 || state[0] != 0x66 || state[11] != 0x99) return null
            val rgb = Paint.of(state[6], state[7], state[8])
            val (hue, saturation, value) = Paint.hsv(rgb)
            return Doing(on = state[2] == 0x23, color = if (rgb == 0) null else Paint.rgb(hue, saturation), brightness = ((if (rgb == 0) state[9] / 255f else value) * 100).toInt(), scene = "${state[3]}")
        }
    }

    /** The successor of Magic Home, for the app iLightsIn. */
    class LedNet : BleTongue {
        private var count = 0
        override val label = "LEDnetWF"
        private fun framed(vararg bytes: Int): List<ByteArray> {
            count = (count + 1) and 0xFF
            val body = bytes.toList() + (bytes.sum() and 0xFF)
            return listOf((listOf(0, count, 0x80, 0, 0, body.size, body.size + 1, 0x0B) + body).map { it.toByte() }.toByteArray())
        }

        override fun power(on: Boolean) = framed(0x3B, if (on) 0x23 else 0x24, 0, 0, 0, 0, 0, 0, 0, 0x32, 0, 0)
        override fun brightness(level: Int, rgb: Int) = color(rgb, level)
        override fun color(rgb: Int, level: Int) = Paint.hsv(rgb).let { (hue, saturation) -> framed(0x3B, 0xA1, (hue / 2).toInt(), (saturation * 100).toInt(), level, 0, 0, 0, 0, 0, 0, 0) }
    }

    data object Govee : BleTongue {
        override val label = "Govee"
        override val warmth = 2000..9000
        override val effects = listOf(0 to "Sunrise", 1 to "Sunset", 4 to "Film", 5 to "Dating", 7 to "Romantic", 8 to "Blinking", 9 to "Candlelight", 15 to "Snowflake")
        private fun framed(vararg bytes: Int): ByteArray = ByteArray(20).also { frame ->
            bytes.forEachIndexed { index, byte -> frame[index] = byte.toByte() }
            frame[19] = frame.take(19).fold(0) { all, byte -> all xor byte.toInt() }.toByte()
        }

        override fun power(on: Boolean) = listOf(framed(0x33, 0x01, if (on) 1 else 0))

        /** The older ones count to 254, the later ones to 100, and those take anything above for the most. */
        override fun brightness(level: Int, rgb: Int) = listOf(framed(0x33, 0x04, level * 254 / 100))

        /** Three generations with a form each. They overlook the others'. */
        override fun color(rgb: Int, level: Int): List<ByteArray> {
            val (r, g, b) = Triple(Paint.red(rgb), Paint.green(rgb), Paint.blue(rgb))
            return listOf(framed(0x33, 0x05, 0x02, r, g, b), framed(0x33, 0x05, 0x0D, r, g, b), framed(0x33, 0x05, 0x15, 0x01, r, g, b, 0, 0, 0, 0, 0, 0xFF, 0x7F))
        }

        override fun effect(id: Int) = listOf(framed(0x33, 0x05, 0x04, id))
        override val sign = framed(0xAA, 0x01)
    }

    /** MiPow's candles and bulbs: white, red, green, blue. */
    data object Playbulb : BleTongue {
        override val label = "Playbulb"
        override fun power(on: Boolean) = if (on) one(0xFF, 0, 0, 0) else one(0, 0, 0, 0)
        override fun brightness(level: Int, rgb: Int) = color(rgb, level)
        override fun color(rgb: Int, level: Int) = one(0, Paint.red(rgb) * level / 100, Paint.green(rgb) * level / 100, Paint.blue(rgb) * level / 100)
        override fun white(kelvin: Int, level: Int) = one(level * 255 / 100, 0, 0, 0)
        override val warmth = 2700..2701
    }

    /** Mohuan's strips, "BJ_LED". */
    data object Mohuan : BleTongue {
        override val label = "MohuanLED"
        override fun power(on: Boolean) = one(0x69, 0x96, 0x02, 0x01, if (on) 1 else 0)
        override fun brightness(level: Int, rgb: Int) = color(rgb, level)
        override fun color(rgb: Int, level: Int) = one(0x69, 0x96, 0x05, 0x02, Paint.red(rgb) * level / 100, Paint.green(rgb) * level / 100, Paint.blue(rgb) * level / 100, 0)
    }

    /** Ceiling lights and bulbs for the app iLink. The last byte makes the sum come out even. */
    data object ILink : BleTongue {
        override val label = "iLink"
        override val warmth = 2700..6500
        private fun framed(vararg bytes: Int) = one(0x55, 0xAA, *bytes, -bytes.sum() and 0xFF)
        override fun power(on: Boolean) = framed(1, 8, 5, if (on) 1 else 0)
        override fun brightness(level: Int, rgb: Int) = framed(1, 8, 1, level * 255 / 100)
        override fun color(rgb: Int, level: Int) = framed(3, 8, 2, Paint.red(rgb), Paint.green(rgb), Paint.blue(rgb))
        override fun white(kelvin: Int, level: Int) = framed(1, 8, 9, (kelvin - warmth.first) * 255 / (warmth.last - warmth.first))
    }

    /** Controllers for strips whose lights have colours of their own: SP105E, SP107E, SP110E and the like. */
    class Strip(private val isPlain: Boolean) : BleTongue {
        override val label = if (isPlain) "SP110E" else "SP105E"
        override val effects = (1..40).map { it to "Effect $it" }
        private fun framed(a: Int, b: Int, c: Int, command: Int) = if (isPlain) one(a, b, c, command) else one(0x38, a, b, c, command, 0x83)
        override fun power(on: Boolean) = framed(0, 0, 0, if (on) 0xAA else 0xAB)
        override fun brightness(level: Int, rgb: Int) = framed(level * 255 / 100, 0, 0, 0x2A)
        override fun color(rgb: Int, level: Int) = framed(Paint.red(rgb), Paint.green(rgb), Paint.blue(rgb), 0x1E)
        override fun effect(id: Int) = framed(id, 0, 0, 0x2C)
    }

    companion object {
        private fun one(vararg bytes: Int): List<ByteArray> = listOf(ByteArray(bytes.size) { bytes[it].toByte() })

        /** Which of them a device speaks, and where it listens. */
        fun find(name: String, values: List<GattValue>): Pair<BleTongue, GattValue>? {
            fun value(short: Int) = values.firstOrNull { it.id.short == short && (it.canWrite || it.canWriteBlind) }
            values.firstOrNull { it.id.toString().endsWith("0a0b0c0d2b11") }?.let { return Govee to it }
            if (name.startsWith("SP1") && name.endsWith("E")) value(0xFFE1)?.let { return Strip(isPlain = name in listOf("SP110E", "SP108E")) to it }
            value(0xFFF3)?.let { return Lotus to it }
            value(0xFFD9)?.let { return Triones to it }
            value(0xFFE9)?.let { return Triones to it }
            value(0xFF01)?.takeIf { it.service.short == 0xFFFF }?.let { return LedNet() to it }
            value(0xFFFC)?.let { return Playbulb to it }
            value(0xEE01)?.let { return Mohuan to it }
            value(0xA040)?.let { return ILink to it }
            value(0xFFE1)?.let { return Lotus to it }
            return null
        }

        private val names = listOf("ELK-", "MELK", "LEDBLE", "LEDBlue", "Triones", "LEDnetWF", "Govee_", "ihoment_", "GBK_", "PLAYBULB", "BJ_LED", "SP105E", "SP107E", "SP110E", "SP108E", "Dream", "QHM-", "Flash", "LED BLE", "LD-", "CXB-", "Zengge", "AP-", "iLink", "Hue ")

        /** Whether an advertised name belongs to a light that takes orders. */
        fun isLight(name: String): Boolean = names.any { name.startsWith(it, ignoreCase = true) } || Regex("""\b(led|lamp|bulb|strip|light)\b""", RegexOption.IGNORE_CASE).containsMatchIn(name)
    }
}

/** A Bluetooth device. If it is a light whose language is known, it can be controlled right away, and in any case its values can be looked at. */
class BluetoothLine(gadget: Gadget, private val connect: (Gadget) -> Gatt) : Line(gadget, NetBinder.Default) {
    var gatt: Gatt? = null
        private set
    private var tongue: BleTongue? = null
    private var target: GattValue? = null
    private var rgb = 0xFFFFFF
    private var level = 100
    private var hue: Map<Int, GattValue> = emptyMap()
    private var isBot = false
    override val pace: Long get() = 120
    override val isAlive: Boolean get() = gatt?.isOpen == true

    override fun open(host: Host) {
        val gatt = connect(gadget).also { gatt = it }
        val facts = facts(gatt)
        // Philips' own bulbs keep each property in a value of its own. The phone pairs with them by itself when it has to.
        hue = gatt.values.filter { it.id.toString().startsWith("932c32bd-") && it.id.toString().endsWith("-47a2-835a-a8d455b859dd") }.associateBy { it.id.toString().substring(9, 13).toInt(16) }
        if (hue.containsKey(2)) {
            can(Skills(setOf(Key.POWER), switches = true, brightness = 3 in hue, color = 5 in hue, warmth = if (4 in hue) 2200..6500 else null))
            now { it.copy(facts = facts + ("Language" to "Philips Hue")) }
            return refresh()
        }
        gatt.values.firstOrNull { it.id.toString().startsWith("cba20002-") }?.let { value ->
            target = value
            isBot = true
            val kind = gadget.details["bot"].orEmpty()
            can(if (kind == "c" || kind == "{") Skills(setOf(Key.STOP), position = true) else if (kind == "g" || kind == "j") Skills(setOf(Key.POWER), switches = true) else Skills(setOf(Key.POWER, Key.OK), switches = true))
            return now { it.copy(facts = facts + ("Language" to "SwitchBot")) }
        }
        val (tongue, target) = BleTongue.find(gadget.name, gatt.values) ?: return now { it.copy(facts = facts) }
        this.tongue = tongue
        this.target = target
        can(
            Skills(
                setOf(Key.POWER), switches = true, brightness = true, color = tongue.hasColor, warmth = tongue.warmth?.takeIf { it.last - it.first > 10 },
                choices = (if (tongue.warmth?.let { it.last - it.first } == 1) listOf(Choice("white", "White", "Scenes")) else emptyList()) + tongue.effects.map { (id, name) -> Choice("$id", name, "Effects") },
            ),
        )
        now { it.copy(facts = facts + ("Language" to tongue.label)) }
        tongue.question?.let { question ->
            gatt.values.firstOrNull { it.canListen && it.service != target.service && it.id.short in listOf(0xFFD4, 0xFFE4) || it.canListen && it.id.short in listOf(0xFFD4, 0xFFE4) }?.let { source ->
                runCatching {
                    gatt.listen(source) { bytes -> tongue.answer(bytes)?.let { found -> now { it.copy(on = found.on, color = found.color, brightness = found.brightness, scene = found.scene) } } }
                    gatt.write(target, question)
                }
            }
        }
    }

    /** What nearly every device tells about itself. */
    private fun facts(gatt: Gatt): List<Pair<String, String>> {
        fun text(short: Int) = gatt.values.firstOrNull { it.id.short == short && it.canRead }?.let { value -> runCatching { gatt.read(value) }.getOrNull() }
        val battery = text(0x2A19)?.firstOrNull()?.let { "Battery" to "${it.toInt()} %" }
        val exact = text(0x2A50)?.let(Names::ofModel)?.let { "Exact model" to it }
        return listOfNotNull(battery, exact) + listOf("Maker" to 0x2A29, "Model" to 0x2A24, "Firmware" to 0x2A26, "Hardware" to 0x2A27, "Serial number" to 0x2A25).mapNotNull { (name, short) -> text(short)?.let { String(it).trim { char -> char <= ' ' } }?.takeIf { it.isNotEmpty() }?.let { name to it } }
    }

    override fun refresh() {
        val gatt = gatt ?: return
        if (hue.isNotEmpty()) {
            val on = gatt.read(hue.getValue(2)).firstOrNull()?.toInt() == 1
            val brightness = hue[3]?.let { gatt.read(it).firstOrNull()?.toInt()?.and(0xFF) }
            now { it.copy(on = on, brightness = brightness?.let { value -> (value * 100 / 254).coerceAtLeast(1) }) }
        } else {
            tongue?.question?.let { runCatching { gatt.write(target!!, it) } }
            nudge()
        }
    }

    private fun send(frames: List<ByteArray>) {
        val gatt = gatt ?: throw IOException("Not connected")
        for (frame in frames) gatt.write(target ?: throw CannotDo(), frame)
    }

    private fun send(number: Int, bytes: ByteArray) = (gatt ?: throw IOException("Not connected")).write(hue[number] ?: throw CannotDo(), bytes)

    /** Keeps the light from hanging up. */
    private fun nudge() {
        tongue?.sign?.let { send(listOf(it)) }
    }

    /** SwitchBot's little helpers: a finger that presses buttons, a motor for curtains, and plugs. */
    private fun bot(vararg bytes: Int) = send(listOf(ByteArray(bytes.size + 1) { if (it == 0) 0x57 else bytes[it - 1].toByte() }))

    override fun power(on: Boolean) {
        if (isBot) if (gadget.details["bot"].orEmpty() in listOf("g", "j")) bot(0x0F, 0x50, 0x01, 0x01, if (on) 0x80 else 0) else bot(1, if (on) 1 else 2)
        else if (hue.isNotEmpty()) send(2, byteArrayOf(if (on) 1 else 0)) else send((tongue ?: throw CannotDo()).power(on))
        now { it.copy(on = on) }
    }

    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        Key.OK -> if (isBot) bot(1, 0) else throw CannotDo()
        Key.STOP -> if (isBot) bot(0x0F, 0x45, 0x01, 0x00, 0x01) else throw CannotDo()
        else -> throw CannotDo()
    }

    private fun wake() {
        if (state.value.on == false) power(true)
    }

    override fun turn(dial: Dial, value: Int) {
        wake()
        when (dial) {
            Dial.POSITION -> {
                // A curtain counts how far it is closed.
                if (isBot) bot(0x0F, 0x45, 0x01, 0x05, 0xFF, 100 - value.coerceIn(0, 100)) else throw CannotDo()
                now { it.copy(position = value) }
            }
            Dial.BRIGHTNESS -> {
                level = value.coerceIn(1, 100)
                if (hue.isNotEmpty()) send(3, byteArrayOf((level * 254 / 100).coerceAtLeast(1).toByte())) else send((tongue ?: throw CannotDo()).brightness(level, rgb))
                now { it.copy(on = true, brightness = level) }
            }
            Dial.WARMTH -> {
                if (hue.isNotEmpty()) (1_000_000 / value).let { send(4, byteArrayOf(it.toByte(), (it shr 8).toByte())) } else send((tongue ?: throw CannotDo()).white(value, level))
                now { it.copy(on = true, warmth = value, color = null, scene = "") }
            }
            else -> throw CannotDo()
        }
    }

    override fun paint(rgb: Int) {
        wake()
        this.rgb = rgb
        if (hue.isNotEmpty()) xy(rgb).let { (x, y) -> send(5, byteArrayOf(x.toByte(), (x shr 8).toByte(), y.toByte(), (y shr 8).toByte())) } else send((tongue ?: throw CannotDo()).color(rgb, level))
        now { it.copy(on = true, color = rgb, warmth = null, scene = "") }
    }

    override fun choose(choice: Choice) {
        wake()
        val tongue = tongue ?: throw CannotDo()
        send(if (choice.id == "white") tongue.white(2700, level) else tongue.effect(choice.id.toInt()))
        now { it.copy(on = true, scene = choice.id, color = null) }
    }

    override fun close() {
        gatt?.close()
    }

    internal companion object {
        /** A colour as its place on the map of all colours that eyes can see, from 0 to 65535. */
        fun xy(rgb: Int): Pair<Int, Int> {
            fun linear(part: Int) = (part / 255.0).let { if (it > 0.04045) Math.pow((it + 0.055) / 1.055, 2.4) else it / 12.92 }
            val (r, g, b) = Triple(linear(Paint.red(rgb)), linear(Paint.green(rgb)), linear(Paint.blue(rgb)))
            val x = r * 0.4124 + g * 0.3576 + b * 0.1805
            val y = r * 0.2126 + g * 0.7152 + b * 0.0722
            val z = r * 0.0193 + g * 0.1192 + b * 0.9505
            val sum = (x + y + z).takeIf { it > 0 } ?: return 0x5000 to 0x5400
            return (x / sum * 65535).toInt() to (y / sum * 65535).toInt()
        }
    }
}
