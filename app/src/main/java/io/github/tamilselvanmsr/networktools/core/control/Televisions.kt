package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.control.Talk.good
import io.github.tamilselvanmsr.networktools.core.net.HttpReply
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.net.openTcp
import io.github.tamilselvanmsr.networktools.core.net.unescapeXml
import java.io.DataInputStream
import java.io.IOException
import java.net.Socket
import java.net.URLEncoder
import java.util.Base64
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

private const val PHONE = "Network Tools"

/** A device that keeps a WebSocket open and may say something at any time. */
abstract class SocketLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    protected var link: WebSocket? = null
    private val waiting = ConcurrentHashMap<String, CompletableFuture<JSONObject>>()
    override val isAlive: Boolean get() = link?.isOpen == true

    protected abstract fun hear(message: JSONObject)

    protected fun listen(link: WebSocket) {
        this.link = link
        thread(name = "device", isDaemon = true) {
            try {
                // What makes no sense to this app is left out.
                while (link.isOpen) link.receive(60_000)?.let { text -> runCatching { hear(JSONObject(text)) } }
            } catch (_: Exception) {
            } finally {
                link.close()
                val error = IOException("The device has closed the connection")
                waiting.values.forEach { it.completeExceptionally(error) }
            }
        }
    }

    protected fun expect(name: String) = CompletableFuture<JSONObject>().also { waiting[name] = it }
    protected fun answer(name: String, message: JSONObject) = waiting.remove(name)?.complete(message) == true
    protected fun refuse(name: String, error: IOException) = waiting.remove(name)?.completeExceptionally(error) == true
    protected fun CompletableFuture<JSONObject>.await(timeoutMs: Int = PATIENCE): JSONObject = try {
        get(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
    } catch (error: ExecutionException) {
        throw error.cause as? IOException ?: IOException(error)
    } catch (error: TimeoutException) {
        throw IOException("The device does not answer", error)
    }

    protected fun say(message: JSONObject) = (link ?: throw IOException("Not connected")).send(message.toString())
    override fun close() {
        link?.close()
    }
}

/** Samsung's own system, Tizen, since 2016. The TV asks its owner once, and then hands out a token. */
class SamsungLine(gadget: Gadget, binder: NetBinder) : SocketLine(gadget, binder) {
    private var old: SamsungOld? = null
    override val isAlive: Boolean get() = old?.isAlive ?: super.isAlive

    override fun open(host: Host) {
        val info = runCatching { JSONObject(Talk.http(gadget.address, 8001, "/api/v2/", binder).body).optJSONObject("device") }.getOrNull()
        if (info == null) {
            old = SamsungOld(gadget, binder).also { it.open(host) }
            return can(Skills(keys.keys))
        }
        val isSecure = info.optString("TokenAuthSupport") == "true"
        val token = host["token"]
        val ready = expect("connect")
        val name = Base64.getEncoder().encodeToString(PHONE.toByteArray())
        val path = "/api/v2/channels/samsung.remote.control?name=$name" + if (token != null) "&token=$token" else ""
        try {
            listen(WebSocket.open(gadget.address, if (isSecure) 8002 else 8001, path, isSecure, binder))
            if (token == null) host.hint("Choose “Allow” on the TV. It may take the TV's own remote.")
            val data = ready.await(if (token == null) 45_000 else 8000).optJSONObject("data")
            data?.optString("token")?.takeIf { it.isNotEmpty() }?.let { host["token"] = it }
        } catch (error: IOException) {
            close()
            if (error is NotAllowed && token != null) host["token"] = null
            throw error
        } finally {
            host.hint("")
        }
        now { it.copy(on = info.optString("PowerState", "on") == "on", facts = listOf("Model" to info.optString("modelName"), "System" to info.optString("OS"), "Resolution" to info.optString("resolution"), "Connection" to info.optString("networkType")).filter { (_, value) -> value.isNotEmpty() }) }
        can(Skills(keys.keys, text = true, pointer = true, choices = apps.map { (id, title) -> Choice(id, title, "Apps") }))
        // Newer ones no longer tell which apps they have. Then the well-known ones stay.
        runCatching {
            val list = expect("ed.installedApp.get")
            say(JSONObject().put("method", "ms.channel.emit").put("params", JSONObject().put("event", "ed.installedApp.get").put("to", "host")))
            val found = list.await(2500).optJSONObject("data")?.optJSONArray("data")
            val names = found?.let { all -> (0..<all.length()).mapNotNull { all.optJSONObject(it) }.map { Choice(it.optString("appId") + if (it.optInt("app_type") == 2) "" else "|", it.optString("name"), "Apps") } }.orEmpty()
            if (names.isNotEmpty()) can(skills.value.copy(choices = names.sortedBy { it.title.lowercase() }))
        }
    }

    override fun hear(message: JSONObject) {
        when (val event = message.optString("event")) {
            "ms.channel.connect" -> answer("connect", message)
            "ms.channel.unauthorized", "ms.channel.timeOut" -> refuse("connect", NotAllowed("The TV has not let this phone in. If it did not ask, look under Settings, General, External Device Manager, Device Connection Manager."))
            "ms.remote.imeStart" -> now { it.copy(wantsText = true) }
            "ms.remote.imeEnd", "ms.remote.imeDone" -> now { it.copy(wantsText = false) }
            else -> answer(event, message)
        }
    }

    private fun control(vararg values: Pair<String, Any>) = say(JSONObject().put("method", "ms.remote.control").put("params", JSONObject(values.toMap())))

    override val holds: Boolean get() = old == null

    override fun press(key: Key, touch: Touch) {
        val name = keys[key] ?: throw CannotDo()
        old?.let { if (touch != Touch.UP) it.press(name) }?.let { return }
        if (old != null) return
        val command = when (touch) {
            Touch.TAP -> "Click"
            Touch.DOWN -> "Press"
            Touch.UP -> "Release"
        }
        control("Cmd" to command, "DataOfCmd" to name, "Option" to "false", "TypeOfRemote" to "SendRemoteKey")
    }

    override fun choose(choice: Choice) {
        val id = choice.id.removeSuffix("|")
        // The TV also starts apps on request of a plain web page, which works without its list.
        val reply = runCatching { Talk.http(gadget.address, 8001, "/api/v2/applications/$id", binder, "POST") }.getOrNull()
        if (reply?.status in 200..299) return
        val data = JSONObject().put("action_type", if (choice.id.endsWith("|")) "NATIVE_LAUNCH" else "DEEP_LINK").put("appId", id).put("metaTag", "")
        say(JSONObject().put("method", "ms.channel.emit").put("params", JSONObject().put("event", "ed.apps.launch").put("to", "host").put("data", data)))
    }

    override fun type(text: String) = when (text) {
        "\n" -> press(Key.OK)
        "\b" -> control("Cmd" to "Click", "DataOfCmd" to "KEY_BACK_SPACE", "Option" to "false", "TypeOfRemote" to "SendRemoteKey")
        else -> control("Cmd" to Base64.getEncoder().encodeToString(text.toByteArray()), "DataOfCmd" to "base64", "TypeOfRemote" to "SendInputString")
    }

    override fun move(x: Int, y: Int) = control("Cmd" to "Move", "Position" to JSONObject().put("x", x).put("y", y).put("Time", "0"), "TypeOfRemote" to "ProcessMouseDevice")
    override fun click() = control("Cmd" to "LeftClick", "TypeOfRemote" to "ProcessMouseDevice")
    override fun scroll(y: Int) = press(if (y > 0) Key.DOWN else Key.UP)
    override fun close() {
        old?.close()
        super.close()
    }

