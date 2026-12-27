package io.github.tamilselvanmsr.networktools.core.lan

import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.net.MdnsService
import io.github.tamilselvanmsr.networktools.core.net.NetBios
import io.github.tamilselvanmsr.networktools.core.net.Smb
import io.github.tamilselvanmsr.networktools.core.net.SmartDevice
import io.github.tamilselvanmsr.networktools.core.net.SmartKind
import io.github.tamilselvanmsr.networktools.core.net.Snmp
import io.github.tamilselvanmsr.networktools.core.net.UpnpDevice
import io.github.tamilselvanmsr.networktools.core.net.WsDiscovery
import io.github.tamilselvanmsr.networktools.core.scan.PortCatalog
import io.github.tamilselvanmsr.networktools.core.scan.PortResult
import io.github.tamilselvanmsr.networktools.core.scan.Protocol
import io.github.tamilselvanmsr.networktools.core.scan.ServiceLink
import io.github.tamilselvanmsr.networktools.core.scan.ServiceLinks
import java.util.Base64

enum class DeviceKind(val label: String) {
    ROUTER("Router"),
    ACCESS_POINT("Access point"),
    PHONE("Phone or tablet"),
    COMPUTER("Computer"),
    SERVER("Server"),
    STORAGE("Network storage"),
    PRINTER("Printer"),
    TV("TV"),
    STREAMER("Media streamer"),
    SPEAKER("Speaker"),
    CAMERA("Camera"),
    CONSOLE("Game console"),
    LIGHT("Smart light"),
    PLUG("Smart plug"),
    SMART_HOME("Smart home"),
    PHONE_VOIP("VoIP phone"),
    UNKNOWN("Unknown type"),
}

/** Something a device offers to others: an open port, an announcement, or both. */
data class DeviceService(
    val port: Int,
    val protocol: Protocol,
    /** "https", "homedroid". */
    val name: String,
    /** What the service calls itself: a page title or "Homedroid RMX3853". */
    val title: String = "",
    val software: String = "",
    val link: ServiceLink? = null,
    /** The details an announcement carries. */
    val txt: Map<String, String> = emptyMap(),
    val result: PortResult? = null,
    /** Known from an earlier scan and not looked at since. */
    val remembered: Boolean = false,
)

/** What earlier scans learnt about a device, for when it is offline or a quick look finds less. */
data class Remembered(
    val name: String = "",
    val aliases: List<String> = emptyList(),
    val manufacturer: String = "",
    val model: String = "",
    val kind: DeviceKind = DeviceKind.UNKNOWN,
    val os: String = "",
    val services: List<DeviceService> = emptyList(),
)

