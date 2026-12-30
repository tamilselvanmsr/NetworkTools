package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.control.AndroidTvLine
import io.github.tamilselvanmsr.networktools.core.control.BroadlinkLine
import io.github.tamilselvanmsr.networktools.core.control.CannotDo
import io.github.tamilselvanmsr.networktools.core.control.CastLine
import io.github.tamilselvanmsr.networktools.core.control.Choice
import io.github.tamilselvanmsr.networktools.core.control.DenonLine
import io.github.tamilselvanmsr.networktools.core.control.Dial
import io.github.tamilselvanmsr.networktools.core.control.ElgatoLine
import io.github.tamilselvanmsr.networktools.core.control.Finder
import io.github.tamilselvanmsr.networktools.core.control.FireTvLine
import io.github.tamilselvanmsr.networktools.core.control.GadgetKind
import io.github.tamilselvanmsr.networktools.core.control.HubBeam
import io.github.tamilselvanmsr.networktools.core.control.HueLine
import io.github.tamilselvanmsr.networktools.core.control.IrProtocol
import io.github.tamilselvanmsr.networktools.core.control.KasaLine
import io.github.tamilselvanmsr.networktools.core.control.Key
import io.github.tamilselvanmsr.networktools.core.control.KnownIr
import io.github.tamilselvanmsr.networktools.core.control.KodiLine
import io.github.tamilselvanmsr.networktools.core.control.LgLine
import io.github.tamilselvanmsr.networktools.core.control.LifxLine
import io.github.tamilselvanmsr.networktools.core.control.MagicHomeLine
import io.github.tamilselvanmsr.networktools.core.control.NanoleafLine
import io.github.tamilselvanmsr.networktools.core.control.NotAllowed
import io.github.tamilselvanmsr.networktools.core.control.NotPaired
import io.github.tamilselvanmsr.networktools.core.control.OnkyoLine
import io.github.tamilselvanmsr.networktools.core.control.Paint
import io.github.tamilselvanmsr.networktools.core.control.PanasonicLine
import io.github.tamilselvanmsr.networktools.core.control.PhilipsLine
import io.github.tamilselvanmsr.networktools.core.control.ProtoReader
import io.github.tamilselvanmsr.networktools.core.control.ProtoWriter
import io.github.tamilselvanmsr.networktools.core.control.RadioCode
import io.github.tamilselvanmsr.networktools.core.control.RendererLine
import io.github.tamilselvanmsr.networktools.core.control.RokuLine
import io.github.tamilselvanmsr.networktools.core.control.SamsungLine
import io.github.tamilselvanmsr.networktools.core.control.ShellyLine
import io.github.tamilselvanmsr.networktools.core.control.SonyLine
import io.github.tamilselvanmsr.networktools.core.control.SoundTouchLine
import io.github.tamilselvanmsr.networktools.core.control.TapoLine
import io.github.tamilselvanmsr.networktools.core.control.TasmotaLine
import io.github.tamilselvanmsr.networktools.core.control.Speech
import io.github.tamilselvanmsr.networktools.core.control.Touch
import io.github.tamilselvanmsr.networktools.core.control.VizioLine
import io.github.tamilselvanmsr.networktools.core.control.Way
import io.github.tamilselvanmsr.networktools.core.control.WizLine
import io.github.tamilselvanmsr.networktools.core.control.WledLine
import io.github.tamilselvanmsr.networktools.core.control.YamahaLine
import io.github.tamilselvanmsr.networktools.core.control.YeelightLine
import io.github.tamilselvanmsr.networktools.core.net.MdnsService
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.SmartHome
import io.github.tamilselvanmsr.networktools.core.net.UpnpDevice
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every kind of device on the network, played by a small server that answers as the real one does. */
class ControlDevicesTest {
    private val binder = NetBinder.Default

    private fun until(what: String, isTrue: () -> Boolean) {
        repeat(150) { if (isTrue()) return else Thread.sleep(20) }
        assertTrue(what, isTrue())
    }

    // Lights and plugs

    @Test
    fun `controls WiZ`() {
        val pilot = JSONObject("""{"mac":"a8bb50000000","rssi":-55,"state":true,"sceneId":0,"temp":2700,"dimming":60}""")
        FakeUdp { question ->
            val asked = JSONObject(String(question))
            val result = when (asked.getString("method")) {
                "getSystemConfig" -> JSONObject("""{"moduleName":"ESP01_SHRGB1C_31","fwVersion":"1.31.36"}""")
                "getPilot" -> pilot
                "setPilot" -> JSONObject().put("success", true).also { asked.getJSONObject("params").let { params -> params.keys().forEach { pilot.put(it, params.get(it)) } } }
                else -> null
            }
            (if (result == null) JSONObject().put("error", JSONObject().put("code", -32601)) else JSONObject().put("result", result)).put("method", asked.getString("method")).toString().toByteArray()
        }.use { bulb ->
            WizLine(gadget(Way.WIZ, bulb.port), binder).use { line ->
                line.open(Person())
                assertTrue(line.skills.value.color && line.skills.value.choices.size > 25)
                assertEquals(60, line.state.value.brightness)
                assertEquals(2700, line.state.value.warmth)
                line.press(Key.POWER)
                assertFalse(pilot.getBoolean("state"))
                line.paint(0x102030)
                assertEquals(listOf(16, 32, 48, true), listOf(pilot.getInt("r"), pilot.getInt("g"), pilot.getInt("b"), pilot.getBoolean("state")))
                line.turn(Dial.BRIGHTNESS, 3)
                assertEquals("It goes no lower than ten percent", 10, pilot.getInt("dimming"))
                line.choose(line.skills.value.choices.first { it.title == "Party" })
                assertEquals(4, pilot.getInt("sceneId"))
            }
        }
    }

    @Test
    fun `controls Yeelight`() {
        val orders = CopyOnWriteArrayList<String>()
        FakeLine { socket ->
            val reader = socket.getInputStream().bufferedReader()
            while (true) {
                val asked = JSONObject(reader.readLine() ?: break)
                val values = asked.getJSONArray("params")
                orders += asked.getString("method") + values
                val result = if (asked.getString("method") == "get_prop") JSONArray((0..<values.length()).map { mapOf("power" to "off", "bright" to "55", "ct" to "3500", "rgb" to "255", "color_mode" to "2")[values.getString(it)] }) else JSONArray(listOf("ok"))
                // It also tells everybody what has changed.
                socket.getOutputStream().write("""{"method":"props","params":{"power":"on"}}${"\r\n"}${JSONObject().put("id", asked.getInt("id")).put("result", result)}${"\r\n"}""".toByteArray())
            }
        }.use { lamp ->
            YeelightLine(gadget(Way.YEELIGHT, lamp.port), binder).use { line ->
                line.open(Person())
                assertEquals(listOf(false, 55, 3500), line.state.value.let { listOf(it.on, it.brightness, it.warmth) })
                line.turn(Dial.BRIGHTNESS, 80)
                assertEquals("It has to be on first", listOf("""set_power["on","smooth",300]""", """set_bright[80,"smooth",300]"""), orders.takeLast(2))
                line.paint(0xFF0000)
                assertEquals("""set_rgb[16711680,"smooth",300]""", orders.last())
            }
        }
    }

    @Test
    fun `controls LIFX`() {
        var (hue, saturation, brightness, kelvin) = listOf(0, 0, 0x7FFF, 3500)
        var power = 0
        FakeUdp { question ->
            val asked = ByteBuffer.wrap(question).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(question.size, asked.getShort(0).toInt())
            val kind = asked.getShort(32).toInt()
            if (kind == 102) {
                hue = asked.getShort(37).toInt() and 0xFFFF
                saturation = asked.getShort(39).toInt() and 0xFFFF
                brightness = asked.getShort(41).toInt() and 0xFFFF
                kelvin = asked.getShort(43).toInt() and 0xFFFF
            }
            if (kind == 117) power = asked.getShort(36).toInt() and 0xFFFF
            val answer = ByteBuffer.allocate(if (kind == 101) 88 else 36).order(ByteOrder.LITTLE_ENDIAN)
            question.copyInto(answer.array(), 0, 0, 36)
            answer.putShort(0, answer.capacity().toShort()).putShort(32, if (kind == 101) 107 else 45)
            if (kind == 101) answer.putShort(36, hue.toShort()).putShort(38, saturation.toShort()).putShort(40, brightness.toShort()).putShort(42, kelvin.toShort()).putShort(46, power.toShort())
            answer.array()
        }.use { bulb ->
            LifxLine(gadget(Way.LIFX, bulb.port), binder).use { line ->
                line.open(Person())
                assertEquals(listOf(false, 50, 3500), line.state.value.let { listOf(it.on, it.brightness, it.warmth) })
                line.paint(0x00FF00)
                assertEquals(listOf(0x5555, 0xFFFF, 0xFFFF), listOf(hue, saturation, power))
                line.turn(Dial.WARMTH, 5000)
                assertEquals(listOf(0, 5000), listOf(saturation, kelvin))
                line.power(false)
                line.refresh()
                assertEquals(false, line.state.value.on)
            }
        }
    }