    internal companion object {
        val keys: Map<Key, String> = buildMap {
            for (key in listOf(Key.POWER, Key.MUTE, Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT, Key.HOME, Key.MENU, Key.EXIT, Key.INFO, Key.GUIDE, Key.SOURCE, Key.PLAY, Key.PAUSE, Key.STOP, Key.RED, Key.GREEN, Key.YELLOW)) put(key, "KEY_$key")
            put(Key.VOLUME_UP, "KEY_VOLUP"); put(Key.VOLUME_DOWN, "KEY_VOLDOWN"); put(Key.CHANNEL_UP, "KEY_CHUP"); put(Key.CHANNEL_DOWN, "KEY_CHDOWN"); put(Key.OK, "KEY_ENTER"); put(Key.BACK, "KEY_RETURN"); put(Key.SETTINGS, "KEY_TOOLS")
            put(Key.REWIND, "KEY_REWIND"); put(Key.FORWARD, "KEY_FF"); put(Key.RECORD, "KEY_REC"); put(Key.BLUE, "KEY_CYAN"); put(Key.LAST, "KEY_PRECH"); put(Key.DASH, "KEY_PLUS100"); put(Key.SUBTITLE, "KEY_CAPTION"); put(Key.TELETEXT, "KEY_TTX_MIX")
            put(Key.PICTURE, "KEY_PMODE"); put(Key.ASPECT, "KEY_PICTURE_SIZE"); put(Key.LIVE_TV, "KEY_TV"); put(Key.HDMI, "KEY_HDMI"); put(Key.SLEEP, "KEY_SLEEP"); put(Key.SEARCH, "KEY_BT_VOICE"); put(Key.AUDIO, "KEY_MTS")
            for (digit in Key.digits) put(digit, "KEY_${digit.digit}")
        }
        val apps = listOf("111299001912" to "YouTube", "3201907018807" to "Netflix", "3201910019365" to "Prime Video", "3201901017640" to "Disney+", "3201606009684" to "Spotify", "3201807016597" to "Apple TV", "3201512006963" to "Plex", "org.tizen.browser" to "Internet")
    }
}

/** Samsung's TVs from 2010 to 2013. */
internal class SamsungOld(private val gadget: Gadget, private val binder: NetBinder) {
    private var socket: Socket? = null
    val isAlive: Boolean get() = socket?.isClosed == false

    fun open(host: Host) {
        val line = try {
            binder.openTcp(gadget.address, 55000, Line.PATIENCE)
        } catch (error: IOException) {
            throw IOException("The TV does not answer. Samsung's TVs of 2014 and 2015 take no commands from other apps: use infrared for them.", error)
        }
        socket = line
        val payload = byteArrayOf(0x64, 0) + field(line.localAddress.hostAddress.orEmpty()) + field("network-tools") + field(PHONE)
        Journal.sent(gadget.address, Journal.path(line), "Pairing: may this phone control you?") { Journal.show(packet(payload)) }
        line.getOutputStream().write(packet(payload))
        host.hint("Choose “Allow” on the TV.")
        try {
            line.soTimeout = 45_000
            while (true) {
                val answer = read(line)
                Journal.heard(gadget.address, Journal.path(line), "Answer to the pairing") { Journal.show(answer) }
                when (answer.take(3).map { it.toInt() }) {
                    listOf(0x64, 0, 1) -> return
                    listOf(0x64, 0, 0), listOf(0x65, 0, 0) -> throw NotAllowed("The TV has not let this phone in.")
                    else -> Unit
                }
            }
        } catch (error: IOException) {
            line.closeQuietly()
            throw error
        } finally {
            host.hint("")
        }
    }

    fun press(name: String) {
        val line = socket ?: throw IOException("Not connected")
        try {
            Journal.sent(gadget.address, Journal.path(line), "Key $name") { Journal.show(packet(byteArrayOf(0, 0, 0) + field(name))) }
            line.getOutputStream().write(packet(byteArrayOf(0, 0, 0) + field(name)))
        } catch (error: IOException) {
            line.closeQuietly()
            throw error
        }
    }

    fun close() {
        socket?.closeQuietly()
    }

    internal companion object {
        private const val APP = "iphone.iapp.samsung"
        private fun sized(bytes: ByteArray) = byteArrayOf(bytes.size.toByte(), (bytes.size shr 8).toByte()) + bytes
        fun field(text: String) = sized(Base64.getEncoder().encode(text.toByteArray()))
        fun packet(payload: ByteArray) = byteArrayOf(0) + sized(APP.toByteArray()) + sized(payload)
        fun read(line: Socket): ByteArray {
            val input = DataInputStream(line.getInputStream())
            input.readByte()
            fun part() = ByteArray(input.readUnsignedByte() or (input.readUnsignedByte() shl 8)).also(input::readFully)
            part()
            return part()
        }
    }
}

/** LG's webOS, since 2014. The TV asks its owner once, and then hands out a key. */
class LgLine(gadget: Gadget, binder: NetBinder) : SocketLine(gadget, binder) {
    private var count = 0
    private var buttons: WebSocket? = null

    override fun open(host: Host) {
        // The later ones only talk in private.
        val link = try {
            WebSocket.open(gadget.address, 3001, "/", true, binder)
        } catch (_: IOException) {
            WebSocket.open(gadget.address, 3000, "/", false, binder)
        }
        val known = host["key"]
        val ready = expect("register")
        listen(link)
        try {
            val payload = JSONObject().put("forcePairing", false).put("pairingType", "PROMPT").put("manifest", JSONObject().put("manifestVersion", 1).put("permissions", JSONArray(permissions)))
            if (known != null) payload.put("client-key", known) else host.hint("Choose “Yes” on the TV to allow this phone.")
            say(JSONObject().put("type", "register").put("id", "register").put("payload", payload))
            host["key"] = ready.await(if (known == null) 60_000 else 20_000).optJSONObject("payload")?.optString("client-key")
        } catch (error: IOException) {
            close()
            if (error is NotAllowed && known != null) host["key"] = null
            throw error
        } finally {
            host.hint("")
        }
        val apps = list("ssap://com.webos.applicationManager/listLaunchPoints", "launchPoints").map { Choice(it.optString("id"), it.optString("title"), "Apps") }
        val inputs = list("ssap://tv/getExternalInputList", "devices").map { Choice("input:" + it.optString("id"), it.optString("label"), "Inputs") }
        can(Skills(keys.keys, volume = true, text = true, pointer = true, links = true, choices = apps.sortedBy { it.title.lowercase() } + inputs))
        refresh()
    }

    private fun list(uri: String, name: String): List<JSONObject> = runCatching { ask(uri).optJSONArray(name)?.let { all -> (0..<all.length()).mapNotNull(all::optJSONObject) } }.getOrNull().orEmpty()

    override fun hear(message: JSONObject) {
        val id = message.optString("id")
        when (message.optString("type")) {
            "error" -> refuse(id, if (id == "register") NotAllowed("The TV has not let this phone in.") else IOException("The TV says: ${message.optString("error")}"))
            "registered" -> answer("register", message)
            // First comes "I am asking", then the answer itself.
            "response" -> if (id != "register") answer(id, message)
        }
    }

    private fun ask(uri: String, payload: JSONObject = JSONObject()): JSONObject {
        val id = "${++count}"
        val answer = expect(id)
        say(JSONObject().put("type", "request").put("id", id).put("uri", uri).put("payload", payload))
        val result = answer.await().optJSONObject("payload") ?: JSONObject()
        if (!result.optBoolean("returnValue", true)) throw IOException("The TV says: ${result.optString("errorText", "no")}")
        return result
    }

