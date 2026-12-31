package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import org.json.JSONArray
import org.json.JSONObject

/** What sends infrared: the phone itself, or a hub somewhere in the room. */
interface Beam : AutoCloseable {
    fun open(host: Host) = Unit
    fun send(signal: IrSignal)
    fun send(code: RadioCode): Unit = throw CannotDo("This is a radio code. The phone's infrared cannot send it, but the hub can.")
    override fun close() = Unit
}

class HubBeam(private val hub: BroadlinkLine) : Beam {
    override fun open(host: Host) = hub.open(host)
    override fun send(signal: IrSignal) = hub.send(signal)
    override fun send(code: RadioCode) = hub.send(code)
    override fun close() = hub.close()
}

/** A remote control that somebody has chosen or taught. @param scheme for an air conditioner, whose remote has no fixed codes @param air what was sent to it last */
data class SavedRemote(val id: String, val remote: IrRemote, val scheme: AcScheme? = null, val air: AcState = AcState(), /** Commands that somebody has sent already in the search for missing buttons. */ val tried: Set<Long> = emptySet()) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("brand", remote.brand).put("model", remote.model).put("kind", remote.kind.name).put("scheme", scheme?.name.orEmpty()).put("air", air.write()).put("tried", tried.joinToString(" "))
        .put("buttons", JSONArray(remote.buttons.map { "${it.name.replace('\t', ' ')}\t${it.code.write()}" }))

    /** @param hub the key of the hub that sends for it, or "" for the phone */
    fun toGadget(hub: String = ""): Gadget = Gadget("ir:$id", Way.INFRARED, remote.kind, "", 0, remote.brand, remote.model, "", if (hub.isEmpty()) emptyMap() else mapOf("hub" to hub))

    companion object {
        fun fromJson(json: JSONObject): SavedRemote? {
            val lines = json.optJSONArray("buttons") ?: JSONArray()
            val buttons = (0..<lines.length()).mapNotNull { index -> lines.optString(index).let { line -> IrCode.parse(line.substringAfter('\t'))?.let { IrButton(line.substringBefore('\t'), it) } } }
            val kind = GadgetKind.entries.firstOrNull { it.name == json.optString("kind") } ?: GadgetKind.OTHER
            val scheme = AcScheme.entries.firstOrNull { it.name == json.optString("scheme") }
            return SavedRemote(json.optString("id").ifEmpty { return null }, IrRemote(json.optString("brand"), json.optString("model"), kind, buttons), scheme, AcState.parse(json.optString("air")) ?: AcState(), json.optString("tried").split(' ').mapNotNullTo(LinkedHashSet()) { it.toLongOrNull() })
        }
    }
}

/** Speaks to a device as its own remote control does. Nothing ever comes back, so nobody knows whether it has listened. */
class IrLine(gadget: Gadget, private val remote: IrRemote, private val beam: Beam) : Line(gadget, NetBinder.Default) {
    private var turn = 0
    override val pace: Long get() = 150

    override fun open(host: Host) {
        beam.open(host)
        can(Skills(remote.keys, switches = Key.POWER_ON in remote.keys && Key.POWER_OFF in remote.keys, choices = remote.others(remote.keys).map { Choice("${remote.buttons.indexOf(it)}", it.label, BUTTONS) }))
    }

    private fun send(code: IrCode, isHeld: Boolean = false) {
        Journal.sent(gadget.place, if (code is RadioCode) "Radio" else "Infrared ${code.carrier / 1000} kHz", if (isHeld) "Still held: ${code.summary}" else code.summary) { code.write() }
        if (code is RadioCode) beam.send(code) else beam.send(if (isHeld) code.hold(turn) else code.press(turn))
    }

    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        turn++
        send(remote[key] ?: throw CannotDo())
    }

    /** Sends a code that no button has yet. */
    fun check(code: IrCode) {
        turn++
        send(code)
    }

    override fun again(key: Key) = send(remote[key] ?: throw CannotDo(), isHeld = true)

    override fun power(on: Boolean) = press(if (on && Key.POWER_ON in remote.keys) Key.POWER_ON else if (!on && Key.POWER_OFF in remote.keys) Key.POWER_OFF else Key.POWER)

    override fun choose(choice: Choice) {
        turn++
        send(remote.buttons.getOrNull(choice.id.toIntOrNull() ?: -1)?.code ?: throw CannotDo())
    }

    override fun close() = beam.close()

    companion object {
        const val BUTTONS = "Buttons"
    }
}

/** An air conditioner gets everything that its remote control's display shows with every press. */
class AirLine(gadget: Gadget, private val scheme: AcScheme, start: AcState, private val beam: Beam, private val onSent: (AcState) -> Unit = {}) : Line(gadget, NetBinder.Default) {
    override val pace: Long get() = 400

    init {
        now { it.copy(climate = start) }
    }

    override fun open(host: Host) {
        beam.open(host)
        can(Skills(setOf(Key.POWER), switches = true, climate = scheme.range))
    }

    override fun cool(state: AcState) {
        now { it.copy(climate = state) }
        Journal.sent(gadget.place, "Infrared ${scheme.signal(state).carrier / 1000} kHz", "${scheme.label}: ${if (state.on) "${state.mode.label}, ${state.temperature}°, fan ${state.fan}, swing ${if (state.swing) "on" else "off"}" else "off"}") { "Mark and space in microseconds: " + scheme.signal(state).times.joinToString(" ") }
        beam.send(scheme.signal(state))
        onSent(state)
    }

    override fun power(on: Boolean) = cool((state.value.climate ?: AcState()).copy(on = on))

    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.climate?.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    override fun close() = beam.close()
}