data class LanDevice(
    val ip: String,
    val mac: String? = null,
    /** Who the MAC address is registered to. Often the maker of the network chip, not of the device. */
    val vendor: String? = null,
    val rttMs: Double? = null,
    val ttl: Int? = null,
    val isGateway: Boolean = false,
    val isSelf: Boolean = false,
    /** What it is on a network that is not at home, such as "Provider's router". */
    val role: String = "",
    /** Every way this device gave itself away, in the order it happened. */
    val foundBy: Set<String> = emptySet(),
    val ipv6: List<String> = emptyList(),
    val dnsName: String = "",
    val mdnsName: String = "",
    /** Name, maker, model and version reported by the device's own info page, where it has one. */
    val apiName: String = "",
    val apiMaker: String = "",
    val apiModel: String = "",
    val apiOs: String = "",
    val ports: List<PortResult> = emptyList(),
    val services: List<MdnsService> = emptyList(),
    val upnp: List<UpnpDevice> = emptyList(),
    val netbios: NetBios.Result? = null,
    val smb: Smb.Info? = null,
    val snmp: Snmp.SystemInfo? = null,
    val wsd: WsDiscovery.Reply? = null,
    val smart: SmartDevice? = null,
    /** The phone or tablet that a model code in one of its names stands for. */
    val product: Product? = null,
    val remembered: Remembered? = null,
    val kind: DeviceKind = DeviceKind.UNKNOWN,
    val os: String = "",
) {
    val hasPrivateMac: Boolean get() = mac != null && vendor == null && Mac.isRandomized(mac)

    /** Who made it, from what the device says. Falls back to the MAC address, which can name the chip maker instead. */
    val manufacturer: String
        get() = listOf(
            apiMaker, product?.brand.orEmpty(), smart?.brand.orEmpty(), upnp.firstOrNull { it.manufacturer.isNotBlank() }?.manufacturer.orEmpty(),
            if (services.any { it.typeName in appleTypes || it.txt["model"].orEmpty().contains(appleModel) }) "Apple" else "",
            txt("manufacturer", "mf", "usb_MFG", "vendor"), remembered?.manufacturer.orEmpty(), vendor.orEmpty(),
        ).firstOrNull { it.isNotBlank() }.orEmpty()

    val model: String
        get() = listOf(
            product?.let { "${it.name} (${it.code})" }.orEmpty(),
            apiModel,
            smart?.model.orEmpty(),
            upnp.firstOrNull { it.model.isNotBlank() }?.model.orEmpty(),
            txt("md", "model", "ty", "am", "rpMd", "modelid", "usb_MDL"),
            wsd?.hardware.orEmpty(),
            remembered?.model.orEmpty(),
        ).firstOrNull { it.isNotBlank() }.orEmpty()

    private fun txt(vararg keys: String): String = keys.firstNotNullOfOrNull { key -> services.firstNotNullOfOrNull { it.txt[key]?.takeIf(String::isNotBlank) } }.orEmpty()

    /** Every name the device goes by, the most human first. */
    val names: List<String>
        get() = (
            listOf(apiName, smart?.name.orEmpty()) +
                services.mapNotNull { it.txt["fn"] } +
                QuickShare.nameOf(services) +
                upnp.map { it.friendlyName }.filterNot { it.contains(ip) } +
                services.filter { service -> friendlyTypes.any { service.type.startsWith(it) } }.map { it.label.substringAfter('@') } +
                services.filter { it.typeName !in machineTypes }.map { it.label.substringAfter('@') } +
                listOf(mdnsName, netbios?.name.orEmpty(), smb?.computer.orEmpty(), snmp?.name.orEmpty(), if (role.isEmpty()) dnsName.substringBefore('.') else dnsName, wsd?.name.orEmpty())
            ).map { it.trim() }.filter { it.isNotEmpty() && !looksGenerated(it) && !it.equals("_gateway", ignoreCase = true) }.distinctBy { it.lowercase() }

    /** Its own name, or what it is sold as when its name is only a code. Null when it has told nobody. */
    val givenName: String?
        get() {
            val own = names.firstOrNull { !isGeneric(it) }
            if (product != null && (own == null || own.contains(product.code, ignoreCase = true))) return product.name
            return own ?: remembered?.name?.takeIf { it.isNotEmpty() }
        }

    /** The best title for it. */
    val name: String get() = givenName ?: fallbackName

    private val fallbackName: String
        get() = when {
            smart != null -> smart.label
            model.isNotEmpty() -> if (manufacturer.isEmpty() || model.contains(manufacturer.substringBefore(' '), ignoreCase = true)) model else "$manufacturer $model"
            role.isNotEmpty() && role != ScanPlan.BEHIND_VPN -> role
            isGateway -> if (vendor != null) "$shortVendor router" else "Router"
            kind == DeviceKind.PHONE && os.startsWith("Android") -> if (vendor != null) "$shortVendor phone" else "Android phone"
            kind == DeviceKind.PHONE && os.startsWith("iOS") -> "iPhone or iPad"
            vendor != null -> "$shortVendor device"
            else -> pageTitle ?: names.firstOrNull() ?: if (kind != DeviceKind.UNKNOWN) kind.label else "Unnamed device"
        }

    /** "Xiaomi" for "Xiaomi Communications". */
    private val shortVendor: String get() = vendor.orEmpty().replace(corporate, "").ifEmpty { vendor.orEmpty() }

    private val pageTitle: String?
        get() = ports.firstNotNullOfOrNull { result -> result.service?.takeIf { it.name.startsWith("http") && !it.detail.startsWith("→") }?.detail?.takeIf(String::isNotBlank) }

    /** The names that did not become the title, such as "Homedroid RMX3853" for a "realme GT 6T". */
    val aliases: List<String> get() = (names + remembered?.aliases.orEmpty()).filterNot { it.equals(name, ignoreCase = true) }.distinctBy { it.lowercase() }

    /** Open ports and announcements as one list, the announced ones even when no scan has looked at their port. */
    val offers: List<DeviceService>
        get() {
            val open = ports.map { result ->
                val announced = services.filter { it.port == result.port && !it.isUdp }
                val detected = result.service?.name.orEmpty().isNotEmpty() && result.service?.name != PortCatalog.nameOf(result.port, result.protocol)
                val name = if (detected || announced.isEmpty() || announced.first().typeName.startsWith("http")) result.serviceName else announced.first().typeName
                DeviceService(
                    result.port, result.protocol, name, result.service?.detail?.takeUnless { it.isEmpty() } ?: announced.firstOrNull()?.title.orEmpty(), result.service?.product.orEmpty(),
                    linkTo(result.port, result.protocol, name, result.service != null), announced.fold(emptyMap()) { all, service -> all + service.txt }, result,
                )
            }
            val known = open.map { it.port to it.protocol }.toMutableSet()
            val announced = services.filter { it.port > 0 }.mapNotNull { service ->
                val protocol = if (service.isUdp) Protocol.UDP else Protocol.TCP
                if (!known.add(service.port to protocol)) return@mapNotNull null
                DeviceService(service.port, protocol, service.typeName, service.title, link = linkTo(service.port, protocol, service.typeName, true), txt = service.txt)
            }
            val earlier = remembered?.services.orEmpty().filter { known.add(it.port to it.protocol) }.map { it.copy(remembered = true, link = linkTo(it.port, it.protocol, it.name, true)) }
            return (open + announced + earlier).sortedWith(compareBy({ it.protocol }, { it.port }))
        }

    private val MdnsService.title: String get() = label.substringAfter('@').takeUnless { looksGenerated(it) }.orEmpty()

    private fun linkTo(port: Int, protocol: Protocol, name: String, detected: Boolean): ServiceLink? = ServiceLinks.of(ip, port, name, protocol, detected)

    /** What is worth keeping for the next time. [checked] are the ports this scan looked at, so what it did not find there is gone. */
    fun remember(checked: Set<Int> = emptySet()): Remembered = Remembered(
        givenName.orEmpty(), aliases, manufacturer.takeIf { it != vendor }.orEmpty(), model, kind, os.takeUnless { it.startsWith("Probably") }.orEmpty(),
        offers.filterNot { it.remembered && it.port in checked }.map { DeviceService(it.port, it.protocol, it.name, it.title, it.software) },
    )

    /** Every text in which a model code might turn up. */
    fun identityTexts(): List<String> = listOf(apiName, apiModel, dnsName.substringBefore('.'), mdnsName, netbios?.name.orEmpty(), wsd?.hardware.orEmpty()) +
        services.flatMap { service -> listOf(service.label) + service.txt.values.filter { it.length < 80 } } +
        upnp.flatMap { listOf(it.model, it.friendlyName, it.server) } + ports.mapNotNull { it.service }.flatMap { listOf(it.product, it.detail) }

    companion object {
        private val friendlyTypes = listOf("_airplay.", "_raop.", "_companion-link.", "_device-info.", "_smb.", "_ipp.", "_ipps.", "_printer.", "_hap.", "_androidtvremote2.", "_spotify-connect.", "_sonos.", "_workstation.", "_plexmediasvr.", "_home-assistant.", "_esphomelib.", "_wled.")

        /** Their instance names are codes for programs, not names for people. */
        private val machineTypes = setOf("FC9F5ED42C8A", "adb", "adb-tls-connect", "adb-tls-pairing", "googlecast", "googlezone", "googlerpc", "matter", "matterc", "matterd", "meshcop", "sleep-proxy", "apple-mobdev2", "remotepairing", "rdlink", "trel", "ewelink", "tuya", "miio", "amzn-wplay", "amzn-alexa")
        private val appleTypes = setOf("companion-link", "apple-mobdev2", "remotepairing", "touch-able", "rdlink", "homekit")
        private val appleModel = Regex("^(Mac|iMac|iPhone|iPad|AppleTV|AudioAccessory|Watch|RealityDevice)")
        private val generated = Regex("""[0-9a-fA-F]{12,}|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-|^(ip-)?\d+([-.]\d+){3}|^[0-9a-fA-F]{2}([:-][0-9a-fA-F]{2}){5}$""")
        private val generic = Regex("""^(android|android[-_ ][0-9a-z]{6,}|android\.local|localhost|unknown|null|none|default|linux|esp[-_]?[0-9a-f]{4,6}|wlan\d|lwip\d?|espressif|device)(\.local|\.lan)?$""", RegexOption.IGNORE_CASE)

        private val corporate = Regex(""",? \(?(Communications?|Technolog(y|ies)|Electronics?|Solutions|Systems|Networks?|Networking|Mobile|Mobility|Telecom(munications?)?|International|Precision|Semiconductors?|Microelectronics|Industr(y|ies|ial)|Group|Holdings?|India|China|Shenzhen|Trading|Digital|Devices|Information|Intelligent)\b.*$""", RegexOption.IGNORE_CASE)

        private fun looksGenerated(name: String) = generated.containsMatchIn(name)

        /** "Android" and "ESP_1A2B3C" are what many devices are called when nobody has named them. */
        private fun isGeneric(name: String) = generic.matches(name)
    }
}