    @Test
    fun `controls Kasa strips and bulbs`() {
        val orders = CopyOnWriteArrayList<JSONObject>()
        fun serving(info: JSONObject) = FakeLine { socket ->
            val input = DataInputStream(socket.getInputStream())
            val asked = JSONObject(String(SmartHome.kasaCipher(ByteArray(input.readInt()).also(input::readFully), encrypt = false)))
            orders += asked
            val module = asked.keys().asSequence().first { it != "context" }
            val method = asked.getJSONObject(module).keys().next()
            val answer = SmartHome.kasaCipher(JSONObject().put(module, JSONObject().put(method, if (method == "get_sysinfo") info else JSONObject().put("err_code", 0))).toString().toByteArray(), encrypt = true)
            socket.getOutputStream().write(ByteBuffer.allocate(4 + answer.size).putInt(answer.size).put(answer).array())
        }
        serving(JSONObject("""{"model":"HS300(US)","deviceId":"D1","feature":"TIM","rssi":-40,"children":[{"id":"00","state":1,"alias":"Lamp"},{"id":"01","state":0,"alias":"Fan"}],"err_code":0}""")).use { strip ->
            KasaLine(gadget(Way.KASA, strip.port), binder).use { line ->
                line.open(Person())
                assertEquals(listOf("Lamp", "Fan"), line.skills.value.parts.map { it.title })
                assertEquals(mapOf("D100" to true, "D101" to false), line.state.value.parts)
                line.switch("D101", true)
                assertEquals("""["D101"]""", orders.last().getJSONObject("context").getJSONArray("child_ids").toString())
                assertEquals(1, orders.last().getJSONObject("system").getJSONObject("set_relay_state").getInt("state"))
                assertEquals(true, line.state.value.parts["D101"])
            }
        }
        serving(JSONObject("""{"model":"KL130","light_state":{"on_off":0,"dft_on_state":{"hue":120,"saturation":100,"color_temp":0,"brightness":30}},"is_dimmable":1,"is_color":1,"is_variable_color_temp":1,"err_code":0}""")).use { bulb ->
            KasaLine(gadget(Way.KASA, bulb.port), binder).use { line ->
                line.open(Person())
                assertEquals(listOf(false, 30, 0x00FF00), line.state.value.let { listOf(it.on, it.brightness, it.color) })
                line.paint(0x0000FF)
                val sent = orders.last().getJSONObject("smartlife.iot.smartbulb.lightingservice").getJSONObject("transition_light_state")
                assertEquals(listOf(240, 100, 0, 1), listOf("hue", "saturation", "color_temp", "on_off").map(sent::getInt))
            }
        }
    }

    /** TP-Link's newer language, from the device's side. */
    private class FakeTapo(private val user: String, private val password: String) {
        private var mine = ByteArray(0)
        private val theirs = ByteArray(16) { (it * 7).toByte() }
        private fun hash(vararg parts: ByteArray) = MessageDigest.getInstance("SHA-256").digest(parts.reduce(ByteArray::plus))
        private fun sha1(text: String) = MessageDigest.getInstance("SHA-1").digest(text.toByteArray())
        private val secret = hash(sha1(user), sha1(password))
        val info = JSONObject("""{"device_on":true,"brightness":40,"hue":0,"saturation":0,"color_temp":2700,"color_temp_range":[2500,6500],"dynamic_light_effect_enable":false,"rssi":-50}""")
        var isForgetful = false
        val server = FakeLine { socket ->
            val input = socket.getInputStream()
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
            val size = head.lines().first { it.startsWith("Content-Length") }.substringAfter(':').trim().toInt()
            val body = ByteArray(size).also { DataInputStream(input).readFully(it) }
            val path = head.toString().split(' ')[1]
            fun tell(status: Int, answer: ByteArray, cookie: Boolean = false) = socket.getOutputStream().write("HTTP/1.1 $status X\r\n${if (cookie) "Set-Cookie: TP_SESSIONID=abc;TIMEOUT=86400\r\n" else ""}Content-Length: ${answer.size}\r\n\r\n".toByteArray() + answer)
            when {
                path == "/app/handshake1" -> {
                    mine = body
                    tell(200, theirs + hash(mine, theirs, secret), cookie = true)
                }
                "Cookie: TP_SESSIONID=abc" !in head -> tell(400, ByteArray(0))
                path == "/app/handshake2" -> tell(if (body.contentEquals(hash(theirs, mine, secret))) 200 else 403, ByteArray(0))
                isForgetful -> tell(403, ByteArray(0)).also { isForgetful = false }
                else -> {
                    val number = path.substringAfter("seq=").toInt()
                    val key = SecretKeySpec(hash("lsk".toByteArray(), mine, theirs, secret).copyOf(16), "AES")
                    val start = hash("iv".toByteArray(), mine, theirs, secret).copyOf(12) + ByteBuffer.allocate(4).putInt(number).array()
                    val seal = hash("ldk".toByteArray(), mine, theirs, secret).copyOf(28)
                    check(body.copyOf(32).contentEquals(hash(seal, ByteBuffer.allocate(4).putInt(number).array(), body.copyOfRange(32, body.size)))) { "The seal is broken" }
                    fun crypt(mode: Int, data: ByteArray) = Cipher.getInstance("AES/CBC/PKCS5Padding").run {
                        init(mode, key, IvParameterSpec(start))
                        doFinal(data)
                    }
                    val question = JSONObject(String(crypt(Cipher.DECRYPT_MODE, body.copyOfRange(32, body.size))))
                    val answer = when (question.getString("method")) {
                        "get_device_info" -> JSONObject().put("error_code", 0).put("result", info)
                        "set_device_info" -> JSONObject().put("error_code", 0).also { question.getJSONObject("params").let { params -> params.keys().forEach { info.put(it, params.get(it)) } } }
                        else -> JSONObject().put("error_code", -1002)
                    }
                    val secret = crypt(Cipher.ENCRYPT_MODE, answer.toString().toByteArray())
                    tell(200, hash(seal, ByteBuffer.allocate(4).putInt(number).array(), secret) + secret)
                }
            }
        }
    }

    @Test
    fun `controls Tapo with the owner's login`() {
        val bulb = FakeTapo("me@example.com", "secret")
        bulb.server.use { server ->
            val person = Person(login = "me@example.com" to "secret")
            TapoLine(gadget(Way.TAPO, server.port), binder).use { line ->
                line.open(person)
                assertEquals("secret", person.saved["password"])
                assertEquals(listOf(true, 40, 2700), line.state.value.let { listOf(it.on, it.brightness, it.warmth) })
                line.paint(0xFF0000)
                assertEquals(listOf(0, 100, 0), listOf("hue", "saturation", "color_temp").map(bulb.info::getInt))
                // After a day, the device has to be greeted again.
                bulb.isForgetful = true
                line.turn(Dial.BRIGHTNESS, 70)
                assertEquals(70, bulb.info.getInt("brightness"))
            }
            // The next time nobody is asked.
            TapoLine(gadget(Way.TAPO, server.port), binder).use { it.open(person) }
            assertEquals(1, person.questions)
            assertThrows(NotAllowed::class.java) { TapoLine(gadget(Way.TAPO, server.port), binder).open(Person(login = "me@example.com" to "wrong")) }
            assertThrows(NotAllowed::class.java) { TapoLine(gadget(Way.TAPO, server.port), binder).open(Person()) }
            assertEquals(emptyList<Throwable>(), server.problems)
        }
    }

    @Test
    fun `controls strips for Magic Home`() {
        val orders = CopyOnWriteArrayList<String>()
        FakeLine { socket ->
            val input = socket.getInputStream()
            val buffer = ByteArray(64)
            val count = input.read(buffer)
            val order = buffer.copyOf(count)
            assertEquals("The sum at the end", order.dropLast(1).sum().toByte(), order.last())
            orders += order.hex()
            if (order[0] == 0x81.toByte()) socket.getOutputStream().write(hex("8133 23 61 01 00 800000 00 03 00 00 5c"))
        }.use { strip ->
            MagicHomeLine(gadget(Way.MAGIC_HOME, strip.port), binder).use { line ->
                line.open(Person())
                assertEquals(listOf(true, 50, 0xFF0000), line.state.value.let { listOf(it.on, it.brightness, it.color) })
                assertEquals(20, line.skills.value.choices.size)
                line.paint(0x0000FF)
                until("The colour arrives") { orders.last().startsWith("3100007f") }
                line.power(false)
                until("The order arrives") { orders.last() == "71240fa4" }
            }
            assertEquals(emptyList<Throwable>(), strip.problems)
        }
    }