    override fun refresh() {
        val sound = runCatching { ask("ssap://audio/getVolume") }.getOrNull()
        val status = sound?.optJSONObject("volumeStatus") ?: sound
        val app = runCatching { ask("ssap://com.webos.applicationManager/getForegroundAppInfo").optString("appId") }.getOrNull().orEmpty()
        now { it.copy(on = true, volume = status?.optInt("volume", -1)?.takeIf { value -> value >= 0 }, muted = status?.let { value -> value.optBoolean("muteStatus", value.optBoolean("muted")) }, source = skills.value.choices.firstOrNull { choice -> choice.id == app }?.title.orEmpty(), scene = app) }
    }

    /** The buttons and the pointer have a line of their own. */
    private fun remote(text: String) {
        val line = buttons?.takeIf { it.isOpen } ?: run {
            val path = ask("ssap://com.webos.service.networkinput/getPointerInputSocket").optString("socketPath")
            val port = Regex(""":(\d+)/""").find(path)?.groupValues?.get(1)?.toIntOrNull() ?: throw IOException("The TV has no line for buttons")
            WebSocket.open(gadget.address, port, "/" + path.substringAfter("://").substringAfter('/'), path.startsWith("wss"), binder)
        }.also { buttons = it }
        line.send(text)
    }

    override fun press(key: Key, touch: Touch) {
        when (key) {
            Key.POWER, Key.POWER_OFF -> ask("ssap://system/turnOff")
            Key.PLAY -> ask("ssap://media.controls/play")
            Key.PAUSE -> ask("ssap://media.controls/pause")
            Key.STOP -> ask("ssap://media.controls/stop")
            Key.REWIND -> ask("ssap://media.controls/rewind")
            Key.FORWARD -> ask("ssap://media.controls/fastForward")
            else -> remote("type:button\nname:${keys[key] ?: throw CannotDo()}\n\n")
        }
        if (key == Key.MUTE || key == Key.VOLUME_UP || key == Key.VOLUME_DOWN) refresh()
    }

    override fun power(on: Boolean) = if (on) throw CannotDo() else press(Key.POWER_OFF)
    override fun turn(dial: Dial, value: Int) = if (dial == Dial.VOLUME) ask("ssap://audio/setVolume", JSONObject().put("volume", value.coerceIn(0, 100))).let { now { it.copy(volume = value) } } else throw CannotDo()
    override fun choose(choice: Choice) {
        if (choice.id.startsWith("input:")) ask("ssap://tv/switchInput", JSONObject().put("inputId", choice.id.removePrefix("input:"))) else ask("ssap://system.launcher/launch", JSONObject().put("id", choice.id))
        now { it.copy(source = choice.title, scene = choice.id) }
    }

    override fun type(text: String) {
        when (text) {
            "\n" -> ask("ssap://com.webos.service.ime/sendEnterKey")
            "\b" -> ask("ssap://com.webos.service.ime/deleteCharacters", JSONObject().put("count", 1))
            else -> ask("ssap://com.webos.service.ime/insertText", JSONObject().put("text", text).put("replace", 0))
        }
    }

    override fun show(link: String) {
        ask("ssap://system.launcher/open", JSONObject().put("target", link))
    }

    override fun move(x: Int, y: Int) = remote("type:move\ndx:$x\ndy:$y\ndown:0\n\n")
    override fun click() = remote("type:click\n\n")
    override fun scroll(y: Int) = remote("type:scroll\ndx:0\ndy:$y\ndown:0\n\n")
    override fun close() {
        buttons?.close()
        super.close()
    }

    private companion object {
        val permissions = listOf(
            "LAUNCH", "LAUNCH_WEBAPP", "APP_TO_APP", "CLOSE", "CONTROL_AUDIO", "CONTROL_DISPLAY", "CONTROL_INPUT_JOYSTICK", "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_INPUT_TEXT", "CONTROL_INPUT_TV", "CONTROL_MOUSE_AND_KEYBOARD", "CONTROL_POWER",
            "READ_APP_STATUS", "READ_CURRENT_CHANNEL", "READ_INPUT_DEVICE_LIST", "READ_INSTALLED_APPS", "READ_NETWORK_STATE", "READ_POWER_STATE", "READ_RUNNING_APPS", "READ_TV_CHANNEL_LIST",
        )
        val keys: Map<Key, String> = buildMap {
            for (key in listOf(Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT, Key.HOME, Key.BACK, Key.MENU, Key.EXIT, Key.INFO, Key.GUIDE, Key.MUTE, Key.RED, Key.GREEN, Key.YELLOW, Key.BLUE, Key.PLAY, Key.PAUSE, Key.STOP, Key.REWIND, Key.RECORD, Key.DASH, Key.SEARCH, Key.TELETEXT, Key.NETFLIX, Key.POWER, Key.POWER_OFF)) put(key, key.name)
            put(Key.OK, "ENTER"); put(Key.VOLUME_UP, "VOLUMEUP"); put(Key.VOLUME_DOWN, "VOLUMEDOWN"); put(Key.CHANNEL_UP, "CHANNELUP"); put(Key.CHANNEL_DOWN, "CHANNELDOWN"); put(Key.FORWARD, "FASTFORWARD"); put(Key.SOURCE, "INPUT_HUB"); put(Key.SETTINGS, "QMENU")
            put(Key.SUBTITLE, "CC"); put(Key.LAST, "RECENT"); put(Key.ASPECT, "ASPECT_RATIO"); put(Key.PRIME, "AMAZON"); put(Key.APPS, "MYAPPS")
            for (digit in Key.digits) put(digit, "${digit.digit}")
        }
    }
}

class RokuLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var isTv = false
    private fun ask(path: String, method: String = "GET"): String {
        val reply = Talk.http(gadget.address, gadget.port.takeIf { it > 0 } ?: 8060, path, binder, method)
        if (reply.status == 403 || reply.status == 401) throw NotAllowed("The Roku takes no commands from apps. On it, open Settings, System, Advanced system settings, Control by mobile apps, and choose “Enabled”.")
        return reply.good().body
    }

    override fun open(host: Host) {
        val info = ask("/query/device-info")
        fun tag(name: String) = Regex("<$name>(.*?)</$name>").find(info)?.groupValues?.get(1)?.let(::unescapeXml).orEmpty()
        isTv = tag("is-tv") == "true"
        val apps = runCatching { Regex("""<app id="([^"]+)"[^>]*>([^<]*)</app>""").findAll(ask("/query/apps")).map { Choice(it.groupValues[1], unescapeXml(it.groupValues[2]), if ("tvinput" in it.groupValues[1]) "Inputs" else "Apps") }.toList() }.getOrDefault(emptyList())
        can(Skills(if (isTv || tag("supports-ecs-microphone").isNotEmpty() || tag("has-play-on-roku") == "true") keys.keys else keys.keys - setOf(Key.CHANNEL_UP, Key.CHANNEL_DOWN, Key.SOURCE, Key.LIVE_TV, Key.HDMI), switches = isTv, text = true, choices = apps))
        now { it.copy(on = tag("power-mode").ifEmpty { "PowerOn" } == "PowerOn", facts = listOf("Model" to tag("model-name"), "Software" to tag("software-version"), "Resolution" to tag("ui-resolution"), "Wi-Fi" to tag("network-name")).filter { (_, value) -> value.isNotEmpty() }) }
        refresh()
    }

    override fun refresh() {
        val app = Regex("""<app id="([^"]+)"[^>]*>([^<]*)</app>""").find(runCatching { ask("/query/active-app") }.getOrDefault(""))
        now { it.copy(scene = app?.groupValues?.get(1).orEmpty(), source = app?.groupValues?.get(2)?.let(::unescapeXml).orEmpty()) }
    }

    override val holds: Boolean get() = true

    override fun press(key: Key, touch: Touch) {
        val name = keys[key] ?: throw CannotDo()
        ask(
            when (touch) {
                Touch.TAP -> "/keypress/"
                Touch.DOWN -> "/keydown/"
                Touch.UP -> "/keyup/"
            } + name,
            "POST",
        )
        if (key == Key.POWER) now { it.copy(on = it.on != true) }
        if (key == Key.POWER_ON || key == Key.POWER_OFF) now { it.copy(on = key == Key.POWER_ON) }
    }

    override fun choose(choice: Choice) = ask("/launch/" + choice.id, "POST").let { now { it.copy(source = choice.title, scene = choice.id) } }
    override fun type(text: String) {
        when (text) {
            "\n" -> ask("/keypress/Enter", "POST")
            "\b" -> ask("/keypress/Backspace", "POST")
            else -> text.codePoints().forEach { ask("/keypress/Lit_" + URLEncoder.encode(String(Character.toChars(it)), "UTF-8").replace("+", "%20"), "POST") }
        }
    }

    private companion object {
        val keys = mapOf(
            Key.POWER to "Power", Key.POWER_ON to "PowerOn", Key.POWER_OFF to "PowerOff", Key.VOLUME_UP to "VolumeUp", Key.VOLUME_DOWN to "VolumeDown", Key.MUTE to "VolumeMute", Key.CHANNEL_UP to "ChannelUp", Key.CHANNEL_DOWN to "ChannelDown",
            Key.UP to "Up", Key.DOWN to "Down", Key.LEFT to "Left", Key.RIGHT to "Right", Key.OK to "Select", Key.BACK to "Back", Key.HOME to "Home", Key.INFO to "Info", Key.SEARCH to "Search", Key.PLAY_PAUSE to "Play", Key.REWIND to "Rev", Key.FORWARD to "Fwd", Key.PREVIOUS to "InstantReplay",
            Key.LIVE_TV to "InputTuner", Key.HDMI to "InputHDMI1", Key.AUX to "InputAV1",
        )
    }
}