/** Android's Quick Share announces nearby phones, tablets and laptops, and their names when they are open to everyone. */
object QuickShare {
    private const val TYPE = "FC9F5ED42C8A"

    fun nameOf(services: List<MdnsService>): List<String> = services.filter { it.typeName == TYPE }.mapNotNull { info(it) }.mapNotNull { bytes ->
        val visible = bytes[0].toInt() and 0x10 == 0
        val length = if (bytes.size > 17) bytes[17].toInt() and 0xFF else 0
        if (visible && length > 0 && bytes.size >= 18 + length) String(bytes, 18, length) else null
    }

    fun kindOf(services: List<MdnsService>): DeviceKind? = services.filter { it.typeName == TYPE }.firstNotNullOfOrNull { info(it) }?.let { bytes ->
        when (bytes[0].toInt() ushr 1 and 7) {
            1, 2 -> DeviceKind.PHONE
            3 -> DeviceKind.COMPUTER
            else -> null
        }
    }

    /** The "n" record: a byte of flags, sixteen bytes that change every time, then the name. */
    private fun info(service: MdnsService): ByteArray? = service.txt["n"]?.let { text -> runCatching { Base64.getUrlDecoder().decode(text.trimEnd('=')) }.getOrNull() }?.takeIf { it.isNotEmpty() }
}