    @Test
    fun `controls Tasmota, Shelly and WLED`() {
        val state = JSONObject("""{"POWER":"ON","Dimmer":45,"HSBColor":"120,100,45","CT":250,"Scheme":0,"Wifi":{"Signal":-61}}""")
        FakeWeb { asked ->
            val command = java.net.URLDecoder.decode(asked.path.substringAfter("cmnd="), "UTF-8")
            if (command.startsWith("Power0")) state.put("POWER", command.substringAfter(' '))
            Told(state.toString())
        }.use { web ->
            TasmotaLine(gadget(Way.TASMOTA, web.port), binder).use { line ->
                line.open(Person())
                assertEquals(listOf(true, 45, 0x00FF00), line.state.value.let { listOf(it.on, it.brightness, it.color) })
                line.press(Key.POWER)
                assertEquals(false, line.state.value.on)
                line.paint(0xFF8000)
                assertEquals("GET /cm?cmnd=Color2+FF8000", web.last.replace("%20", "+"))
                line.turn(Dial.WARMTH, 4000)
                assertTrue(web.last, "CT+250" in web.last.replace("%20", "+"))
            }
        }
        val rpc = CopyOnWriteArrayList<String>()
        FakeWeb { asked ->
            if (asked.path == "/shelly") return@FakeWeb Told("""{"id":"shellyplus2pm-1","gen":2}""")
            val question = JSONObject(asked.body)
            rpc += question.getString("method") + question.getJSONObject("params")
            Told(JSONObject().put("id", 1).put("result", if (question.getString("method") == "Shelly.GetStatus") JSONObject("""{"sys":{},"switch:0":{"id":0,"output":true,"apower":12.5},"switch:1":{"id":1,"output":false,"apower":0}}""") else JSONObject()).toString())
        }.use { web ->
            ShellyLine(gadget(Way.SHELLY, web.port), binder).use { line ->
                line.open(Person())
                assertEquals(mapOf("switch:0" to true, "switch:1" to false), line.state.value.parts)
                assertEquals("Power" to "12.5 W", line.state.value.facts.single())
                line.switch("switch:1", true)
                assertEquals("""Switch.Set{"id":1,"on":true}""", rpc.last())
            }
        }
        // The first ones do it with plain addresses.
        FakeWeb { asked -> Told(if (asked.path == "/shelly") """{"type":"SHSW-25","mac":"A"}""" else if (asked.path == "/status") """{"rollers":[{"state":"stop","current_pos":30,"power":0}],"relays":[{},{}]}""" else "{}") }.use { web ->
            ShellyLine(gadget(Way.SHELLY, web.port), binder).use { line ->
                line.open(Person())
                assertEquals(30, line.state.value.position)
                line.press(Key.UP)
                assertEquals("GET /roller/0?go=open", web.last)
                line.turn(Dial.POSITION, 75)
                assertEquals("GET /roller/0?go=to_pos&roller_pos=75", web.last)
            }
        }
        FakeWeb { asked -> Told(if (asked.path == "/json") """{"state":{"on":true,"bri":128,"seg":[{"fx":2,"col":[[255,0,0],[0,0,0]]}]},"info":{},"effects":["Solid","Blink","Breathe","RSVD"]}""" else """{"success":true}""") }.use { web ->
            WledLine(gadget(Way.WLED, web.port), binder).use { line ->
                line.open(Person())
                assertEquals(listOf(50, 0xFF0000, "2"), line.state.value.let { listOf(it.brightness, it.color, it.scene) })
                assertEquals(listOf("Solid", "Blink", "Breathe"), line.skills.value.choices.map { it.title })
                line.paint(0x00FF00)
                assertEquals("""[[0,255,0]]""", JSONObject(web.asked.last().body).getJSONArray("seg").getJSONObject(0).getJSONArray("col").toString())
            }
        }
    }

    @Test
    fun `controls a Hue bridge after its button was pressed`() {
        var presses = 0
        val lights = JSONObject("""{"1":{"name":"Sofa","state":{"on":true,"bri":254,"hue":0,"sat":254,"colormode":"hs"}},"2":{"name":"Desk","state":{"on":false,"bri":100,"ct":370,"colormode":"ct"}}}""")
        FakeWeb { asked ->
            Told(
                when {
                    asked.path == "/api/config" -> """{"name":"Bridge","bridgeid":"X"}"""
                    asked.path == "/api" -> if (++presses < 2) """[{"error":{"type":101,"description":"link button not pressed"}}]""" else """[{"success":{"username":"key"}}]"""
                    asked.path == "/api/key/lights" -> lights.toString()
                    asked.method == "PUT" -> """[{"success":{}}]"""
                    else -> """[{"error":{"type":1,"description":"unauthorized user"}}]"""
                },
            )
        }.use { web ->
            val person = Person()
            HueLine(gadget(Way.HUE, web.port), binder).use { line ->
                line.open(person)
                assertEquals("key", person.saved["user"])
                assertTrue(person.hints.any { "button" in it })
                assertEquals(listOf("Sofa", "Desk"), line.skills.value.parts.map { it.title })
                assertEquals(mapOf("1" to true, "2" to false), line.state.value.parts)
                line.power(false)
                assertEquals("""PUT /api/key/groups/0/action {"on":false}""", web.last)
                line.focus("2")
                assertEquals(2702, line.state.value.warmth)
                line.turn(Dial.BRIGHTNESS, 50)
                assertTrue(web.last, web.last.startsWith("PUT /api/key/lights/2/state") && "\"bri\":127" in web.last)
            }
        }
    }

    @Test
    fun `controls Nanoleaf and Elgato`() {
        var tries = 0
        val state = """{"on":{"value":true},"brightness":{"value":80},"hue":{"value":240},"sat":{"value":100},"ct":{"value":4000},"colorMode":"hs"}"""
        FakeWeb { asked ->
            when {
                asked.path == "/api/v1/new" -> if (++tries < 2) Told("", 403) else Told("""{"auth_token":"T"}""")
                asked.path == "/api/v1/T/" -> Told("""{"name":"Leaf","state":$state,"effects":{"effectsList":["Forest","Snowfall"]}}""")
                asked.path == "/api/v1/T/state" && asked.method == "GET" -> Told(state)
                asked.method == "PUT" -> Told("", 204)
                else -> Told("", 401)
            }
        }.use { web ->
            NanoleafLine(gadget(Way.NANOLEAF, web.port), binder).use { line ->
                line.open(Person())
                assertEquals(0x0000FF, line.state.value.color)
                line.choose(line.skills.value.choices[1])
                assertEquals("""PUT /api/v1/T/effects {"select":"Snowfall"}""", web.last)
            }
        }
        val light = JSONObject("""{"on":0,"brightness":20,"temperature":200}""")
        FakeWeb { asked ->
            if (asked.method == "PUT") JSONObject(asked.body).getJSONArray("lights").getJSONObject(0).let { new -> new.keys().forEach { light.put(it, new.get(it)) } }
            Told(JSONObject().put("numberOfLights", 1).put("lights", JSONArray(listOf(light))).toString())
        }.use { web ->
            ElgatoLine(gadget(Way.ELGATO, web.port), binder).use { line ->
                line.open(Person())
                assertEquals(listOf(false, 20, 5000), line.state.value.let { listOf(it.on, it.brightness, it.warmth) })
                line.turn(Dial.WARMTH, 2900)
                assertEquals(listOf(1, 344), listOf(light.getInt("on"), light.getInt("temperature")))
            }
        }
    }

    // TVs

    @Test
    fun `controls a Samsung TV after somebody has allowed it`() {
        val heard = CopyOnWriteArrayList<JSONObject>()
        val paths = CopyOnWriteArrayList<String>()
        FakeWeb("127.0.0.11", 8001) { asked -> if (asked.method == "GET") Told("""{"device":{"type":"Samsung SmartTV","modelName":"QE55","TokenAuthSupport":"true","PowerState":"on","OS":"Tizen"}}""") else Told("", 404) }.use {
            FakeLine("127.0.0.11", 8002, tls = true) { socket ->
                val link = FakeSocket(socket)
                paths += link.path
                link.send("""{"event":"ms.channel.connect","data":{"id":"1"${if ("token=" in link.path) "" else ",\"token\":\"4711\""}}}""")
                while (true) {
                    val message = JSONObject(link.read() ?: break)
                    heard += message
                    if (message.optJSONObject("params")?.optString("event") == "ed.installedApp.get") link.send("""{"event":"ed.installedApp.get","data":{"data":[{"appId":"3201907018807","app_type":2,"name":"Netflix"},{"appId":"org.x","app_type":4,"name":"Gallery"}]}}""")
                }
            }.use { tv ->
                val person = Person()
                SamsungLine(gadget(Way.SAMSUNG, address = "127.0.0.11"), binder).use { line ->
                    line.open(person)
                    assertEquals("4711", person.saved["token"])
                    assertEquals(1, person.hints.size)
                    assertEquals(listOf("Gallery", "Netflix"), line.skills.value.choices.map { it.title })
                    line.press(Key.VOLUME_UP)
                    line.press(Key.LEFT, Touch.DOWN)
                    line.press(Key.LEFT, Touch.UP)
                    line.type("Grüße")
                    line.choose(line.skills.value.choices[1])
                    until("Everything arrives") { heard.size >= 6 }
                    val orders = heard.filter { it.getString("method") == "ms.remote.control" }.map { it.getJSONObject("params") }
                    assertEquals(listOf("Click KEY_VOLUP", "Press KEY_LEFT", "Release KEY_LEFT"), orders.take(3).map { it.getString("Cmd") + " " + it.getString("DataOfCmd") })
                    assertEquals("Grüße", String(Base64.getDecoder().decode(orders[3].getString("Cmd"))))
                    assertEquals("DEEP_LINK", heard.last().getJSONObject("params").getJSONObject("data").getString("action_type"))
                }
                SamsungLine(gadget(Way.SAMSUNG, address = "127.0.0.11"), binder).use { it.open(person) }
                assertEquals("The next time nobody is asked", 1, person.hints.size)
                assertTrue(paths.last(), "token=4711" in paths.last())
                assertEquals(emptyList<Throwable>(), tv.problems)
            }
        }
    }

