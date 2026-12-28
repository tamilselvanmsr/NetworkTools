package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.control.Talk.good
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.SmartHome
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.net.openTcp
import java.io.DataInputStream
import java.io.IOException
import java.net.Socket
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONArray
import org.json.JSONObject

/** Bulbs, plugs and fans by WiZ, which Philips sells too. They take orders from everybody on the network. */
class WizLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var isFan = false

    private fun ask(method: String, parameters: JSONObject = JSONObject()): JSONObject {
        val question = JSONObject().put("method", method).put("params", parameters)
        val answer = Talk.json(String(Talk.udp(gadget.address, gadget.port.takeIf { it > 0 } ?: PORT, question.toString().toByteArray(), binder) { String(it).contains("\"$method\"") }))
        answer.optJSONObject("error")?.let { throw IOException("The device says: ${it.optString("message", "no")}") }
        return answer.optJSONObject("result") ?: JSONObject()
    }

    override fun open(host: Host) {
        val module = ask("getSystemConfig").optString("moduleName")
        isFan = "FAN" in module
        // Newer ones tell their range of whites.
        val range = runCatching { ask("getModelConfig").optJSONArray("cctRange") }.getOrNull()?.let { list -> (0..<list.length()).map { list.optInt(it) }.filter { it > 0 } }?.takeIf { it.size > 1 }?.let { it.min()..it.max() }
        val hasColor = "RGB" in module
        val hasWhites = hasColor || "TW" in module
        can(
            when {
                "SOCKET" in module -> Skills(setOf(Key.POWER), switches = true)
                else -> Skills(
                    if (isFan) setOf(Key.POWER, Key.LIGHT, Key.REVERSE, Key.NATURAL) else setOf(Key.POWER), switches = true, brightness = true, color = hasColor, warmth = if (hasWhites) range ?: if (hasColor) 2200..6500 else 2700..6500 else null,
                    speeds = if (isFan) 6 else 0, choices = scenes.filter { (id, _) -> hasColor || hasWhites && id in whiteScenes || id in dimScenes }.map { (id, name) -> Choice("$id", name, "Scenes") },
                )
            },
        )
        refresh()
    }

    override fun refresh() {
        val pilot = ask("getPilot")
        val watts = if (pilot.has("dimming")) null else runCatching { ask("getPower").optInt("power", -1) }.getOrNull()?.takeIf { it >= 0 }
        val isLit = pilot.optBoolean("state")
        now { before ->
            before.copy(
                on = if (isFan) pilot.optInt("fanState") == 1 || isLit else isLit, brightness = pilot.optInt("dimming", -1).takeIf { it >= 0 }, warmth = pilot.optInt("temp").takeIf { it > 0 },
                color = if (pilot.has("r")) Paint.of(pilot.optInt("r"), pilot.optInt("g"), pilot.optInt("b")) else null, scene = pilot.optInt("sceneId").takeIf { it > 0 }?.toString().orEmpty(),
                speed = if (isFan) (if (pilot.optInt("fanState") == 1) pilot.optInt("fanSpeed") else 0) else null, facts = listOfNotNull(watts?.let { "Power" to "%.1f W".format(it / 1000.0) }, pilot.optInt("rssi").takeIf { it < 0 }?.let { "Wi-Fi signal" to "$it dBm" }),
            )
        }
    }

    private fun tell(vararg values: Pair<String, Any>) {
        ask("setPilot", JSONObject(values.toMap()))
    }

    override fun power(on: Boolean) {
        tell("state" to on)
        if (isFan) tell("fanState" to if (on) 1 else 0)
        now { it.copy(on = on, speed = if (isFan && !on) 0 else it.speed) }
    }

    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        Key.LIGHT -> tell("state" to !ask("getPilot").optBoolean("state"))
        Key.REVERSE -> tell("fanRevrs" to 1 - ask("getPilot").optInt("fanRevrs"))
        Key.NATURAL -> tell("fanMode" to if (ask("getPilot").optInt("fanMode") == 2) 1 else 2)
        else -> throw CannotDo()
    }

    override fun turn(dial: Dial, value: Int) = when (dial) {
        Dial.BRIGHTNESS -> tell("state" to true, "dimming" to value.coerceIn(10, 100)).also { now { it.copy(on = true, brightness = value) } }
        Dial.WARMTH -> tell("state" to true, "temp" to value).also { now { it.copy(on = true, warmth = value, color = null, scene = "") } }
        Dial.SPEED -> (if (value == 0) tell("fanState" to 0) else tell("fanState" to 1, "fanSpeed" to value)).also { now { it.copy(on = value > 0, speed = value) } }
        else -> throw CannotDo()
    }

    override fun paint(rgb: Int) = tell("state" to true, "r" to Paint.red(rgb), "g" to Paint.green(rgb), "b" to Paint.blue(rgb)).also { now { it.copy(on = true, color = rgb, warmth = null, scene = "") } }
    override fun choose(choice: Choice) = tell("state" to true, "sceneId" to choice.id.toInt()).also { now { it.copy(on = true, scene = choice.id, color = null, warmth = null) } }

    private companion object {
        const val PORT = 38899
        val scenes = listOf(
            11 to "Warm white", 12 to "Daylight", 13 to "Cool white", 14 to "Night light", 15 to "Focus", 16 to "Relax", 6 to "Cosy", 10 to "Bedtime", 9 to "Wake-up", 18 to "TV time", 29 to "Candlelight", 5 to "Fireplace", 30 to "Golden white", 1 to "Ocean", 2 to "Romance",
            3 to "Sunset", 4 to "Party", 7 to "Forest", 8 to "Pastel colours", 17 to "True colours", 19 to "Plant growth", 20 to "Spring", 21 to "Summer", 22 to "Autumn", 23 to "Deep dive", 24 to "Jungle", 25 to "Mojito", 26 to "Club", 27 to "Christmas", 28 to "Halloween",
            31 to "Pulse", 32 to "Steampunk", 33 to "Diwali",
        )
        val dimScenes = setOf(9, 10, 13, 14, 29, 30, 31, 32)
        val whiteScenes = dimScenes + setOf(6, 11, 12, 15, 16, 18)
    }
}