/** Guesses what a device is from everything it has said about itself, weighing the clearest evidence most. */
object DeviceClassifier {
    fun classify(device: LanDevice): LanDevice = device.copy(kind = kind(device)).let { it.copy(os = os(it)) }

    private fun kind(device: LanDevice): DeviceKind {
        val scores = HashMap<DeviceKind, Int>()
        fun vote(kind: DeviceKind, weight: Int) {
            scores[kind] = (scores[kind] ?: 0) + weight
        }

        if (device.isGateway || device.role == ScanPlan.ROUTER) vote(DeviceKind.ROUTER, 100)
        if (device.role == ScanPlan.DNS) vote(DeviceKind.SERVER, 60)
        device.product?.let { product -> vote(if (television.containsMatchIn(product.name)) DeviceKind.TV else DeviceKind.PHONE, 60) }
        QuickShare.kindOf(device.services)?.let { vote(it, 45) }
        device.smart?.let {
            vote(when (it.kind) {
                SmartKind.LIGHT -> DeviceKind.LIGHT
                SmartKind.PLUG -> DeviceKind.PLUG
                SmartKind.OTHER -> DeviceKind.SMART_HOME
            }, 120)
        }
        val types = device.services.map { it.type }
        fun offers(vararg names: String) = names.any { name -> types.any { it.startsWith("$name.") } }
        if (offers("_ipp", "_ipps", "_printer", "_pdl-datastream", "_scanner", "_uscan")) vote(DeviceKind.PRINTER, 60)
        if (offers("_androidtvremote2", "_viziocast", "_philipstv_rpc")) vote(DeviceKind.TV, 50)
        if (offers("_googlecast")) vote(DeviceKind.STREAMER, 35)
        if (offers("_sonos", "_spotify-connect")) vote(DeviceKind.SPEAKER, 35)
        if (offers("_apple-mobdev2")) vote(DeviceKind.PHONE, 50)
        if (offers("_companion-link")) vote(DeviceKind.PHONE, 5)
        if (offers("_hap", "_hue", "_esphomelib", "_shelly", "_miio", "_matter", "_matterc", "_meshcop", "_wled", "_tuya", "_ewelink", "_home-assistant")) vote(DeviceKind.SMART_HOME, 45)
        if (offers("_axis-video", "_rtsp")) vote(DeviceKind.CAMERA, 45)
        if (offers("_workstation", "_rfb", "_sftp-ssh")) vote(DeviceKind.COMPUTER, 20)
        if (offers("_afpovertcp", "_nfs", "_plexmediasvr")) vote(DeviceKind.STORAGE, 20)
        if (offers("_adb", "_adb-tls-connect")) vote(DeviceKind.PHONE, 20)

        val open = device.ports.map { it.port }.toSet()
        if (9100 in open || 515 in open) vote(DeviceKind.PRINTER, 40)
        if (631 in open) vote(DeviceKind.PRINTER, 15)
        if (62078 in open) vote(DeviceKind.PHONE, 60)
        if (554 in open || 34567 in open || 37777 in open) vote(DeviceKind.CAMERA, 30)
        if (8009 in open) vote(DeviceKind.STREAMER, 25)
        if (6466 in open || 8001 in open && 8002 in open || 9197 in open) vote(DeviceKind.TV, 45)
        if (8060 in open) vote(DeviceKind.STREAMER, 40)
        if (1400 in open) vote(DeviceKind.SPEAKER, 50)
        if (3389 in open || 135 in open || 5357 in open || 7680 in open) vote(DeviceKind.COMPUTER, 30)
        if (445 in open) vote(DeviceKind.COMPUTER, 10)
        if (6668 in open || 9999 in open || 55443 in open || 6053 in open || 8123 in open) vote(DeviceKind.SMART_HOME, 40)
        if (5060 in open) vote(DeviceKind.PHONE_VOIP, 25)
        if (8291 in open || 7547 in open || 53 in open) vote(DeviceKind.ROUTER, 20)
        if (3306 in open || 5432 in open || 6379 in open || 8006 in open) vote(DeviceKind.SERVER, 25)
        if (22 in open) vote(DeviceKind.SERVER, 10)
        if (5000 in open && 5001 in open || 32400 in open) vote(DeviceKind.STORAGE, 25)
        if (10001 in open) vote(DeviceKind.ACCESS_POINT, 15)

        device.wsd?.let {
            if (it.isCamera) vote(DeviceKind.CAMERA, 60)
            if (it.isPrinter) vote(DeviceKind.PRINTER, 50)
            if (it.isComputer) vote(DeviceKind.COMPUTER, 40)
        }
        for (upnp in device.upnp) {
            when (upnp.deviceType) {
                "InternetGatewayDevice", "WANDevice" -> vote(DeviceKind.ROUTER, 45)
                "WLANAccessPointDevice" -> vote(DeviceKind.ACCESS_POINT, 50)
                "MediaRenderer" -> vote(DeviceKind.TV, 20)
                "MediaServer" -> vote(DeviceKind.STORAGE, 12)
                "Printer" -> vote(DeviceKind.PRINTER, 50)
                "ZonePlayer" -> vote(DeviceKind.SPEAKER, 60)
                "dial" -> vote(DeviceKind.STREAMER, 25)
            }
        }

        val words = buildString {
            append(device.names.joinToString(" ")).append(' ').append(device.model).append(' ').append(device.vendor.orEmpty()).append(' ')
            append(device.snmp?.description.orEmpty()).append(' ').append(device.dnsName).append(' ').append(device.mdnsName).append(' ')
            device.upnp.forEach { append(it.manufacturer).append(' ').append(it.modelDescription).append(' ').append(it.friendlyName).append(' ') }
            device.ports.forEach { result -> result.service?.let { append(it.product).append(' ').append(it.detail).append(' ') } }
        }.lowercase()
        for ((pattern, kind, weight) in wordRules) if (pattern.containsMatchIn(words)) vote(kind, weight)
        if (device.hasPrivateMac && open.isEmpty()) vote(DeviceKind.PHONE, 12)
        if (device.isSelf) vote(DeviceKind.PHONE, 200)

        val best = scores.maxByOrNull { it.value }?.takeIf { it.value >= 10 }?.key
        return best ?: device.remembered?.kind ?: DeviceKind.UNKNOWN
    }