    @Test
    fun `controls an LG TV after somebody has allowed it`() {
        val asked = CopyOnWriteArrayList<String>()
        val buttons = CopyOnWriteArrayList<String>()
        FakeLine("127.0.0.12", 3000) { socket ->
            val link = FakeSocket(socket)
            if (link.path.startsWith("/buttons")) return@FakeLine generateSequence { link.read() }.forEach(buttons::add)
            while (true) {
                val message = JSONObject(link.read() ?: break)
                val id = message.getString("id")
                if (message.getString("type") == "register") {
                    if (!message.getJSONObject("payload").has("client-key")) link.send("""{"type":"response","id":"$id","payload":{"pairingType":"PROMPT","returnValue":true}}""")
                    link.send("""{"type":"registered","id":"$id","payload":{"client-key":"K"}}""")
                    continue
                }
                val uri = message.getString("uri").removePrefix("ssap://")
                asked += uri + message.getJSONObject("payload")
                val payload = when (uri) {
                    "com.webos.applicationManager/listLaunchPoints" -> """{"launchPoints":[{"id":"netflix","title":"Netflix"}]}"""
                    "tv/getExternalInputList" -> """{"devices":[{"id":"HDMI_1","label":"PlayStation"}]}"""
                    "audio/getVolume" -> """{"volumeStatus":{"volume":17,"muteStatus":false}}"""
                    "com.webos.applicationManager/getForegroundAppInfo" -> """{"appId":"netflix"}"""
                    "com.webos.service.networkinput/getPointerInputSocket" -> """{"socketPath":"ws://192.168.1.9:3000/buttons/abc"}"""
                    "system/turnOff" -> """{"returnValue":false,"errorText":"busy"}"""
                    else -> """{"returnValue":true}"""
                }
                link.send("""{"type":"response","id":"$id","payload":$payload}""")
            }
        }.use { tv ->
            val person = Person()
            LgLine(gadget(Way.LG, address = "127.0.0.12"), binder).use { line ->
                line.open(person)
                assertEquals("K", person.saved["key"])
                assertEquals(listOf(17, false, "Netflix"), line.state.value.let { listOf(it.volume, it.muted, it.source) })
                assertEquals(listOf("Netflix", "PlayStation"), line.skills.value.choices.map { it.title })
                line.press(Key.UP)
                line.press(Key.D7)
                line.move(5, -3)
                until("The buttons arrive") { buttons.size == 3 }
                assertEquals(listOf("type:button\nname:UP\n\n", "type:button\nname:7\n\n", "type:move\ndx:5\ndy:-3\ndown:0\n\n"), buttons)
                line.choose(line.skills.value.choices[1])
                assertEquals("""tv/switchInput{"inputId":"HDMI_1"}""", asked.last())
                line.turn(Dial.VOLUME, 30)
                assertEquals("""audio/setVolume{"volume":30}""", asked.last())
                assertTrue(assertThrows(java.io.IOException::class.java) { line.press(Key.POWER) }.message!!.endsWith("busy"))
            }
            assertEquals(emptyList<Throwable>(), tv.problems)
        }
    }

    @Test
    fun `controls Roku`() = FakeWeb { asked ->
        when (asked.path) {
            "/query/device-info" -> Told("<device-info><is-tv>true</is-tv><model-name>TCL &amp; Co</model-name><power-mode>PowerOn</power-mode></device-info>")
            "/query/apps" -> Told("""<apps><app id="12" type="appl" version="4.1">Netflix</app><app id="tvinput.hdmi1" type="tvin" version="1">HDMI 1</app></apps>""")
            "/query/active-app" -> Told("""<active-app><app id="12" type="appl">Netflix</app></active-app>""")
            else -> Told("")
        }
    }.use { web ->
        RokuLine(gadget(Way.ROKU, web.port), binder).use { line ->
            line.open(Person())
            assertEquals("Netflix", line.state.value.source)
            assertTrue("Model" to "TCL & Co" in line.state.value.facts)
            line.press(Key.VOLUME_UP, Touch.DOWN)
            assertEquals("POST /keydown/VolumeUp", web.last)
            line.type("a é")
            assertEquals(listOf("POST /keypress/Lit_a", "POST /keypress/Lit_%20", "POST /keypress/Lit_%C3%A9"), web.asked.takeLast(3).map { "$it" })
            line.choose(line.skills.value.choices[1])
            assertEquals("POST /launch/tvinput.hdmi1", web.last)
        }
    }

    @Test
    fun `tells what to do when a Roku refuses`() = FakeWeb { Told("", 403) }.use { web ->
        assertTrue(assertThrows(NotAllowed::class.java) { RokuLine(gadget(Way.ROKU, web.port), binder).open(Person()) }.message!!.contains("Control by mobile apps"))
    }

    @Test
    fun `controls Fire TV with the code from its screen`() {
        val sleepy = CopyOnWriteArrayList<String>()
        FakeWeb("127.0.0.13", 8009) { asked -> Told("").also { sleepy += "$asked" } }.use {
            FakeWeb("127.0.0.13", 8080, tls = true) { asked ->
                when {
                    asked.headers["x-api-key"] != "0987654321" -> Told("", 400)
                    asked.path == "/v1/FireTV/pin/display" -> Told("""{"description":"OK"}""")
                    asked.path == "/v1/FireTV/pin/verify" -> Told(if ("1234" in asked.body) """{"description":"token-token"}""" else """{"description":""}""")
                    asked.headers["x-client-token"] != "token-token" -> Told("", 401)
                    asked.path == "/v1/FireTV/appsV2" -> Told("""[{"appId":"com.x","name":"X"},{"appId":"","name":"-"}]""")
                    else -> Told("""{"description":"OK"}""")
                }
            }.use { web ->
                val person = Person(code = "1234")
                FireTvLine(gadget(Way.FIRE_TV, address = "127.0.0.13"), binder).use { line ->
                    line.open(person)
                    assertEquals("token-token", person.saved["token"])
                    assertEquals(listOf("X"), line.skills.value.choices.map { it.title })
                    line.press(Key.HOME)
                    assertEquals("POST /v1/FireTV?action=home", web.last)
                    line.press(Key.OK, Touch.DOWN)
                    assertEquals("""POST /v1/FireTV?action=select {"keyActionType":"keyDown"}""", web.last)
                    line.type("hello")
                    assertEquals("""POST /v1/FireTV/keyboard {"text":"hello"}""", web.last)
                }
                assertThrows(NotAllowed::class.java) { FireTvLine(gadget(Way.FIRE_TV, address = "127.0.0.13"), binder).open(Person(code = "9999")) }
                FireTvLine(gadget(Way.FIRE_TV, address = "127.0.0.13"), binder).use { it.open(person) }
                assertEquals(1, person.questions)
            }
        }
    }

    @Test
    fun `controls Vizio with the code from its screen`(): Unit = FakeWeb("127.0.0.14", 7345, tls = true) { asked ->
        val fine = """"STATUS":{"RESULT":"SUCCESS","DETAIL":"Success"}"""
        when {
            asked.path == "/state/device/power_mode" -> Told("""{$fine,"ITEMS":[{"VALUE":1}]}""")
            asked.path == "/pairing/start" -> Told("""{$fine,"ITEM":{"PAIRING_REQ_TOKEN":77,"CHALLENGE_TYPE":1}}""")
            asked.path == "/pairing/pair" -> Told(if (JSONObject(asked.body).let { it.getString("RESPONSE_VALUE") == "1234" && it.getInt("PAIRING_REQ_TOKEN") == 77 }) """{$fine,"ITEM":{"AUTH_TOKEN":"Z"}}""" else """{"STATUS":{"RESULT":"CHALLENGE_INCORRECT","DETAIL":"Wrong"}}""")
            asked.headers["auth"] != "Z" -> Told("", 403)
            asked.path.endsWith("/volume") -> Told("""{$fine,"ITEMS":[{"VALUE":22}]}""")
            else -> Told("{$fine}")
        }
    }.use { web ->
        VizioLine(gadget(Way.VIZIO, address = "127.0.0.14"), binder).use { line ->
            line.open(Person(code = "1234"))
            assertEquals(listOf(true, 22), line.state.value.let { listOf(it.on, it.volume) })
            line.press(Key.MUTE)
            assertEquals("""{"CODESET":5,"CODE":4,"ACTION":"KEYPRESS"}""".let(::JSONObject).toString(), JSONObject(web.asked.last().body).getJSONArray("KEYLIST").getJSONObject(0).toString())
        }
        assertThrows(java.io.IOException::class.java) { VizioLine(gadget(Way.VIZIO, address = "127.0.0.14"), binder).open(Person(code = "0000")) }
        Unit
    }

    @Test
    fun `controls a Sony TV with the code from its screen`(): Unit = FakeWeb { asked ->
        val isKnown = asked.headers["cookie"] == "auth=1"
        val method = Regex("\"method\":\"(\\w+)\"").find(asked.body)?.groupValues?.get(1).orEmpty()
        fun result(text: String) = Told("""{"id":1,"result":$text}""")
        when {
            asked.path == "/sony/accessControl" -> if (asked.headers["authorization"] == "Basic " + Base64.getEncoder().encodeToString(":1234".toByteArray()) || isKnown) Told("""{"id":8,"result":[]}""", headers = mapOf("Set-Cookie" to "auth=1; Path=/sony/; Max-Age=1209600")) else Told("", 401)
            method == "getInterfaceInformation" -> result("""[{"modelName":"KD-55","productCategory":"tv"}]""")
            method == "getPowerStatus" -> result("""[{"status":"active"}]""")
            !isKnown -> Told("""{"error":[403,"Forbidden"],"id":1}""")
            asked.path == "/sony/IRCC" -> Told("<ok/>")
            method == "getRemoteControllerInfo" -> result("""[{"bundled":true},[{"name":"VolumeUp","value":"AAAAAQAAAAEAAAASAw=="},{"name":"DpadCenter","value":"CENTER"},{"name":"Num5","value":"FIVE"}]]""")
            method == "getApplicationList" -> result("""[[{"title":"YouTube","uri":"com.sony.dtv.yt"}]]""")
            method == "getCurrentExternalInputsStatus" -> result("""[[{"uri":"extInput:hdmi?port=1","title":"HDMI 1","label":"Box"}]]""")
            method == "getVolumeInformation" -> result("""[[{"target":"headphone","volume":5},{"target":"speaker","volume":25,"mute":false}]]""")
            method == "getPlayingContentInfo" -> result("""[{"title":"HDMI 1","uri":"extInput:hdmi?port=1"}]""")
            else -> result("[]")
        }
    }.use { web ->
        val person = Person(code = "1234")
        SonyLine(gadget(Way.SONY, web.port), binder).use { line ->
            line.open(person)
            assertEquals(listOf("YouTube", "Box"), line.skills.value.choices.map { it.title })
            assertTrue(Key.OK in line.skills.value.keys && Key.D5 in line.skills.value.keys && Key.RED !in line.skills.value.keys)
            assertEquals(listOf(true, 25, "HDMI 1"), line.state.value.let { listOf(it.on, it.volume, it.source) })
            line.press(Key.OK)
            assertTrue(web.last, "<IRCCCode>CENTER</IRCCCode>" in web.last)
            line.press(Key.POWER)
            assertTrue(web.last, "\"status\":false" in web.last)
        }
        SonyLine(gadget(Way.SONY, web.port), binder).use { it.open(person) }
        assertEquals(1, person.questions)
        assertThrows(NotAllowed::class.java) { SonyLine(gadget(Way.SONY, web.port), binder).open(Person(code = "1111")) }
        Unit
    }

