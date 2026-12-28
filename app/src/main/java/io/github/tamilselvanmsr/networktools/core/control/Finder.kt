package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.net.HttpProbe
import io.github.tamilselvanmsr.networktools.core.net.Ip
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.net.Mdns
import io.github.tamilselvanmsr.networktools.core.net.MdnsService
import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import io.github.tamilselvanmsr.networktools.core.net.SmartDevice
import io.github.tamilselvanmsr.networktools.core.net.SmartHome
import io.github.tamilselvanmsr.networktools.core.net.SmartKind
import io.github.tamilselvanmsr.networktools.core.net.Ssdp
import io.github.tamilselvanmsr.networktools.core.net.UpnpDevice
import io.github.tamilselvanmsr.networktools.core.net.openUdp
import io.github.tamilselvanmsr.networktools.core.net.unescapeXml
import io.github.tamilselvanmsr.networktools.core.scan.PortScanner
import io.github.tamilselvanmsr.networktools.core.scan.PortState
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Something that is there, but takes no orders from this app. @param reason what one can do about it */
data class Stranger(val address: String, val name: String, val maker: String, val kind: GadgetKind, val reason: String)

/** Creates the line that fits a device. @param own for the ways that need the phone's own hardware */
fun Gadget.line(binder: NetBinder, bluetooth: (Gadget) -> Gatt, own: (Gadget) -> Line = { throw CannotDo() }): Line = when (way) {
    Way.ANDROID_TV -> AndroidTvLine(this, binder)
    Way.SAMSUNG -> SamsungLine(this, binder)
    Way.LG -> LgLine(this, binder)
    Way.ROKU -> RokuLine(this, binder)
    Way.FIRE_TV -> FireTvLine(this, binder)
    Way.VIZIO -> VizioLine(this, binder)
    Way.SONY -> SonyLine(this, binder)
    Way.PHILIPS -> PhilipsLine(this, binder)
    Way.PANASONIC -> PanasonicLine(this, binder)
    Way.DENON -> DenonLine(this, binder)
    Way.YAMAHA -> YamahaLine(this, binder)
    Way.ONKYO -> OnkyoLine(this, binder)
    Way.SOUNDTOUCH -> SoundTouchLine(this, binder)
    Way.KODI -> KodiLine(this, binder)
    Way.CAST -> CastLine(this, binder)
    Way.RENDERER -> RendererLine(this, binder)
    Way.WIZ -> WizLine(this, binder)
    Way.YEELIGHT -> YeelightLine(this, binder)
    Way.LIFX -> LifxLine(this, binder)
    Way.KASA -> KasaLine(this, binder)
    Way.TAPO -> TapoLine(this, binder)
    Way.MAGIC_HOME -> MagicHomeLine(this, binder)
    Way.GOVEE -> GoveeLine(this, binder)
    Way.TASMOTA -> TasmotaLine(this, binder)
    Way.SHELLY -> ShellyLine(this, binder)
    Way.WLED -> WledLine(this, binder)
    Way.HUE -> HueLine(this, binder)
    Way.NANOLEAF -> NanoleafLine(this, binder)
    Way.ELGATO -> ElgatoLine(this, binder)
    Way.BROADLINK -> BroadlinkLine(this, binder)
    Way.BLUETOOTH -> BluetoothLine(this, bluetooth)
    Way.INFRARED, Way.KEYBOARD, Way.SOUND -> own(this)
}

/** Looks for everything on the network that can be controlled. It only asks, and changes nothing. */
object Finder {
    private val ports = intArrayOf(80, 1925, 3000, 3001, 6466, 7345, 8001, 8009, 8060, 8090, 9000, 9090, 9123, 16021, 55000, 60128)
    val portCount: Int get() = ports.size

