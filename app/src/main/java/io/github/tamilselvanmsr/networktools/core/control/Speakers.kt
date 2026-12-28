package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.control.Talk.good
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.net.openTcp
import io.github.tamilselvanmsr.networktools.core.net.unescapeXml
import java.io.DataInputStream
import java.io.IOException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/** Addresses from the web that a player is to play. */
object Links {
    fun kind(link: String): String = when (link.substringBefore('?').substringAfterLast('.').lowercase()) {
        "mp3" -> "audio/mpeg"
        "aac", "m4a" -> "audio/mp4"
        "ogg", "opus", "oga" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "mp4", "m4v", "mov" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "m3u8" -> "application/x-mpegurl"
        "mpd" -> "application/dash+xml"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        // Radio stations rarely have an ending.
        else -> "audio/mpeg"
    }

    fun title(link: String): String = link.substringBefore('?').trimEnd('/').substringAfterLast('/').ifEmpty { link }
}

/** Speakers, receivers and TVs that play over UPnP, Sonos among them. They let everybody on the network in. */
class RendererLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private class Service(val port: Int, val soap: Soap)

    private var transport: Service? = null
    private var sound: Service? = null
    private var loudest = 100

    override fun open(host: Host) {
        val location = URI(gadget.details["location"] ?: throw IOException("The address of this player is not known. Look for it again."))
        val port = if (location.port > 0) location.port else 80
        val path = location.rawPath.ifEmpty { "/" } + (location.rawQuery?.let { "?$it" } ?: "")
        val text = Talk.http(gadget.address, port, path, binder).good().body
        val services = Regex("<service>(.*?)</service>", RegexOption.DOT_MATCHES_ALL).findAll(text).map { it.groupValues[1] }.toList()
        fun tag(xml: String, name: String) = Regex("<$name>\\s*(.*?)\\s*</$name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.let(::unescapeXml).orEmpty()
        val base = tag(text, "URLBase").ifEmpty { location.toString() }
        fun resolve(link: String): URI = URI(base).resolve(link).let { if (it.host == null || it.host == gadget.address) it else location.resolve(it.rawPath) }
        fun service(name: String) = services.firstOrNull { name in tag(it, "serviceType") }?.let { xml ->
            val link = resolve(tag(xml, "controlURL"))
            Service(if (link.port > 0) link.port else port, Soap(link.rawPath + (link.rawQuery?.let { "?$it" } ?: ""), tag(xml, "serviceType")))
        }
        transport = service(":AVTransport:")
        sound = service(":RenderingControl:")
        if (transport == null && sound == null) throw CannotDo("This device offers no way to control it")
        services.firstOrNull { ":RenderingControl:" in tag(it, "serviceType") }?.let { xml ->
            val range = runCatching { resolve(tag(xml, "SCPDURL")).let { Talk.http(gadget.address, if (it.port > 0) it.port else port, it.rawPath, binder).good().body } }.getOrDefault("")
            Regex("<name>Volume</name>.*?</stateVariable>", RegexOption.DOT_MATCHES_ALL).find(range)?.value?.let { tag(it, "maximum").toIntOrNull() }?.takeIf { it in 1..1000 }?.let { loudest = it }
        }
        val keys = buildSet {
            if (transport != null) addAll(listOf(Key.PLAY_PAUSE, Key.PLAY, Key.PAUSE, Key.STOP, Key.NEXT, Key.PREVIOUS, Key.REWIND, Key.FORWARD))
            if (sound != null) addAll(listOf(Key.VOLUME_UP, Key.VOLUME_DOWN, Key.MUTE))
        }
        can(Skills(keys, volume = sound != null, position = transport != null, links = transport != null))
        refresh()
    }

    private fun play(action: String, vararg values: Pair<String, String>) = (transport ?: throw CannotDo()).let { it.soap.ask(gadget.address, it.port, binder, action, "InstanceID" to "0", *values) }
    private fun hear(action: String, vararg values: Pair<String, String>) = (sound ?: throw CannotDo()).let { it.soap.ask(gadget.address, it.port, binder, action, "InstanceID" to "0", "Channel" to "Master", *values) }

    override fun refresh() {
        val doing = transport?.let { play("GetTransportInfo")["CurrentTransportState"] }
        val place = transport?.let { runCatching { play("GetPositionInfo") }.getOrNull() }.orEmpty()
        val about = place["TrackMetaData"].orEmpty()
        fun tag(name: String) = Regex("<$name[^>]*>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(about)?.groupValues?.get(1)?.let(::unescapeXml).orEmpty()
        val volume = sound?.let { runCatching { hear("GetVolume")["CurrentVolume"]?.toIntOrNull() }.getOrNull() }
        val muted = sound?.let { runCatching { hear("GetMute")["CurrentMute"] }.getOrNull() }
        now {
            it.copy(
                playing = doing?.let { state -> state == "PLAYING" || state == "TRANSITIONING" }, title = listOf(tag("dc:title"), tag("dc:creator").ifEmpty { tag("upnp:artist") }).filter { word -> word.isNotEmpty() }.joinToString(" · "), source = tag("upnp:album"),
                position = seconds(place["RelTime"]), length = seconds(place["TrackDuration"])?.takeIf { value -> value > 0 }, volume = volume?.let { value -> value * 100 / loudest }, muted = muted?.let { value -> value == "1" || value == "true" },
            )
        }
    }

    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        val state = state.value
        when (key) {
            Key.VOLUME_UP -> return turn(Dial.VOLUME, (state.volume ?: 0) + 3)
            Key.VOLUME_DOWN -> return turn(Dial.VOLUME, (state.volume ?: 0) - 3)
            Key.MUTE -> hear("SetMute", "DesiredMute" to if (state.muted == true) "0" else "1")
            Key.PLAY_PAUSE -> if (state.playing == true) play("Pause") else play("Play", "Speed" to "1")
            Key.PLAY -> play("Play", "Speed" to "1")
            Key.PAUSE -> play("Pause")
            Key.STOP -> play("Stop")
            Key.NEXT -> play("Next")
            Key.PREVIOUS -> play("Previous")
            Key.REWIND -> return turn(Dial.POSITION, (state.position ?: 0) - 15)
            Key.FORWARD -> return turn(Dial.POSITION, (state.position ?: 0) + 15)
            else -> throw CannotDo()
        }
        refresh()
    }

    override fun turn(dial: Dial, value: Int) {
        when (dial) {
            Dial.VOLUME -> value.coerceIn(0, 100).let { percent ->
                hear("SetVolume", "DesiredVolume" to "${Math.round(percent * loudest / 100f)}")
                now { it.copy(volume = percent) }
            }
            Dial.POSITION -> value.coerceAtLeast(0).let { second ->
                play("Seek", "Unit" to "REL_TIME", "Target" to "%d:%02d:%02d".format(second / 3600, second / 60 % 60, second % 60))
                now { it.copy(position = second) }
            }
            else -> throw CannotDo()
        }
    }

    override fun show(link: String) {
        val kind = Links.kind(link)
        val type = if (kind.startsWith("video") || kind.startsWith("application")) "object.item.videoItem" else if (kind.startsWith("image")) "object.item.imageItem" else "object.item.audioItem.musicTrack"
        val about = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="0" parentID="-1" restricted="1"><dc:title>${Soap.escape(Links.title(link))}</dc:title><upnp:class>$type</upnp:class><res protocolInfo="http-get:*:$kind:*">${Soap.escape(link)}</res></item></DIDL-Lite>"""
        play("SetAVTransportURI", "CurrentURI" to link, "CurrentURIMetaData" to about)
        play("Play", "Speed" to "1")
        refresh()
    }

    internal companion object {
        /** "0:03:25" and "0:03:25.000". Null for what players say when they do not know. */
        fun seconds(text: String?): Int? = text?.substringBefore('.')?.split(':')?.map { it.toIntOrNull() ?: return null }?.takeIf { it.size == 3 }?.let { (hours, minutes, seconds) -> hours * 3600 + minutes * 60 + seconds }
    }
}

/** The free media centre for PCs, boxes and the Raspberry Pi. */
class KodiLine(gadget: Gadget, binder: NetBinder) : SocketLine(gadget, binder) {
    private var isWeb = false
    private var count = 0
    override val isAlive: Boolean get() = isWeb || super.isAlive

    override fun open(host: Host) {
        try {
            listen(WebSocket.open(gadget.address, 9090, "/jsonrpc", false, binder))
        } catch (error: IOException) {
            isWeb = true
            runCatching { ask("JSONRPC.Ping") }.onFailure { throw IOException("Kodi does not answer. In it, open Settings, Services, Control, and turn on “Allow remote control from applications on other systems”.", error) }
        }
        val addons = runCatching { ask("Addons.GetAddons", JSONObject().put("type", "xbmc.addon.executable").put("properties", JSONArray(listOf("name")))).optJSONArray("addons") }.getOrNull()
        can(
            Skills(
                buttons.keys + setOf(Key.VOLUME_UP, Key.VOLUME_DOWN, Key.MUTE, Key.PLAY_PAUSE, Key.STOP, Key.NEXT, Key.PREVIOUS, Key.REWIND, Key.FORWARD, Key.POWER_OFF, Key.SUBTITLE), volume = true, position = true, text = true, links = true,
                choices = addons?.let { all -> (0..<all.length()).mapNotNull(all::optJSONObject).map { Choice(it.optString("addonid"), it.optString("name"), "Add-ons") } }.orEmpty().sortedBy { it.title.lowercase() },
            ),
        )
        refresh()
    }

    override fun hear(message: JSONObject) {
        if (message.has("id") && answer(message.optString("id"), message)) return
        when (message.optString("method")) {
            "Input.OnInputRequested" -> now { it.copy(wantsText = true) }
            "Input.OnInputFinished" -> now { it.copy(wantsText = false) }
            "Player.OnPlay", "Player.OnResume" -> now { it.copy(playing = true) }
            "Player.OnPause" -> now { it.copy(playing = false) }
            "Player.OnStop" -> now { it.copy(playing = null, title = "", position = null, length = null) }
        }
    }

    private fun ask(method: String, parameters: JSONObject = JSONObject()): JSONObject {
        val id = "${++count}"
        val question = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", parameters)
        val answer = if (isWeb) {
            val reply = Talk.http(gadget.address, gadget.port.takeIf { it > 0 && it != 9090 } ?: 8080, "/jsonrpc", binder, "POST", question.toString())
            if (reply.status == 401) throw NotAllowed("Kodi wants a password. In it, open Settings, Services, Control, and turn on “Allow remote control from applications on other systems”.")
            Talk.json(reply.good().body)
        } else {
            val waiting = expect(id)
            say(question)
            waiting.await()
        }
        answer.optJSONObject("error")?.let { throw IOException("Kodi says: ${it.optString("message", "no")}") }
        return answer.optJSONObject("result") ?: JSONObject()
    }

    private fun player(): Int? {
        val id = "${++count}"
        val question = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", "Player.GetActivePlayers")
        val answer = if (isWeb) Talk.json(Talk.http(gadget.address, gadget.port.takeIf { it > 0 && it != 9090 } ?: 8080, "/jsonrpc", binder, "POST", question.toString()).good().body) else expect(id).also { say(question) }.await()
        return answer.optJSONArray("result")?.optJSONObject(0)?.optInt("playerid")
    }

    override fun refresh() {
        val sound = ask("Application.GetProperties", JSONObject().put("properties", JSONArray(listOf("volume", "muted", "version"))))
        val player = player()
        val place = player?.let { runCatching { ask("Player.GetProperties", JSONObject().put("playerid", it).put("properties", JSONArray(listOf("speed", "time", "totaltime")))) }.getOrNull() }
        val item = player?.let { runCatching { ask("Player.GetItem", JSONObject().put("playerid", it).put("properties", JSONArray(listOf("title", "showtitle", "artist", "album")))).optJSONObject("item") }.getOrNull() }
        fun seconds(name: String) = place?.optJSONObject(name)?.let { it.optInt("hours") * 3600 + it.optInt("minutes") * 60 + it.optInt("seconds") }
        val version = sound.optJSONObject("version")
        now {
            it.copy(
                on = true, volume = sound.optInt("volume"), muted = sound.optBoolean("muted"), playing = place?.let { value -> value.optDouble("speed") > 0 }, position = seconds("time"), length = seconds("totaltime")?.takeIf { value -> value > 0 },
                title = item?.let { value -> listOf(value.optString("title").ifEmpty { value.optString("label") }, value.optString("showtitle").ifEmpty { value.optJSONArray("artist")?.optString(0).orEmpty() }).filter { word -> word.isNotEmpty() }.joinToString(" · ") }.orEmpty(),
                facts = listOfNotNull(version?.let { value -> "Kodi" to "${value.optInt("major")}.${value.optInt("minor")}" }),
            )
        }
    }

    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        fun play(method: String, vararg values: Pair<String, Any>) = ask(method, JSONObject(values.toMap()).put("playerid", player() ?: throw CannotDo("Nothing is playing there right now")))
        when (key) {
            Key.VOLUME_UP -> ask("Application.SetVolume", JSONObject().put("volume", "increment"))
            Key.VOLUME_DOWN -> ask("Application.SetVolume", JSONObject().put("volume", "decrement"))
            Key.MUTE -> ask("Application.SetMute", JSONObject().put("mute", "toggle"))
            Key.PLAY_PAUSE -> play("Player.PlayPause")
            Key.STOP -> play("Player.Stop")
            Key.NEXT -> play("Player.GoTo", "to" to "next")
            Key.PREVIOUS -> play("Player.GoTo", "to" to "previous")
            Key.REWIND -> play("Player.Seek", "value" to JSONObject().put("step", "smallbackward"))
            Key.FORWARD -> play("Player.Seek", "value" to JSONObject().put("step", "smallforward"))
            Key.SUBTITLE -> play("Player.SetSubtitle", "subtitle" to "next")
            Key.POWER_OFF -> ask("System.Shutdown")
            else -> return ask(buttons[key] ?: throw CannotDo()).let { }
        }
        if (key != Key.POWER_OFF) refresh()
    }

    override fun turn(dial: Dial, value: Int) {
        when (dial) {
            Dial.VOLUME -> ask("Application.SetVolume", JSONObject().put("volume", value.coerceIn(0, 100))).let { now { it.copy(volume = value) } }
            Dial.POSITION -> {
                val time = JSONObject().put("hours", value / 3600).put("minutes", value / 60 % 60).put("seconds", value % 60)
                ask("Player.Seek", JSONObject().put("playerid", player() ?: throw CannotDo("Nothing is playing there right now")).put("value", JSONObject().put("time", time)))
                now { it.copy(position = value) }
            }
            else -> throw CannotDo()
        }
    }

    override fun choose(choice: Choice) = ask("Addons.ExecuteAddon", JSONObject().put("addonid", choice.id)).let { }
    override fun show(link: String) = ask("Player.Open", JSONObject().put("item", JSONObject().put("file", link))).let { }
    override fun type(text: String) = when (text) {
        "\n" -> ask("Input.Select").let { }
        "\b" -> throw CannotDo("Kodi takes the whole text at once")
        else -> ask("Input.SendText", JSONObject().put("text", text).put("done", true)).let { }
    }

    private companion object {
        val buttons = mapOf(Key.UP to "Input.Up", Key.DOWN to "Input.Down", Key.LEFT to "Input.Left", Key.RIGHT to "Input.Right", Key.OK to "Input.Select", Key.BACK to "Input.Back", Key.HOME to "Input.Home", Key.MENU to "Input.ContextMenu", Key.INFO to "Input.Info", Key.SETTINGS to "Input.ShowOSD")
    }
}

/** Receivers by Denon and Marantz listen on the port of the old Telnet, one app at a time. */
class DenonLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var socket: Socket? = null
    private var loudest = 98.0
    override val pace: Long get() = 150
    override val isAlive: Boolean get() = socket?.isClosed == false

    override fun open(host: Host) {
        socket = try {
            binder.openTcp(gadget.address, gadget.port.takeIf { it > 0 } ?: 23, PATIENCE)
        } catch (error: IOException) {
            throw IOException("The receiver does not answer. It lets in only one app at a time, and needs “Network control: always on” to be woken.", error)
        }
        can(Skills(keys.keys, switches = true, volume = true, choices = inputs.map { (id, name) -> Choice("SI$id", name, "Inputs") } + modes.map { (id, name) -> Choice("MS$id", name, "Sound") }))
        refresh()
    }

    private fun tell(command: String, waitMs: Int = 250) {
        val line = socket ?: throw IOException("Not connected")
        try {
            Journal.sent(gadget.address, Journal.path(line), "Order $command")
            line.getOutputStream().write("$command\r".toByteArray())
            val answer = StringBuilder()
            val end = System.nanoTime() + waitMs * 1_000_000L
            while (true) {
                line.soTimeout = ((end - System.nanoTime()) / 1_000_000).toInt().coerceAtLeast(1)
                val byte = try {
                    line.getInputStream().read()
                } catch (_: SocketTimeoutException) {
                    break
                }
                if (byte < 0) throw IOException("The receiver has closed the connection")
                if (byte == '\r'.code) hear(answer.toString().also { text -> Journal.heard(gadget.address, Journal.path(line), text) }).also { answer.clear() } else answer.append(byte.toChar())
            }
        } catch (error: IOException) {
            line.closeQuietly()
            throw error
        }
    }

    private fun hear(line: String) {
        fun volume(text: String) = text.takeWhile { it.isDigit() }.let { if (it.length == 3) it.toDouble() / 10 else it.toDoubleOrNull() }
        when {
            line == "PWON" || line == "PWSTANDBY" -> now { it.copy(on = line == "PWON") }
            line == "MUON" || line == "MUOFF" -> now { it.copy(muted = line == "MUON") }
            line.startsWith("MVMAX") -> volume(line.drop(5).trim())?.let { loudest = it }
            line.startsWith("MV") -> volume(line.drop(2))?.let { value -> now { it.copy(volume = (value * 100 / loudest).toInt().coerceIn(0, 100)) } }
            line.startsWith("SI") -> now { it.copy(source = inputs.toMap()[line.drop(2)] ?: line.drop(2), scene = line) }
            line.startsWith("MS") -> now { it.copy(facts = listOf("Sound" to line.drop(2).lowercase().replaceFirstChar(Char::uppercase))) }
        }
    }

    override fun refresh() = listOf("PW?", "MV?", "MU?", "SI?", "MS?").forEach { tell(it, 120) }
    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        when (key) {
            Key.POWER -> tell(if (state.value.on == true) "PWSTANDBY" else "PWON")
            Key.MUTE -> tell(if (state.value.muted == true) "MUOFF" else "MUON")
            else -> tell(keys[key]?.ifEmpty { null } ?: throw CannotDo())
        }
    }

    override fun turn(dial: Dial, value: Int) = if (dial == Dial.VOLUME) tell("MV%02d".format((value.coerceIn(0, 100) * loudest / 100).toInt()), 100) else throw CannotDo()
    override fun choose(choice: Choice) = tell(choice.id)
    override fun close() {
        socket?.closeQuietly()
    }

    private companion object {
        val keys = mapOf(
            Key.POWER to "", Key.POWER_ON to "PWON", Key.POWER_OFF to "PWSTANDBY", Key.VOLUME_UP to "MVUP", Key.VOLUME_DOWN to "MVDOWN", Key.MUTE to "", Key.UP to "MNCUP", Key.DOWN to "MNCDN", Key.LEFT to "MNCLT", Key.RIGHT to "MNCRT", Key.OK to "MNENT", Key.BACK to "MNRTN", Key.MENU to "MNMEN ON", Key.INFO to "MNINF",
            Key.PLAY to "NS9A", Key.PAUSE to "NS9B", Key.STOP to "NS9C", Key.NEXT to "NS9D", Key.PREVIOUS to "NS9E",
        )
        val inputs = listOf("TV" to "TV", "SAT/CBL" to "Cable or satellite", "BD" to "Blu-ray", "DVD" to "DVD", "GAME" to "Game", "MPLAY" to "Media player", "AUX1" to "AUX 1", "AUX2" to "AUX 2", "CD" to "CD", "PHONO" to "Phono", "TUNER" to "Tuner", "NET" to "Network", "BT" to "Bluetooth", "USB/IPOD" to "USB")
        val modes = listOf("MOVIE" to "Film", "MUSIC" to "Music", "GAME" to "Game", "STEREO" to "Stereo", "DIRECT" to "Direct", "PURE DIRECT" to "Pure direct", "AUTO" to "Auto", "MCH STEREO" to "All speakers")
    }
}

class YamahaLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var loudest = 60
    private fun ask(path: String): JSONObject {
        val answer = Talk.json(Talk.http(gadget.address, gadget.port.takeIf { it > 0 } ?: 80, "/YamahaExtendedControl/v1/$path", binder).good().body)
        if (answer.optInt("response_code") != 0) throw IOException("The device says no (${answer.optInt("response_code")})")
        return answer
    }

    override fun open(host: Host) {
        val zone = ask("system/getFeatures").optJSONArray("zone")?.optJSONObject(0) ?: JSONObject()
        fun names(name: String) = zone.optJSONArray(name)?.let { all -> (0..<all.length()).map(all::optString) }.orEmpty()
        val hasMenu = "cursor" in names("func_list") || names("cursor_list").isNotEmpty()
        val keys = setOf(Key.POWER, Key.POWER_ON, Key.POWER_OFF, Key.VOLUME_UP, Key.VOLUME_DOWN, Key.MUTE, Key.PLAY_PAUSE, Key.STOP, Key.NEXT, Key.PREVIOUS)
        can(
            Skills(
                if (hasMenu) keys + setOf(Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT, Key.OK, Key.BACK, Key.MENU, Key.HOME) else keys, switches = true, volume = true,
                choices = names("input_list").map { Choice("input:$it", pretty(it), "Inputs") } + names("sound_program_list").map { Choice("sound:$it", pretty(it), "Sound") },
            ),
        )
        refresh()
    }

    private fun pretty(id: String) = when (id) {
        "airplay" -> "AirPlay"
        "mc_link" -> "MusicCast Link"
        "net_radio" -> "Internet radio"
        "usb" -> "USB"
        else -> id.replace('_', ' ').let { if (it.length <= 5 && it.any(Char::isDigit) || it.length <= 3) it.uppercase() else it.replaceFirstChar(Char::uppercase) }
    }

    override fun refresh() {
        val status = ask("main/getStatus")
        val playing = runCatching { ask("netusb/getPlayInfo") }.getOrNull()
        loudest = status.optInt("max_volume", loudest).coerceAtLeast(1)
        val input = status.optString("input")
        val isNet = playing?.optString("input") == input
        now {
            it.copy(
                on = status.optString("power") == "on", volume = status.optInt("volume") * 100 / loudest, muted = status.optBoolean("mute"), source = pretty(input), scene = "input:$input",
                playing = if (isNet) playing!!.optString("playback") == "play" else null, title = if (isNet) listOf(playing!!.optString("track"), playing.optString("artist")).filter { word -> word.isNotEmpty() }.joinToString(" · ") else "",
                facts = listOf("Sound" to pretty(status.optString("sound_program"))).filter { (_, value) -> value.isNotEmpty() },
            )
        }
    }

    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        ask(
            when (key) {
                Key.POWER -> "main/setPower?power=toggle"
                Key.POWER_ON -> "main/setPower?power=on"
                Key.POWER_OFF -> "main/setPower?power=standby"
                Key.VOLUME_UP -> "main/setVolume?volume=up"
                Key.VOLUME_DOWN -> "main/setVolume?volume=down"
                Key.MUTE -> "main/setMute?enable=${state.value.muted != true}"
                Key.PLAY_PAUSE -> "netusb/setPlayback?playback=play_pause"
                Key.STOP -> "netusb/setPlayback?playback=stop"
                Key.NEXT -> "netusb/setPlayback?playback=next"
                Key.PREVIOUS -> "netusb/setPlayback?playback=previous"
                Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT -> "main/controlCursor?cursor=${key.name.lowercase()}"
                Key.OK -> "main/controlCursor?cursor=select"
                Key.BACK -> "main/controlCursor?cursor=return"
                Key.MENU -> "main/controlMenu?menu=on_screen"
                Key.HOME -> "main/controlMenu?menu=home"
                else -> throw CannotDo()
            },
        )
        refresh()
    }

    override fun turn(dial: Dial, value: Int) = if (dial == Dial.VOLUME) ask("main/setVolume?volume=${value.coerceIn(0, 100) * loudest / 100}").let { now { it.copy(volume = value) } } else throw CannotDo()
    override fun choose(choice: Choice) {
        val (kind, id) = choice.id.split(':', limit = 2)
        ask(if (kind == "input") "main/setInput?input=${URLEncoder.encode(id, "UTF-8")}" else "main/setSoundProgram?program=${URLEncoder.encode(id, "UTF-8")}")
        refresh()
    }
}

/** Receivers by Onkyo, Integra and Pioneer. */
class OnkyoLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private var socket: Socket? = null
    override val pace: Long get() = 120
    override val isAlive: Boolean get() = socket?.isClosed == false

    override fun open(host: Host) {
        socket = binder.openTcp(gadget.address, gadget.port.takeIf { it > 0 } ?: 60128, PATIENCE)
        can(Skills(keys.keys, switches = true, volume = true, choices = inputs.map { (id, name) -> Choice("SLI$id", name, "Inputs") }))
        refresh()
    }

    private fun tell(command: String, waitMs: Int = 200) {
        val line = socket ?: throw IOException("Not connected")
        try {
            Journal.sent(gadget.address, Journal.path(line), "Order $command") { Journal.hex(packet(command)) }
            line.getOutputStream().write(packet(command))
            val input = DataInputStream(line.getInputStream())
            val end = System.nanoTime() + waitMs * 1_000_000L
            while (true) {
                line.soTimeout = ((end - System.nanoTime()) / 1_000_000).toInt().coerceAtLeast(1)
                val first = try {
                    input.readByte()
                } catch (_: SocketTimeoutException) {
                    break
                }
                line.soTimeout = 1000
                if (first != 'I'.code.toByte()) continue
                input.readFully(ByteArray(3))
                val head = input.readInt()
                val size = input.readInt()
                if (head !in 16..64 || size !in 0..100_000) throw IOException("The receiver sent something that makes no sense")
                input.readFully(ByteArray(head - 12))
                hear(String(ByteArray(size).also(input::readFully)).trimEnd('\r', '\n', '\u001A', '\u0000').removePrefix("!1").also { text -> Journal.heard(gadget.address, Journal.path(line), text) })
            }
        } catch (error: IOException) {
            line.closeQuietly()
            throw error
        }
    }

    private fun hear(line: String) {
        val value = line.drop(3)
        when (line.take(3)) {
            "PWR" -> now { it.copy(on = value == "01") }
            "AMT" -> now { it.copy(muted = value == "01") }
            "MVL" -> value.toIntOrNull(16)?.let { volume -> now { it.copy(volume = volume.coerceAtMost(100)) } }
            "SLI" -> now { it.copy(source = inputs.toMap()[value].orEmpty(), scene = line) }
            "NTI" -> now { it.copy(title = value) }
        }
    }

    override fun refresh() = listOf("PWRQSTN", "MVLQSTN", "AMTQSTN", "SLIQSTN").forEach { tell(it, 120) }
    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        tell(if (key == Key.POWER) if (state.value.on == true) "PWR00" else "PWR01" else keys[key] ?: throw CannotDo())
    }

    override fun turn(dial: Dial, value: Int) = if (dial == Dial.VOLUME) tell("MVL%02X".format(value.coerceIn(0, 100)), 80) else throw CannotDo()
    override fun choose(choice: Choice) = tell(choice.id)
    override fun close() {
        socket?.closeQuietly()
    }

    internal companion object {
        fun packet(command: String): ByteArray {
            val body = "!1$command\r\n".toByteArray()
            return "ISCP".toByteArray() + byteArrayOf(0, 0, 0, 16, 0, 0, (body.size shr 8).toByte(), body.size.toByte(), 1, 0, 0, 0) + body
        }

        val keys = mapOf(
            Key.POWER to "", Key.POWER_ON to "PWR01", Key.POWER_OFF to "PWR00", Key.VOLUME_UP to "MVLUP", Key.VOLUME_DOWN to "MVLDOWN", Key.MUTE to "AMTTG", Key.UP to "OSDUP", Key.DOWN to "OSDDOWN", Key.LEFT to "OSDLEFT", Key.RIGHT to "OSDRIGHT", Key.OK to "OSDENTER", Key.BACK to "OSDEXIT", Key.MENU to "OSDMENU", Key.HOME to "OSDHOME",
            Key.PLAY to "NTCPLAY", Key.PAUSE to "NTCPAUSE", Key.STOP to "NTCSTOP", Key.NEXT to "NTCTRUP", Key.PREVIOUS to "NTCTRDN",
        )
        val inputs = listOf("12" to "TV", "01" to "Cable or satellite", "10" to "Blu-ray or DVD", "02" to "Game", "11" to "Streaming box", "05" to "PC", "03" to "AUX", "23" to "CD", "22" to "Phono", "24" to "FM", "25" to "AM", "2B" to "Network", "2E" to "Bluetooth", "29" to "USB")
    }
}

class SoundTouchLine(gadget: Gadget, binder: NetBinder) : Line(gadget, binder) {
    private fun ask(path: String, body: String = ""): String = Talk.http(gadget.address, gadget.port.takeIf { it > 0 } ?: 8090, path, binder, if (body.isEmpty()) "GET" else "POST", body, "application/xml").good().body
    private fun tag(xml: String, name: String) = Regex("<$name[^>]*>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.let(::unescapeXml).orEmpty()

    override fun open(host: Host) {
        val presets = Regex("""<preset id="(\d)".*?</preset>""", RegexOption.DOT_MATCHES_ALL).findAll(ask("/presets")).map { Choice("PRESET_${it.groupValues[1]}", tag(it.value, "itemName").ifEmpty { "Preset ${it.groupValues[1]}" }, "Presets") }.toList()
        can(Skills(keys.keys, volume = true, choices = presets + Choice("AUX_INPUT", "AUX", "Inputs")))
        refresh()
    }

    override fun refresh() {
        val playing = ask("/now_playing")
        val sound = ask("/volume")
        val source = Regex("""<nowPlaying[^>]* source="([^"]*)"""").find(playing)?.groupValues?.get(1).orEmpty()
        now {
            it.copy(
                on = source != "STANDBY", playing = tag(playing, "playStatus").let { state -> state == "PLAY_STATE" || state == "BUFFERING_STATE" }, title = listOf(tag(playing, "track"), tag(playing, "artist")).filter { word -> word.isNotEmpty() }.joinToString(" · ").ifEmpty { tag(playing, "itemName") },
                source = source.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase), volume = tag(sound, "actualvolume").toIntOrNull(), muted = tag(sound, "muteenabled") == "true",
            )
        }
    }

    private fun key(name: String) {
        for (state in listOf("press", "release")) ask("/key", """<key state="$state" sender="Gabbo">$name</key>""")
    }

    override fun press(key: Key, touch: Touch) {
        if (touch == Touch.UP) return
        key(keys[key] ?: throw CannotDo())
        refresh()
    }

    override fun turn(dial: Dial, value: Int) = if (dial == Dial.VOLUME) ask("/volume", "<volume>${value.coerceIn(0, 100)}</volume>").let { now { it.copy(volume = value) } } else throw CannotDo()
    override fun choose(choice: Choice) {
        key(choice.id)
        refresh()
    }

    private companion object {
        val keys = mapOf(Key.POWER to "POWER", Key.VOLUME_UP to "VOLUME_UP", Key.VOLUME_DOWN to "VOLUME_DOWN", Key.MUTE to "MUTE", Key.PLAY_PAUSE to "PLAY_PAUSE", Key.PLAY to "PLAY", Key.PAUSE to "PAUSE", Key.STOP to "STOP", Key.NEXT to "NEXT_TRACK", Key.PREVIOUS to "PREV_TRACK")
    }
}