    private val television = Regex("""\b(tv|bravia|set.?top|stb|android tv|google tv)\b""", RegexOption.IGNORE_CASE)

    private val wordRules = listOf(
        Triple(Regex("""iphone|ipad|\bpixel\b|galaxy|oneplus|redmi|\bpoco\b|\bvivo\b|\boppo\b|realme|\bandroid(?!.?tv)|motorola|\bhonor\b"""), DeviceKind.PHONE, 35),
        Triple(Regex("""macbook|imac|\bmac ?mini|desktop|laptop|thinkpad|\blenovo\b|\bdell\b|windows|asustek|micro-star|gigabyte|\bintel\b|\bliteon\b|azurewave|workstation"""), DeviceKind.COMPUTER, 20),
        Triple(Regex("""printer|laserjet|officejet|deskjet|envy|\bepson|\bcanon\b|brother|kyocera|lexmark|xerox|ricoh"""), DeviceKind.PRINTER, 35),
        Triple(Regex("""android ?tv|google ?tv|bravia|\bsmart ?tv|\b\[tv]|webos|tizen|\bvizio\b|hisense|\btcl\b|\bqled|\boled"""), DeviceKind.TV, 40),
        Triple(Regex("""chromecast|\broku\b|fire ?tv|\baftt|apple ?tv|mi ?box|nvidia shield"""), DeviceKind.STREAMER, 45),
        Triple(Regex("""sonos|\bbose\b|homepod|\becho\b|google home|nest (mini|audio)|soundbar|harman|denon|yamaha"""), DeviceKind.SPEAKER, 40),
        Triple(Regex("""camera|hikvision|dahua|ezviz|\breolink|\bwyze|\barlo\b|\bring\b|ipcam|webcam|\bnvr\b|\bdvr\b|onvif|cp ?plus"""), DeviceKind.CAMERA, 40),
        Triple(Regex("""playstation|\bps[45]\b|xbox|nintendo|sony interactive"""), DeviceKind.CONSOLE, 50),
        Triple(Regex("""synology|\bqnap|diskstation|truenas|freenas|\bunraid|western digital|my ?cloud|netapp|\bnas\b"""), DeviceKind.STORAGE, 40),
        Triple(Regex("""\brouter\b|mikrotik|openwrt|dd-wrt|\btp-link|netgear|d-link|zyxel|\bzte\b|gateway|\btenda\b|\blinksys|eero|fritz!?box|gpon|\bont\b|keenetic|arris|sagemcom|technicolor"""), DeviceKind.ROUTER, 15),
        Triple(Regex("""ubiquiti|\bunifi|aruba|ruckus|cambium|access point|aironet|\bmeraki"""), DeviceKind.ACCESS_POINT, 25),
        Triple(Regex("""smart ?(bulb|light|lamp)|\blifx|yeelight|philips lighting|signify|\bwiz\b"""), DeviceKind.LIGHT, 40),
        Triple(Regex("""smart ?(plug|socket)"""), DeviceKind.PLUG, 40),
        Triple(Regex("""espressif|tuya|shelly|sonoff|\bhue\b|xiaomi.*(home|light)|smart ?switch|\btasmota|wled|kasa|\btapo\b|thermostat|nest\b|ecobee|aqara|itead|home ?assistant"""), DeviceKind.SMART_HOME, 35),
        Triple(Regex("""yealink|grandstream|polycom|snom|\bvoip|sip-t\d"""), DeviceKind.PHONE_VOIP, 45),
        Triple(Regex("""proxmox|vmware|ubuntu|debian|centos|raspberry|supermicro|\besxi|\bserver\b"""), DeviceKind.SERVER, 15),
    )