/** Xiaomi's Yeelight. It counts the orders and stops listening after sixty in a minute. */
class YeelightLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var socket: Socket? = null
    private var count = 0
    override val pace: Long get() = 700
    override val isAlive: Boolean get() = socket?.isClosed == false

    private fun ask(method: String, vararg values: Any): JSONArray {
        val line = socket ?: throw IOException("Not connected")
        val id = ++count
        try {
            val question = JSONObject().put("id", id).put("method", method).put("params", JSONArray(values.toList())).toString()
            Journal.sent(gadget.address, Journal.path(line), "Order $method") { question }
            line.getOutputStream().write((question + "\r\n").toByteArray())
            // In between, it reports what has changed.
            repeat(20) {
                val answer = Talk.json(readLine(line).also { text -> Journal.heard(gadget.address, Journal.path(line), if ("\"id\"" in text) "Answer" else "Report of a change") { text } })
                if (answer.optInt("id", -1) == id) return answer.optJSONArray("result") ?: throw IOException("The light says: ${answer.optJSONObject("error")?.optString("message") ?: "no"}")
            }
        } catch (error: IOException) {
            if (error !is NotAllowed && error.message?.startsWith("The light says") != true) line.closeQuietly()
            throw error
        }
        throw IOException("The light does not answer")
    }

    private fun readLine(line: Socket): String = buildString {
        while (true) {
            val byte = line.getInputStream().read()
            if (byte < 0) throw IOException("The light has closed the connection. Turn on LAN Control for it in the Yeelight app.")
            if (byte == '\n'.code) return@buildString
            append(byte.toChar())
        }
    }

    override fun open(host: Host) {
        socket = binder.openTcp(gadget.address, gadget.port.takeIf { it > 0 } ?: 55443, PATIENCE)
        refresh()
        // Lights leave empty what they do not have.
        val (white, rgb) = ask("get_prop", "ct", "rgb").let { it.optString(0) to it.optString(1) }
        val hasColor = rgb.isNotEmpty()
        can(Skills(setOf(Key.POWER), switches = true, brightness = true, color = hasColor, warmth = if (white.isNotEmpty()) 1700..6500 else null, choices = if (hasColor) flows.map { (name, _) -> Choice(name, name, "Scenes") } else emptyList()))
    }

    override fun refresh() {
        val found = ask("get_prop", "power", "bright", "ct", "rgb", "color_mode")
        val mode = found.optString(4)
        now { it.copy(on = found.optString(0) == "on", brightness = found.optString(1).toIntOrNull(), warmth = found.optString(2).toIntOrNull()?.takeIf { mode == "2" }, color = found.optString(3).toIntOrNull()?.takeIf { mode == "1" }) }
    }

    override fun power(on: Boolean) = ask("set_power", if (on) "on" else "off", "smooth", 300).let { now { it.copy(on = on) } }
    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    /** It takes nothing while it is off. */
    private fun wake() {
        if (state.value.on != true) power(true)
    }

    override fun turn(dial: Dial, value: Int) {
        wake()
        when (dial) {
            Dial.BRIGHTNESS -> ask("set_bright", value.coerceIn(1, 100), "smooth", 300).let { now { it.copy(brightness = value) } }
            Dial.WARMTH -> ask("set_ct_abx", value, "smooth", 300).let { now { it.copy(warmth = value, color = null) } }
            else -> throw CannotDo()
        }
    }

    override fun paint(rgb: Int) {
        wake()
        ask("set_rgb", rgb.coerceAtLeast(1), "smooth", 300)
        now { it.copy(color = rgb, warmth = null, scene = "") }
    }

    override fun choose(choice: Choice) {
        wake()
        ask("start_cf", 0, 0, flows.first { it.first == choice.id }.second)
        now { it.copy(scene = choice.id) }
    }

    override fun close() {
        socket?.closeQuietly()
    }

    private companion object {
        /** Each step: milliseconds, 1 for a colour or 2 for a white, its value, and the brightness. */
        val flows = listOf(
            "Rainbow" to "3000,1,16711680,80,3000,1,16776960,80,3000,1,65280,80,3000,1,65535,80,3000,1,255,80,3000,1,16711935,80", "Candlelight" to "800,2,1900,40,600,2,1900,22,900,2,1900,50,700,2,1900,30", "Pulse" to "1500,1,16711680,80,1500,1,16711680,5",
            "Sunset" to "4000,1,16744448,70,4000,1,16728128,50,4000,1,9109504,30", "Ocean" to "4000,1,255,60,4000,1,33023,70,4000,1,52479,60", "Police" to "300,1,16711680,100,300,1,255,100",
        )
    }
}

class LifxLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var hue = 0
    private var saturation = 0
    private var brightness = 0xFFFF
    private var kelvin = 3500
    private var count = 0

    private fun message(type: Int, body: ByteArray = ByteArray(0), wantsAnswer: Boolean = true): ByteArray = ByteBuffer.allocate(36 + body.size).order(ByteOrder.LITTLE_ENDIAN).apply {
        putShort(0, (36 + body.size).toShort())
        // Everybody at this address, whatever its number is.
        putShort(2, 0x3400)
        putInt(4, SOURCE)
        put(22, if (wantsAnswer) 1 else 2)
        put(23, (++count).toByte())
        putShort(32, type.toShort())
        position(36)
        put(body)
    }.array()

    private fun type(answer: ByteArray) = if (answer.size < 36) -1 else (answer[32].toInt() and 0xFF) or ((answer[33].toInt() and 0xFF) shl 8)
    private val port get() = gadget.port.takeIf { it > 0 } ?: 56700

    override fun open(host: Host) {
        refresh()
        can(Skills(setOf(Key.POWER), switches = true, brightness = true, color = true, warmth = 2500..9000))
    }

    override fun refresh() {
        val answer = Talk.udp(gadget.address, port, message(101), binder) { type(it) == 107 }
        if (answer.size < 48) throw IOException("The light gave an answer that makes no sense")
        val fields = ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN)
        fun number(at: Int) = fields.getShort(at).toInt() and 0xFFFF
        hue = number(36)
        saturation = number(38)
        brightness = number(40)
        kelvin = number(42)
        val on = number(46) > 0
        show(on)
    }

    private fun show(on: Boolean) = now { it.copy(on = on, brightness = (brightness * 100 + 32767) / 65535, color = if (saturation > 0) Paint.rgb(hue * 360f / 65536, saturation / 65535f) else null, warmth = if (saturation == 0) kelvin else null) }
    private fun tell(type: Int, body: ByteArray) {
        Talk.udp(gadget.address, port, message(type, body, wantsAnswer = false), binder) { type(it) == 45 || type(it) == 107 || type(it) == 118 }
    }

    override fun power(on: Boolean) {
        tell(117, ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN).putShort(if (on) -1 else 0).putInt(300).array())
        now { it.copy(on = on) }
    }

    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    private fun send() {
        tell(102, ByteBuffer.allocate(13).order(ByteOrder.LITTLE_ENDIAN).put(0).putShort(hue.toShort()).putShort(saturation.toShort()).putShort(brightness.toShort()).putShort(kelvin.toShort()).putInt(200).array())
        if (state.value.on != true) power(true)
        show(true)
    }

    override fun turn(dial: Dial, value: Int) {
        when (dial) {
            Dial.BRIGHTNESS -> brightness = value.coerceIn(1, 100) * 65535 / 100
            Dial.WARMTH -> {
                kelvin = value
                saturation = 0
            }
            else -> throw CannotDo()
        }
        send()
    }

    override fun paint(rgb: Int) {
        val (h, s) = Paint.hsv(rgb)
        hue = (h * 65536 / 360).toInt() and 0xFFFF
        saturation = (s * 65535).toInt()
        send()
    }

    private companion object {
        const val SOURCE = 0x4E544C53
    }
}