/** Amazon's sticks and TVs take orders from its own app this way. */
class FireTvLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var token: String? = null
    private fun ask(path: String, method: String = "POST", body: String = ""): HttpReply {
        val headers = mapOf("X-Api-Key" to "0987654321") + (token?.let { mapOf("X-Client-Token" to it) } ?: emptyMap())
        fun once() = Talk.http(gadget.address, 8080, path, binder, method, body, tls = true, headers = headers, timeoutMs = 6000)
        return try {
            once()
        } catch (_: IOException) {
            // The part that listens sleeps until somebody calls for it.
            wake()
            once()
        }
    }

    private fun wake() {
        runCatching { Talk.http(gadget.address, 8009, "/apps/FireTVRemote", binder, "POST", type = "text/plain") }
        Thread.sleep(1500)
    }

    override fun open(host: Host) {
        token = host["token"]
        if (token != null && ask("/v1/FireTV/status", "GET").status in listOf(401, 403)) token = null
        if (token == null) {
            ask("/v1/FireTV/pin/display", body = JSONObject().put("friendlyName", PHONE).toString()).good()
            val code = host.code("Code on the TV", "The Fire TV shows a code of four digits. Type it in here.", 4, false) ?: throw NotAllowed("Not connected, because there was no code.")
            val answer = ask("/v1/FireTV/pin/verify", body = JSONObject().put("pin", code).toString())
            token = runCatching { JSONObject(answer.body).optString("description") }.getOrNull()?.takeIf { it.length > 8 } ?: throw NotAllowed("That was not the code on the TV.")
            host["token"] = token
        }
        val apps = runCatching { JSONArray(ask("/v1/FireTV/appsV2", "GET").good().body) }.getOrNull()?.let { all -> (0..<all.length()).mapNotNull(all::optJSONObject).map { Choice(it.optString("appId"), it.optString("name"), "Apps") }.filter { it.id.isNotEmpty() && it.title.isNotEmpty() } }.orEmpty()
        can(Skills(keys.keys, text = true, choices = apps.ifEmpty { listOf("com.amazon.firetv.youtube" to "YouTube", "com.netflix.ninja" to "Netflix", "com.amazon.avod" to "Prime Video", "com.disney.disneyplus" to "Disney+", "com.amazon.tv.settings.v2" to "Settings").map { (id, name) -> Choice(id, name, "Apps") } }))
        now { it.copy(on = true) }
    }

    /** Older ones answer 500 and do it all the same. */
    private fun tell(path: String, body: String = "") {
        val status = ask(path, body = body).status
        if (status in listOf(401, 403)) throw NotAllowed("The Fire TV has forgotten this phone. Connect again.")
        if (status !in 200..299 && status != 500) throw IOException("The Fire TV says no ($status)")
    }

    override val holds: Boolean get() = true

    override fun press(key: Key, touch: Touch) {
        when (val name = keys[key] ?: throw CannotDo()) {
            "play", "pause" -> tell("/v1/media?action=$name")
            "forward", "back+" -> tell("/v1/media?action=scan", JSONObject().put("direction", name.removeSuffix("+")).put("keyAction", JSONObject().put("keyActionType", "keyDownUp")).toString())
            else -> tell(
                "/v1/FireTV?action=$name",
                when (touch) {
                    Touch.TAP -> ""
                    Touch.DOWN -> """{"keyActionType":"keyDown"}"""
                    Touch.UP -> """{"keyActionType":"keyUp"}"""
                },
            )
        }
    }

    override fun choose(choice: Choice) = tell("/v1/FireTV/app/" + choice.id)
    override fun type(text: String) = when (text) {
        "\n" -> press(Key.OK)
        "\b" -> tell("/v1/FireTV?action=backspace")
        else -> tell("/v1/FireTV/keyboard", JSONObject().put("text", text).toString())
    }

    private companion object {
        val keys = mapOf(
            Key.POWER to "power", Key.POWER_OFF to "sleep", Key.UP to "dpad_up", Key.DOWN to "dpad_down", Key.LEFT to "dpad_left", Key.RIGHT to "dpad_right", Key.OK to "select", Key.HOME to "home", Key.BACK to "back", Key.MENU to "menu", Key.GUIDE to "epg",
            Key.VOLUME_UP to "volume_up", Key.VOLUME_DOWN to "volume_down", Key.MUTE to "mute", Key.PLAY_PAUSE to "play", Key.REWIND to "back+", Key.FORWARD to "forward",
        )
    }
}

class VizioLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var token: String? = null
    private var port = 7345

    private fun ask(path: String, body: JSONObject? = null): JSONObject {
        val reply = Talk.http(gadget.address, port, path, binder, if (body == null) "GET" else "PUT", body?.toString().orEmpty(), tls = true, headers = token?.let { mapOf("AUTH" to it) } ?: emptyMap())
        if (reply.status == 403) throw NotAllowed("The TV has not let this phone in.")
        val answer = Talk.json(reply.good().body)
        val result = answer.optJSONObject("STATUS")?.optString("RESULT").orEmpty()
        if (result.isNotEmpty() && !result.equals("SUCCESS", ignoreCase = true)) throw IOException("The TV says: ${answer.optJSONObject("STATUS")?.optString("DETAIL")?.ifEmpty { result }}")
        return answer
    }

    override fun open(host: Host) {
        port = gadget.port.takeIf { it == 9000 } ?: 7345
        val power = try {
            ask("/state/device/power_mode")
        } catch (_: IOException) {
            port = 16345 - port
            ask("/state/device/power_mode")
        }
        token = host["token"]
        if (token == null) {
            val id = UUID.randomUUID().toString()
            val item = ask("/pairing/start", JSONObject().put("DEVICE_ID", id).put("DEVICE_NAME", PHONE)).optJSONObject("ITEM") ?: throw IOException("The TV shows no code")
            val code = host.code("Code on the TV", "The TV shows a code of four digits. Type it in here.", 4, false) ?: throw NotAllowed("Not connected, because there was no code.")
            val answer = ask("/pairing/pair", JSONObject().put("DEVICE_ID", id).put("CHALLENGE_TYPE", item.optInt("CHALLENGE_TYPE")).put("RESPONSE_VALUE", code).put("PAIRING_REQ_TOKEN", item.optInt("PAIRING_REQ_TOKEN")))
            token = answer.optJSONObject("ITEM")?.optString("AUTH_TOKEN")?.takeIf { it.isNotEmpty() } ?: throw NotAllowed("That was not the code on the TV.")
            host["token"] = token
        }
        can(Skills(codes.keys, switches = true))
        now { it.copy(on = power.optJSONArray("ITEMS")?.optJSONObject(0)?.optInt("VALUE") == 1) }
        refresh()
    }

    override fun refresh() {
        val sound = runCatching { ask("/menu_native/dynamic/tv_settings/audio/volume").optJSONArray("ITEMS")?.optJSONObject(0)?.optInt("VALUE", -1) }.getOrNull()
        now { it.copy(volume = sound?.takeIf { value -> value >= 0 }) }
    }

    override val holds: Boolean get() = true

    override fun press(key: Key, touch: Touch) {
        val (set, code) = codes[key] ?: throw CannotDo()
        val action = when (touch) {
            Touch.TAP -> "KEYPRESS"
            Touch.DOWN -> "KEYDOWN"
            Touch.UP -> "KEYUP"
        }
        ask("/key_command/", JSONObject().put("KEYLIST", JSONArray(listOf(JSONObject().put("CODESET", set).put("CODE", code).put("ACTION", action)))))
        if (key == Key.VOLUME_UP || key == Key.VOLUME_DOWN) refresh()
        if (key == Key.POWER_ON || key == Key.POWER_OFF) now { it.copy(on = key == Key.POWER_ON) }
    }

    private companion object {
        val codes = mapOf(
            Key.POWER to (11 to 2), Key.POWER_ON to (11 to 1), Key.POWER_OFF to (11 to 0), Key.VOLUME_UP to (5 to 1), Key.VOLUME_DOWN to (5 to 0), Key.MUTE to (5 to 4), Key.CHANNEL_UP to (8 to 1), Key.CHANNEL_DOWN to (8 to 0), Key.LAST to (8 to 2),
            Key.UP to (3 to 8), Key.DOWN to (3 to 0), Key.LEFT to (3 to 1), Key.RIGHT to (3 to 7), Key.OK to (3 to 2), Key.BACK to (4 to 0), Key.EXIT to (9 to 0), Key.INFO to (4 to 6), Key.MENU to (4 to 8), Key.HOME to (4 to 15), Key.SOURCE to (7 to 1), Key.PLAY to (2 to 3), Key.PAUSE to (2 to 2), Key.FORWARD to (2 to 0), Key.REWIND to (2 to 1),
            Key.SUBTITLE to (4 to 13), Key.ASPECT to (6 to 0),
        )
    }
}

/** Sony's Bravia TVs since 2013, with or without Android. */
class SonyLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var cookie: String? = null
    private var codes = emptyMap<String, String>()

    private fun ask(service: String, method: String, parameters: JSONObject? = null, version: String = "1.0"): JSONArray {
        val body = JSONObject().put("id", 1).put("method", method).put("version", version).put("params", JSONArray(listOfNotNull(parameters)))
        val reply = Talk.http(gadget.address, gadget.port.takeIf { it > 0 } ?: 80, "/sony/$service", binder, "POST", body.toString(), headers = cookie?.let { mapOf("Cookie" to it) } ?: emptyMap())
        if (reply.status == 401 || reply.status == 403) throw NotAllowed("The TV has not let this phone in.")
        val answer = Talk.json(reply.good().body)
        answer.optJSONArray("error")?.let { if (it.optInt(0) == 401 || it.optInt(0) == 403) throw NotAllowed("The TV has not let this phone in.") else throw IOException("The TV says: ${it.optString(1)}") }
        return answer.optJSONArray("result") ?: JSONArray()
    }

    override fun open(host: Host) {
        cookie = host["cookie"]
        val info = ask("system", "getInterfaceInformation").optJSONObject(0)
        if (runCatching { ask("system", "getPowerStatus") }.isFailure || cookie == null) register(host)
        val list = ask("system", "getRemoteControllerInfo").optJSONArray(1) ?: JSONArray()
        codes = (0..<list.length()).mapNotNull(list::optJSONObject).associate { it.optString("name") to it.optString("value") }
        if (codes.isEmpty()) throw IOException("The TV does not tell the codes of its buttons")
        fun choices(service: String, method: String, group: String, parameters: JSONObject? = null) = runCatching { ask(service, method, parameters).optJSONArray(0)?.let { all -> (0..<all.length()).mapNotNull(all::optJSONObject).map { Choice(it.optString("uri"), it.optString("label").ifEmpty { it.optString("title") }, group) } } }.getOrNull().orEmpty()
        val apps = choices("appControl", "getApplicationList", "Apps")
        val inputs = choices("avContent", "getCurrentExternalInputsStatus", "Inputs")
        can(Skills(names.filter { (_, options) -> options.any { it in codes } }.keys + setOf(Key.POWER, Key.POWER_ON, Key.POWER_OFF), switches = true, volume = true, choices = apps.sortedBy { it.title.lowercase() } + inputs))
        now { it.copy(facts = listOfNotNull(info?.optString("modelName")?.takeIf { name -> name.isNotEmpty() }?.let { name -> "Model" to name })) }
        refresh()
    }

    private fun register(host: Host) {
        val client = host["client"] ?: "NetworkTools:${UUID.randomUUID()}".also { host["client"] = it }
        val body = """{"id":8,"method":"actRegister","version":"1.0","params":[{"clientid":"$client","nickname":"$PHONE","level":"private"},[{"value":"yes","function":"WOL"}]]}"""
        fun send(headers: Map<String, String>) = Talk.http(gadget.address, gadget.port.takeIf { it > 0 } ?: 80, "/sony/accessControl", binder, "POST", body, headers = headers)
        // With the old cookie it goes on without a new code.
        var reply = send(cookie?.let { mapOf("Cookie" to it) } ?: emptyMap())
        if (reply.status == 401) {
            val code = host.code("Code on the TV", "The TV shows a code of four digits. Type it in here.", 4, false) ?: throw NotAllowed("Not connected, because there was no code.")
            reply = send(mapOf("Authorization" to "Basic " + Base64.getEncoder().encodeToString(":$code".toByteArray())))
            if (reply.status == 401) throw NotAllowed("That was not the code on the TV.")
        }
        cookie = reply.good().header("Set-Cookie")?.substringBefore(';') ?: throw NotAllowed("The TV has not let this phone in.")
        host["cookie"] = cookie
    }

    override fun refresh() {
        val on = ask("system", "getPowerStatus").optJSONObject(0)?.optString("status") == "active"
        val sound = if (on) runCatching { ask("audio", "getVolumeInformation").optJSONArray(0) }.getOrNull()?.let { all -> (0..<all.length()).mapNotNull(all::optJSONObject).let { list -> list.firstOrNull { it.optString("target") == "speaker" } ?: list.firstOrNull() } } else null
        val playing = if (on) runCatching { ask("avContent", "getPlayingContentInfo").optJSONObject(0) }.getOrNull() else null
        now { it.copy(on = on, volume = sound?.optInt("volume"), muted = sound?.optBoolean("mute"), title = playing?.optString("programTitle").orEmpty(), source = playing?.optString("title").orEmpty(), scene = playing?.optString("uri").orEmpty()) }
    }

    override fun power(on: Boolean) = ask("system", "setPowerStatus", JSONObject().put("status", on)).let { now { it.copy(on = on) } }

    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        when (key) {
            Key.POWER -> return power(state.value.on != true)
            Key.POWER_ON -> return power(true)
            Key.POWER_OFF -> return power(false)
            else -> Unit
        }
        val code = names[key]?.firstNotNullOfOrNull { codes[it] } ?: throw CannotDo()
        val body = """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:X_SendIRCC xmlns:u="urn:schemas-sony-com:service:IRCC:1"><IRCCCode>$code</IRCCCode></u:X_SendIRCC></s:Body></s:Envelope>"""
        Talk.http(gadget.address, gadget.port.takeIf { it > 0 } ?: 80, "/sony/IRCC", binder, "POST", body, "text/xml; charset=UTF-8", headers = mapOf("SOAPACTION" to "\"urn:schemas-sony-com:service:IRCC:1#X_SendIRCC\"") + (cookie?.let { mapOf("Cookie" to it) } ?: emptyMap())).good()
    }

    override fun turn(dial: Dial, value: Int) = if (dial == Dial.VOLUME) ask("audio", "setAudioVolume", JSONObject().put("target", "speaker").put("volume", "$value")).let { now { it.copy(volume = value) } } else throw CannotDo()
    override fun choose(choice: Choice) = (if (choice.group == "Apps") ask("appControl", "setActiveApp", JSONObject().put("uri", choice.id)) else ask("avContent", "setPlayContent", JSONObject().put("uri", choice.id))).let { now { it.copy(source = choice.title, scene = choice.id) } }

    private companion object {
        val names: Map<Key, List<String>> = buildMap {
            fun put(key: Key, vararg names: String) = put(key, names.toList())
            put(Key.VOLUME_UP, "VolumeUp"); put(Key.VOLUME_DOWN, "VolumeDown"); put(Key.MUTE, "Mute"); put(Key.CHANNEL_UP, "ChannelUp"); put(Key.CHANNEL_DOWN, "ChannelDown"); put(Key.UP, "Up"); put(Key.DOWN, "Down"); put(Key.LEFT, "Left"); put(Key.RIGHT, "Right")
            put(Key.OK, "Confirm", "DpadCenter"); put(Key.BACK, "Return"); put(Key.HOME, "Home"); put(Key.MENU, "ActionMenu", "Options"); put(Key.EXIT, "Exit"); put(Key.INFO, "Display"); put(Key.GUIDE, "GGuide", "EPG"); put(Key.SOURCE, "Input"); put(Key.SETTINGS, "QuickSettings", "Options")
            put(Key.APPS, "ApplicationLauncher"); put(Key.ASSISTANT, "Assists"); put(Key.PLAY, "Play"); put(Key.PAUSE, "Pause"); put(Key.STOP, "Stop"); put(Key.NEXT, "Next"); put(Key.PREVIOUS, "Prev"); put(Key.REWIND, "Rewind"); put(Key.FORWARD, "Forward"); put(Key.RECORD, "Rec")
            put(Key.RED, "Red"); put(Key.GREEN, "Green"); put(Key.YELLOW, "Yellow"); put(Key.BLUE, "Blue"); put(Key.DASH, "DOT"); put(Key.LAST, "Jump"); put(Key.SUBTITLE, "SubTitle", "ClosedCaption"); put(Key.AUDIO, "Audio", "MediaAudioTrack"); put(Key.TELETEXT, "Teletext")
            put(Key.PICTURE, "PictureMode"); put(Key.ASPECT, "Wide"); put(Key.LIVE_TV, "Tv"); put(Key.NETFLIX, "Netflix"); put(Key.YOUTUBE, "YouTube"); put(Key.PRIME, "PrimeVideo"); put(Key.HDMI, "Hdmi1")
            for (digit in Key.digits) put(digit, "Num${digit.digit}")
        }
    }
}