    /** Android's API levels, which debugging announcements give in place of a version. */
    private val androidVersions = mapOf(26 to "8.0", 27 to "8.1", 28 to "9", 29 to "10", 30 to "11", 31 to "12", 32 to "12L", 33 to "13", 34 to "14", 35 to "15", 36 to "16")

    /** Texts that name the system for certain, with the version where they have one. */
    private val versioned = listOf(
        Regex("""\bAndroid[ /](\d+(?:\.\d+){0,2})""", RegexOption.IGNORE_CASE) to "Android",
        Regex("""\bRouterOS v?([\d.]+)""") to "MikroTik RouterOS",
        Regex("""\bOpenWrt[ /]?([\d.]+)?""", RegexOption.IGNORE_CASE) to "OpenWrt",
        Regex("""\bUbuntu[ -]?([\d.]+)?""") to "Ubuntu Linux",
        Regex("""\bDebian[ -]?([\d]+)?""") to "Debian Linux",
        Regex("""\bRaspbian""") to "Raspberry Pi OS",
        Regex("""\bFreeBSD[ /]?([\d.]+)?""") to "FreeBSD",
        Regex("""\bweb ?OS(?:TV)?[ /]?([\d.]+)?""", RegexOption.IGNORE_CASE) to "LG webOS",
        Regex("""\bTizen[ /]?([\d.]+)?""") to "Samsung Tizen",
        Regex("""\bRoku[ /]?([\d.]+)?""") to "Roku OS",
        Regex("""\bSynology|\bDSM[ /]?([\d.]+)?""") to "Synology DSM",
        Regex("""\bCisco IOS[^,]*, Version ([\w.()]+)|\bCisco IOS""") to "Cisco IOS",
    )