    @Test
    fun `controls Philips and Panasonic`() {
        FakeWeb { asked -> if (asked.path.startsWith("/6/")) Told("", 404) else Told("""{"muted":false,"current":18,"min":0,"max":60}""") }.use { web ->
            PhilipsLine(gadget(Way.PHILIPS, web.port), binder).use { line ->
                line.open(Person())
                assertEquals(30, line.state.value.volume)
                line.press(Key.OK)
                assertEquals("""POST /5/input/key {"key":"Confirm"}""", web.last)
                line.turn(Dial.VOLUME, 50)
                assertEquals(30, JSONObject(web.asked.last().body).getInt("current"))
            }
        }
        FakeWeb { asked -> if ("X_SendKey" in asked.body && "MUTE" in asked.body) Told("<errorDescription>Not allowed</errorDescription>", 500) else Told("""<s:Envelope><s:Body><u:GetVolumeResponse xmlns:u="x"><CurrentVolume>12</CurrentVolume></u:GetVolumeResponse></s:Body></s:Envelope>""") }.use { web ->
            PanasonicLine(gadget(Way.PANASONIC, web.port), binder).use { line ->
                line.open(Person())
                assertEquals(12, line.state.value.volume)
                line.press(Key.HOME)
                assertTrue(web.last, "<X_KeyEvent>NRC_HOME-ONOFF</X_KeyEvent>" in web.last)
                assertEquals("\"urn:panasonic-com:service:p00NetworkControl:1#X_SendKey\"", web.asked.last().headers["soapaction"])
                assertThrows(NotAllowed::class.java) { line.press(Key.MUTE) }
            }
        }
    }

    @Test
    fun `controls Android TV with the code from its screen`() {
        var isPaired = false
        val heard = CopyOnWriteArrayList<ProtoReader>()
        var shown = ""
        var assistant = ""
        fun send(socket: SSLSocket, fill: ProtoWriter.() -> Unit) = socket.outputStream.write(AndroidTvLine.framed(ProtoWriter().apply(fill).bytes))
        val pairing = FakeLine(tls = true, wantsClient = true) { plain ->
            val socket = plain as SSLSocket
            socket.startHandshake()
            val phone = socket.session.peerCertificates[0].publicKey as RSAPublicKey
            fun hear(field: Int) = ProtoReader(AndroidTvLine.readMessage(socket.inputStream)).also { check(field in it && it.number(1) == 2L) }.message(field)!!
            fun tell(field: Int, status: Int = 200) = send(socket) {
                number(1, 2)
                number(2, status)
                message(field)
            }
            check(hear(10).text(2).isNotEmpty())
            tell(11)
            hear(20)
            tell(20)
            hear(30)
            // The first two digits belong to the sum of everything, and the TV makes them up last.
            fun plain(number: java.math.BigInteger) = number.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
            val digest = MessageDigest.getInstance("SHA-256")
            for (number in listOf(phone.modulus, phone.publicExponent, fakeIdentity.publicKey.modulus, fakeIdentity.publicKey.publicExponent)) digest.update(plain(number))
            digest.update(bytes(0xAB, 0xCD))
            val sum = digest.digest()
            shown = "%02XABCD".format(sum[0])
            tell(31)
            isPaired = hear(40).data(1).contentEquals(sum)
            tell(41, if (isPaired) 200 else 402)
        }
        val remote = FakeLine(tls = true, wantsClient = true) { plain ->
            val socket = plain as SSLSocket
            socket.startHandshake()
            if (!isPaired) return@FakeLine
            send(socket) { message(1) { number(1, 639); message(2) { text(1, "BRAVIA"); text(2, "Sony"); text(6, "5.2") } } }
            check(1 in ProtoReader(AndroidTvLine.readMessage(socket.inputStream)))
            send(socket) { message(2) }
            check(2 in ProtoReader(AndroidTvLine.readMessage(socket.inputStream)))
            send(socket) { message(40) { number(1, 1) } }
            send(socket) { message(50) { number(6, 100); number(7, 20); number(8, 0) } }
            send(socket) { message(20) { message(1) { number(1, 5); text(12, "com.netflix.ninja") } } }
            send(socket) { message(8) { number(1, 42) } }
            fun front(app: String) = send(socket) { message(20) { message(1) { number(1, 5); text(12, app) } } }
            while (true) {
                val message = ProtoReader(runCatching { AndroidTvLine.readMessage(socket.inputStream) }.getOrNull() ?: break)
                heard += message
                // This TV opens YouTube by its web address only, has a Play Store, and hangs up at everything else, as real ones do.
                val link = message.message(90)?.text(1)
                if (link == "https://www.youtube.com") front("com.google.android.youtube.tv")
                else if (link?.startsWith("market://details") == true) front("com.android.vending")
                else if (link == "https://example.com" || link == "https://example.org") Unit
                else if (link != null) return@FakeLine
                if (message.message(10)?.number(1) == 176L) front("com.disney.disneyplus")
                if (message.message(10)?.number(1) == 84L) send(socket) { message(30) { number(1, 7); if (assistant.isNotEmpty()) text(2, assistant) } }
                // Its assistant takes a moment to open, and closes when it has an answer.
                if (31 in message && assistant.isEmpty() && heard.count { it.data(31)?.all { byte -> byte == 0.toByte() } == true } == 4) send(socket) { message(31) { number(1, 7) } }
                if (31 in message && assistant.isNotEmpty()) when (heard.count { 31 in it }) {
                    3 -> front(assistant)
                    8 -> front("com.google.android.youtube.tv")
                }
            }
        }
        pairing.use {
            remote.use {
                val saved = HashMap<String, String>()
                val person = object : io.github.tamilselvanmsr.networktools.core.control.Host by Person() {
                    var questions = 0
                    var wants = false
                    override fun mayPair() = wants
                    override fun code(title: String, text: String, length: Int, isHex: Boolean): String {
                        questions++
                        return shown
                    }

                    override fun get(name: String) = saved[name]
                    override fun set(name: String, value: String?) {
                        if (value != null) saved[name] = value else saved.remove(name)
                    }
                }
                fun line() = AndroidTvLine(gadget(Way.ANDROID_TV), binder, remote.port, pairing.port)
                line().use { line -> assertThrows(NotPaired::class.java) { line.open(person) } }
                assertEquals("Nothing appears on the TV before somebody wants that", 0, person.questions)
                assertEquals("", shown)
                person.wants = true
                line().use { line ->
                    line.open(person)
                    until("The state arrives") { line.state.value.source == "Netflix" }
                    assertEquals(listOf(true, 20, false), line.state.value.let { listOf(it.on, it.volume, it.muted) })
                    assertTrue("Model" to "BRAVIA" in line.state.value.facts)
                    line.press(Key.HOME)
                    line.press(Key.UP, Touch.DOWN)
                    line.press(Key.UP, Touch.UP)
                    line.show("https://example.com")
                    line.type("hi")
                    until("Everything arrives") { heard.size >= 5 }
                    assertTrue("Answers whether it is still there", heard.any { 9 in it && it.message(9)!!.number(1) == 42L })
                    assertEquals(listOf(3L to 3L, 19L to 3L), heard.mapNotNull { it.message(10) }.map { it.number(1) to it.number(2) })
                    assertEquals("https://example.com", heard.first { 90 in it }.message(90)!!.text(1))
                    assertEquals("hi", heard.last().message(21)!!.message(3)!!.message(2)!!.text(3))
                    fun keys() = heard.mapNotNull { it.message(10) }.map { it.number(1) to it.number(2) }
                    fun links() = heard.mapNotNull { it.message(90)?.text(1) }

                    // A short touch is one press, and only a long one is a long one.
                    heard.clear()
                    line.press(Key.MENU, Touch.DOWN)
                    line.press(Key.MENU, Touch.UP)
                    line.press(Key.OK, Touch.DOWN)
                    Thread.sleep(700)
                    line.press(Key.OK, Touch.UP)
                    until("The long press ends") { keys().size >= 3 }
                    assertEquals(listOf(82L to 3L, 23L to 1L, 23L to 2L), keys())
                    heard.clear()
                    line.press(Key.DOWN, Touch.DOWN)
                    Thread.sleep(900)
                    line.press(Key.DOWN, Touch.UP)
                    val steps = keys()
                    assertTrue("a finger that stays goes on step by step: $steps", steps.size in 3..7 && steps.all { it == 20L to 3L })
                    Thread.sleep(300)
                    assertTrue("and stops with it", keys().size <= steps.size + 1)

                    // The TV hangs up at the first way. The connection comes back by itself, and that way is never taken again.
                    heard.clear()
                    fun app(title: String) = line.skills.value.choices.first { it.title == title }
                    line.choose(app("YouTube"))
                    assertEquals(listOf("vnd.youtube://", "https://www.youtube.com"), links())
                    assertEquals("YouTube", line.state.value.source)
                    assertTrue(line.isAlive)
                    heard.clear()
                    line.choose(app("YouTube"))
                    until("The second touch arrives") { links().isNotEmpty() }
                    assertEquals(listOf("https://www.youtube.com"), links())

                    // An app that is not there: every way once, and then its page in the store.
                    heard.clear()
                    val lost = assertThrows(CannotDo::class.java) { line.choose(app("Prime Video")) }
                    assertTrue(lost.message, "Play Store" in lost.message.orEmpty() && "Prime Video" in lost.message.orEmpty())
                    val store = "market://details?id=com.amazon.amazonvideo.livingroom"
                    assertEquals(listOf("https://app.primevideo.com", "market://launch?id=com.amazon.amazonvideo.livingroom", store), links())
                    assertTrue(app("Prime Video").isMissing && !app("Disney+").isMissing && line.isAlive)
                    heard.clear()
                    assertThrows(CannotDo::class.java) { line.choose(app("Prime Video")) }
                    assertEquals("the next touch goes there at once and disturbs nothing", listOf(store), links())
                    heard.clear()
                    assertThrows(CannotDo::class.java) { line.choose(app("Disney+")) }
                    assertEquals("what fails for one app by its package fails for all", listOf("https://www.disneyplus.com", "market://details?id=com.disney.disneyplus"), links())
                    assertTrue(app("Disney+").isMissing)

                    // Somebody has installed it and opens it with the TV's own remote.
                    line.choose(app("Settings"))
                    until("The app is there after all") { !app("Disney+").isMissing }
                    assertEquals(null, saved["bad com.disney.disneyplus"])
                    heard.clear()
                    assertThrows(CannotDo::class.java) { line.show("https://nobody.example.org") }
                    assertEquals("a link that nothing opens goes out once", 1, links().size)
                    assertTrue(line.isAlive)

                    // The TV never says which apps it has. Those that were in front are there, and the others are looked for one by one.
                    assertTrue(app("YouTube").isThere && app("Disney+").isThere && app("Settings").isThere)
                    assertTrue(app("Netflix").isThere && !app("Plex").isThere && !app("Plex").isMissing)
                    var turns = 0
                    val missing = line.skills.value.choices.count { it.isMissing }
                    heard.clear()
                    line.findApps { turns++ < 2 }
                    assertEquals("It ends as soon as nobody waits any more", missing + 2, line.skills.value.choices.count { it.isMissing })
                    assertTrue("nothing is opened in the store meanwhile", links().none { "details" in it })
                    until("It ends on the home screen") { keys().lastOrNull() == 3L to 3L }

                    // Speech goes out in pieces that the TV takes, and only once it listens.
                    heard.clear()
                    assertTrue(line.skills.value.voice)
                    val said = ArrayDeque(listOf(ByteArray(3_000) { 1 }, ByteArray(30_000) { 2 }))
                    var isSpoken = false
                    line.talk(onSpoken = { isSpoken = true }) { said.removeFirstOrNull() }
                    assertTrue(isSpoken)
                    val pieces = heard.mapNotNull { it.data(31) }
                    // The TV takes every single byte for sound.
                    assertEquals(listOf(3_000, 20_480, 9_520), pieces.take(3).map { it.size })
                    assertTrue(pieces[0].all { it == 1.toByte() } && (pieces[1] + pieces[2]).all { it == 2.toByte() })
                    assertTrue("silence, until the TV says that it has understood", pieces.size in 7..10 && pieces.drop(3).all { piece -> piece.all { it == 0.toByte() } })
                    assertTrue("and not a word more before it has the answer", heard.none { 32 in it })
                    Thread.sleep(3_100)
                    until("Then the speech ends") { heard.any { 32 in it } }
                    assertEquals(listOf(10, 30, 32), heard.mapNotNull { message -> listOf(10, 30, 32).firstOrNull { it in message } })

                    // The film goes on until the assistant is open, and its sound is not for the TV. After that the TV ends it itself.
                    assistant = "com.google.android.katniss"
                    heard.clear()
                    var begun = -1
                    var asked = 0
                    line.talk({ begun = asked }) {
                        Thread.sleep(30)
                        ByteArray(3_200) { 5 }.also { asked++ }
                    }
                    val sounds = heard.mapNotNull { it.data(31) }.map { piece -> piece.any { it != 0.toByte() } }
                    assertTrue("speaking begins with the assistant: $begun", begun in 3..5)
                    assertEquals("silence before, and speech from then on", List(sounds.size) { it >= begun }, sounds)
                    assertTrue("and ends with it: ${sounds.size}", sounds.size in 14..18)
                }
                person.wants = false
                line().use { it.open(person) }
                assertEquals("The next time nobody is asked", 1, person.questions)
                assertEquals(emptyList<Throwable>(), pairing.problems + remote.problems)
            }
        }
    }

