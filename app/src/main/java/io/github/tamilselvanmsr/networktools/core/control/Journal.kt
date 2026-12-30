package io.github.tamilselvanmsr.networktools.core.control

import java.net.Socket
import java.net.URLEncoder
import java.util.ArrayDeque
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What a line of the journal is about. */
enum class Note(val label: String, val sign: String) {
    /** What somebody has asked the app for. */
    ORDER("Order", "●"),
    SENT("Sent", "→"),
    HEARD("Received", "←"),

    /** Connections, pairing and searches. */
    STEP("Step", "·"),
    FAILED("Failed", "✕"),
}

/**
 * One line of the journal.
 *
 * @param place whom it is about: an address on the network, or one of Bluetooth
 * @param path what it went over, with the port, such as "TCP 6466 · TLS"
 * @param detail exactly what went over the line, as text or in hexadecimal numbers
 * @param isRoutine for signs of life and the regular questions, of which there are many
 */
data class JournalLine(val number: Long, val time: Long, val kind: Note, val place: String, val device: String, val path: String, val title: String, val detail: String, val isRoutine: Boolean) {
    val who: String get() = if (device.isEmpty() || device == place) place else if (place.isEmpty()) device else "$device ($place)"

    /** For a file or a message. */
    fun write(clock: String): String = listOf(clock, kind.sign, listOf(who, path).filter { it.isNotEmpty() }.joinToString(" · "), title).filter { it.isNotEmpty() }.joinToString("  ") + if (detail.isEmpty()) "" else detail.lines().joinToString("") { "\n      $it" }
}

/**
 * Everything that goes back and forth between the phone and the devices that it controls, for whoever wants to see exactly what happens. It is
 * only kept in memory, and never holds passwords, keys or what somebody has typed.
 */
object Journal {
    private const val MOST = 2000
    private const val LONGEST = 6000
    private const val HIDDEN = "‹hidden›"
    private val lines = ArrayDeque<JournalLine>()
    private val names = ConcurrentHashMap<String, String>()
    private val secrets = LinkedHashSet<String>()
    private val changes = MutableStateFlow(0L)
    private val routine = ThreadLocal<Boolean>()
    private val discreet = ThreadLocal<Boolean>()

    /** Goes up with every line. */
    val version: StateFlow<Long> = changes

    private val writes = MutableStateFlow(true)

    /** Whether new lines are written down, for pages that show it. */
    val writing: StateFlow<Boolean> = writes

    var isOn: Boolean
        get() = writes.value
        set(value) {
            writes.value = value
        }

    /** What to call the device at an address from now on. */
    fun call(place: String, name: String) {
        if (place.isNotEmpty() && name.isNotEmpty()) names[place] = name
    }

    fun order(place: String, path: String, title: String) = add(Note.ORDER, place, path, title) { "" }
    fun sent(place: String, path: String, title: String, detail: () -> String = { "" }) = add(Note.SENT, place, path, title, detail)
    fun heard(place: String, path: String, title: String, detail: () -> String = { "" }) = add(Note.HEARD, place, path, title, detail)
    fun step(place: String, path: String, title: String, detail: () -> String = { "" }) = add(Note.STEP, place, path, title, detail)
    fun failed(place: String, path: String, title: String, error: Throwable? = null) = add(Note.FAILED, place, path, title) { generateSequence(error) { it.cause }.take(4).joinToString("\n") { listOf(it.javaClass.simpleName.takeIf { name -> name.length > 4 }.orEmpty(), it.message.orEmpty()).filter { part -> part.isNotEmpty() }.joinToString(": ") } }

    /** Marks what [work] sends as one of the regular questions. */
    fun <T> routinely(work: () -> T): T = marked(routine, work)

    /** What [work] sends has been typed by a person and may well be a password, or it holds a key, so it does not get written down. */
    fun <T> discreetly(work: () -> T): T = marked(discreet, work)

    private fun <T> marked(mark: ThreadLocal<Boolean>, work: () -> T): T {
        val before = mark.get()
        mark.set(true)
        try {
            return work()
        } finally {
            mark.set(before)
        }
    }

    private fun add(kind: Note, place: String, path: String, title: String, detail: () -> String) {
        if (!isOn) return
        val isSecret = discreet.get() == true && (kind == Note.SENT || kind == Note.HEARD)
        val text = if (isSecret) "Not written down: it may hold a password or a key." else runCatching(detail).getOrDefault("").let { if (it.length > LONGEST) it.take(LONGEST) + "\n… and ${it.length - LONGEST} more characters" else it }
        val time = System.currentTimeMillis()
        synchronized(lines) {
            lines += JournalLine(changes.value + 1, time, kind, place, names[place].orEmpty(), path, if (isSecret) "Something secret" else clean(title), clean(text), routine.get() == true)
            if (lines.size > MOST) lines.removeFirst()
            changes.value++
        }
    }

    /** The oldest first. */
    fun all(): List<JournalLine> = synchronized(lines) { lines.toList() }

    fun clear() = synchronized(lines) {
        lines.clear()
        changes.value++
    }

