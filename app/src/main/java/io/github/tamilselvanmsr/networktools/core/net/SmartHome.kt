package io.github.tamilselvanmsr.networktools.core.net

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

enum class SmartKind { LIGHT, PLUG, OTHER }

/** What a bulb, plug or sensor says about itself over its maker's own local protocol. */
data class SmartDevice(
    val address: String,
    val brand: String,
    val kind: SmartKind,
    val model: String = "",
    /** The name its owner gave it in the maker's app, where the device knows it. */
    val name: String = "",
    val mac: String? = null,
    val firmware: String = "",
    /** On or off, brightness and the like. */
    val state: String = "",
) {
    val label: String
        get() = "$brand " + when (kind) {
            SmartKind.LIGHT -> "light"
            SmartKind.PLUG -> "plug"
            SmartKind.OTHER -> "device"
        }

    /** Later replies add details to earlier ones. */
    operator fun plus(other: SmartDevice): SmartDevice = copy(
        kind = if (other.kind != SmartKind.OTHER) other.kind else kind,
        model = other.model.ifEmpty { model }, name = other.name.ifEmpty { name }, mac = other.mac ?: mac, firmware = other.firmware.ifEmpty { firmware }, state = other.state.ifEmpty { state },
    )
}

/**
 * Smart bulbs and plugs rarely use mDNS or UPnP and ignore most port scans, but each family answers one question of
 * its own. All of these only ask; none of them changes anything on a device.
 */
object SmartHome {
    private val wizConfig = """{"method":"getSystemConfig","params":{}}""".toByteArray()
    private val wizState = """{"method":"getPilot","params":{}}""".toByteArray()
    private val kasaQuery = kasaCipher("""{"system":{"get_sysinfo":{}}}""".toByteArray(), encrypt = true)
    private val tapoQuery = "020000010000000000000000463cb5d3".unhex()
    private val miioHello = "21310020".unhex() + ByteArray(28) { -1 }
    private val magicHomeQuery = "HF-A11ASSISTHREAD".toByteArray()
    private val goveeQuery = """{"msg":{"cmd":"scan","data":{"account_topic":"reserve"}}}""".toByteArray()
    private val yeelightQuery = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1982\r\nMAN: \"ssdp:discover\"\r\nST: wifi_bulb\r\n\r\n".toByteArray()

    private const val WIZ = 38899
    private const val KASA = 9999
    private const val TAPO = 20002
    private const val LIFX = 56700
    private const val MIIO = 54321
    private const val MAGIC_HOME = 48899

    /**
     * Asks the whole network, then every address in [hosts] by itself, because many access points drop broadcasts
     * between wireless devices.
     */
    suspend fun discover(
        broadcasts: List<InetAddress>,
        hosts: List<InetAddress>,
        durationMs: Long,
        binder: NetBinder = NetBinder.Default,
        onFound: (SmartDevice) -> Unit,
    ) = kotlinx.coroutines.coroutineScope {
        launch(Dispatchers.IO) { ask(broadcasts, hosts, durationMs, binder, onFound) }
        // These three only speak to, or announce themselves on, a fixed port.
        for (port in listOf(6666, 6667, 7000)) launch(Dispatchers.IO) { listen(port, durationMs, binder, ::tuya, onFound) }
        launch(Dispatchers.IO) { listen(4002, minOf(durationMs, 3000), binder, ::govee, onFound) { send(it, goveeQuery, "239.255.255.250", 4001) } }
    }