    @Test
    fun `hears when somebody has finished speaking`() {
        fun listen(levels: List<Float>): Long {
            val speech = Speech()
            return levels.indexOfFirst { !speech.hear(it, 100) } * 100L
        }
        val room = List(8) { 0.004f }
        val words = List(20) { if (it % 5 == 4) 0.01f else 0.15f }
        assertTrue("two seconds after the last word", listen(room + words + List(60) { 0.004f }) in 4_600..5_200)
        assertTrue("nobody has said anything", listen(List(200) { 0.004f }) in 8_200..8_500)
        assertTrue("the touch on the button is no word", listen(List(3) { 0.3f } + List(200) { 0.004f }) in 8_200..8_500)
        assertTrue("a loud room does not count as speech", listen(List(200) { 0.05f + it % 3 * 0.005f }) in 8_200..8_500)
        assertTrue("nobody speaks for ever", listen(List(400) { if (it % 4 == 0) 0.02f else 0.3f }) in 19_800..20_100)
        assertEquals(0f, Speech.level(ByteArray(100)))
        assertEquals(0.5f, Speech.level(ByteArray(200) { if (it % 2 == 0) 0 else 0x40 }), 0.01f)
    }

    @Test
    fun `controls Google Cast`() {
        val heard = CopyOnWriteArrayList<JSONObject>()
        FakeLine(tls = true) { socket ->
            val input = DataInputStream(socket.getInputStream())
            var app = false
            var level = 0.25
            while (true) {
                val size = runCatching { input.readInt() }.getOrNull() ?: break
                val message = ProtoReader(ByteArray(size).also(input::readFully))
                val body = JSONObject(message.text(6))
                heard += body
                fun tell(answer: JSONObject) {
                    val bytes = ProtoWriter().number(1, 0).text(2, message.text(3)).text(3, message.text(2)).text(4, message.text(4)).number(5, 0).text(6, answer.put("requestId", body.optInt("requestId")).toString()).bytes
                    socket.getOutputStream().write(ByteBuffer.allocate(4 + bytes.size).putInt(bytes.size).put(bytes).array())
                }
                val channel = message.text(4).substringAfterLast('.')
                when (body.getString("type")) {
                    "GET_STATUS", "SET_VOLUME", "LAUNCH", "STOP" -> if (channel == "receiver") {
                        if (body.getString("type") == "LAUNCH") app = true
                        body.optJSONObject("volume")?.optDouble("level")?.takeIf { !it.isNaN() }?.let { level = it }
                        val apps = if (app) """"applications":[{"appId":"CC1AD845","displayName":"Default Media Receiver","sessionId":"s","transportId":"t"}],""" else ""
                        tell(JSONObject("""{"type":"RECEIVER_STATUS","status":{$apps"volume":{"level":$level,"muted":false}}}"""))
                    } else tell(JSONObject("""{"type":"MEDIA_STATUS","status":[]}"""))
                    "LOAD", "PAUSE", "PLAY", "SEEK" -> tell(JSONObject("""{"type":"MEDIA_STATUS","status":[{"mediaSessionId":9,"playerState":"${if (body.getString("type") == "PAUSE") "PAUSED" else "PLAYING"}","currentTime":${body.optInt("currentTime", 3)},"media":{"duration":200.5,"metadata":{"title":"Song","artist":"Singer"}}}]}"""))
                }
            }
        }.use { speaker ->
            CastLine(gadget(Way.CAST, speaker.port, details = mapOf("ca" to "2052")), binder).use { line ->
                line.open(Person())
                assertEquals(25, line.state.value.volume)
                assertFalse("A speaker has no screen for it", line.skills.value.choices.any { it.title == "YouTube" })
                assertThrows(CannotDo::class.java) { line.press(Key.PLAY_PAUSE) }
                line.turn(Dial.VOLUME, 40)
                assertEquals(40, line.state.value.volume)
                line.show("http://10.0.0.2/song.flac")
                assertEquals("audio/flac", heard.first { it.getString("type") == "LOAD" }.getJSONObject("media").getString("contentType"))
                until("It plays") { line.state.value.title == "Song · Singer" }
                assertEquals(listOf(true, 200), line.state.value.let { listOf(it.playing, it.length) })
                line.press(Key.PLAY_PAUSE)
                assertEquals(false, line.state.value.playing)
                line.press(Key.FORWARD)
                assertEquals(18, line.state.value.position)
            }
            assertEquals(emptyList<Throwable>(), speaker.problems)
        }
    }

    // Speakers and receivers