    /** Takes a password or a key out of everything that has been written, and keeps it out from now on. */
    fun hide(secret: String?) {
        if (secret == null || secret.length < 6) return
        val forms = listOf(secret, URLEncoder.encode(secret, "UTF-8"), Base64.getEncoder().encodeToString(secret.toByteArray()), hex(secret.toByteArray())).distinct()
        synchronized(lines) {
            if (!secrets.addAll(forms)) return
            if (lines.none { line -> forms.any { it in line.detail || it in line.title } }) return
            val cleaned = lines.map { it.copy(title = clean(it.title), detail = clean(it.detail)) }
            lines.clear()
            lines += cleaned
            changes.value++
        }
    }

    private val fields = Regex(""""(token|client-?key|auth_?token|password|passwd|pwd|secret|username|psk|pin|pin_value|challenge_res_key|private_?key|credentials?|session_?key)"\s*:\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
    private val heads = Regex("""^(authorization|cookie|set-cookie|x-auth-[\w-]+|auth|x-client-token|x-api-key|x-acs-dsn):.*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val queries = Regex("""([?&](?:token|auth|key|pin|psk|password)=)[^&\s"]+""", RegexOption.IGNORE_CASE)

    /** Philips Hue and Nanoleaf put what stands for a password into the address. */
    private val paths = Regex("""(/api/(?:v\d/)?)([A-Za-z0-9_-]{16,})""")

    internal fun clean(text: String): String {
        if (text.isEmpty()) return text
        var clean = fields.replace(text) { "\"${it.groupValues[1]}\":\"$HIDDEN\"" }
        clean = heads.replace(clean) { "${it.groupValues[1]}: $HIDDEN" }
        clean = queries.replace(clean) { it.groupValues[1] + HIDDEN }
        clean = paths.replace(clean) { it.groupValues[1] + HIDDEN }
        for (secret in synchronized(lines) { secrets.toList() }) clean = clean.replace(secret, HIDDEN)
        return clean
    }

    /** "TCP 8009 · TLS". */
    fun path(socket: Socket): String = "TCP ${socket.port}" + if (socket is SSLSocket) " · TLS" else ""

    fun hex(bytes: ByteArray, most: Int = 1024): String = bytes.take(most).joinToString(" ") { "%02X".format(it) } + if (bytes.size > most) " …" else ""

    /** Text as text, and everything else in hexadecimal numbers, together with the words in it. */
    fun show(bytes: ByteArray): String {
        if (bytes.isEmpty()) return "Nothing"
        val text = String(bytes, Charsets.UTF_8)
        if (text.none { it == '\uFFFD' || it < ' ' && it != '\n' && it != '\r' && it != '\t' }) return text.trim()
        val words = Regex("[\\x20-\\x7E]{4,}").findAll(String(bytes, Charsets.ISO_8859_1)).map { it.value.trim() }.filter { it.isNotEmpty() }.take(24).toList()
        return "${bytes.size} bytes: ${hex(bytes)}" + if (words.isEmpty()) "" else "\nText in it: ${words.joinToString(" | ")}"
    }
}

/** Passes everything on to [line], and writes down what was wanted. */
class ToldLine(private val line: Line) : Line(line.gadget, io.github.tamilselvanmsr.networktools.core.net.NetBinder.Default) {
    override val skills: StateFlow<Skills> get() = line.skills
    override val state: StateFlow<Doing> get() = line.state
    override val isAlive: Boolean get() = line.isAlive
    override val pace: Long get() = line.pace
    override val holds: Boolean get() = line.holds
    private fun tell(what: String) = Journal.order(gadget.place, gadget.way.label, what)
    override fun open(host: Host) = line.open(host)
    override fun refresh() = Journal.routinely { line.refresh() }

    override fun press(key: Key, touch: Touch) {
        tell("Button ${key.label}" + if (touch == Touch.DOWN) ", held down" else if (touch == Touch.UP) ", let go" else "")
        line.press(key, touch)
    }

    override fun again(key: Key) = Journal.routinely { line.again(key) }

    override fun power(on: Boolean) {
        tell(if (on) "Turn on" else "Turn off")
        line.power(on)
    }

    override fun turn(dial: Dial, value: Int) {
        tell("${dial.label} to $value")
        line.turn(dial, value)
    }

    override fun paint(rgb: Int) {
        tell("Colour #%06X".format(rgb and 0xFFFFFF))
        line.paint(rgb)
    }

    override fun choose(choice: Choice) {
        tell("Choose ${choice.title} (${choice.id})")
        line.choose(choice)
    }

    override fun leave(choice: Choice, before: Doing) {
        tell("End ${choice.title} (${choice.id})")
        line.leave(choice, before)
    }

    override fun switch(part: String, on: Boolean) {
        tell("Turn ${if (on) "on" else "off"} part $part")
        line.switch(part, on)
    }

    override fun focus(part: String) = line.focus(part)

    override fun type(text: String) {
        tell("Type ${text.length} character${if (text.length == 1) "" else "s"}")
        Journal.discreetly { line.type(text) }
    }

    override fun show(link: String) {
        tell("Open $link")
        line.show(link)
    }

    override fun move(x: Int, y: Int) = Journal.routinely { line.move(x, y) }

    override fun click() {
        tell("Click")
        line.click()
    }

    override fun scroll(y: Int) = Journal.routinely { line.scroll(y) }

    override fun cool(state: AcState) {
        tell("Air conditioner: ${if (state.on) "${state.mode.label}, ${state.temperature}°" else "off"}")
        line.cool(state)
    }

    override fun close() = line.close()
}

/** Under which address the journal files a device. */
val Gadget.place: String get() = address.ifEmpty { key }
