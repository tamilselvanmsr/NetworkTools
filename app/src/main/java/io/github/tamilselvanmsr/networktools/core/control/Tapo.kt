package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.openTcp
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

/**
 * TP-Link's newer bulbs, strips and plugs. They want to know the owner's login, which never leaves the phone: both
 * sides only prove to each other that they know it.
 */
class TapoLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var cookie = ""
    private var cipher: Cipherer? = null
    private var user = ""
    private var password = ""
    private var children = emptyList<Choice>()

    override fun open(host: Host) {
        user = host["user"].orEmpty()
        password = host["password"].orEmpty()
        if (!shake()) {
            val (name, secret) = host.login("Login of the Tapo app", "This device only obeys the owner of its TP-Link account. The login stays on this phone, encrypted.") ?: throw NotAllowed("Not connected, because there was no login.")
            user = name.trim()
            password = secret
            if (!shake()) throw NotAllowed("The device does not accept this login. Capital letters in the address count, too.")
            host["user"] = user
            host["password"] = password
        }
        val info = ask("get_device_info")
        children = runCatching { ask("get_child_device_list", JSONObject().put("start_index", 0)).optJSONArray("child_device_list") }.getOrNull()?.let { all -> (0..<all.length()).mapNotNull(all::optJSONObject).filter { it.has("device_on") }.map { Choice(it.optString("device_id"), plain(it.optString("nickname")).ifEmpty { "Outlet ${it.optInt("position")}" }) } }.orEmpty()
        val range = info.optJSONArray("color_temp_range")?.let { it.optInt(0)..it.optInt(1) } ?: 2500..6500
        can(
            Skills(
                setOf(Key.POWER), switches = true, brightness = info.has("brightness"), color = info.has("hue"), warmth = range.takeIf { info.has("color_temp") && it.last > it.first }, speeds = if (info.has("fan_speed_level")) 4 else 0,
                choices = if (info.has("dynamic_light_effect_enable")) listOf(Choice("L1", "Party", "Scenes"), Choice("L2", "Relax", "Scenes")) else emptyList(), parts = children,
            ),
        )
        show(info)
    }

    /** False for a wrong login. */
    private fun shake(): Boolean {
        val mine = ByteArray(16).also(SecureRandom()::nextBytes)
        cookie = ""
        val answer = post("/app/handshake1", mine)
        if (answer.size != 48) throw IOException("The device speaks an older or a newer language than this app. Update it in the Tapo app.")
        val theirs = answer.copyOf(16)
        val proof = answer.copyOfRange(16, 48)
        val secret = secret(user, password)
        if (!hash(mine, theirs, secret).contentEquals(proof)) return false
        post("/app/handshake2", hash(theirs, mine, secret))
        cipher = Cipherer(mine, theirs, secret)
        return true
    }

    private fun post(path: String, body: ByteArray): ByteArray {
        binder.openTcp(gadget.address, gadget.port.takeIf { it > 0 } ?: 80, PATIENCE).use { socket ->
            val head = "POST $path HTTP/1.1\r\nHost: ${gadget.address}\r\nContent-Type: application/octet-stream\r\nContent-Length: ${body.size}\r\nConnection: close\r\n" + (if (cookie.isEmpty()) "" else "Cookie: $cookie\r\n") + "\r\n"
            Journal.sent(gadget.address, Journal.path(socket), if ("handshake" in path) "Handshake: POST $path" else "POST $path, encrypted") { "${body.size} bytes" }
            socket.getOutputStream().write(head.toByteArray() + body)
            val input = socket.getInputStream()
            val text = StringBuilder()
            while (!text.endsWith("\r\n\r\n")) {
                val byte = input.read()
                if (byte < 0 || text.length > 16_384) throw IOException("The device has closed the connection")
                text.append(byte.toChar())
            }
            val lines = text.lines()
            val status = lines.first().split(' ').getOrNull(1)?.toIntOrNull() ?: 0
            Journal.heard(gadget.address, Journal.path(socket), "HTTP $status to $path")
            if (status == 403) throw Expired()
            if (status != 200) throw IOException("The device says no ($status)")
            lines.firstOrNull { it.startsWith("Set-Cookie:", ignoreCase = true) }?.let { cookie = it.substringAfter(':').trim().substringBefore(';') }
            val size = lines.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
            val content = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (content.size() < size.coerceAtMost(500_000)) {
                val count = input.read(buffer)
                if (count < 0) break
                content.write(buffer, 0, count)
            }
            return content.toByteArray()
        }
    }

    /** The device forgets everybody after a day. */
    private class Expired : IOException("The device has forgotten this phone")

    private fun ask(method: String, parameters: JSONObject? = null): JSONObject {
        val question = JSONObject().put("method", method).put("params", parameters ?: JSONObject.NULL).toString().toByteArray()
        fun once(): String {
            val cipher = cipher ?: throw IOException("Not connected")
            val (number, body) = cipher.encrypt(question)
            Journal.sent(gadget.address, "KLAP", "Order $method, before it gets encrypted") { String(question) }
            return String(cipher.decrypt(number, post("/app/request?seq=$number", body))).also { text -> Journal.heard(gadget.address, "KLAP", "Answer to $method, decrypted") { text } }
        }
        val answer = Talk.json(
            try {
                once()
            } catch (_: Expired) {
                if (!shake()) throw NotAllowed("The device no longer accepts the login.")
                once()
            },
        )
        val error = answer.optInt("error_code")
        if (error != 0) throw IOException("The device says no ($error)")
        return answer.optJSONObject("result") ?: JSONObject()
    }

    private fun plain(text: String) = runCatching { String(Base64.getDecoder().decode(text)) }.getOrDefault("")

    override fun refresh() = show(ask("get_device_info"))
    private fun show(info: JSONObject) {
        val watts = if (info.has("brightness")) null else runCatching { ask("get_energy_usage").optInt("current_power", -1) }.getOrNull()?.takeIf { it >= 0 }
        val states = if (children.isEmpty()) emptyMap() else runCatching { ask("get_child_device_list", JSONObject().put("start_index", 0)).optJSONArray("child_device_list") }.getOrNull()?.let { all -> (0..<all.length()).mapNotNull(all::optJSONObject).associate { it.optString("device_id") to it.optBoolean("device_on") } }.orEmpty()
        val white = info.optInt("color_temp")
        now {
            it.copy(
                on = if (states.isEmpty()) info.optBoolean("device_on") else states.values.any { on -> on }, parts = states, brightness = info.optInt("brightness", -1).takeIf { value -> value >= 0 }, warmth = white.takeIf { value -> value > 0 }, speed = if (info.has("fan_speed_level")) (if (info.optBoolean("device_on")) info.optInt("fan_speed_level") else 0) else null,
                color = if (white == 0 && info.has("hue") && !info.isNull("hue")) Paint.rgb(info.optInt("hue").toFloat(), info.optInt("saturation") / 100f) else null,
                facts = listOfNotNull(watts?.let { value -> "Power" to "%.1f W".format(value / 1000.0) }, info.optInt("rssi").takeIf { value -> value < 0 }?.let { value -> "Wi-Fi signal" to "$value dBm" }),
            )
        }
    }

    private fun tell(vararg values: Pair<String, Any>) {
        ask("set_device_info", JSONObject(values.toMap()))
    }

    override fun power(on: Boolean) = if (children.isNotEmpty()) children.forEach { switch(it.id, on) } else tell("device_on" to on).also { now { it.copy(on = on) } }
    override fun switch(part: String, on: Boolean) {
        val inner = JSONObject().put("method", "set_device_info").put("params", JSONObject().put("device_on", on))
        ask("control_child", JSONObject().put("device_id", part).put("requestData", inner))
        now { it.copy(parts = it.parts + (part to on), on = (it.parts + (part to on)).values.any { value -> value }) }
    }

    override fun press(key: Key, touch: Touch) = when (key) {
        Key.POWER -> power(state.value.on != true)
        Key.POWER_ON -> power(true)
        Key.POWER_OFF -> power(false)
        else -> throw CannotDo()
    }

    override fun turn(dial: Dial, value: Int) = when (dial) {
        Dial.BRIGHTNESS -> tell("device_on" to true, "brightness" to value.coerceIn(1, 100)).also { now { it.copy(on = true, brightness = value) } }
        Dial.WARMTH -> tell("device_on" to true, "color_temp" to value).also { now { it.copy(on = true, warmth = value, color = null) } }
        Dial.SPEED -> (if (value == 0) tell("device_on" to false) else tell("device_on" to true, "fan_speed_level" to value)).also { now { it.copy(on = value > 0, speed = value) } }
        else -> throw CannotDo()
    }

    override fun paint(rgb: Int) {
        val (hue, saturation) = Paint.hsv(rgb)
        tell("device_on" to true, "hue" to hue.toInt().coerceIn(0, 360), "saturation" to (saturation * 100).toInt().coerceIn(0, 100), "color_temp" to 0)
        now { it.copy(on = true, color = rgb, warmth = null) }
    }

    override fun choose(choice: Choice) {
        ask("set_dynamic_light_effect_rule_enable", JSONObject().put("enable", true).put("id", choice.id))
        now { it.copy(on = true, scene = choice.id) }
    }

    /** Encrypts every question with a number that goes up. */
    internal class Cipherer(mine: ByteArray, theirs: ByteArray, secret: ByteArray) {
        private val key = SecretKeySpec(hash("lsk".toByteArray(), mine, theirs, secret).copyOf(16), "AES")
        private val start = hash("iv".toByteArray(), mine, theirs, secret)
        private val seal = hash("ldk".toByteArray(), mine, theirs, secret).copyOf(28)
        private var number = ByteBuffer.wrap(start, 28, 4).getInt()

        private fun bytes(number: Int): ByteArray = ByteBuffer.allocate(4).putInt(number).array()
        private fun crypt(mode: Int, number: Int, data: ByteArray): ByteArray = Cipher.getInstance("AES/CBC/PKCS5Padding").run {
            init(mode, key, IvParameterSpec(start.copyOf(12) + bytes(number)))
            doFinal(data)
        }

        fun encrypt(data: ByteArray): Pair<Int, ByteArray> {
            number++
            val body = crypt(Cipher.ENCRYPT_MODE, number, data)
            return number to hash(seal, bytes(number), body) + body
        }

        fun decrypt(number: Int, data: ByteArray): ByteArray = if (data.size <= 32) throw IOException("The device gave no answer") else crypt(Cipher.DECRYPT_MODE, number, data.copyOfRange(32, data.size))
    }

    internal companion object {
        fun hash(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run {
            parts.forEach(::update)
            digest()
        }

        fun secret(user: String, password: String): ByteArray {
            fun short(text: String) = MessageDigest.getInstance("SHA-1").digest(text.toByteArray())
            return hash(short(user), short(password))
        }
    }
}