/** Philips TVs without Android. Those with it are Android TVs like others. */
class PhilipsLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var version = 1
    private var loudest = 60
    private fun ask(path: String, body: JSONObject? = null): String = Talk.http(gadget.address, gadget.port.takeIf { it > 0 } ?: 1925, "/$version/$path", binder, if (body == null) "GET" else "POST", body?.toString().orEmpty()).good().body

    override fun open(host: Host) {
        version = listOf(6, 5, 1).firstOrNull { number ->
            version = number
            runCatching { ask("audio/volume") }.isSuccess
        } ?: throw IOException("The TV does not answer, or only to those it knows")
        can(Skills(keys.keys, volume = true))
        refresh()
    }

    override fun refresh() {
        val sound = Talk.json(ask("audio/volume"))
        loudest = sound.optInt("max", 60).coerceAtLeast(1)
        now { it.copy(on = true, volume = sound.optInt("current") * 100 / loudest, muted = sound.optBoolean("muted")) }
    }

    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        ask("input/key", JSONObject().put("key", keys[key] ?: throw CannotDo()))
        if (key == Key.VOLUME_UP || key == Key.VOLUME_DOWN || key == Key.MUTE) refresh()
    }

    override fun turn(dial: Dial, value: Int) = if (dial == Dial.VOLUME) ask("audio/volume", JSONObject().put("muted", false).put("current", value * loudest / 100)).let { now { it.copy(volume = value, muted = false) } } else throw CannotDo()

    private companion object {
        val keys: Map<Key, String> = buildMap {
            put(Key.POWER, "Standby"); put(Key.VOLUME_UP, "VolumeUp"); put(Key.VOLUME_DOWN, "VolumeDown"); put(Key.MUTE, "Mute"); put(Key.CHANNEL_UP, "ChannelStepUp"); put(Key.CHANNEL_DOWN, "ChannelStepDown")
            put(Key.UP, "CursorUp"); put(Key.DOWN, "CursorDown"); put(Key.LEFT, "CursorLeft"); put(Key.RIGHT, "CursorRight"); put(Key.OK, "Confirm"); put(Key.BACK, "Back"); put(Key.HOME, "Home"); put(Key.MENU, "Options"); put(Key.INFO, "Info"); put(Key.SOURCE, "Source"); put(Key.SETTINGS, "Adjust"); put(Key.SEARCH, "Find")
            put(Key.PLAY_PAUSE, "PlayPause"); put(Key.STOP, "Stop"); put(Key.NEXT, "Next"); put(Key.PREVIOUS, "Previous"); put(Key.REWIND, "Rewind"); put(Key.FORWARD, "FastForward"); put(Key.RECORD, "Record"); put(Key.RED, "RedColour"); put(Key.GREEN, "GreenColour"); put(Key.YELLOW, "YellowColour"); put(Key.BLUE, "BlueColour")
            put(Key.DASH, "Dot"); put(Key.SUBTITLE, "Subtitle"); put(Key.TELETEXT, "Teletext"); put(Key.ASPECT, "Viewmode"); put(Key.LIVE_TV, "WatchTV"); put(Key.APPS, "Online"); put(Key.LIGHT, "AmbilightOnOff")
            for (digit in Key.digits) put(digit, "Digit${digit.digit}")
        }
    }
}

class PanasonicLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private val sound = Soap("/dmr/control_0", "urn:schemas-upnp-org:service:RenderingControl:1")
    private val port get() = gadget.port.takeIf { it > 0 } ?: 55000

    override fun open(host: Host) {
        // A question that changes nothing, to see whether it listens.
        val volume = runCatching { sound.ask(gadget.address, port, binder, "GetVolume", "InstanceID" to "0", "Channel" to "Master")["CurrentVolume"]?.toIntOrNull() }
        if (volume.isFailure) binder.openTcp(gadget.address, port, PATIENCE).closeQuietly()
        can(Skills(keys.keys, volume = volume.isSuccess))
        now { it.copy(volume = volume.getOrNull()) }
    }

    override fun refresh() {
        if (!skills.value.volume) return
        val volume = sound.ask(gadget.address, port, binder, "GetVolume", "InstanceID" to "0", "Channel" to "Master")["CurrentVolume"]?.toIntOrNull()
        now { it.copy(volume = volume) }
    }

    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        try {
            Soap("/nrc/control_0", "urn:panasonic-com:service:p00NetworkControl:1").ask(gadget.address, port, binder, "X_SendKey", "X_KeyEvent" to "NRC_${keys[key] ?: throw CannotDo()}-ONOFF")
        } catch (error: Soap.Refused) {
            throw NotAllowed("The TV refuses. On it, turn on “TV Remote App Settings” under Network. The TVs from 2018 on only talk to Panasonic's own app: use infrared for them.")
        }
        if (key == Key.VOLUME_UP || key == Key.VOLUME_DOWN) runCatching { refresh() }
    }

    override fun turn(dial: Dial, value: Int) = if (dial == Dial.VOLUME) sound.ask(gadget.address, port, binder, "SetVolume", "InstanceID" to "0", "Channel" to "Master", "DesiredVolume" to "$value").let { now { it.copy(volume = value) } } else throw CannotDo()

    private companion object {
        val keys: Map<Key, String> = buildMap {
            put(Key.POWER, "POWER"); put(Key.VOLUME_UP, "VOLUP"); put(Key.VOLUME_DOWN, "VOLDOWN"); put(Key.MUTE, "MUTE"); put(Key.CHANNEL_UP, "CH_UP"); put(Key.CHANNEL_DOWN, "CH_DOWN"); put(Key.OK, "ENTER"); put(Key.BACK, "RETURN"); put(Key.EXIT, "CANCEL"); put(Key.GUIDE, "EPG"); put(Key.SOURCE, "CHG_INPUT"); put(Key.LAST, "R_TUNE")
            for (key in listOf(Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT, Key.HOME, Key.MENU, Key.INFO, Key.APPS, Key.RED, Key.GREEN, Key.YELLOW, Key.BLUE, Key.PLAY, Key.PAUSE, Key.STOP)) put(key, key.name)
            put(Key.NEXT, "SKIP_NEXT"); put(Key.PREVIOUS, "SKIP_PREV"); put(Key.FORWARD, "FF"); put(Key.REWIND, "REW"); put(Key.RECORD, "REC"); put(Key.TELETEXT, "TEXT"); put(Key.SUBTITLE, "STTL"); put(Key.ASPECT, "ASPECT"); put(Key.SETTINGS, "SUBMENU"); put(Key.LIVE_TV, "TV"); put(Key.HDMI, "HDMI1")
            for (digit in Key.digits) put(digit, "D${digit.digit}")
        }
    }
}

/** A service that takes its orders as XML, as UPnP has it. */
class Soap(private val path: String, private val service: String) {
    class Refused(message: String) : IOException(message)

    fun ask(address: String, port: Int, binder: NetBinder, action: String, vararg values: Pair<String, String>): Map<String, String> {
        val fields = values.joinToString("") { (name, value) -> "<$name>${escape(value)}</$name>" }
        val body = """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$action xmlns:u="$service">$fields</u:$action></s:Body></s:Envelope>"""
        val reply = Talk.http(address, port, path, binder, "POST", body, "text/xml; charset=\"utf-8\"", headers = mapOf("SOAPACTION" to "\"$service#$action\""))
        if (reply.status !in 200..299) {
            val text = Regex("<errorDescription>(.*?)</errorDescription>").find(reply.body)?.groupValues?.get(1)
            throw Refused("The device says no: ${text ?: reply.status}")
        }
        val answer = Regex("<[^>]*${action}Response[^>]*>(.*)</[^>]*${action}Response>", RegexOption.DOT_MATCHES_ALL).find(reply.body)?.groupValues?.get(1).orEmpty()
        return Regex("<(\\w+)[^>/]*>(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL).findAll(answer).associate { it.groupValues[1] to unescapeXml(it.groupValues[2]) }
    }

    companion object {
        fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    }
}

/** Google Cast: Chromecasts, Nest speakers, soundbars and most TVs with Android. They let everybody on the network in. */
class CastLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var socket: Socket? = null
    private val writing = Any()
    private val waiting = ConcurrentHashMap<Int, CompletableFuture<JSONObject>>()

    @Volatile
    private var count = 0

    /** Where the running app listens, its session, and the piece of media that it plays. */
    @Volatile
    private var transport = ""

    @Volatile
    private var session = ""

    @Volatile
    private var media = 0
    override val isAlive: Boolean get() = socket?.isClosed == false

    override fun open(host: Host) {
        val port = gadget.port.takeIf { it > 0 } ?: 8009
        val plain = binder.openTcp(gadget.address, port, PATIENCE)
        val line = try {
            io.github.tamilselvanmsr.networktools.core.net.Tls.wrap(plain, gadget.address, port, PATIENCE)
        } catch (error: IOException) {
            plain.closeQuietly()
            throw error
        }
        socket = line
        tell(RECEIVER, CONNECTION, JSONObject().put("type", "CONNECT"))
        thread(name = "cast", isDaemon = true) {
            try {
                line.soTimeout = 5000
                val input = DataInputStream(line.inputStream.buffered())
                var misses = 0
                while (!line.isClosed) {
                    val size = try {
                        // Only the wait for a new message may end early, not the one within it.
                        input.mark(1)
                        input.read().also { if (it < 0) throw IOException("closed") }
                        input.reset()
                        input.readInt()
                    } catch (error: java.net.SocketTimeoutException) {
                        if (++misses > 4) throw error
                        tell(RECEIVER, HEARTBEAT, JSONObject().put("type", "PING"))
                        continue
                    }
                    misses = 0
                    if (size !in 0..1_000_000) throw IOException("The device sent something that makes no sense")
                    val message = ByteArray(size).also(input::readFully)
                    runCatching { hear(ProtoReader(message)) }
                }
            } catch (_: Exception) {
            } finally {
                line.closeQuietly()
                waiting.values.forEach { it.completeExceptionally(IOException("The device has closed the connection")) }
            }
        }
        receiver(ask(RECEIVER, RECEIVERS, JSONObject().put("type", "GET_STATUS")))
        val hasScreen = (gadget.details["ca"]?.toIntOrNull() ?: 1) and 1 == 1
        can(
            Skills(
                setOf(Key.VOLUME_UP, Key.VOLUME_DOWN, Key.MUTE, Key.PLAY_PAUSE, Key.PLAY, Key.PAUSE, Key.STOP, Key.NEXT, Key.PREVIOUS, Key.REWIND, Key.FORWARD), volume = true, position = true, links = true,
                choices = if (hasScreen) listOf("233637DE" to "YouTube", "CA5E8412" to "Netflix", "CC32E753" to "Spotify", "9AC194DC" to "Plex", "CC1AD845" to "Media player").map { (id, name) -> Choice(id, name, "Apps") } else listOf(Choice("CC1AD845", "Media player", "Apps"), Choice("CC32E753", "Spotify", "Apps")),
            ),
        )
        runCatching { refresh() }
    }

