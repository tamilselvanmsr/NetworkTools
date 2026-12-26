package io.github.tamilselvanmsr.networktools.core.lan

import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.net.MdnsService
import io.github.tamilselvanmsr.networktools.core.net.NetBios
import io.github.tamilselvanmsr.networktools.core.net.Smb
import io.github.tamilselvanmsr.networktools.core.net.Snmp
import io.github.tamilselvanmsr.networktools.core.net.UpnpDevice
import io.github.tamilselvanmsr.networktools.core.net.WsDiscovery
import io.github.tamilselvanmsr.networktools.core.scan.PortResult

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
    SMART_HOME("Smart home"),
    PHONE_VOIP("VoIP phone"),
    UNKNOWN("Unknown type"),
}

data class LanDevice(
    val ip: String,
    val mac: String? = null,
    val vendor: String? = null,
    val rttMs: Double? = null,
    val ttl: Int? = null,
    val isGateway: Boolean = false,
    val isSelf: Boolean = false,
    /** Every way this device gave itself away, in the order it happened. */
    val foundBy: Set<String> = emptySet(),
    val dnsName: String = "",
    val mdnsName: String = "",
    /** Name, model and OS reported by the device's own info page, where it has one. */
    val apiName: String = "",
    val apiModel: String = "",
    val ports: List<PortResult> = emptyList(),
    val services: List<MdnsService> = emptyList(),
    val upnp: List<UpnpDevice> = emptyList(),
    val netbios: NetBios.Result? = null,
    val smb: Smb.Info? = null,
    val snmp: Snmp.SystemInfo? = null,
    val wsd: WsDiscovery.Reply? = null,
    val kind: DeviceKind = DeviceKind.UNKNOWN,
    val os: String = "",
) {
    val hasPrivateMac: Boolean get() = mac != null && vendor == null && Mac.isRandomized(mac)

    val model: String
        get() = listOf(
            apiModel,
            upnp.firstNotNullOfOrNull { device -> device.model.takeIf { it.isNotEmpty() }?.let { if (it.contains(device.manufacturer, ignoreCase = true)) it else "${device.manufacturer} $it".trim() } }.orEmpty(),
            services.firstNotNullOfOrNull { service -> listOf("md", "model", "ty", "am", "rpMd", "modelid").firstNotNullOfOrNull { service.txt[it]?.takeIf(String::isNotBlank) } }.orEmpty(),
            wsd?.hardware.orEmpty(),
        ).firstOrNull { it.isNotBlank() }.orEmpty()

    /** The most human name available. */
    val name: String
        get() = listOf(
            apiName,
            services.firstNotNullOfOrNull { service -> service.txt["fn"]?.takeIf(String::isNotBlank) }.orEmpty(),
            upnp.firstOrNull { it.friendlyName.isNotBlank() && !it.friendlyName.contains(ip) }?.friendlyName.orEmpty(),
            services.firstOrNull { service -> friendlyTypes.any { service.type.startsWith(it) } }?.label?.substringAfter('@').orEmpty(),
            mdnsName.takeUnless { looksGenerated(it) }.orEmpty(),
            netbios?.name.orEmpty(),
            smb?.computer.orEmpty(),
            snmp?.name.orEmpty(),
            dnsName.substringBefore('.').takeUnless { looksGenerated(it) || it.equals("_gateway", ignoreCase = true) }.orEmpty(),
            wsd?.name.orEmpty(),
            model,
            mdnsName,
            ports.firstNotNullOfOrNull { result -> result.service?.takeIf { it.name.startsWith("http") && !it.detail.startsWith("→") }?.detail?.takeIf(String::isNotBlank) }.orEmpty(),
        ).firstOrNull { it.isNotBlank() } ?: when {
            isGateway -> "Router"
            vendor != null -> "$vendor device"
            kind != DeviceKind.UNKNOWN -> kind.label
            else -> "Unnamed device"
        }

    private fun looksGenerated(name: String) = Regex("""^[0-9a-fA-F-]{16,}$|^(ip-)?\d+([-.]\d+){3}""").containsMatchIn(name)

    companion object {
        private val friendlyTypes = listOf("_airplay.", "_raop.", "_companion-link.", "_device-info.", "_smb.", "_ipp.", "_ipps.", "_printer.", "_hap.", "_androidtvremote2.", "_spotify-connect.", "_sonos.", "_workstation.", "_plexmediasvr.", "_home-assistant.", "_esphomelib.", "_wled.")
    }
}

/** Guesses what a device is from everything it has said about itself, weighing the clearest evidence most. */
object DeviceClassifier {
    fun classify(device: LanDevice): LanDevice = device.copy(kind = kind(device), os = os(device))