    /**
     * @param hosts whom to ask one by one, because many routers keep announcements from getting around
     * @param onChecked counts the ports that have been looked at. There are [portCount] on every device
     */
    suspend fun search(broadcasts: List<InetAddress>, hosts: List<InetAddress>, binder: NetBinder = NetBinder.Default, durationMs: Long = 7000, onChecked: () -> Unit = {}, onStranger: (Stranger) -> Unit = {}, onFound: (Gadget) -> Unit) = coroutineScope {
        Journal.step("", "Network", "Looks for devices, and asks ${hosts.size} addresses one by one") {
            "mDNS: all services, to 224.0.0.251 port 5353\nSSDP: ${targets.joinToString()}, to 239.255.255.250 port 1900\nLights and plugs: UDP 38899 (WiZ), 9999 (Kasa), 20002 (Tapo), 56700 (LIFX), 54321 (Xiaomi), 48899 (Magic Home), 4001 (Govee), 1982 (Yeelight); hears UDP 6666, 6667 and 7000 (Tuya)\n" +
                "Hubs and receivers: UDP 80 (Broadlink), 60128 (Onkyo)\nTCP: ${ports.joinToString()}\nTo everybody at ${broadcasts.joinToString { it.hostAddress.orEmpty() }}"
        }
        launch(Dispatchers.IO) {
            val told = ConcurrentHashMap.newKeySet<String>()
            Mdns.browse(durationMs, binder, { isActive }) { result ->
                for (service in result.services) {
                    if (Ip.parseV4(service.address) == null || service.port <= 0 || !told.add("${service.type} ${service.instance} ${service.address} ${service.port}")) continue
                    Journal.heard(service.address, "mDNS 5353", "Announces ${service.type} at port ${service.port}: ${service.instance}") { service.txt.entries.joinToString("\n") { "${it.key}=${it.value}" } }
                    announced(service)?.let(onFound)
                    stranger(service)?.let(onStranger)
                }
            }
        }
        launch(Dispatchers.IO) {
            val replies = Ssdp.discover(durationMs * 2 / 3, binder, { isActive }, targets)
            for ((from, reply) in replies) Journal.heard("$from".removePrefix("/").substringBefore(':'), "SSDP 1900", "Answers as ${reply["st"] ?: reply["server"] ?: "somebody"}") { reply.entries.joinToString("\n") { "${it.key}: ${it.value}" } }
            for (reply in replies.values.filter { it["location"].orEmpty().isNotEmpty() }.distinctBy { it["location"] }) launch(Dispatchers.IO) { described(Ssdp.describe(reply, binder)).forEach { confirm(it, binder)?.let(onFound) } }
        }
        launch { SmartHome.discover(broadcasts, hosts, durationMs - 1000, binder) { device -> smart(device)?.let(onFound) ?: stranger(device)?.let(onStranger) } }
        launch(Dispatchers.IO) { ask(broadcasts, hosts, durationMs - 1000, binder, onFound) }
        if (hosts.isNotEmpty()) PortScanner.multi(hosts, ports, connections = 256, timeoutMs = 1200, retries = 1, binder = binder) { result ->
            onChecked()
            if (result.state == PortState.OPEN) Journal.heard(result.host, "TCP ${result.port}", "Port ${result.port} is open")
            if (result.state == PortState.OPEN) launch(Dispatchers.IO) { look(result.host, result.port, binder).forEach(onFound) }
        }
    }