    @Test
    fun `controls players over UPnP`() {
        val about = """<DIDL-Lite xmlns:dc="x"><item><dc:title>Blue &amp; Green</dc:title><dc:creator>Band</dc:creator></item></DIDL-Lite>"""
        FakeWeb { asked ->
            val action = asked.headers["soapaction"]?.substringAfter('#')?.trim('"')
            fun answer(fields: String) = Told("""<?xml version="1.0"?><s:Envelope xmlns:s="x"><s:Body><u:${action}Response xmlns:u="y">$fields</u:${action}Response></s:Body></s:Envelope>""")
            when {
                asked.path == "/xml/device.xml" -> Told(
                    """<root><device><serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/MediaRenderer/AVTransport/Control</controlURL><SCPDURL>/a.xml</SCPDURL></service>
                    <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/MediaRenderer/RenderingControl/Control</controlURL><SCPDURL>/r.xml</SCPDURL></service></serviceList></device></root>""",
                )
                asked.path == "/r.xml" -> Told("<scpd><stateVariable><name>Volume</name><allowedValueRange><minimum>0</minimum><maximum>50</maximum></allowedValueRange></stateVariable></scpd>")
                action == "GetTransportInfo" -> answer("<CurrentTransportState>PLAYING</CurrentTransportState>")
                action == "GetPositionInfo" -> answer("<TrackDuration>0:03:25</TrackDuration><TrackMetaData>${about.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")}</TrackMetaData><RelTime>0:01:05</RelTime>")
                action == "GetVolume" -> answer("<CurrentVolume>20</CurrentVolume>")
                action == "GetMute" -> answer("<CurrentMute>0</CurrentMute>")
                action == "Next" -> Told("<errorDescription>Transition not available</errorDescription>", 500)
                else -> answer("")
            }
        }.use { web ->
            RendererLine(gadget(Way.RENDERER, details = mapOf("location" to "http://$HERE:${web.port}/xml/device.xml")), binder).use { line ->
                line.open(Person())
                assertEquals(listOf("Blue & Green · Band", 65, 205, 40, true), line.state.value.let { listOf(it.title, it.position, it.length, it.volume, it.playing) })
                line.turn(Dial.VOLUME, 50)
                assertTrue(web.last, "<DesiredVolume>25</DesiredVolume>" in web.last)
                line.turn(Dial.POSITION, 3725)
                assertTrue(web.last, "<Target>1:02:05</Target>" in web.last)
                assertTrue(assertThrows(java.io.IOException::class.java) { line.press(Key.NEXT) }.message!!.contains("Transition not available"))
                line.show("http://radio.example/live?a=1&b=2")
                assertTrue(web.asked.any { "<CurrentURI>http://radio.example/live?a=1&amp;b=2</CurrentURI>" in it.body })
            }
        }
        assertNull(RendererLine.seconds("NOT_IMPLEMENTED"))
    }

    @Test
    fun `controls Kodi`() {
        val orders = CopyOnWriteArrayList<String>()
        FakeLine("127.0.0.15", 9090) { socket ->
            val link = FakeSocket(socket)
            while (true) {
                val asked = JSONObject(link.read() ?: break)
                orders += asked.getString("method") + asked.optJSONObject("params")
                val result: Any = when (asked.getString("method")) {
                    "Application.GetProperties" -> JSONObject("""{"volume":70,"muted":false,"version":{"major":21,"minor":1}}""")
                    "Player.GetActivePlayers" -> JSONArray("""[{"playerid":1,"type":"video"}]""")
                    "Player.GetProperties" -> JSONObject("""{"speed":1,"time":{"hours":0,"minutes":2,"seconds":5},"totaltime":{"hours":1,"minutes":0,"seconds":0}}""")
                    "Player.GetItem" -> JSONObject("""{"item":{"title":"Pilot","showtitle":"Series"}}""")
                    "Addons.GetAddons" -> JSONObject("""{"addons":[{"addonid":"plugin.a","name":"Library"}]}""")
                    else -> "OK"
                }
                link.send(JSONObject().put("jsonrpc", "2.0").put("id", asked.getString("id")).put("result", result).toString())
                if (asked.getString("method") == "Input.Select") link.send("""{"jsonrpc":"2.0","method":"Input.OnInputRequested","params":{}}""")
            }
        }.use { kodi ->
            KodiLine(gadget(Way.KODI, 9090, "127.0.0.15"), binder).use { line ->
                line.open(Person())
                assertEquals(listOf("Pilot · Series", 125, 3600, 70, true), line.state.value.let { listOf(it.title, it.position, it.length, it.volume, it.playing) })
                line.press(Key.OK)
                until("A field wants text") { line.state.value.wantsText }
                line.type("star")
                assertTrue(orders.last(), orders.last().startsWith("Input.SendText") && "\"star\"" in orders.last())
                line.press(Key.PLAY_PAUSE)
                assertTrue("""Player.PlayPause{"playerid":1}""" in orders)
            }
            assertEquals(emptyList<Throwable>(), kodi.problems)
        }
        assertTrue(assertThrows(java.io.IOException::class.java) { KodiLine(gadget(Way.KODI, 9090, "127.0.0.16"), binder).open(Person()) }.message!!.contains("Allow remote control"))
    }

    @Test
    fun `controls Denon and Onkyo`() {
        val orders = CopyOnWriteArrayList<String>()
        FakeLine { socket ->
            val reader = socket.getInputStream().bufferedReader()
            val order = StringBuilder()
            while (true) {
                val char = reader.read().takeIf { it >= 0 }?.toChar() ?: break
                if (char != '\r') order.append(char) else {
                    orders += "$order"
                    val answer = when ("$order") {
                        "PW?" -> "PWON\r"
                        "MV?" -> "MV455\rMVMAX 98\r"
                        "MU?" -> "MUOFF\r"
                        "SI?" -> "SIBD\r"
                        "MS?" -> "MSDOLBY AUDIO\r"
                        else -> "$order\r"
                    }
                    socket.getOutputStream().write(answer.toByteArray())
                    order.clear()
                }
            }
        }.use { receiver ->
            DenonLine(gadget(Way.DENON, receiver.port), binder).use { line ->
                line.open(Person())
                assertEquals(listOf(true, 46, false, "Blu-ray"), line.state.value.let { listOf(it.on, it.volume, it.muted, it.source) })
                line.press(Key.MUTE)
                assertEquals(listOf("MUON", true), listOf(orders.last(), line.state.value.muted))
                line.turn(Dial.VOLUME, 50)
                assertEquals("MV49", orders.last())
            }
        }
        orders.clear()
        FakeLine { socket ->
            val input = DataInputStream(socket.getInputStream())
            while (true) {
                val head = ByteArray(16).also { if (runCatching { input.readFully(it) }.isFailure) return@FakeLine }
                assertEquals("ISCP", String(head, 0, 4))
                val order = String(ByteArray(ByteBuffer.wrap(head).getInt(8)).also(input::readFully)).trim()
                orders += order
                val answer = mapOf("!1PWRQSTN" to "PWR01", "!1MVLQSTN" to "MVL1E", "!1AMTQSTN" to "AMT00", "!1SLIQSTN" to "SLI2E")[order] ?: order.drop(2)
                val body = "!1$answer\u001a\r\n".toByteArray()
                socket.getOutputStream().write("ISCP".toByteArray() + ByteBuffer.allocate(12).putInt(16).putInt(body.size).put(1).array() + body)
            }
        }.use { receiver ->
            OnkyoLine(gadget(Way.ONKYO, receiver.port), binder).use { line ->
                line.open(Person())
                assertEquals(listOf(true, 30, false, "Bluetooth"), line.state.value.let { listOf(it.on, it.volume, it.muted, it.source) })
                line.turn(Dial.VOLUME, 45)
                assertEquals(listOf("!1MVL2D", 45), listOf(orders.last(), line.state.value.volume))
                line.press(Key.POWER)
                assertEquals("!1PWR00", orders.last())
            }
            assertEquals(emptyList<Throwable>(), receiver.problems)
        }
    }

    @Test
    fun `controls Yamaha and Bose`() {
        FakeWeb { asked ->
            Told(
                when (asked.path.substringAfter("/v1/")) {
                    "system/getFeatures" -> """{"response_code":0,"zone":[{"id":"main","func_list":["power","volume","cursor"],"input_list":["hdmi1","net_radio","bluetooth"],"sound_program_list":["straight"]}]}"""
                    "main/getStatus" -> """{"response_code":0,"power":"on","volume":40,"max_volume":161,"mute":false,"input":"net_radio","sound_program":"straight"}"""
                    "netusb/getPlayInfo" -> """{"response_code":0,"input":"net_radio","playback":"play","artist":"Radio","track":"News"}"""
                    "main/setInput?input=hdmi1" -> """{"response_code":5}"""
                    else -> """{"response_code":0}"""
                },
            )
        }.use { web ->
            YamahaLine(gadget(Way.YAMAHA, web.port), binder).use { line ->
                line.open(Person())
                assertEquals(listOf(true, 24, "Internet radio", "News · Radio", true), line.state.value.let { listOf(it.on, it.volume, it.source, it.title, it.playing) })
                assertTrue(Key.UP in line.skills.value.keys)
                assertEquals("HDMI1", line.skills.value.choices[0].title)
                line.press(Key.MUTE)
                assertTrue(web.asked.any { it.path.endsWith("main/setMute?enable=true") })
                assertThrows(java.io.IOException::class.java) { line.choose(line.skills.value.choices[0]) }
            }
        }
        FakeWeb { asked ->
            Told(
                when (asked.path) {
                    "/presets" -> """<presets><preset id="1"><ContentItem source="TUNEIN"><itemName>Jazz &amp; more</itemName></ContentItem></preset></presets>"""
                    "/now_playing" -> """<nowPlaying deviceID="1" source="INTERNET_RADIO"><track>Song</track><artist>Singer</artist><playStatus>PLAY_STATE</playStatus></nowPlaying>"""
                    "/volume" -> "<volume><targetvolume>33</targetvolume><actualvolume>33</actualvolume><muteenabled>false</muteenabled></volume>"
                    else -> "<status/>"
                },
            )
        }.use { web ->
            SoundTouchLine(gadget(Way.SOUNDTOUCH, web.port), binder).use { line ->
                line.open(Person())
                assertEquals(listOf(true, "Song · Singer", 33, "Internet radio"), line.state.value.let { listOf(it.on, it.title, it.volume, it.source) })
                assertEquals(listOf("Jazz & more", "AUX"), line.skills.value.choices.map { it.title })
                line.press(Key.POWER)
                assertEquals(listOf("press", "release"), web.asked.filter { it.path == "/key" }.map { it.body.substringAfter("state=\"").substringBefore('"') })
            }
        }
    }

    // The hub that hears infrared

    @Test
    fun `records and sends through a hub`() {
        val first = hex("097628343fe99e23765c1513accf8b02")
        val start = hex("562e17996d093d28ddb3ba695a2e6f58")
        val own = ByteArray(16) { (it + 1).toByte() }
        val sent = CopyOnWriteArrayList<String>()
        val code = KnownIr(IrProtocol.named("NEC")!!, 4, 8)
        var isLearning = false
        var radio = 0
        fun crypt(mode: Int, key: ByteArray, data: ByteArray) = Cipher.getInstance("AES/CBC/NoPadding").run {
            init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(start))
            doFinal(data)
        }

        fun sum(data: ByteArray) = data.fold(0xBEAF) { all, byte -> all + (byte.toInt() and 0xFF) } and 0xFFFF
        FakeUdp { question ->
            val head = ByteBuffer.wrap(question).order(ByteOrder.LITTLE_ENDIAN)
            val wanted = head.getShort(0x20).toInt() and 0xFFFF
            check(sum(question.clone().also { it[0x20] = 0; it[0x21] = 0 }) == wanted) { "The sum is wrong" }
            val isHello = head.getShort(0x26).toInt() == 0x65
            val key = if (isHello) first else own
            val body = crypt(Cipher.DECRYPT_MODE, key, question.copyOfRange(0x38, question.size))
            var error = 0
            val answer = if (isHello) ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN).putInt(77).put(own).array() else {
                check(head.getInt(0x30) == 77) { "The number is wrong" }
                val command = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN).getInt(2)
                val content = when (command) {
                    2 -> ByteArray(0).also { sent += body.copyOfRange(6, 2 + (body[0].toInt() and 0xFF) + ((body[1].toInt() and 0xFF) shl 8)).hex() }
                    3 -> ByteArray(0).also { isLearning = true }
                    4 -> if (isLearning) {
                        isLearning = false
                        error = -5
                        ByteArray(0)
                    } else if (radio == 2) hex("b2000400aabbccdd") else BroadlinkLine.pack(code.press())
                    0x19 -> ByteArray(0)
                    0x1A -> if (++radio == 1) bytes(0, 0, 0, 0, 0) else byteArrayOf(1) + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(315_000).array()
                    0x1B -> ByteArray(0).also { assertEquals(315_000, ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN).getInt(6)) }
                    0x24 -> bytes(23, 40, 51, 20)
                    else -> error("What is $command?")
                }
                ByteBuffer.allocate((6 + content.size + 15) / 16 * 16).order(ByteOrder.LITTLE_ENDIAN).putShort((content.size + 4).toShort()).putInt(command).put(content).array()
            }
            ByteArray(0x38).also {
                it[0x22] = error.toByte()
                it[0x23] = (error shr 8).toByte()
            } + if (error == 0) crypt(Cipher.ENCRYPT_MODE, key, answer) else ByteArray(0)
        }.use { hub ->
            val gadget = gadget(Way.BROADLINK, hub.port, details = mapOf("type" to "${0x649B}", "mac" to "AA:BB:CC:DD:EE:FF"))
            BroadlinkLine(gadget, binder).use { line ->
                line.open(Person())
                assertTrue(line.hasRadio)
                assertEquals(listOf("Temperature" to "23.4 °C", "Humidity" to "51 %"), line.state.value.facts)
                assertEquals("The hub needs a moment, and then has it", code, line.learn(5000))
                var found = 0.0
                assertEquals(RadioCode(315_000_000, "b2000400aabbccdd"), line.learnRadio(8000) { found = it })
                assertEquals(315.0, found, 0.0)
            }
            HubBeam(BroadlinkLine(gadget, binder)).use { beam ->
                beam.open(Person())
                beam.send(code.press())
                assertEquals(BroadlinkLine.pack(code.press()).hex(), sent.last())
                beam.send(RadioCode(433_920_000, "b2000100aa"))
                assertEquals("b2000100aa", sent.last())
            }
        }
        // What it answers to a hello.
        val hello = ByteArray(0x80).also {
            hex("5aa5aa555aa5aa55").copyInto(it)
            it[0x26] = 7
            it[0x34] = 0x9B.toByte()
            it[0x35] = 0x64
            hex("ffeeddccbbaa").copyInto(it, 0x3A)
            "Bedroom".toByteArray().copyInto(it, 0x40)
        }
        val found = BroadlinkLine.parse("10.0.0.7", hello)!!
        assertEquals(listOf("mac:AA:BB:CC:DD:EE:FF", "RM4 pro", "Bedroom", GadgetKind.HUB), listOf(found.key, found.model, found.name, found.kind))
        assertNull(BroadlinkLine.parse("10.0.0.7", ByteArray(10)))
    }

    // Finding them

    @Test
    fun `tells devices by what they announce`() {
        fun service(type: String, name: String, vararg txt: Pair<String, String>, port: Int = 8009) = MdnsService("$name._$type._tcp.local", "_$type._tcp.local", "device.local", "10.0.0.4", port, txt.toMap())
        val cast = Finder.announced(service("googlecast", "Mini-1", "id" to "abc", "md" to "Google Home Mini", "fn" to "Kitchen", "ca" to "199428"))!!
        assertEquals(listOf(Way.CAST, GadgetKind.SPEAKER, "Kitchen", "cast:abc"), listOf(cast.way, cast.kind, cast.name, cast.key))
        assertEquals(GadgetKind.BOX, Finder.announced(service("googlecast", "x", "id" to "1", "md" to "Chromecast", "ca" to "5"))!!.kind)
        assertEquals("yes", Finder.announced(service("googlecast", "x", "id" to "1", "md" to "Google Cast Group", "ca" to "5"))!!.details["group"])
        assertEquals(Way.ANDROID_TV, Finder.announced(service("androidtvremote2", "BRAVIA", "bt" to "AA:BB", port = 6466))!!.way)
        assertEquals(GadgetKind.LIGHT, Finder.announced(service("http", "shellybulbduo-123", port = 80))!!.kind)
        assertNull(Finder.announced(service("http", "Printer", port = 80)))
        assertNull(Finder.announced(service("ipp", "Printer", port = 631)))
        val sonos = UpnpDevice("10.0.0.8", "http://10.0.0.8:1400/xml/device_description.xml", "", "Living room", "Sonos, Inc.", "Sonos One", deviceType = "ZonePlayer", services = listOf("AlarmClock"))
        assertEquals(listOf(Way.RENDERER), Finder.described(sonos).map { it.way })
        val samsung = UpnpDevice("10.0.0.8", "http://10.0.0.8:9197/dmr", "", "[TV] Samsung", "Samsung Electronics", "UE55", deviceType = "MediaRenderer", services = listOf("RenderingControl", "AVTransport"))
        assertEquals(listOf(Way.SAMSUNG, Way.RENDERER), Finder.described(samsung).map { it.way })
        assertEquals("NR609", Finder.onkyo("10.0.0.3", OnkyoLine.packet("ECNNR609/60128/DX/0009B0123456"))?.model?.removePrefix("TX-"))
    }

    @Test
    fun `asks open ports what they are`() {
        FakeWeb("127.0.0.17", 8060) { Told("<device-info><is-tv>false</is-tv><vendor-name>Roku</vendor-name><model-name>Express</model-name><serial-number>S1</serial-number><user-device-name>Bedroom</user-device-name></device-info>") }.use {
            val found = Finder.look("127.0.0.17", 8060, binder).single()
            assertEquals(listOf(Way.ROKU, GadgetKind.BOX, "Express", "Bedroom", "roku:S1"), listOf(found.way, found.kind, found.model, found.name, found.key))
        }
        FakeWeb("127.0.0.17", 8001) { Told("""{"device":{"type":"Samsung SmartTV","modelName":"QE55","wifiMac":"aa:bb:cc:dd:ee:ff","name":"[TV] Den"}}""") }.use {
            val found = Finder.look("127.0.0.17", 8001, binder).single()
            assertEquals(listOf(Way.SAMSUNG, "Den", "aa:bb:cc:dd:ee:ff"), listOf(found.way, found.name, found.details["mac"]))
        }
        FakeWeb("127.0.0.17", 3000) { Told("Hello world\n") }.use { assertEquals(Way.LG, Finder.look("127.0.0.17", 3000, binder).single().way) }
        // Somebody's own web server is no TV.
        FakeWeb("127.0.0.17", 3000) { Told("<html>Grafana</html>") }.use { assertEquals(emptyList<Any>(), Finder.look("127.0.0.17", 3000, binder)) }
        FakeWeb("127.0.0.17", 9123) { Told("""{"productName":"Elgato Key Light","serialNumber":"E1","displayName":"Desk"}""") }.use { assertEquals("Key Light", Finder.look("127.0.0.17", 9123, binder).single().model) }
    }
}