/** TP-Link's plugs, switches and bulbs, as long as they have not moved to the encrypted language of the Tapo family. */
class KasaLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var isBulb = false
    private var isDimmer = false
    private var children = emptyList<Choice>()
    private var focus = ""

    private fun ask(question: JSONObject): JSONObject {
        val body = SmartHome.kasaCipher(question.toString().toByteArray(), encrypt = true)
        binder.openTcp(gadget.address, gadget.port.takeIf { it > 0 } ?: 9999, PATIENCE).use { socket ->
            Journal.sent(gadget.address, Journal.path(socket), "Order ${question.keys().asSequence().firstOrNull { it != "context" }.orEmpty()}, scrambled with TP-Link's old cipher") { "$question\nOn the line, ${body.size + 4} bytes: ${Journal.hex(body)}" }
            socket.getOutputStream().write(ByteBuffer.allocate(4 + body.size).putInt(body.size).put(body).array())
            val input = DataInputStream(socket.getInputStream())
            val size = input.readInt()
            if (size !in 0..200_000) throw IOException("The device gave an answer that makes no sense")
            return Talk.json(String(SmartHome.kasaCipher(ByteArray(size).also(input::readFully), encrypt = false)).also { text -> Journal.heard(gadget.address, Journal.path(socket), "Answer, $size bytes") { text } })
        }
    }

    private fun ask(module: String, method: String, parameters: JSONObject = JSONObject()): JSONObject {
        val question = JSONObject().put(module, JSONObject().put(method, parameters))
        if (focus.isNotEmpty()) question.put("context", JSONObject().put("child_ids", JSONArray(listOf(focus))))
        val answer = ask(question).optJSONObject(module)?.optJSONObject(method) ?: throw CannotDo()
        if (answer.optInt("err_code") != 0) throw IOException("The device says: ${answer.optString("err_msg", "no")}")
        return answer
    }

    override fun open(host: Host) {
        val info = ask("system", "get_sysinfo")
        isBulb = info.has("light_state")
        isDimmer = !isBulb && info.has("brightness")
        children = info.optJSONArray("children")?.let { list -> (0..<list.length()).mapNotNull { list.optJSONObject(it) }.map { Choice(it.optString("id").let { id -> if (id.length < 5) info.optString("deviceId") + id else id }, it.optString("alias")) } }.orEmpty()
        can(Skills(setOf(Key.POWER), switches = true, brightness = isDimmer || info.optInt("is_dimmable") == 1, color = info.optInt("is_color") == 1, warmth = if (info.optInt("is_variable_color_temp") == 1) 2700..6500 else null, parts = children))
        show(info)
    }

    override fun refresh() {
        val chosen = focus
        focus = ""
        try {
            show(ask("system", "get_sysinfo"))
        } finally {
            focus = chosen
        }
    }

    private fun show(info: JSONObject) {
        val light = info.optJSONObject("light_state")
        val states = info.optJSONArray("children")?.let { list -> (0..<list.length()).associate { children.getOrNull(it)?.id.orEmpty() to (list.optJSONObject(it)?.optInt("state") == 1) } }.orEmpty()
        val watts = if (info.optString("feature").contains("ENE") || isBulb) runCatching { ask(if (isBulb) "smartlife.iot.common.emeter" else "emeter", "get_realtime") }.getOrNull()?.let { if (it.has("power_mw")) it.optDouble("power_mw") / 1000 else it.optDouble("power") }?.takeIf { !it.isNaN() } else null
        // While it is off, a bulb tells what it will do next.
        val shown = light?.optJSONObject("dft_on_state") ?: light
        val hue = shown?.optInt("hue") ?: 0
        val saturation = shown?.optInt("saturation") ?: 0
        val white = shown?.optInt("color_temp") ?: 0
        now {
            it.copy(
                on = if (states.isNotEmpty()) states.values.any { on -> on } else (light?.optInt("on_off") ?: info.optInt("relay_state")) == 1, parts = states,
                brightness = shown?.optInt("brightness") ?: info.optInt("brightness", -1).takeIf { value -> value >= 0 }, warmth = white.takeIf { value -> value > 0 }, color = if (white == 0 && saturation > 0) Paint.rgb(hue.toFloat(), saturation / 100f) else null,
                facts = listOfNotNull(watts?.let { value -> "Power" to "%.1f W".format(value) }, info.optInt("rssi").takeIf { value -> value < 0 }?.let { value -> "Wi-Fi signal" to "$value dBm" }),
            )
        }
    }

    private fun light(vararg values: Pair<String, Any>) {
        ask("smartlife.iot.smartbulb.lightingservice", "transition_light_state", JSONObject(values.toMap()).put("ignore_default", 1).put("on_off", values.toMap()["on_off"] ?: 1))
    }

    override fun power(on: Boolean) {
        if (isBulb) light("on_off" to if (on) 1 else 0) else ask("system", "set_relay_state", JSONObject().put("state", if (on) 1 else 0))
        now { it.copy(on = on, parts = it.parts.mapValues { (id, was) -> if (focus.isEmpty() || id == focus) on else was }) }
    }

    override fun switch(part: String, on: Boolean) {
        val chosen = focus
        focus = part
        try {
            power(on)
        } finally {
            focus = chosen
        }
    }

    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    override fun turn(dial: Dial, value: Int) = when (dial) {
        Dial.BRIGHTNESS -> (if (isDimmer) ask("smartlife.iot.dimmer", "set_brightness", JSONObject().put("brightness", value.coerceIn(1, 100))).let { } else light("brightness" to value.coerceIn(1, 100))).also { now { it.copy(on = true, brightness = value) } }
        Dial.WARMTH -> light("color_temp" to value).also { now { it.copy(on = true, warmth = value, color = null) } }
        else -> throw CannotDo()
    }

    override fun paint(rgb: Int) {
        val (hue, saturation) = Paint.hsv(rgb)
        light("hue" to hue.toInt(), "saturation" to (saturation * 100).toInt(), "color_temp" to 0)
        now { it.copy(on = true, color = rgb, warmth = null) }
    }
}

