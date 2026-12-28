package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Calendar
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.roundToInt

/**
 * A hub that sends infrared, and, unlike a phone, also sees it: it can learn from a remote control. The larger ones do
 * the same with the radio remotes of fans, curtains and doorbells. Broadlink's plugs speak the same language.
 */
class BroadlinkLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private val type = gadget.details["type"]?.toIntOrNull() ?: 0
    private val mac = Mac.digits(gadget.details["mac"].orEmpty())?.chunked(2)?.map { it.toInt(16).toByte() }?.toByteArray() ?: ByteArray(6)
    private var key = FIRST_KEY
    private var id = 0
    private var count = (Math.random() * 0x7FFF).toInt()
    private val family = family(type)

    /** Whether it can learn from radio remotes too. */
    val hasRadio: Boolean get() = family == Family.PRO || family == Family.PRO4

    override fun open(host: Host) {
        key = FIRST_KEY
        id = 0
        val hello = ByteArray(0x50)
        for (index in 0x04..0x13) hello[index] = 0x31
        hello[0x1E] = 1
        hello[0x2D] = 1
        "Test 1".toByteArray().copyInto(hello, 0x30)
        val answer = try {
            packet(0x65, hello)
        } catch (error: NotAllowed) {
            throw NotAllowed("The hub is locked. In its own app, open its settings and turn off “Lock device”.")
        }
        id = ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN).getInt(0)
        key = answer.copyOfRange(4, 20)
        can(if (family == Family.PLUG || family == Family.PLUG4) Skills(setOf(Key.POWER), switches = true) else Skills())
        runCatching { refresh() }
    }

    private fun packet(kind: Int, body: ByteArray): ByteArray {
        count = ((count + 1) or 0x8000) and 0xFFFF
        val head = ByteBuffer.allocate(0x38).order(ByteOrder.LITTLE_ENDIAN)
        head.put(byteArrayOf(0x5A, 0xA5.toByte(), 0xAA.toByte(), 0x55, 0x5A, 0xA5.toByte(), 0xAA.toByte(), 0x55))
        head.putShort(0x24, type.toShort()).putShort(0x26, kind.toShort()).putShort(0x28, count.toShort())
        for (index in 0..5) head.put(0x2A + index, mac[5 - index])
        head.putInt(0x30, id).putShort(0x34, sum(body).toShort())
        val whole = head.array() + crypt(body.copyOf((body.size + 15) / 16 * 16), encrypt = true)
        val total = sum(whole)
        whole[0x20] = total.toByte()
        whole[0x21] = (total shr 8).toByte()
        Journal.sent(gadget.address, "Broadlink", if (kind == 0x65) "Pairing: asks for a key" else "Command 0x%02X, before it gets encrypted".format(kind)) { if (kind == 0x65) "" else Journal.hex(body) }
        fun ask() = Talk.udp(gadget.address, gadget.port.takeIf { it > 0 } ?: 80, whole, binder, timeoutMs = 1500) { it.size >= 0x38 }
        // The answer to the pairing holds the key, behind a cipher that everybody knows.
        val answer = if (kind == 0x65) Journal.discreetly(::ask) else ask()
        val error = ((answer[0x22].toInt() and 0xFF) or (answer[0x23].toInt() shl 8))
        if (error != 0) Journal.failed(gadget.address, "Broadlink", "The hub answers with error $error")
        when (error) {
            0 -> Unit
            -1, -7 -> throw NotAllowed("The hub does not know this phone")
            -5, -6 -> throw Silence()
            else -> throw IOException("The hub says no ($error)")
        }
        return crypt(answer.copyOfRange(0x38, 0x38 + (answer.size - 0x38) / 16 * 16), encrypt = false).also { plain -> if (kind != 0x65) Journal.heard(gadget.address, "Broadlink", "Answer, decrypted") { Journal.hex(plain) } }
    }

    /** The hub has not heard anything yet. */
    private class Silence : IOException("The hub has not recorded anything")

    private fun crypt(data: ByteArray, encrypt: Boolean): ByteArray = Cipher.getInstance("AES/CBC/NoPadding").run {
        init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(FIRST_IV))
        doFinal(data)
    }

    /** The newer ones put the length in front. */
    private fun ask(command: Int, data: ByteArray = ByteArray(0)): ByteArray {
        val isNew = family == Family.MINI_B || family == Family.MINI4 || family == Family.PRO4
        val body = ByteBuffer.allocate(data.size + if (isNew) 6 else 4).order(ByteOrder.LITTLE_ENDIAN)
        if (isNew) body.putShort((data.size + 4).toShort())
        val answer = packet(0x6A, body.putInt(command).put(data).array())
        if (!isNew) return answer.copyOfRange(minOf(4, answer.size), answer.size)
        val size = (answer[0].toInt() and 0xFF) or ((answer[1].toInt() and 0xFF) shl 8)
        return answer.copyOfRange(6, (size + 2).coerceIn(6, answer.size))
    }

    override fun refresh() {
        val facts = when (family) {
            Family.MINI4, Family.PRO4 -> runCatching { ask(0x24) }.getOrNull()?.takeIf { it.size >= 4 && (it[0].toInt() != 0 || it[2].toInt() != 0) }?.let { listOf("Temperature" to "%.1f °C".format(it[0] + it[1] / 100.0), "Humidity" to "%.0f %%".format(it[2] + it[3] / 100.0)) }
            Family.PRO -> runCatching { ask(0x01) }.getOrNull()?.takeIf { it.size >= 2 && it[0].toInt() != 0 }?.let { listOf("Temperature" to "%.1f °C".format(it[0] + it[1] / 10.0)) }
            Family.PLUG -> packet(0x6A, ByteArray(16).also { it[0] = 1 })[4].let { value -> now { it.copy(on = value.toInt() and 1 == 1) } }.let { null }
            else -> null
        }
        now { it.copy(facts = facts.orEmpty()) }
    }

    override fun power(on: Boolean) {
        when (family) {
            Family.PLUG -> packet(0x6A, ByteArray(16).also { it[0] = 2; it[4] = if (on) 1 else 0 })
            Family.PLUG4 -> {
                val text = """{"pwr":${if (on) 1 else 0}}""".toByteArray()
                val body = ByteBuffer.allocate(12 + text.size).order(ByteOrder.LITTLE_ENDIAN).putShort(0xA5A5.toShort()).putShort(0x5A5A).putShort(0).put(2).put(0x0B).putInt(text.size).put(text).array()
                val total = sum(body)
                body[4] = total.toByte()
                body[5] = (total shr 8).toByte()
                packet(0x6A, body)
            }
            else -> throw CannotDo()
        }
        now { it.copy(on = on) }
    }

    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    /** Sends what a remote control would. */
    fun send(signal: IrSignal) {
        ask(2, pack(signal))
    }

    fun send(code: RadioCode) {
        ask(2, code.data.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
    }

    /** Waits until somebody presses a button of a remote control that points at the hub. Null when nobody does. */
    fun learn(timeoutMs: Int = 25_000, isActive: () -> Boolean = { true }): IrCode? {
        ask(3)
        return caught(timeoutMs, isActive)
    }

    private fun caught(timeoutMs: Int, isActive: () -> Boolean): IrCode? {
        val end = System.nanoTime() + timeoutMs * 1_000_000L
        while (System.nanoTime() < end && isActive()) {
            Thread.sleep(700)
            val data = try {
                ask(4)
            } catch (_: Silence) {
                continue
            }
            if (data.isNotEmpty() && data[0].toInt() != 0) return code(data)
        }
        return null
    }

    /**
     * Learns from a radio remote, which takes two steps: the button stays down until the hub knows the frequency, and
     * is then pressed shortly.
     */
    fun learnRadio(timeoutMs: Int = 30_000, isActive: () -> Boolean = { true }, onFound: (megahertz: Double) -> Unit): IrCode? {
        ask(0x19)
        val end = System.nanoTime() + timeoutMs * 1_000_000L
        var frequency = 0
        while (frequency == 0) {
            if (System.nanoTime() > end || !isActive()) {
                runCatching { ask(0x1E) }
                return null
            }
            Thread.sleep(700)
            val answer = ask(0x1A)
            if (answer.isNotEmpty() && answer[0].toInt() == 1) frequency = if (answer.size >= 5) ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN).getInt(1) else 433_920
        }
        onFound(frequency / 1000.0)
        ask(0x1B, if (family == Family.PRO4) ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(frequency).array() else ByteArray(0))
        return caught(timeoutMs, isActive)?.let { if (it is RadioCode) it.copy(carrier = frequency * 1000) else it }
    }

    enum class Family { MINI, MINI_B, PRO, MINI4, PRO4, PLUG, PLUG4, OTHER }

    companion object {
        private val FIRST_KEY = "097628343fe99e23765c1513accf8b02".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        private val FIRST_IV = "562e17996d093d28ddb3ba695a2e6f58".chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        /** How long one step of the hub's clock takes, in microseconds. */
        private const val TICK = 32.84

        internal fun sum(data: ByteArray): Int = data.fold(0xBEAF) { sum, byte -> sum + (byte.toInt() and 0xFF) } and 0xFFFF

        private val models: Map<Family, Map<String, List<Int>>> = mapOf(
            Family.MINI to mapOf("RM mini 3" to listOf(0x2737, 0x278F, 0x27B7, 0x27C2, 0x27C7, 0x27CC, 0x27CD, 0x27D0, 0x27D1, 0x27D3, 0x27DC, 0x27DE)),
            Family.MINI_B to mapOf("RM mini 3" to listOf(0x5F36, 0x6507, 0x6508)),
            Family.PRO to mapOf("RM pro" to listOf(0x2712, 0x272A, 0x273D, 0x2787, 0x2797, 0x279D, 0x27A9, 0x27C3), "RM home" to listOf(0x277C, 0x2783), "RM plus" to listOf(0x278B, 0x27A1, 0x27A6)),
            Family.MINI4 to mapOf("RM4 mini" to listOf(0x51DA, 0x520C, 0x5216, 0x521C, 0x610E, 0x62BC, 0x648D, 0x653A), "RM4 TV mate" to listOf(0x5209, 0x5212), "RM4C mini" to listOf(0x520D, 0x5211, 0x6070, 0x610F, 0x62BE, 0x6539), "RM4S" to listOf(0x6364)),
            Family.PRO4 to mapOf("RM4 pro" to listOf(0x520B, 0x5213, 0x6026, 0x61A2, 0x649B, 0x653C), "RM4C pro" to listOf(0x5218, 0x6184)),
            Family.PLUG to mapOf("SP2" to listOf(0x2711, 0x2716, 0x2717, 0x2719, 0x271A, 0x271D, 0x2728, 0x7530, 0x7539, 0x7544, 0x7546, 0x7918, 0x7919, 0x791A), "SP mini" to listOf(0x2720, 0x2736, 0x273E, 0x753E, 0x7549, 0x7D0D), "SP3" to listOf(0x2733, 0x7D00, 0x9479, 0x947A), "SC1" to listOf(0x7547)),
            Family.PLUG4 to mapOf("SP4" to listOf(0x7568, 0x756B, 0x756C, 0x7579, 0x757B, 0x7583, 0x7587, 0x7D11, 0xA569, 0xA56C, 0xA576, 0xA589, 0xA5D3, 0xA6F4), "Switch" to listOf(0x756F, 0xA4F9, 0xA56A, 0xA56B)),
        )

        fun family(type: Int): Family = models.entries.firstOrNull { (_, names) -> names.values.any { type in it } }?.key ?: Family.OTHER

        /** The question to which every Broadlink device answers. */
        fun hello(): ByteArray = ByteArray(0x30).also { packet ->
            val now = Calendar.getInstance()
            val year = now.get(Calendar.YEAR)
            packet[0x0C] = year.toByte()
            packet[0x0D] = (year shr 8).toByte()
            packet[0x0E] = now.get(Calendar.MINUTE).toByte()
            packet[0x0F] = now.get(Calendar.HOUR_OF_DAY).toByte()
            packet[0x10] = (year % 100).toByte()
            packet[0x11] = (now.get(Calendar.DAY_OF_WEEK) - 1).toByte()
            packet[0x12] = now.get(Calendar.DAY_OF_MONTH).toByte()
            packet[0x13] = (now.get(Calendar.MONTH) + 1).toByte()
            packet[0x26] = 6
            val total = sum(packet)
            packet[0x20] = total.toByte()
            packet[0x21] = (total shr 8).toByte()
        }

        /** What came back to [hello]. Null for something else. */
        fun parse(address: String, data: ByteArray): Gadget? {
            if (data.size < 0x40 || data[0] != 0x5A.toByte() || data[1] != 0xA5.toByte() || data[0x26].toInt() != 7) return null
            val type = (data[0x34].toInt() and 0xFF) or ((data[0x35].toInt() and 0xFF) shl 8)
            val mac = (0x3F downTo 0x3A).joinToString(":") { "%02X".format(data[it]) }
            val name = String(data.copyOfRange(0x40, data.size)).substringBefore('\u0000').filter { !it.isISOControl() }.trim()
            val family = family(type)
            val model = models[family]?.entries?.firstOrNull { type in it.value }?.key ?: "0x%04X".format(type)
            return Gadget("mac:$mac", Way.BROADLINK, if (family == Family.PLUG || family == Family.PLUG4) GadgetKind.PLUG else GadgetKind.HUB, address, 80, "Broadlink", model, name, mapOf("type" to "$type", "mac" to mac))
        }

        /** The hub's own form for infrared: steps of its clock, one byte each, or three for long ones. */
        internal fun pack(signal: IrSignal): ByteArray {
            val steps = signal.times.flatMap { time ->
                val step = (time / TICK).roundToInt().coerceIn(1, 0xFFFF)
                if (step < 256) listOf(step) else listOf(0, step shr 8, step and 0xFF)
            }
            return byteArrayOf(0x26, 0, steps.size.toByte(), (steps.size shr 8).toByte()) + ByteArray(steps.size) { steps[it].toByte() }
        }

        /** The hub does not tell the carrier. Where the scheme is known, that tells it, and most others use 38 kHz. */
        internal fun code(data: ByteArray): IrCode {
            if (data[0].toInt() != 0x26) {
                val hertz = if (data[0] == 0xD7.toByte()) 315_000_000 else 433_920_000
                val size = ((data[2].toInt() and 0xFF) or ((data[3].toInt() and 0xFF) shl 8)) + 4
                return RadioCode(hertz, data.copyOf(minOf(size, data.size)).joinToString("") { "%02x".format(it) })
            }
            val end = minOf(((data[2].toInt() and 0xFF) or ((data[3].toInt() and 0xFF) shl 8)) + 4, data.size)
            val times = mutableListOf<Int>()
            var at = 4
            while (at < end) {
                var step = data[at++].toInt() and 0xFF
                if (step == 0) {
                    if (at + 1 >= end) break
                    step = ((data[at].toInt() and 0xFF) shl 8) or (data[at + 1].toInt() and 0xFF)
                    at += 2
                }
                times += (step * TICK).roundToInt()
            }
            return IrProtocol.recognise(times) ?: RawIr(38_000, times)
        }
    }
}