    private fun CoroutineScope.ask(broadcasts: List<InetAddress>, hosts: List<InetAddress>, durationMs: Long, binder: NetBinder, onFound: (SmartDevice) -> Unit) {
        runCatching {
            binder.openUdp(100).use { socket ->
                socket.broadcast = true
                fun send(data: ByteArray, to: InetAddress, port: Int) = runCatching { socket.send(DatagramPacket(data, data.size, to, port)) }
                fun question(to: InetAddress) {
                    send(wizConfig, to, WIZ)
                    send(kasaQuery, to, KASA)
                    send(tapoQuery, to, TAPO)
                    send(lifx(2), to, LIFX)
                    send(miioHello, to, MIIO)
                    send(magicHomeQuery, to, MAGIC_HOME)
                }
                broadcasts.forEach(::question)
                send(yeelightQuery, InetAddress.getByName("239.255.255.250"), 1982)

                val started = System.nanoTime()
                val deadline = started + durationMs * 1_000_000
                val buffer = ByteArray(4096)
                val asked = HashSet<String>()
                var next = 0
                var repeated = false
                while (System.nanoTime() < deadline && isActive) {
                    // A few hosts between two looks at the replies, so the radio's queue never overflows.
                    if (next < hosts.size) repeat(4) { if (next < hosts.size) question(hosts[next++]) }
                    if (!repeated && System.nanoTime() - started > durationMs * 500_000) {
                        repeated = true
                        broadcasts.forEach(::question)
                        hosts.forEach { send(wizConfig, it, WIZ) }
                    }
                    socket.soTimeout = if (next < hosts.size) 5 else 100
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    } catch (_: java.io.IOException) {
                        continue
                    }
                    val address = packet.address.hostAddress.orEmpty()
                    val found = parse(address, packet.port, buffer.copyOf(packet.length)) ?: continue
                    // The first reply says who it is. What it is doing takes a second question.
                    if (asked.add("$address|${packet.port}")) when (packet.port) {
                        WIZ -> send(wizState, packet.address, WIZ)
                        LIFX -> {
                            send(lifx(23), packet.address, LIFX)
                            send(lifx(32), packet.address, LIFX)
                        }
                    }
                    onFound(found)
                }
            }
        }
    }

    private fun send(socket: DatagramSocket, data: ByteArray, to: String, port: Int) {
        runCatching { socket.send(DatagramPacket(data, data.size, InetAddress.getByName(to), port)) }
    }

    private fun CoroutineScope.listen(port: Int, durationMs: Long, binder: NetBinder, parse: (String, ByteArray) -> SmartDevice?, onFound: (SmartDevice) -> Unit, opened: (DatagramSocket) -> Unit = {}) {
        runCatching {
            DatagramSocket(null).use { socket ->
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(port))
                binder.bind(socket)
                socket.soTimeout = 200
                opened(socket)
                val deadline = System.nanoTime() + durationMs * 1_000_000
                val buffer = ByteArray(4096)
                while (System.nanoTime() < deadline && isActive) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    parse(packet.address.hostAddress.orEmpty(), buffer.copyOf(packet.length))?.let(onFound)
                }
            }
        }
    }

    internal fun parse(address: String, port: Int, data: ByteArray): SmartDevice? = runCatching {
        when (port) {
            WIZ -> wiz(address, data)
            KASA -> kasa(address, data)
            TAPO -> tapo(address, data)
            LIFX -> lifxReply(address, data)
            MIIO -> if (data.size >= 32 && data[0].toInt() == 0x21 && data[1].toInt() == 0x31) SmartDevice(address, "Xiaomi", SmartKind.OTHER, "Mi Home device") else null
            MAGIC_HOME -> magicHome(address, data)
            else -> yeelight(address, data)
        }
    }.getOrNull()

    private fun wiz(address: String, data: ByteArray): SmartDevice? {
        val json = JSONObject(String(data))
        val result = json.optJSONObject("result") ?: return null
        val module = result.optString("moduleName")
        val state = if (json.optString("method") != "getPilot" || !result.has("state")) "" else listOf(
            if (result.optBoolean("state")) "On" else "Off",
            result.optInt("dimming").takeIf { it > 0 && result.optBoolean("state") }?.let { "$it% bright" }.orEmpty(),
            result.optInt("temp").takeIf { it > 0 && result.optBoolean("state") }?.let { "$it K" }.orEmpty(),
        ).filter { it.isNotEmpty() }.joinToString(", ")
        // The module name encodes the type: ESP25_SHTW_01 is a bulb with an adjustable white.
        val type = when {
            module.contains("SOCKET") -> "Plug"
            module.contains("RGB") -> "Colour bulb"
            module.contains("TW") -> "Tunable white bulb"
            module.contains("DW") -> "Dimmable bulb"
            module.contains("FAN") -> "Fan"
            else -> ""
        }
        val kind = if (type == "Plug") SmartKind.PLUG else if (type == "Fan") SmartKind.OTHER else SmartKind.LIGHT
        return SmartDevice(address, "WiZ", kind, if (module.isEmpty()) "" else listOf(type, "($module)").filter { it.isNotEmpty() }.joinToString(" "), mac = Mac.normalize(result.optString("mac")), firmware = result.optString("fwVersion"), state = state)
    }

    private fun kasa(address: String, data: ByteArray): SmartDevice? {
        val info = JSONObject(String(kasaCipher(data, encrypt = false))).optJSONObject("system")?.optJSONObject("get_sysinfo") ?: return null
        val type = info.optString("type") + info.optString("mic_type")
        val light = info.optJSONObject("light_state")
        val on = if (light != null) light.optInt("on_off") else info.optInt("relay_state", -1)
        return SmartDevice(
            address, "TP-Link", if (type.contains("BULB", ignoreCase = true)) SmartKind.LIGHT else SmartKind.PLUG, listOf("Kasa", info.optString("model")).filter { it.isNotEmpty() }.joinToString(" "), info.optString("alias"),
            Mac.normalize(info.optString("mac").ifEmpty { info.optString("mic_mac") }), info.optString("sw_ver").substringBefore(' '), if (on < 0) "" else if (on == 1) "On" else "Off",
        )
    }

    private fun tapo(address: String, data: ByteArray): SmartDevice? {
        val result = JSONObject(String(data, 16, data.size - 16)).optJSONObject("result") ?: return null
        val type = result.optString("device_type")
        val kind = if (type.contains("BULB", ignoreCase = true)) SmartKind.LIGHT else if (type.contains("PLUG", ignoreCase = true) || type.contains("SWITCH", ignoreCase = true)) SmartKind.PLUG else SmartKind.OTHER
        val family = if (type.contains("TAPO", ignoreCase = true)) "Tapo" else if (type.contains("KASA", ignoreCase = true)) "Kasa" else ""
        return SmartDevice(address, "TP-Link", kind, listOf(family, result.optString("device_model")).filter { it.isNotEmpty() }.joinToString(" "), mac = Mac.normalize(result.optString("mac")))
    }

    /** Kasa hides its JSON by XOR-ing each byte with the one before it. */
    internal fun kasaCipher(data: ByteArray, encrypt: Boolean): ByteArray {
        var key = 171
        return ByteArray(data.size) { index ->
            val byte = data[index].toInt() and 0xFF
            val result = byte xor key
            key = if (encrypt) result else byte
            result.toByte()
        }
    }

    internal fun lifx(type: Int): ByteArray = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN).apply {
        putShort(0, 36)
        putShort(2, 0x3400)
        putInt(4, 0x4E544C53)
        putShort(32, type.toShort())
    }.array()

    private fun lifxReply(address: String, data: ByteArray): SmartDevice? {
        if (data.size < 36) return null
        val fields = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val base = SmartDevice(address, "LIFX", SmartKind.LIGHT, mac = Mac.format(data, 8).takeIf(Mac::isUsable))
        return when (fields.getShort(32).toInt()) {
            3 -> base
            25 -> base.copy(name = String(data, 36, minOf(32, data.size - 36)).substringBefore('\u0000').trim())
            33 -> base.copy(model = "Product ${fields.getInt(40)}")
            else -> null
        }
    }

    private fun magicHome(address: String, data: ByteArray): SmartDevice? {
        val parts = String(data).trim().split(',')
        if (parts.size < 3 || Ip.parseV4(parts[0]) == null) return null
        return SmartDevice(address, "Magic Home", SmartKind.LIGHT, parts[2], mac = Mac.normalize(parts[1]))
    }

    private fun yeelight(address: String, data: ByteArray): SmartDevice? {
        val headers = Ssdp.parseHeaders(String(data))
        if (!headers["location"].orEmpty().startsWith("yeelight://")) return null
        val on = headers["power"] == "on"
        val state = headers["power"]?.let { power -> power.replaceFirstChar(Char::uppercase) + headers["bright"]?.takeIf { on }?.let { ", $it% bright" }.orEmpty() }.orEmpty()
        return SmartDevice(address, "Yeelight", SmartKind.LIGHT, headers["model"].orEmpty().replaceFirstChar(Char::uppercase), headers["name"].orEmpty(), firmware = headers["fw_ver"].orEmpty(), state = state)
    }

    internal fun govee(address: String, data: ByteArray): SmartDevice? = runCatching {
        val details = JSONObject(String(data)).getJSONObject("msg").getJSONObject("data")
        details.optString("sku").takeIf { it.isNotEmpty() }?.let { SmartDevice(details.optString("ip").ifEmpty { address }, "Govee", SmartKind.LIGHT, it, firmware = details.optString("wifiVersionSoft")) }
    }.getOrNull()

    private val tuyaKey = SecretKeySpec(MessageDigest.getInstance("MD5").digest("yGAdlopoPVldABfn".toByteArray()), "AES")

    /** Tuya devices, sold under hundreds of brand names, announce themselves every few seconds. */
    internal fun tuya(address: String, data: ByteArray): SmartDevice? = runCatching {
        val header = ByteBuffer.wrap(data)
        val json = when (header.getInt(0)) {
            0x000055AA -> {
                // Prefix, sequence, command, length and return code, then the payload, a checksum and a suffix.
                val payload = data.copyOfRange(20, data.size - 8)
                if (payload[0] == '{'.code.toByte()) String(payload) else String(Cipher.getInstance("AES/ECB/PKCS5Padding").apply { init(Cipher.DECRYPT_MODE, tuyaKey) }.doFinal(payload))
            }
            0x00006699 -> {
                val length = header.getInt(14)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, tuyaKey, GCMParameterSpec(128, data, 18, 12)) }
                cipher.updateAAD(data, 4, 14)
                String(cipher.doFinal(data, 30, length - 12)).let { it.substring(it.indexOf('{')) }
            }
            else -> return null
        }
        val details = JSONObject(json)
        SmartDevice(details.optString("ip").ifEmpty { address }, "Tuya", SmartKind.OTHER, "Smart device", firmware = details.optString("version").let { if (it.isEmpty()) "" else "Protocol $it" })
    }.getOrNull()

    private fun String.unhex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