/** Countless strips and bulbs without a brand, sold for the apps Magic Home, Zengge and LED Net. */
class MagicHomeLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var kind = 0
    private var brightness = 100
    private var rgb = 0xFFFFFF

    private fun ask(bytes: IntArray, answers: Int): ByteArray {
        binder.openTcp(gadget.address, gadget.port.takeIf { it > 0 } ?: 5577, PATIENCE).use { socket ->
            Journal.sent(gadget.address, Journal.path(socket), if (bytes[0] == 0x81) "Question: how are you?" else "Order 0x%02X".format(bytes[0])) { Journal.hex(signed(bytes)) }
            socket.getOutputStream().write(signed(bytes))
            return ByteArray(answers).also {
                if (answers == 0) return@also
                DataInputStream(socket.getInputStream()).readFully(it)
                Journal.heard(gadget.address, Journal.path(socket), "Answer, $answers bytes") { Journal.hex(it) }
            }
        }
    }

    override fun open(host: Host) {
        refresh()
        val hasColor = kind !in setOf(0x03, 0x21, 0x41)
        can(Skills(setOf(Key.POWER), switches = true, brightness = true, color = hasColor, warmth = if (kind == 0x35 || kind == 0x03 || kind == 0x25) 2700..6500 else null, choices = if (hasColor) effects.mapIndexed { index, name -> Choice("${0x25 + index}", name, "Effects") } else emptyList()))
    }

    override fun refresh() {
        val state = ask(intArrayOf(0x81, 0x8A, 0x8B), 14).map { it.toInt() and 0xFF }
        if (state[0] != 0x81) throw IOException("The light gave an answer that makes no sense")
        kind = state[1]
        val color = Paint.of(state[6], state[7], state[8])
        val (hue, saturation, value) = Paint.hsv(color)
        val isWhite = color == 0
        if (!isWhite) rgb = Paint.rgb(hue, saturation)
        brightness = ((if (isWhite) maxOf(state[9], state[11]) / 255f else value) * 100).toInt().coerceIn(1, 100)
        now { it.copy(on = state[2] == 0x23, brightness = brightness, color = rgb.takeIf { !isWhite }, warmth = if (isWhite) 2700 + (3800L * state[11] / (state[9] + state[11]).coerceAtLeast(1)).toInt() else null, scene = "${state[3]}") }
    }

    override fun power(on: Boolean) = ask(intArrayOf(0x71, if (on) 0x23 else 0x24, 0x0F), 0).let { now { it.copy(on = on) } }
    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    private fun send(warmth: Int?) {
        val level = brightness / 100f
        val cold = warmth?.let { (it - 2700) / 3800f } ?: 0f
        val (r, g, b) = if (warmth == null) listOf(Paint.red(rgb), Paint.green(rgb), Paint.blue(rgb)).map { (it * level).toInt() } else listOf(0, 0, 0)
        val warm = if (warmth == null) 0 else ((1 - cold) * 255 * level).toInt()
        val mask = if (warmth == null) 0xF0 else 0x0F
        ask(if (kind == 0x35 || kind == 0x25 || kind == 0x07 || kind == 0x03) intArrayOf(0x31, r, g, b, warm, (cold * 255 * level).toInt(), mask, 0x0F) else intArrayOf(0x31, r, g, b, warm, mask, 0x0F), 0)
        if (state.value.on != true) power(true)
        now { it.copy(on = true, brightness = brightness, color = rgb.takeIf { warmth == null }, warmth = warmth, scene = "") }
    }

    override fun turn(dial: Dial, value: Int) = when (dial) {
        Dial.BRIGHTNESS -> {
            brightness = value.coerceIn(1, 100)
            send(state.value.warmth)
        }
        Dial.WARMTH -> send(value)
        else -> throw CannotDo()
    }

    override fun paint(rgb: Int) {
        this.rgb = rgb
        send(null)
    }

    override fun choose(choice: Choice) = ask(intArrayOf(0x61, choice.id.toInt(), 0x10, 0x0F), 0).let { now { it.copy(on = true, scene = choice.id) } }

    internal companion object {
        /** The last byte is the sum of the others. */
        fun signed(bytes: IntArray): ByteArray = ByteArray(bytes.size + 1) { if (it < bytes.size) bytes[it].toByte() else bytes.sum().toByte() }
        val effects = listOf(
            "Seven colours fading", "Red fading", "Green fading", "Blue fading", "Yellow fading", "Cyan fading", "Purple fading", "White fading", "Red and green fading", "Red and blue fading", "Green and blue fading",
            "Seven colours strobe", "Red strobe", "Green strobe", "Blue strobe", "Yellow strobe", "Cyan strobe", "Purple strobe", "White strobe", "Seven colours jumping",
        )
    }
}

class GoveeLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private fun message(command: String, data: JSONObject) = JSONObject().put("msg", JSONObject().put("cmd", command).put("data", data)).toString().toByteArray()
    private fun tell(command: String, data: JSONObject) = Talk.tell(gadget.address, gadget.port.takeIf { it > 0 } ?: 4003, message(command, data), binder)

    override fun open(host: Host) {
        can(Skills(setOf(Key.POWER), switches = true, brightness = true, color = true, warmth = 2000..9000))
        refresh()
    }

    /** It always answers to port 4002, whoever has asked. If another app sits there, the state stays unknown. */
    override fun refresh() {
        val data = runCatching {
            java.net.DatagramSocket(null).use { socket ->
                socket.reuseAddress = true
                socket.bind(java.net.InetSocketAddress(4002))
                binder.bind(socket)
                socket.soTimeout = 1200
                val question = message("devStatus", JSONObject())
                Journal.sent(gadget.address, "UDP ${gadget.port.takeIf { it > 0 } ?: 4003}", "Question devStatus, the answer comes to port 4002") { String(question) }
                socket.send(java.net.DatagramPacket(question, question.size, java.net.InetAddress.getByName(gadget.address), gadget.port.takeIf { it > 0 } ?: 4003))
                val packet = java.net.DatagramPacket(ByteArray(4096), 4096)
                do socket.receive(packet) while (packet.address.hostAddress != gadget.address)
                Journal.heard(gadget.address, "UDP 4002", "Answer, ${packet.length} bytes") { String(packet.data, 0, packet.length) }
                JSONObject(String(packet.data, 0, packet.length)).getJSONObject("msg").getJSONObject("data")
            }
        }.getOrNull() ?: return
        val color = data.optJSONObject("color")
        val white = data.optInt("colorTemInKelvin")
        now { it.copy(on = data.optInt("onOff") == 1, brightness = data.optInt("brightness"), warmth = white.takeIf { value -> value > 0 }, color = if (white > 0 || color == null) null else Paint.of(color.optInt("r"), color.optInt("g"), color.optInt("b"))) }
    }

    override fun power(on: Boolean) = tell("turn", JSONObject().put("value", if (on) 1 else 0)).also { now { it.copy(on = on) } }
    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    private fun color(rgb: Int, kelvin: Int) = tell("colorwc", JSONObject().put("color", JSONObject().put("r", Paint.red(rgb)).put("g", Paint.green(rgb)).put("b", Paint.blue(rgb))).put("colorTemInKelvin", kelvin))
    override fun turn(dial: Dial, value: Int) = when (dial) {
        Dial.BRIGHTNESS -> tell("brightness", JSONObject().put("value", value.coerceIn(1, 100))).also { now { it.copy(on = true, brightness = value) } }
        Dial.WARMTH -> color(0, value).also { now { it.copy(on = true, warmth = value, color = null) } }
        else -> throw CannotDo()
    }

    override fun paint(rgb: Int) = color(rgb, 0).also { now { it.copy(on = true, color = rgb, warmth = null) } }
}

/** Free firmware for plugs, lights and fans of many brands. */
class TasmotaLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private fun ask(command: String, host: Host? = null): JSONObject {
        val reply = Talk.http(gadget.address, gadget.port.takeIf { it > 0 } ?: 80, "/cm?cmnd=${URLEncoder.encode(command, "UTF-8")}", binder)
        if (reply.status == 401) throw NotAllowed("This device wants a password. Turn that off in its web page to control it from here.")
        return Talk.json(reply.good().body)
    }

    override fun open(host: Host) {
        val state = ask("State")
        val parts = (1..8).filter { state.has("POWER$it") }.map { Choice("$it", "Switch $it") }
        can(
            Skills(
                setOf(Key.POWER), switches = true, brightness = state.has("Dimmer"), color = state.has("HSBColor"), warmth = if (state.has("CT")) 2000..6500 else null, speeds = if (state.has("FanSpeed")) 3 else 0, parts = parts,
                choices = if (state.has("Scheme")) listOf("Colour", "Wake-up", "Colours up", "Colours down", "Random").mapIndexed { index, name -> Choice("$index", name, "Effects") } else emptyList(),
            ),
        )
        show(state)
    }

    override fun refresh() = show(ask("State"))
    private fun show(state: JSONObject) {
        val hsb = state.optString("HSBColor").split(',').mapNotNull { it.trim().toFloatOrNull() }
        val parts = (1..8).filter { state.has("POWER$it") }.associate { "$it" to (state.optString("POWER$it") == "ON") }
        val isWhite = hsb.size == 3 && hsb[1] == 0f || hsb.isEmpty()
        now {
            it.copy(
                on = if (parts.isEmpty()) state.optString("POWER") == "ON" else parts.values.any { on -> on }, parts = parts, brightness = state.optInt("Dimmer", -1).takeIf { value -> value >= 0 }, speed = state.optInt("FanSpeed", -1).takeIf { value -> value >= 0 },
                color = if (isWhite) null else Paint.rgb(hsb[0], hsb[1] / 100), warmth = state.optInt("CT").takeIf { value -> value > 0 && isWhite }?.let { value -> 1_000_000 / value }, scene = if (state.has("Scheme")) "${state.optInt("Scheme")}" else "",
                facts = listOfNotNull(state.optJSONObject("Wifi")?.optInt("Signal")?.takeIf { value -> value < 0 }?.let { value -> "Wi-Fi signal" to "$value dBm" }),
            )
        }
    }

    override fun power(on: Boolean) {
        ask("Power0 ${if (on) "ON" else "OFF"}")
        refresh()
    }

    override fun switch(part: String, on: Boolean) {
        ask("Power$part ${if (on) "ON" else "OFF"}")
        refresh()
    }

    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    override fun turn(dial: Dial, value: Int) = when (dial) {
        Dial.BRIGHTNESS -> ask("Dimmer $value").let { now { it.copy(on = value > 0, brightness = value) } }
        Dial.WARMTH -> ask("CT ${(1_000_000 / value).coerceIn(153, 500)}").let { now { it.copy(on = true, warmth = value, color = null) } }
        Dial.SPEED -> ask("FanSpeed $value").let { now { it.copy(speed = value) } }
        else -> throw CannotDo()
    }

    override fun paint(rgb: Int) = ask("Color2 %06X".format(rgb)).let { now { it.copy(on = true, color = rgb, warmth = null) } }
    override fun choose(choice: Choice) = ask("Scheme ${choice.id}").let { now { it.copy(scene = choice.id) } }
}

class ShellyLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private val port get() = gadget.port.takeIf { it > 0 } ?: 80
    private var isNew = false

    /** What it consists of, such as "switch:0" and "light:1". */
    private var pieces = emptyList<String>()
    private var focus = ""

    private fun ask(path: String): JSONObject {
        val reply = Talk.http(gadget.address, port, path, binder)
        if (reply.status == 401) throw NotAllowed("This Shelly wants a password. Turn that off in its web page to control it from here.")
        return Talk.json(reply.good().body)
    }

    private fun call(method: String, parameters: JSONObject): JSONObject {
        val reply = Talk.http(gadget.address, port, "/rpc", binder, "POST", JSONObject().put("id", 1).put("method", method).put("params", parameters).toString())
        if (reply.status == 401) throw NotAllowed("This Shelly wants a password. Turn that off in its web page to control it from here.")
        val answer = Talk.json(reply.good().body)
        answer.optJSONObject("error")?.let { throw IOException("The device says: ${it.optString("message", "no")}") }
        return answer.optJSONObject("result") ?: JSONObject()
    }

    private fun status() = if (isNew) call("Shelly.GetStatus", JSONObject()) else ask("/status")

    override fun open(host: Host) {
        isNew = ask("/shelly").optInt("gen", 1) >= 2
        val status = status()
        fun count(name: String) = status.optJSONArray(name)?.length() ?: 0
        pieces = if (isNew) status.keys().asSequence().filter { it.substringBefore(':') in setOf("switch", "light", "cover", "rgb", "rgbw", "cct") }.sorted().toList() else {
            val lights = status.optJSONArray("lights")
            val kind = if (lights?.optJSONObject(0)?.has("red") == true && lights.optJSONObject(0)?.optString("mode") != "white") "color" else "light"
            List(count("rollers")) { "roller:$it" }.ifEmpty { List(count("lights")) { "$kind:$it" }.ifEmpty { List(count("relays")) { "relay:$it" } } }
        }
        if (pieces.isEmpty()) throw CannotDo("This Shelly has nothing to switch")
        fun has(vararg names: String) = pieces.any { it.substringBefore(':') in names }
        val hasCover = has("cover", "roller")
        can(
            Skills(
                if (hasCover) setOf(Key.UP, Key.DOWN, Key.STOP) else setOf(Key.POWER), switches = !hasCover, brightness = has("light", "color", "rgb", "rgbw", "cct"), color = has("color", "rgb", "rgbw"),
                warmth = if (has("cct") || status.optJSONArray("lights")?.optJSONObject(0)?.has("temp") == true) 2700..6500 else null, position = hasCover, parts = if (pieces.size > 1) pieces.map { Choice(it, it.substringBefore(':').replaceFirstChar(Char::uppercase) + " ${it.substringAfter(':').toInt() + 1}") } else emptyList(),
            ),
        )
        show(status)
    }

    override fun refresh() = show(status())
    private fun find(status: JSONObject, piece: String): JSONObject? = if (isNew) status.optJSONObject(piece) else status.optJSONArray(when (piece.substringBefore(':')) {
        "roller" -> "rollers"
        "relay" -> "relays"
        else -> "lights"
    })?.optJSONObject(piece.substringAfter(':').toInt())

    private fun show(status: JSONObject) {
        val states = pieces.associateWith { find(status, it) ?: JSONObject() }
        val first = states[focus] ?: states.values.first()
        val isOn = states.mapValues { (_, state) -> state.optBoolean("ison", state.optBoolean("output")) }
        val rgb = first.optJSONArray("rgb")?.let { Paint.of(it.optInt(0), it.optInt(1), it.optInt(2)) } ?: if (first.has("red")) Paint.of(first.optInt("red"), first.optInt("green"), first.optInt("blue")) else null
        val watts = states.values.mapNotNull { state -> state.optDouble("apower").takeIf { !it.isNaN() } ?: state.optDouble("power").takeIf { !it.isNaN() } }.ifEmpty { status.optJSONArray("meters")?.let { list -> (0..<list.length()).mapNotNull { list.optJSONObject(it)?.optDouble("power")?.takeIf { value -> !value.isNaN() } } }.orEmpty() }
        val warmth = first.optInt("ct").takeIf { it > 0 } ?: first.optInt("temp").takeIf { it > 0 }
        now {
            it.copy(
                on = isOn.values.any { on -> on }, parts = if (pieces.size > 1) isOn else emptyMap(), brightness = first.optInt("brightness", first.optInt("gain", -1)).takeIf { value -> value >= 0 }, color = rgb, warmth = warmth, position = first.optInt("current_pos", -1).takeIf { value -> value >= 0 },
                facts = if (watts.isEmpty()) emptyList() else listOf("Power" to "%.1f W".format(watts.sum())),
            )
        }
    }

    private fun set(piece: String, on: Boolean? = null, brightness: Int? = null, rgb: Int? = null, warmth: Int? = null) {
        val name = piece.substringBefore(':')
        val id = piece.substringAfter(':').toInt()
        if (isNew) {
            val method = if (name in setOf("rgb", "rgbw", "cct")) "${name.uppercase()}.Set" else "${name.replaceFirstChar(Char::uppercase)}.Set"
            call(method, JSONObject().put("id", id).also { if (on != null) it.put("on", on) }.also { if (brightness != null) it.put("brightness", brightness) }.also { if (rgb != null) it.put("rgb", JSONArray(listOf(Paint.red(rgb), Paint.green(rgb), Paint.blue(rgb)))) }.also { if (warmth != null) it.put("ct", warmth) })
        } else {
            val values = listOfNotNull(on?.let { "turn=${if (it) "on" else "off"}" }, brightness?.let { if (name == "color") "gain=$it" else "brightness=$it" }, rgb?.let { "red=${Paint.red(it)}&green=${Paint.green(it)}&blue=${Paint.blue(it)}" }, warmth?.let { "temp=$it" })
            ask("/$name/$id?${values.joinToString("&")}")
        }
    }

    private val chosen: List<String> get() = if (focus.isEmpty()) pieces else listOf(focus)
    override fun focus(part: String) {
        focus = part
    }

    override fun power(on: Boolean) {
        for (piece in chosen) set(piece, on = on)
        now { it.copy(on = on, parts = it.parts.mapValues { (id, was) -> if (id in chosen) on else was }) }
    }

    override fun switch(part: String, on: Boolean) {
        set(part, on = on)
        now { it.copy(parts = it.parts + (part to on), on = (it.parts + (part to on)).values.any { value -> value }) }
    }

    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        Key.UP -> cover("Open")
        Key.DOWN -> cover("Close")
        Key.STOP -> cover("Stop")
        else -> throw CannotDo()
    }

    private fun cover(what: String, position: Int? = null) {
        for (piece in chosen) {
            val id = piece.substringAfter(':').toInt()
            if (isNew) call("Cover.$what", JSONObject().put("id", id).also { if (position != null) it.put("pos", position) })
            else ask("/roller/$id?go=" + if (position != null) "to_pos&roller_pos=$position" else what.lowercase())
        }
        now { it.copy(position = position ?: it.position) }
    }

    override fun turn(dial: Dial, value: Int) = when (dial) {
        Dial.BRIGHTNESS -> chosen.forEach { set(it, on = true, brightness = value.coerceIn(1, 100)) }.also { now { it.copy(on = true, brightness = value) } }
        Dial.WARMTH -> chosen.forEach { set(it, on = true, warmth = value) }.also { now { it.copy(on = true, warmth = value) } }
        Dial.POSITION -> cover("GoToPosition", value)
        else -> throw CannotDo()
    }

    override fun paint(rgb: Int) = chosen.forEach { set(it, on = true, rgb = rgb) }.also { now { it.copy(on = true, color = rgb, warmth = null) } }
}