    private fun kind(device: LanDevice): DeviceKind {
        val scores = HashMap<DeviceKind, Int>()
        fun vote(kind: DeviceKind, weight: Int) {
            scores[kind] = (scores[kind] ?: 0) + weight
        }

        if (device.isGateway) vote(DeviceKind.ROUTER, 100)
        val types = device.services.map { it.type }
        fun offers(vararg names: String) = names.any { name -> types.any { it.startsWith("$name.") } }
        if (offers("_ipp", "_ipps", "_printer", "_pdl-datastream", "_scanner", "_uscan")) vote(DeviceKind.PRINTER, 60)
        if (offers("_androidtvremote2", "_viziocast", "_philipstv_rpc")) vote(DeviceKind.TV, 50)
        if (offers("_googlecast")) vote(DeviceKind.STREAMER, 35)
        if (offers("_sonos", "_spotify-connect")) vote(DeviceKind.SPEAKER, 35)
        if (offers("_apple-mobdev2")) vote(DeviceKind.PHONE, 50)
        if (offers("_companion-link")) vote(DeviceKind.PHONE, 5)
        if (offers("_hap", "_hue", "_esphomelib", "_shelly", "_miio", "_matter", "_matterc", "_meshcop", "_wled", "_tuya", "_home-assistant")) vote(DeviceKind.SMART_HOME, 45)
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
            append(device.name).append(' ').append(device.model).append(' ').append(device.vendor.orEmpty()).append(' ')
            append(device.snmp?.description.orEmpty()).append(' ').append(device.dnsName).append(' ').append(device.mdnsName).append(' ')
            device.upnp.forEach { append(it.manufacturer).append(' ').append(it.modelDescription).append(' ').append(it.friendlyName).append(' ') }
            device.ports.forEach { result -> result.service?.let { append(it.product).append(' ').append(it.detail).append(' ') } }
        }.lowercase()
        for ((pattern, kind, weight) in wordRules) if (pattern.containsMatchIn(words)) vote(kind, weight)
        if (device.hasPrivateMac && open.isEmpty()) vote(DeviceKind.PHONE, 12)
        if (device.isSelf) vote(DeviceKind.PHONE, 200)

        val best = scores.maxByOrNull { it.value } ?: return DeviceKind.UNKNOWN
        return if (best.value >= 10) best.key else DeviceKind.UNKNOWN
    }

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
        Triple(Regex("""espressif|tuya|shelly|sonoff|\bhue\b|philips lighting|signify|\blifx|yeelight|xiaomi.*(home|light)|smart ?(plug|bulb|switch)|\btasmota|wled|kasa|\btapo\b|thermostat|nest\b|ecobee|aqara|itead|home ?assistant"""), DeviceKind.SMART_HOME, 35),
        Triple(Regex("""yealink|grandstream|polycom|snom|\bvoip|sip-t\d"""), DeviceKind.PHONE_VOIP, 45),
        Triple(Regex("""proxmox|vmware|ubuntu|debian|centos|raspberry|supermicro|\besxi|\bserver\b"""), DeviceKind.SERVER, 15),
    )

    private fun os(device: LanDevice): String {
        device.smb?.osVersion?.takeIf { it.isNotEmpty() }?.let { return io.github.tamilselvanmsr.networktools.core.net.Smb.osName(it) }
        val text = (device.snmp?.description.orEmpty() + " " + device.ports.joinToString(" ") { "${it.service?.product.orEmpty()} ${it.service?.detail.orEmpty()}" } + " " + device.upnp.joinToString(" ") { it.server } + " " + device.model + " " + device.name)
        val known = listOf(
            "RouterOS" to "MikroTik RouterOS", "OpenWrt" to "OpenWrt", "Ubuntu" to "Ubuntu Linux", "Debian" to "Debian Linux", "Raspbian" to "Raspberry Pi OS", "FreeBSD" to "FreeBSD",
            "webOS" to "LG webOS", "Tizen" to "Samsung Tizen", "Roku" to "Roku OS", "Synology" to "Synology DSM", "iPhone" to "iOS", "iPad" to "iPadOS", "MacBook" to "macOS",
            "iMac" to "macOS", "Android" to "Android", "Chromecast" to "Google Cast", "Windows" to "Windows", "Microsoft" to "Windows", "Cisco IOS" to "Cisco IOS",
        )
        known.firstOrNull { text.contains(it.first, ignoreCase = true) }?.let { return it.second }
        if (device.ports.any { it.port == 62078 }) return "iOS or iPadOS"
        Regex("""Linux[ /]?([\d.]+)?""").find(text)?.let { return it.value.replace('/', ' ').trim() }
        // Every system starts from a fixed hop limit, so the value that arrives hints at which one it is.
        return when (device.ttl) {
            null -> ""
            in 65..128 -> "Probably Windows"
            in 129..255 -> "Probably network equipment"
            else -> "Probably Linux, Android or Apple"
        }
    }
}
