package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import java.io.IOException

/** What the phone has to say when it pretends to be a keyboard with a mouse and media keys, which TVs, boxes and computers all know. */
object Hid {
    const val KEYBOARD = 1
    const val MOUSE = 2
    const val MEDIA = 3

    /** Tells the other side what the messages look like: the standard forms for each of the three. */
    val descriptor: ByteArray = bytes(
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, KEYBOARD, 0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02, 0x95, 0x01, 0x75, 0x08, 0x81, 0x01, 0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00, 0xC0,
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, MOUSE, 0x09, 0x01, 0xA1, 0x00, 0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02, 0x95, 0x01, 0x75, 0x05, 0x81, 0x01, 0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06, 0xC0, 0xC0,
        0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, MEDIA, 0x15, 0x00, 0x26, 0xFF, 0x03, 0x19, 0x00, 0x2A, 0xFF, 0x03, 0x75, 0x10, 0x95, 0x01, 0x81, 0x00, 0xC0,
    )

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    /** @param usage 0 for no key @param shift whether a capital is meant */
    fun keyboard(usage: Int, shift: Boolean = false): ByteArray = bytes(if (shift) 2 else 0, 0, usage, 0, 0, 0, 0, 0)
    fun media(usage: Int): ByteArray = bytes(usage and 0xFF, usage shr 8)
    fun mouse(x: Int, y: Int, wheel: Int = 0, button: Int = 0): ByteArray = bytes(button, x.coerceIn(-127, 127), y.coerceIn(-127, 127), wheel.coerceIn(-127, 127))

    /** Which message a button stands for. */
    internal fun report(key: Key): Pair<Int, ByteArray>? = media[key]?.let { MEDIA to media(it) } ?: keys[key]?.let { KEYBOARD to keyboard(it) } ?: key.digit?.let { KEYBOARD to keyboard(if (it == 0) 0x27 else 0x1D + it) }

    private val media = mapOf(
        Key.POWER to 0x30, Key.VOLUME_UP to 0xE9, Key.VOLUME_DOWN to 0xEA, Key.MUTE to 0xE2, Key.PLAY_PAUSE to 0xCD, Key.NEXT to 0xB5, Key.PREVIOUS to 0xB6, Key.STOP to 0xB7, Key.FORWARD to 0xB3, Key.REWIND to 0xB4, Key.HOME to 0x223, Key.BACK to 0x224, Key.MENU to 0x40,
        Key.SEARCH to 0x221, Key.CHANNEL_UP to 0x9C, Key.CHANNEL_DOWN to 0x9D, Key.GUIDE to 0x8D, Key.SUBTITLE to 0x61, Key.BRIGHTER to 0x6F, Key.DIMMER to 0x70, Key.ASSISTANT to 0xCF,
    )
    private val keys = mapOf(Key.UP to 0x52, Key.DOWN to 0x51, Key.LEFT to 0x50, Key.RIGHT to 0x4F, Key.OK to 0x28, Key.EXIT to 0x29)
    val all: Set<Key> = media.keys + keys.keys + Key.digits

    /** Keyboards send places rather than letters. This is where they are on the American layout, which most devices expect at first. */
    internal fun letter(char: Char): Pair<Int, Boolean>? = when (char) {
        in 'a'..'z' -> 0x04 + (char - 'a') to false
        in 'A'..'Z' -> 0x04 + (char - 'A') to true
        in '1'..'9' -> 0x1E + (char - '1') to false
        '0' -> 0x27 to false
        '\n' -> 0x28 to false
        '\b' -> 0x2A to false
        '\t' -> 0x2B to false
        ' ' -> 0x2C to false
        else -> plain.indexOf(char).takeIf { it >= 0 }?.let { 0x2D + it to false } ?: shifted.indexOf(char).takeIf { it >= 0 }?.let { 0x2D + it to true } ?: ")!@#$%^&*(".indexOf(char).takeIf { it >= 0 }?.let { (if (it == 0) 0x27 else 0x1D + it) to true }
    }

    private const val plain = "-=[]\\\u0000;'`,./"
    private const val shifted = "_+{}|\u0000:\"~<>?"
}

/** The Bluetooth side of the phone's keyboard. */
interface KeyboardPort : AutoCloseable {
    val isOpen: Boolean
    fun open(host: Host)
    fun send(id: Int, report: ByteArray)
}

/** Makes the phone a remote control for whatever takes a Bluetooth keyboard. */
class KeyboardLine(gadget: Gadget, private val port: KeyboardPort) : Line(gadget, NetBinder.Default) {
    override val isAlive: Boolean get() = port.isOpen
    override val holds: Boolean get() = true
    override val pace: Long get() = 20

    override fun open(host: Host) {
        port.open(host)
        can(Skills(Hid.all, text = true, pointer = true))
    }

    override fun press(key: Key, touch: Touch) {
        val (id, report) = Hid.report(key) ?: throw CannotDo()
        if (touch != Touch.UP) send(id, report)
        if (touch != Touch.DOWN) send(id, ByteArray(report.size))
    }

    private fun send(id: Int, report: ByteArray) {
        if (!port.isOpen) throw IOException("The Bluetooth connection has ended")
        port.send(id, report)
        // Some lose what comes too fast.
        Thread.sleep(8)
    }

    override fun type(text: String) {
        for (char in text) {
            val (usage, shift) = Hid.letter(char) ?: continue
            send(Hid.KEYBOARD, Hid.keyboard(usage, shift))
            send(Hid.KEYBOARD, Hid.keyboard(0))
        }
    }

    override fun move(x: Int, y: Int) {
        var (dx, dy) = x to y
        // One message holds up to 127 steps.
        while (dx != 0 || dy != 0) {
            val report = Hid.mouse(dx, dy)
            send(Hid.MOUSE, report)
            dx -= report[1]
            dy -= report[2]
        }
    }

    override fun click() {
        send(Hid.MOUSE, Hid.mouse(0, 0, button = 1))
        send(Hid.MOUSE, Hid.mouse(0, 0))
    }

    override fun scroll(y: Int) = send(Hid.MOUSE, Hid.mouse(0, 0, wheel = -y))
    override fun close() = port.close()
}