/** Free firmware for strips whose lights have colours of their own. */
class WledLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private val port get() = gadget.port.takeIf { it > 0 } ?: 80
    private fun tell(vararg values: Pair<String, Any>) {
        Talk.http(gadget.address, port, "/json/state", binder, "POST", JSONObject(values.toMap()).toString()).good()
    }

    override fun open(host: Host) {
        val all = Talk.json(Talk.http(gadget.address, port, "/json", binder).good().body)
        val effects = all.optJSONArray("effects")
        can(Skills(setOf(Key.POWER), switches = true, brightness = true, color = true, choices = effects?.let { list -> (0..<list.length()).map { Choice("$it", list.optString(it), "Effects") }.filter { it.title != "RSVD" && it.title != "-" } }.orEmpty()))
        show(all.optJSONObject("state") ?: JSONObject())
    }

    override fun refresh() = show(Talk.json(Talk.http(gadget.address, port, "/json/state", binder).good().body))
    private fun show(state: JSONObject) {
        val segment = state.optJSONArray("seg")?.optJSONObject(0)
        val color = segment?.optJSONArray("col")?.optJSONArray(0)
        now { it.copy(on = state.optBoolean("on"), brightness = (state.optInt("bri") * 100 + 127) / 255, color = color?.let { list -> Paint.of(list.optInt(0), list.optInt(1), list.optInt(2)) }, scene = segment?.optInt("fx")?.toString().orEmpty()) }
    }

    override fun power(on: Boolean) = tell("on" to on).also { now { it.copy(on = on) } }
    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    override fun turn(dial: Dial, value: Int) = if (dial == Dial.BRIGHTNESS) tell("on" to true, "bri" to (value * 255 / 100).coerceAtLeast(1)).also { now { it.copy(on = true, brightness = value) } } else throw CannotDo()
    private fun segment(name: String, value: Any) = JSONArray(listOf(JSONObject().put(name, value)))
    override fun paint(rgb: Int) = tell("on" to true, "seg" to segment("col", JSONArray(listOf(JSONArray(listOf(Paint.red(rgb), Paint.green(rgb), Paint.blue(rgb))))))).also { now { it.copy(on = true, color = rgb) } }
    override fun choose(choice: Choice) = tell("on" to true, "seg" to segment("fx", choice.id.toInt())).also { now { it.copy(on = true, scene = choice.id) } }
}

/** All the lights behind a Hue bridge. */
class HueLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var user = ""
    private var tls = false
    private var focus = ""
    override val pace: Long get() = 150

    private fun ask(path: String, method: String = "GET", body: String = ""): String {
        val port = gadget.port.takeIf { it > 0 && it != 443 } ?: if (tls) 443 else 80
        return Talk.http(gadget.address, port, "/api$path", binder, method, body, tls = tls).good().body
    }

    /** Mistakes come as a list with one entry. */
    private fun list(text: String): JSONObject = runCatching { JSONArray(text).optJSONObject(0) }.getOrNull() ?: throw IOException("The bridge gave an answer that makes no sense")

    override fun open(host: Host) {
        // The newest bridges talk only in private.
        tls = runCatching { ask("/config") }.isFailure
        user = host["user"].orEmpty()
        if (user.isEmpty() || !knows()) user = register(host).also { host["user"] = it }
        val lights = Talk.json(ask("/$user/lights"))
        val names = lights.keys().asSequence().toList().sortedBy { it.toIntOrNull() }.map { Choice(it, lights.optJSONObject(it)?.optString("name").orEmpty()) }
        val states = names.mapNotNull { lights.optJSONObject(it.id)?.optJSONObject("state") }
        can(Skills(setOf(Key.POWER), switches = true, brightness = states.any { it.has("bri") }, color = states.any { it.has("hue") }, warmth = if (states.any { it.has("ct") }) 2000..6500 else null, parts = names))
        show(lights)
    }

    private fun knows(): Boolean = runCatching { JSONObject(ask("/$user/lights")).length() >= 0 }.getOrDefault(false)

    private fun register(host: Host): String {
        try {
            repeat(30) {
                val answer = list(ask("", "POST", """{"devicetype":"network_tools#phone"}"""))
                answer.optJSONObject("success")?.let { return it.optString("username") }
                host.hint("Press the round button on the Hue bridge.")
                Thread.sleep(1000)
            }
        } finally {
            host.hint("")
        }
        throw NotAllowed("Nobody has pressed the button on the bridge.")
    }

    override fun refresh() = show(Talk.json(ask("/$user/lights")))
    private fun show(lights: JSONObject) {
        val states = lights.keys().asSequence().mapNotNull { id -> lights.optJSONObject(id)?.optJSONObject("state")?.let { id to it } }.toMap()
        val shown = states[focus] ?: states.values.firstOrNull { it.optBoolean("on") } ?: states.values.firstOrNull() ?: return
        val mode = shown.optString("colormode")
        now {
            it.copy(
                on = if (focus.isEmpty()) states.values.any { state -> state.optBoolean("on") } else shown.optBoolean("on"), parts = states.mapValues { (_, state) -> state.optBoolean("on") }, brightness = if (shown.has("bri")) (shown.optInt("bri") * 100 / 254).coerceAtLeast(1) else null,
                warmth = shown.optInt("ct").takeIf { value -> value > 0 && mode == "ct" }?.let { value -> 1_000_000 / value }, color = if (mode == "hs" || mode == "xy") Paint.rgb(shown.optInt("hue") * 360f / 65536, shown.optInt("sat") / 254f) else null,
            )
        }
    }

    private fun tell(vararg values: Pair<String, Any>) {
        val answer = list(ask(if (focus.isEmpty()) "/$user/groups/0/action" else "/$user/lights/$focus/state", "PUT", JSONObject(values.toMap()).toString()))
        answer.optJSONObject("error")?.let { throw IOException("The bridge says: ${it.optString("description")}") }
    }

    override fun focus(part: String) {
        focus = part
        refresh()
    }

    override fun power(on: Boolean) = tell("on" to on).also { now { it.copy(on = on, parts = it.parts.mapValues { (id, was) -> if (focus.isEmpty() || id == focus) on else was }) } }
    override fun switch(part: String, on: Boolean) {
        list(ask("/$user/lights/$part/state", "PUT", JSONObject().put("on", on).toString()))
        now { it.copy(parts = it.parts + (part to on)) }
    }

    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    override fun turn(dial: Dial, value: Int) = when (dial) {
        Dial.BRIGHTNESS -> tell("on" to true, "bri" to (value * 254 / 100).coerceIn(1, 254)).also { now { it.copy(on = true, brightness = value) } }
        Dial.WARMTH -> tell("on" to true, "ct" to (1_000_000 / value).coerceIn(153, 500)).also { now { it.copy(on = true, warmth = value, color = null) } }
        else -> throw CannotDo()
    }

    override fun paint(rgb: Int) {
        val (hue, saturation) = Paint.hsv(rgb)
        tell("on" to true, "hue" to (hue * 65535 / 360).toInt(), "sat" to (saturation * 254).toInt())
        now { it.copy(on = true, color = rgb, warmth = null) }
    }
}

class NanoleafLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var token = ""
    private fun ask(path: String, method: String = "GET", body: String = "") = Talk.http(gadget.address, gadget.port.takeIf { it > 0 } ?: 16021, "/api/v1/$path", binder, method, body)

    override fun open(host: Host) {
        token = host["token"].orEmpty()
        if (token.isEmpty() || ask("$token/state").status == 401) token = register(host).also { host["token"] = it }
        val all = Talk.json(ask("$token/").good().body)
        val names = all.optJSONObject("effects")?.optJSONArray("effectsList")
        can(Skills(setOf(Key.POWER), switches = true, brightness = true, color = true, warmth = 1200..6500, choices = names?.let { list -> (0..<list.length()).map { Choice(list.optString(it), list.optString(it), "Effects") } }.orEmpty()))
        show(all.optJSONObject("state") ?: JSONObject())
    }

    private fun register(host: Host): String {
        try {
            repeat(30) {
                val reply = ask("new", "POST")
                if (reply.status in 200..299) return Talk.json(reply.body).optString("auth_token")
                host.hint("Hold the power button on the Nanoleaf for about 6 seconds, until it blinks.")
                Thread.sleep(1000)
            }
        } finally {
            host.hint("")
        }
        throw NotAllowed("The Nanoleaf has not let this phone in.")
    }

    override fun refresh() = show(Talk.json(ask("$token/state").good().body))
    private fun show(state: JSONObject) {
        fun number(name: String) = state.optJSONObject(name)?.optInt("value") ?: 0
        val mode = state.optString("colorMode")
        now { it.copy(on = state.optJSONObject("on")?.optBoolean("value"), brightness = number("brightness"), color = if (mode == "hs") Paint.rgb(number("hue").toFloat(), number("sat") / 100f) else null, warmth = number("ct").takeIf { mode == "ct" }) }
    }

    private fun tell(vararg values: Pair<String, Any>) {
        ask("$token/state", "PUT", JSONObject(values.associate { (name, value) -> name to JSONObject().put("value", value) }).toString()).good()
    }

    override fun power(on: Boolean) = tell("on" to on).also { now { it.copy(on = on) } }
    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    override fun turn(dial: Dial, value: Int) = when (dial) {
        Dial.BRIGHTNESS -> tell("on" to true, "brightness" to value).also { now { it.copy(on = true, brightness = value) } }
        Dial.WARMTH -> tell("on" to true, "ct" to value).also { now { it.copy(on = true, warmth = value, color = null) } }
        else -> throw CannotDo()
    }

    override fun paint(rgb: Int) {
        val (hue, saturation) = Paint.hsv(rgb)
        tell("on" to true, "hue" to hue.toInt(), "sat" to (saturation * 100).toInt())
        now { it.copy(on = true, color = rgb, warmth = null) }
    }

    override fun choose(choice: Choice) {
        ask("$token/effects", "PUT", JSONObject().put("select", choice.id).toString()).good()
        now { it.copy(on = true, scene = choice.id) }
    }
}

class ElgatoLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private fun ask(method: String = "GET", body: String = "") = Talk.json(Talk.http(gadget.address, gadget.port.takeIf { it > 0 } ?: 9123, "/elgato/lights", binder, method, body).good().body)

    override fun open(host: Host) {
        can(Skills(setOf(Key.POWER), switches = true, brightness = true, warmth = 2900..7000))
        refresh()
    }

    private fun show(answer: JSONObject) {
        val light = answer.optJSONArray("lights")?.optJSONObject(0) ?: return
        now { it.copy(on = light.optInt("on") == 1, brightness = light.optInt("brightness"), warmth = light.optInt("temperature").takeIf { value -> value > 0 }?.let { value -> 1_000_000 / value }) }
    }

    override fun refresh() = show(ask())
    private fun tell(vararg values: Pair<String, Any>) = show(ask("PUT", JSONObject().put("numberOfLights", 1).put("lights", JSONArray(listOf(JSONObject(values.toMap())))).toString()))
    override fun power(on: Boolean) = tell("on" to if (on) 1 else 0)
    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    override fun turn(dial: Dial, value: Int) = when (dial) {
        Dial.BRIGHTNESS -> tell("on" to 1, "brightness" to value)
        Dial.WARMTH -> tell("on" to 1, "temperature" to (1_000_000 / value).coerceIn(143, 344))
        else -> throw CannotDo()
    }
}