    /** Broadlink's hubs and Onkyo's receivers each answer a question of their own. */
    private fun CoroutineScope.ask(broadcasts: List<InetAddress>, hosts: List<InetAddress>, durationMs: Long, binder: NetBinder, onFound: (Gadget) -> Unit) {
        runCatching {
            binder.openUdp(200).use { socket ->
                socket.broadcast = true
                val hello = BroadlinkLine.hello()
                val receiver = OnkyoLine.packet("ECNQSTN").also { it[17] = 'x'.code.toByte() }
                fun question(to: InetAddress) {
                    runCatching { socket.send(DatagramPacket(hello, hello.size, to, 80)) }
                    runCatching { socket.send(DatagramPacket(receiver, receiver.size, to, 60128)) }
                }
                val end = System.nanoTime() + durationMs * 1_000_000
                broadcasts.forEach(::question)
                hosts.forEach { host ->
                    question(host)
                    Thread.sleep(2)
                }
                val buffer = ByteArray(2048)
                while (System.nanoTime() < end && isActive) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val address = packet.address.hostAddress.orEmpty()
                    val data = buffer.copyOf(packet.length)
                    (BroadlinkLine.parse(address, data) ?: onkyo(address, data))?.let(onFound)
                }
            }
        }
    }

    /** "!1ECNTX-NR609/60128/DX/0009B0123456". */
    internal fun onkyo(address: String, data: ByteArray): Gadget? {
        val text = String(data, Charsets.ISO_8859_1)
        val parts = text.takeIf { it.startsWith("ISCP") }?.substringAfter("!1ECN", "")?.trimEnd('\r', '\n', '\u001A', '\u0019', '\u0000')?.split('/')?.takeIf { it.size >= 4 } ?: return null
        return Gadget("onkyo:${parts[3]}", Way.ONKYO, GadgetKind.SPEAKER, address, parts[1].toIntOrNull() ?: 60128, if (parts[0].startsWith("VSX") || parts[0].startsWith("SC-")) "Pioneer" else "Onkyo", parts[0])
    }

    internal fun announced(service: MdnsService): Gadget? {
        val (address, port) = service.address to service.port
        fun text(name: String) = service.txt[name].orEmpty()
        return when (service.typeName) {
            "googlecast" -> {
                val model = text("md")
                val isGroup = model == "Google Cast Group"
                val hasScreen = (text("ca").toIntOrNull() ?: 1) and 1 == 1
                val kind = if (!hasScreen) GadgetKind.SPEAKER else if (model.startsWith("Chromecast") || Regex("box|stick|hub|shield", RegexOption.IGNORE_CASE).containsMatchIn(model)) GadgetKind.BOX else GadgetKind.TV
                Gadget("cast:${text("id").ifEmpty { "$address $port" }}", Way.CAST, kind, address, port, "", if (isGroup) "Group of speakers" else model, text("fn").ifEmpty { service.label }, buildMap {
                    put("ca", text("ca"))
                    if (isGroup) put("group", "yes")
                })
            }
            "androidtvremote2" -> Gadget("atv:${text("bt").ifEmpty { service.label }}", Way.ANDROID_TV, GadgetKind.TV, address, port, name = service.label)
            "amzn-wplay" -> Gadget("fire:${text("n").ifEmpty { address }}", Way.FIRE_TV, GadgetKind.BOX, address, 0, "Amazon", "Fire TV", text("n"))
            "viziocast" -> Gadget("vizio:${text("eth").ifEmpty { text("wifi").ifEmpty { address } }}", Way.VIZIO, GadgetKind.TV, address, port, "Vizio", text("mdl").ifEmpty { text("name") }, service.label)
            "philipstv_rpc" -> Gadget("philips:$address", Way.PHILIPS, GadgetKind.TV, address, port, "Philips", "", service.label)
            "xbmc-jsonrpc", "xbmc-jsonrpc-h" -> Gadget("kodi:${text("uuid").ifEmpty { address }}", Way.KODI, GadgetKind.BOX, address, port, "", "Kodi", service.label)
            "soundtouch" -> Gadget("bose:${text("MAC").ifEmpty { address }}", Way.SOUNDTOUCH, GadgetKind.SPEAKER, address, port, "Bose", text("MODEL").ifEmpty { "SoundTouch" }, service.label)
            "hue" -> Gadget("hue:${text("bridgeid").lowercase()}", Way.HUE, GadgetKind.HUB, address, 0, "Philips", "Hue Bridge", service.label.substringBefore(" - "))
            "shelly" -> Gadget("shelly:${service.label.lowercase()}", Way.SHELLY, shellyKind(service.label), address, port, "Shelly", text("app").ifEmpty { service.label.substringBefore('-') })
            "wled" -> Gadget("wled:${text("mac").ifEmpty { address }}", Way.WLED, GadgetKind.LIGHT, address, port, "WLED", "", service.label)
            "nanoleafapi" -> Gadget("nanoleaf:${text("id").ifEmpty { address }}", Way.NANOLEAF, GadgetKind.LIGHT, address, port, "Nanoleaf", text("md"), service.label)
            "elg" -> Gadget("elgato:${text("id").ifEmpty { address }}", Way.ELGATO, GadgetKind.LIGHT, address, port, "Elgato", text("md").removePrefix("Elgato "), service.label)
            "http" -> if (service.label.startsWith("shelly", ignoreCase = true)) Gadget("shelly:${service.label.lowercase()}", Way.SHELLY, shellyKind(service.label), address, port, "Shelly", service.label.substringBefore('-')) else null
            else -> null
        }
    }

    private fun shellyKind(name: String): GadgetKind = if (Regex("rgb|bulb|dimmer|duo|vintage|light|color", RegexOption.IGNORE_CASE).containsMatchIn(name)) GadgetKind.LIGHT else GadgetKind.PLUG

    internal fun described(device: UpnpDevice): List<Gadget> {
        val (address, maker, type) = Triple(device.address, device.manufacturer, device.deviceType)
        val all = "$maker ${device.model} ${device.server} $type"
        val key = device.serial.ifEmpty { address }
        val gadgets = mutableListOf<Gadget>()
        fun add(way: Way, kind: GadgetKind, port: Int = 0, details: Map<String, String> = emptyMap()) {
            gadgets += Gadget("${way.name.lowercase()}:$key", way, kind, address, port, maker.substringBefore(',').removeSuffix(" Inc.").removeSuffix(" Corporation").removeSuffix(" Electronics").trim(), device.model.take(40), device.friendlyName, details)
        }
        val isTv = Regex("\\btv\\b|bravia|viera|webos|roku", RegexOption.IGNORE_CASE).containsMatchIn("$all ${device.friendlyName} ${device.modelDescription}")
        when {
            "roku" in all.lowercase() -> add(Way.ROKU, GadgetKind.BOX, 8060)
            maker.startsWith("LG", ignoreCase = true) && isTv -> add(Way.LG, GadgetKind.TV)
            maker.startsWith("Samsung", ignoreCase = true) && (isTv || type == "RemoteControlReceiver" || type == "MediaRenderer") -> add(Way.SAMSUNG, GadgetKind.TV)
            maker.startsWith("Sony", ignoreCase = true) && "ScalarWebAPI" in device.services && isTv -> add(Way.SONY, GadgetKind.TV)
            maker.startsWith("Panasonic", ignoreCase = true) && (type == "p00RemoteController" || type == "p00NetworkControl" || isTv) -> add(Way.PANASONIC, GadgetKind.TV, 55000)
            maker.startsWith("Denon", ignoreCase = true) || maker.startsWith("Marantz", ignoreCase = true) -> add(Way.DENON, GadgetKind.SPEAKER)
            maker.startsWith("Yamaha", ignoreCase = true) -> add(Way.YAMAHA, GadgetKind.SPEAKER)
            "hue" in device.model.lowercase() && maker.contains("Philips", ignoreCase = true) || maker.startsWith("Signify") -> add(Way.HUE, GadgetKind.HUB)
        }
        if ("AVTransport" in device.services || "RenderingControl" in device.services || type == "MediaRenderer" || type == "ZonePlayer") add(Way.RENDERER, if (isTv) GadgetKind.TV else GadgetKind.SPEAKER, details = mapOf("location" to device.location))
        return gadgets
    }

    /** Some makers' names stand on devices that do not listen. */
    private fun confirm(gadget: Gadget, binder: NetBinder): Gadget? = when (gadget.way) {
        Way.YAMAHA -> gadget.takeIf { runCatching { HttpProbe.fetch(it.address, 80, false, "/YamahaExtendedControl/v1/system/getDeviceInfo", 1500, binder).status == 200 }.getOrDefault(false) }
        else -> gadget
    }

    internal fun smart(device: SmartDevice): Gadget? {
        val way = when (device.brand) {
            "WiZ" -> Way.WIZ
            "TP-Link" -> if (device.firmware.isNotEmpty()) Way.KASA else Way.TAPO
            "LIFX" -> Way.LIFX
            "Yeelight" -> Way.YEELIGHT
            "Govee" -> Way.GOVEE
            "Magic Home" -> Way.MAGIC_HOME
            else -> return null
        }
        val kind = when {
            device.model.startsWith("Fan") -> GadgetKind.FAN
            device.kind == SmartKind.PLUG -> GadgetKind.PLUG
            device.kind == SmartKind.LIGHT -> GadgetKind.LIGHT
            else -> GadgetKind.OTHER
        }
        return Gadget("mac:${device.mac ?: "${way.name} ${device.address}"}", way, kind, device.address, 0, device.brand, device.model, device.name, if (device.mac == null) emptyMap() else mapOf("mac" to device.mac))
    }

    private fun stranger(device: SmartDevice): Stranger? = when (device.brand) {
        "Tuya" -> Stranger(device.address, "Tuya smart device", "Tuya", GadgetKind.OTHER, "It only obeys who knows its secret key, and that lies with the maker (apps Smart Life, Tuya, Wipro Next and others). A remote control for it can be used through infrared or a hub.")
        "Xiaomi" -> Stranger(device.address, "Mi Home device", "Xiaomi", GadgetKind.OTHER, "It only obeys who knows its secret key, which lies in the owner's Mi Home account.")
        else -> null
    }

    private fun stranger(service: MdnsService): Stranger? {
        fun text(name: String) = service.txt[name].orEmpty()
        return when (service.typeName) {
            "hap" -> {
                val kind = when (text("ci").toIntOrNull()) {
                    5 -> GadgetKind.LIGHT
                    7, 8 -> GadgetKind.PLUG
                    3 -> GadgetKind.FAN
                    2 -> GadgetKind.HUB
                    17, 18 -> GadgetKind.CAMERA
                    19, 22, 23 -> GadgetKind.CLIMATE
                    20, 21 -> GadgetKind.AIR
                    26 -> GadgetKind.SPEAKER
                    31, 36 -> GadgetKind.TV
                    else -> GadgetKind.OTHER
                }
                Stranger(service.address, service.label, text("md"), kind, "It is made for Apple Home, which pairs with the code printed on it.")
            }
            "matter" -> Stranger(service.address, "Matter device", "", GadgetKind.OTHER, "It belongs to the home system that it was set up with, such as Google Home or Apple Home.")
            "airplay" -> if (text("model").startsWith("AppleTV") || text("model").startsWith("AudioAccessory")) Stranger(service.address, service.label, "Apple", if (text("model").startsWith("AppleTV")) GadgetKind.BOX else GadgetKind.SPEAKER, if (text("model").startsWith("AppleTV")) "It only pairs with Apple's own remote. It takes infrared, though, and can be taught a remote control in its settings." else "It only takes AirPlay.") else null
            "amzn-alexa" -> Stranger(service.address, "Echo", "Amazon", GadgetKind.SPEAKER, "It only obeys the Alexa app and voices. It also plays what comes over Bluetooth.")
            else -> null
        }
    }

    /** Asks an open port what it is, instead of believing its number. */
    internal fun look(host: String, port: Int, binder: NetBinder): List<Gadget> = runCatching {
        fun get(path: String, on: Int = port, tls: Boolean = false) = runCatching { HttpProbe.fetch(host, on, tls, path, 2000, binder, maxBytes = 256 * 1024) }.getOrNull()?.takeIf { it.status in 200..299 }?.body
        fun json(path: String, on: Int = port, tls: Boolean = false) = get(path, on, tls)?.let { runCatching { JSONObject(it) }.getOrNull() }
        fun tag(xml: String, name: String) = Regex("<$name>(.*?)</$name>").find(xml)?.groupValues?.get(1)?.let(::unescapeXml).orEmpty()
        fun one(gadget: Gadget?) = listOfNotNull(gadget)
        when (port) {
            80 -> one(web(host, ::json) { path, body -> runCatching { HttpProbe.fetch(host, 80, false, path, 2000, binder, method = "POST", content = body.toByteArray()) }.getOrNull()?.takeIf { it.status == 200 }?.body })
            1925 -> {
                val version = listOf(6, 5, 1).firstOrNull { get("/$it/audio/volume") != null } ?: return emptyList()
                val system = json("/$version/system")
                one(Gadget("philips:$host", Way.PHILIPS, GadgetKind.TV, host, 1925, "Philips", system?.optString("model").orEmpty(), system?.optString("name").orEmpty()))
            }
            3000, 3001 -> {
                val body = get("/", tls = port == 3001).orEmpty()
                one(if (body.trim().equals("Hello world", ignoreCase = true)) Gadget("lg:$host", Way.LG, GadgetKind.TV, host, 0, "LG", "webOS TV") else null)
            }
            6466 -> one(Gadget("atv:$host", Way.ANDROID_TV, GadgetKind.TV, host, 6466))
            7345, 9000 -> one(if (get("/state/device/power_mode", tls = true)?.contains("STATUS") == true) Gadget("vizio:$host", Way.VIZIO, GadgetKind.TV, host, port, "Vizio", "SmartCast TV") else null)
            8001 -> json("/api/v2/")?.optJSONObject("device")?.takeIf { it.optString("type").contains("Samsung", ignoreCase = true) }?.let { device ->
                val mac = device.optString("wifiMac")
                one(Gadget("samsung:${mac.ifEmpty { host }}", Way.SAMSUNG, if (device.optString("FrameTVSupport") == "true" || device.optString("type").contains("TV")) GadgetKind.TV else GadgetKind.OTHER, host, 0, "Samsung", device.optString("modelName"), unescapeXml(device.optString("name")).removePrefix("[TV] "), if (Mac.digits(mac) == null) emptyMap() else mapOf("mac" to mac)))
            }.orEmpty()
            8009 -> {
                val info = json("/setup/eureka_info?params=name,device_info", 8008)
                if (info != null) {
                    val details = info.optJSONObject("device_info")
                    one(Gadget("cast:${details?.optString("ssdp_udn").orEmpty().replace("-", "").ifEmpty { "$host 8009" }}", Way.CAST, if (details?.optJSONObject("capabilities")?.optBoolean("display_supported", true) == false) GadgetKind.SPEAKER else GadgetKind.BOX, host, 8009, details?.optString("manufacturer").orEmpty(), details?.optString("model_name").orEmpty(), info.optString("name")))
                } else one(if (get("/apps/FireTVRemote") != null) Gadget("fire:$host", Way.FIRE_TV, GadgetKind.BOX, host, 0, "Amazon", "Fire TV") else null)
            }
            8060 -> get("/query/device-info")?.takeIf { "<device-info>" in it }?.let { info ->
                one(Gadget("roku:${tag(info, "serial-number").ifEmpty { host }}", Way.ROKU, if (tag(info, "is-tv") == "true") GadgetKind.TV else GadgetKind.BOX, host, 8060, tag(info, "vendor-name").ifEmpty { "Roku" }, tag(info, "model-name"), tag(info, "user-device-name").ifEmpty { tag(info, "friendly-device-name") }))
            }.orEmpty()
            8090 -> get("/info")?.takeIf { "<deviceInfo" in it }?.let { info -> one(Gadget("bose:${tag(info, "macAddress").ifEmpty { host }}", Way.SOUNDTOUCH, GadgetKind.SPEAKER, host, 8090, "Bose", tag(info, "type"), tag(info, "name"))) }.orEmpty()
            9090 -> one(if (runCatching { WebSocket.open(host, 9090, "/jsonrpc", false, binder, 2000).close() }.isSuccess) Gadget("kodi:$host", Way.KODI, GadgetKind.BOX, host, 9090, "", "Kodi") else null)
            9123 -> json("/elgato/accessory-info")?.let { info -> one(Gadget("elgato:${info.optString("serialNumber").ifEmpty { host }}", Way.ELGATO, GadgetKind.LIGHT, host, 9123, "Elgato", info.optString("productName").removePrefix("Elgato "), info.optString("displayName"))) }.orEmpty()
            16021 -> one(Gadget("nanoleaf:$host", Way.NANOLEAF, GadgetKind.LIGHT, host, 16021, "Nanoleaf"))
            55000 -> if (get("/nrc/ddd.xml") != null || get("/nrc/sdd_0.xml") != null) one(Gadget("panasonic:$host", Way.PANASONIC, GadgetKind.TV, host, 55000, "Panasonic", "Viera")) else one(Gadget("samsung:$host", Way.SAMSUNG, GadgetKind.TV, host, 0, "Samsung", "TV"))
            60128 -> one(Gadget("onkyo:$host", Way.ONKYO, GadgetKind.SPEAKER, host, 60128, "Onkyo", "Receiver"))
            else -> emptyList()
        }
    }.getOrDefault(emptyList())

    /** Many devices have a web server. These have one that also takes orders. */
    private fun web(host: String, json: (String, Int, Boolean) -> JSONObject?, post: (String, String) -> String?): Gadget? {
        fun get(path: String) = json(path, 80, false)
        get("/shelly")?.takeIf { it.has("mac") && (it.has("type") || it.has("gen")) }?.let { info ->
            val model = info.optString("app").ifEmpty { info.optString("type") }
            return Gadget("shelly:${info.optString("id").ifEmpty { info.optString("mac") }.lowercase()}", Way.SHELLY, shellyKind(model + info.optString("type")), host, 80, "Shelly", model, info.optString("name").takeIf { it != "null" }.orEmpty())
        }
        get("/json/info")?.takeIf { it.optString("brand") == "WLED" || it.has("leds") }?.let { return Gadget("wled:${it.optString("mac")}", Way.WLED, GadgetKind.LIGHT, host, 80, "WLED", "${it.optJSONObject("leds")?.optInt("count") ?: 0} lights", it.optString("name")) }
        get("/cm?cmnd=Status")?.optJSONObject("Status")?.let { info ->
            val name = info.optString("DeviceName").ifEmpty { info.optJSONArray("FriendlyName")?.optString(0).orEmpty() }
            return Gadget("tasmota:${info.optString("Topic").ifEmpty { host }}", Way.TASMOTA, if (Regex("light|bulb|lamp|led|strip", RegexOption.IGNORE_CASE).containsMatchIn(name)) GadgetKind.LIGHT else if ("fan" in name.lowercase()) GadgetKind.FAN else GadgetKind.PLUG, host, 80, "Tasmota", "", name)
        }
        get("/api/config")?.takeIf { it.has("bridgeid") }?.let { return Gadget("hue:${it.optString("bridgeid").lowercase()}", Way.HUE, GadgetKind.HUB, host, 0, "Philips", "Hue Bridge", it.optString("name")) }
        get("/YamahaExtendedControl/v1/system/getDeviceInfo")?.takeIf { it.has("model_name") }?.let { return Gadget("yamaha:${it.optString("device_id").ifEmpty { host }}", Way.YAMAHA, GadgetKind.SPEAKER, host, 80, "Yamaha", it.optString("model_name")) }
        post("/sony/system", """{"id":1,"method":"getInterfaceInformation","version":"1.0","params":[]}""")?.let { runCatching { JSONObject(it).getJSONArray("result").getJSONObject(0) }.getOrNull() }?.takeIf { it.optString("productCategory") == "tv" }?.let { return Gadget("sony:$host", Way.SONY, GadgetKind.TV, host, 80, "Sony", it.optString("modelName"), it.optString("productName").replaceFirstChar(Char::uppercase)) }
        return null
    }

    private val targets = listOf(
        "ssdp:all", "upnp:rootdevice", "roku:ecp", "urn:schemas-upnp-org:device:MediaRenderer:1", "urn:dial-multiscreen-org:service:dial:1", "urn:lge-com:service:webos-second-screen:1", "urn:samsung.com:device:RemoteControlReceiver:1",
        "urn:schemas-sony-com:service:ScalarWebAPI:1", "urn:panasonic-com:device:p00RemoteController:1", "urn:schemas-upnp-org:device:ZonePlayer:1",
    )
}