    private fun tell(to: String, channel: String, message: JSONObject) {
        val body = ProtoWriter().number(1, 0).text(2, "network-tools").text(3, to).text(4, channel).number(5, 0).text(6, message.toString()).bytes
        val line = socket ?: throw IOException("Not connected")
        tellOf(Note.SENT, line, channel, message)
        synchronized(writing) {
            try {
                line.getOutputStream().write(byteArrayOf((body.size shr 24).toByte(), (body.size shr 16).toByte(), (body.size shr 8).toByte(), body.size.toByte()) + body)
                line.getOutputStream().flush()
            } catch (error: IOException) {
                line.closeQuietly()
                throw error
            }
        }
    }

    private fun tellOf(kind: Note, line: Socket, channel: String, message: JSONObject) {
        val title = "${message.optString("type", "Message")} on ${channel.substringAfter("com.google.cast.")}"
        fun write() = if (kind == Note.SENT) Journal.sent(gadget.address, Journal.path(line), title) { message.toString() } else Journal.heard(gadget.address, Journal.path(line), title) { message.toString() }
        if (channel == HEARTBEAT) Journal.routinely(::write) else write()
    }

    private fun ask(to: String, channel: String, message: JSONObject, timeoutMs: Int = PATIENCE): JSONObject {
        val id = ++count
        val answer = CompletableFuture<JSONObject>()
        waiting[id] = answer
        try {
            tell(to, channel, message.put("requestId", id))
            return answer.get(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
        } catch (error: ExecutionException) {
            throw error.cause as? IOException ?: IOException(error)
        } catch (error: TimeoutException) {
            throw IOException("The device does not answer", error)
        } finally {
            waiting.remove(id)
        }
    }

    private fun hear(message: ProtoReader) {
        val body = runCatching { JSONObject(message.text(6)) }.getOrNull() ?: return
        socket?.let { tellOf(Note.HEARD, it, message.text(4), body) }
        when (body.optString("type")) {
            "PING" -> tell(message.text(2), HEARTBEAT, JSONObject().put("type", "PONG"))
            "CLOSE" -> if (message.text(2) == transport) {
                transport = ""
                media = 0
            }
            "RECEIVER_STATUS" -> receiver(body)
            "MEDIA_STATUS" -> media(body)
        }
        waiting[body.optInt("requestId")]?.complete(body)
    }

    private fun receiver(body: JSONObject) {
        val status = body.optJSONObject("status") ?: return
        val app = status.optJSONArray("applications")?.optJSONObject(0)?.takeIf { !it.optBoolean("isIdleScreen") }
        val sound = status.optJSONObject("volume")
        session = app?.optString("sessionId").orEmpty()
        val isNew = app != null && app.optString("transportId") != transport
        transport = app?.optString("transportId").orEmpty()
        now {
            it.copy(
                on = !status.optBoolean("isStandBy"), volume = sound?.takeIf { value -> value.has("level") }?.let { value -> Math.round(value.optDouble("level") * 100).toInt() } ?: it.volume, muted = if (sound?.has("muted") == true) sound.optBoolean("muted") else it.muted,
                source = app?.optString("displayName").orEmpty(), scene = app?.optString("appId").orEmpty(), title = if (app == null) "" else it.title, playing = if (app == null) null else it.playing, position = if (app == null) null else it.position, length = if (app == null) null else it.length,
            )
        }
        if (isNew) {
            tell(transport, CONNECTION, JSONObject().put("type", "CONNECT"))
            tell(transport, MEDIA, JSONObject().put("type", "GET_STATUS").put("requestId", ++count))
        }
    }

    private fun media(body: JSONObject) {
        val status = body.optJSONArray("status")?.optJSONObject(0) ?: return
        media = status.optInt("mediaSessionId")
        val about = status.optJSONObject("media")
        val words = about?.optJSONObject("metadata")
        val name = listOfNotNull(words?.optString("title"), words?.optString("artist")?.ifEmpty { null } ?: words?.optString("subtitle")).filter { it.isNotEmpty() }.joinToString(" · ")
        now {
            it.copy(
                playing = status.optString("playerState") in setOf("PLAYING", "BUFFERING"), title = name.ifEmpty { if (about != null) "" else it.title }, position = status.optDouble("currentTime").takeIf { value -> !value.isNaN() }?.toInt(),
                length = about?.optDouble("duration")?.takeIf { value -> !value.isNaN() && value > 0 }?.toInt() ?: it.length,
            )
        }
    }

    override fun refresh() {
        receiver(ask(RECEIVER, RECEIVERS, JSONObject().put("type", "GET_STATUS")))
        if (transport.isNotEmpty()) runCatching { ask(transport, MEDIA, JSONObject().put("type", "GET_STATUS"), 1500) }
    }

    private fun play(type: String, vararg values: Pair<String, Any>) {
        if (transport.isEmpty() || media == 0) throw CannotDo("Nothing is playing there right now")
        val message = JSONObject().put("type", type).put("mediaSessionId", media)
        for ((name, value) in values) message.put(name, value)
        ask(transport, MEDIA, message)
    }

    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        val state = state.value
        when (key) {
            Key.VOLUME_UP -> turn(Dial.VOLUME, (state.volume ?: 0) + 3)
            Key.VOLUME_DOWN -> turn(Dial.VOLUME, (state.volume ?: 0) - 3)
            Key.MUTE -> ask(RECEIVER, RECEIVERS, JSONObject().put("type", "SET_VOLUME").put("volume", JSONObject().put("muted", state.muted != true)))
            Key.PLAY_PAUSE -> play(if (state.playing == true) "PAUSE" else "PLAY")
            Key.PLAY -> play("PLAY")
            Key.PAUSE -> play("PAUSE")
            Key.STOP -> if (session.isNotEmpty()) ask(RECEIVER, RECEIVERS, JSONObject().put("type", "STOP").put("sessionId", session))
            Key.NEXT -> play("QUEUE_UPDATE", "jump" to 1)
            Key.PREVIOUS -> play("QUEUE_UPDATE", "jump" to -1)
            Key.REWIND -> turn(Dial.POSITION, (state.position ?: 0) - 15)
            Key.FORWARD -> turn(Dial.POSITION, (state.position ?: 0) + 15)
            else -> throw CannotDo()
        }
    }

    override fun turn(dial: Dial, value: Int) {
        when (dial) {
            Dial.VOLUME -> ask(RECEIVER, RECEIVERS, JSONObject().put("type", "SET_VOLUME").put("volume", JSONObject().put("level", value.coerceIn(0, 100) / 100.0)))
            Dial.POSITION -> play("SEEK", "currentTime" to value.coerceAtLeast(0))
            else -> throw CannotDo()
        }
    }

    override fun choose(choice: Choice) {
        ask(RECEIVER, RECEIVERS, JSONObject().put("type", "LAUNCH").put("appId", choice.id), 12_000).let { if (it.optString("type") == "LAUNCH_ERROR") throw IOException("The device cannot start ${choice.title}") }
    }

    override fun show(link: String) {
        val app = ask(RECEIVER, RECEIVERS, JSONObject().put("type", "LAUNCH").put("appId", "CC1AD845"), 12_000)
        if (app.optString("type") == "LAUNCH_ERROR") throw IOException("The device cannot start its player")
        val kind = Links.kind(link)
        val media = JSONObject().put("contentId", link).put("contentType", kind).put("streamType", "BUFFERED").put("metadata", JSONObject().put("metadataType", 0).put("title", Links.title(link)))
        val answer = ask(transport, MEDIA, JSONObject().put("type", "LOAD").put("autoplay", true).put("media", media), 12_000)
        if (answer.optString("type").startsWith("LOAD_")) throw IOException("The device cannot play that")
    }

    override fun close() {
        socket?.closeQuietly()
    }

    private companion object {
        const val RECEIVER = "receiver-0"
        const val CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
        const val HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
        const val RECEIVERS = "urn:x-cast:com.google.cast.receiver"
        const val MEDIA = "urn:x-cast:com.google.cast.media"
    }
}