    private fun os(device: LanDevice): String {
        if (device.apiOs.isNotEmpty()) return device.apiOs
        device.smb?.osVersion?.takeIf { it.isNotEmpty() }?.let { return Smb.osName(it) }
        for (service in device.services) {
            service.txt["api"]?.toIntOrNull()?.let { api -> androidVersions[api] }?.let { return "Android $it" }
            val apple = service.txt["model"] ?: service.txt["rpMd"] ?: service.txt["am"]
            val version = service.txt["osvers"].orEmpty()
            when {
                apple == null -> Unit
                apple.startsWith("AppleTV") -> return "tvOS $version".trim()
                apple.startsWith("AudioAccessory") -> return "HomePod software $version".trim()
                apple.startsWith("Mac") || apple.startsWith("iMac") -> return "macOS $version".trim()
                apple.startsWith("iPhone") -> return "iOS $version".trim()
                apple.startsWith("iPad") -> return "iPadOS $version".trim()
            }
        }
        val text = listOf(device.snmp?.description.orEmpty(), device.ports.joinToString(" ") { "${it.service?.product.orEmpty()} ${it.service?.detail.orEmpty()} ${it.service?.banner.orEmpty()}" }, device.upnp.joinToString(" ") { it.server }, device.model, device.names.joinToString(" ")).joinToString(" ")
        for ((pattern, name) in versioned) pattern.find(text)?.let { match -> return listOf(name, match.groupValues.getOrNull(1).orEmpty()).filter { it.isNotEmpty() }.joinToString(" ") }
        val types = device.services.map { it.typeName }
        return when {
            text.contains("iPhone") -> "iOS"
            text.contains("iPad") -> "iPadOS"
            text.contains("MacBook") || text.contains("iMac") -> "macOS"
            device.ports.any { it.port == 62078 } || "apple-mobdev2" in types -> "iOS or iPadOS"
            device.product != null || "androidtvremote2" in types || text.contains("Android", ignoreCase = true) -> "Android"
            "FC9F5ED42C8A" in types && device.kind != DeviceKind.COMPUTER -> "Android"
            text.contains("Chromecast") -> "Google Cast"
            text.contains("Windows") || text.contains("Microsoft") || device.wsd?.isComputer == true -> "Windows"
            else -> Regex("""Linux[ /]?([\d.]+)?""").find(text)?.value?.replace('/', ' ')?.trim() ?: device.remembered?.os?.takeIf { it.isNotEmpty() } ?: guess(device)
        }
    }

    /** Every system starts from a fixed hop limit, so the value that arrives hints at which one it is. */
    private fun guess(device: LanDevice): String = when {
        device.ttl == null || device.smart != null -> ""
        device.ttl in 65..128 -> "Probably Windows"
        device.ttl > 128 -> "Probably an embedded or network system"
        else -> "Probably Linux, Android or Apple"
    }
}
