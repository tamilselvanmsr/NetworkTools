package io.github.tamilselvanmsr.networktools.core.lan

import io.github.tamilselvanmsr.networktools.core.net.AppleModels
import io.github.tamilselvanmsr.networktools.core.net.MdnsService
import io.github.tamilselvanmsr.networktools.core.net.Smb
import io.github.tamilselvanmsr.networktools.core.net.SmartKind
import io.github.tamilselvanmsr.networktools.core.scan.Protocol

/**
 * One reason to take a device for something.
 *
 * @param weight 10 is a faint hint, 40 convinces, 100 leaves no doubt
 * @param text the reason in a sentence for people
 * @param type a more exact word than the kind has, such as "Mac" or "Tablet"
 * @param isExact whether [type] comes from a model or a name instead of a guess by what is open
 */
data class Clue(val kind: DeviceKind, val weight: Int, val text: String, val type: String = "", val isExact: Boolean = false)

/** Gathers what speaks for each kind of device: ports and services of this look and of earlier ones, models, names and makers. */
object Evidence {
    /** From here on, a kind is no longer a guess. */
    const val CONVINCING = 40
    const val MAC = "Mac"
    const val WINDOWS = "Windows PC"
    const val APPLE_PHONE = "iPhone or iPad"
    const val TABLET = "Tablet"

    fun of(device: LanDevice): List<Clue> = Collector(device).apply { collect() }.clues

    private class Collector(private val device: LanDevice) {
        val clues = mutableListOf<Clue>()
        private val earlier = device.remembered?.services.orEmpty().filter { it.protocol == Protocol.TCP }
        private val open = device.ports.mapTo(HashSet()) { it.port } + earlier.map { it.port }
        private val types = device.services.map { it.type }

        /** Software by port: what is there now, or else what was there before. */
        private val software = earlier.associate { it.port to it.software } + device.ports.mapNotNull { result -> result.service?.let { result.port to it.product } }

        private fun add(kind: DeviceKind, weight: Int, text: String, type: String = "", isExact: Boolean = false) {
            clues += Clue(kind, weight, text, type, isExact)
        }

        private fun isOpen(vararg ports: Int) = ports.any { it in open }
        private fun offers(vararg names: String) = names.any { name -> types.any { it.startsWith("$name.") } }

        /** Nothing has said what is behind the port, so it is what the port is for. */
        private val isAirPlayPort = (device.ports.firstOrNull { it.port == 7000 }?.let { it.service?.name ?: "airplay" } ?: earlier.firstOrNull { it.port == 7000 }?.name) == "airplay"
        private val airTunes = software.values.any { it.startsWith("AirTunes") }
        private val takesAirPlay = device.airplay != null || airTunes || offers("_airplay") || isAirPlayPort

        fun collect() {
            standing()
            models()
            announcements()
            computers()
            ports()
            descriptions()
            words()
            if (device.hasPrivateMac) {
                if (device.ttl in 65..128) add(DeviceKind.COMPUTER, 15, "Its replies arrive with a hop limit of ${device.ttl}, and Windows starts at 128", WINDOWS)
                else if (open.isEmpty()) add(DeviceKind.PHONE, 12, "It made up its MAC address and keeps every port closed, as phones do")
            }
        }

        private fun standing() {
            if (device.isSelf) add(DeviceKind.PHONE, 400, "It is this phone")
            if (device.isGateway) add(DeviceKind.ROUTER, 200, "It is this network's way to the internet")
            if (device.role == ScanPlan.ROUTER) add(DeviceKind.ROUTER, 100, "The way to the internet goes through it")
            if (device.role == ScanPlan.DNS) add(DeviceKind.SERVER, 60, "It answers this connection's DNS questions")
            if (!device.isGateway && device.wifi != null) add(DeviceKind.ACCESS_POINT, 80, "Its MAC address is next to the one that the Wi-Fi comes from")
        }

        private fun models() {
            device.product?.let { product ->
                val isTv = television.containsMatchIn(product.name)
                add(if (isTv) DeviceKind.TV else DeviceKind.PHONE, 60, "The model code ${product.code} is sold as ${product.name}", if (isTv) "" else if (tablet.containsMatchIn(product.name)) TABLET else "Phone", isExact = true)
            }
            val apple = device.appleModel
            val type = AppleModels.typeOf(apple).orEmpty()
            when (AppleModels.family(apple)) {
                AppleModels.Family.MAC -> add(DeviceKind.COMPUTER, 90, "It gives its model as $apple, which is a $type", type, isExact = true)
                AppleModels.Family.IPHONE, AppleModels.Family.IPAD -> add(DeviceKind.PHONE, 90, "It gives its model as $apple", type, isExact = true)
                AppleModels.Family.TV -> add(DeviceKind.STREAMER, 90, "It gives its model as $apple, which is an Apple TV", type, isExact = true)
                AppleModels.Family.SPEAKER -> add(DeviceKind.SPEAKER, 90, "It gives its model as $apple, which is a HomePod", type, isExact = true)
                else -> Unit
            }
            device.smart?.let {
                val kind = when (it.kind) {
                    SmartKind.LIGHT -> DeviceKind.LIGHT
                    SmartKind.PLUG -> DeviceKind.PLUG
                    SmartKind.OTHER -> DeviceKind.SMART_HOME
                }
                add(kind, 120, "It answers in the language of ${it.brand} devices")
            }
            device.ubiquiti?.let {
                if (it.isAccessPoint) add(DeviceKind.ACCESS_POINT, 80, "It says that it is a Ubiquiti ${it.model}")
                if (it.isCamera) add(DeviceKind.CAMERA, 80, "It says that it is a Ubiquiti ${it.model}")
            }
        }

        private fun announcements() {
            QuickShare.kindOf(device.services)?.let { add(it, 45, "It offers itself for Quick Share as a ${if (it == DeviceKind.COMPUTER) "computer" else "phone or tablet"}") }
            val queues = device.services.filter { it.typeName in PrintQueues.types }
            val (shared, others) = queues.partition { it in PrintQueues.shared(device.services) }
            if (shared.isNotEmpty()) add(DeviceKind.COMPUTER, 25, "It shares a printer that is connected to it")
            val isRealPrinter = others.any { service -> service.txt["rp"].orEmpty().let { it.isNotEmpty() && !it.startsWith("printers/") } } || offers("_pdl-datastream", "_scanner", "_uscan", "_uscans")
            // A queue without its details may still turn out to be a shared one.
            if (isRealPrinter) add(DeviceKind.PRINTER, 60, "It announces itself as a printer or scanner")
            else if (others.any { it.port > 0 }) add(DeviceKind.PRINTER, if (isLikeComputer) 15 else 45, "It offers to print")
            if (offers("_androidtvremote2", "_viziocast", "_philipstv_rpc", "_philipstv_s_rpc")) add(DeviceKind.TV, 50, "It takes orders from TV remote apps")
            if (offers("_googlecast")) add(DeviceKind.STREAMER, 35, "It offers Google Cast")
            if (offers("_sonos", "_spotify-connect")) add(DeviceKind.SPEAKER, 35, "It offers to play music")
            if (offers("_apple-mobdev2")) add(DeviceKind.PHONE, 60, "It offers Wi-Fi sync, as iPhones and iPads do", APPLE_PHONE)
            if (offers("_remotepairing")) add(DeviceKind.PHONE, 40, "It offers pairing for app developers, as iPhones and iPads do", APPLE_PHONE)
            if (offers("_companion-link")) add(DeviceKind.PHONE, 5, "It offers Apple's link between devices")
            if (offers("_hap", "_hue", "_esphomelib", "_shelly", "_miio", "_matter", "_matterc", "_meshcop", "_wled", "_tuya", "_ewelink", "_home-assistant")) add(DeviceKind.SMART_HOME, 45, "It announces a smart home service")
            if (offers("_axis-video", "_rtsp")) add(DeviceKind.CAMERA, 45, "It announces a video stream")
            if (offers("_workstation", "_rfb", "_sftp-ssh")) add(DeviceKind.COMPUTER, 20, "It announces a service that computers have")
            if (offers("_afpovertcp", "_nfs", "_plexmediasvr", "_adisk")) add(DeviceKind.STORAGE, 20, "It announces shared files or media")
            if (offers("_adb", "_adb-tls-connect")) add(DeviceKind.PHONE, 20, "It offers Android debugging")
        }

        private val isLikeComputer: Boolean get() = isOpen(22, 88, 445, 548, 3283, 3389, 5900) || takesAirPlay

        private fun computers() {
            val windows = isOpen(135, 5357, 7680)
            if (software.values.any { it.contains(APPLE_SCREEN) }) add(DeviceKind.COMPUTER, 60, "Its screen sharing speaks the version that only Apple's does", MAC)
            if (isOpen(3283)) add(DeviceKind.COMPUTER, 50, "Apple Remote Desktop is on (port 3283)", MAC)
            if (isOpen(88) && isOpen(22, 445, 548, 5900) && !windows && !isOpen(389)) add(DeviceKind.COMPUTER, 40, "Port 88 is open next to file or screen sharing, as on a Mac", MAC)
            if (takesAirPlay) when {
                isOpen(22, 445, 548, 3283, 5900) -> add(DeviceKind.COMPUTER, 40, "It takes AirPlay and also offers ${listOfNotNull("SSH".takeIf { isOpen(22) }, "screen sharing".takeIf { isOpen(5900, 3283) }, "file sharing".takeIf { isOpen(445, 548) }).joinToString(" and ")}, as only a Mac does", MAC)
                // Apple TVs and iPhones share the port for pairing, but only one of them can be played to.
                isOpen(62078) -> add(DeviceKind.STREAMER, 70, "It takes AirPlay and can be paired, as an Apple TV", "Apple TV")
                device.hasPrivateMac -> add(DeviceKind.COMPUTER, 25, "It takes AirPlay and made up its MAC address, which Macs do and TVs do not", MAC)
                else -> add(DeviceKind.STREAMER, 10, "It takes AirPlay")
            }
            if (isOpen(5900)) add(DeviceKind.COMPUTER, 20, "Its screen can be shared (VNC, port 5900)")
            if (isOpen(22)) {
                add(DeviceKind.SERVER, 10, "It takes SSH logins")
                add(DeviceKind.COMPUTER, 8, "It takes SSH logins")
            }
            if (isOpen(445)) add(DeviceKind.COMPUTER, 10, "It shares files as Windows does (port 445)")
            if (isOpen(135, 7680)) add(DeviceKind.COMPUTER, 35, "It has ports open that only Windows uses (135 or 7680)", WINDOWS)
            if (isOpen(5357)) add(DeviceKind.COMPUTER, 25, "It answers to Windows device discovery (port 5357)", WINDOWS)
            if (isOpen(3389)) add(DeviceKind.COMPUTER, 30, "It takes Remote Desktop (port 3389)", WINDOWS)
            device.smb?.let { if (Smb.osName(it.osVersion).startsWith("Windows")) add(DeviceKind.COMPUTER, 35, "Its file sharing is that of Windows", WINDOWS) }
            if (software.values.any { it.startsWith("CUPS") }) add(DeviceKind.COMPUTER, 15, "It runs CUPS, with which computers print")
        }

        private fun ports() {
            if (isOpen(9100, 515)) add(DeviceKind.PRINTER, 45, "It takes print jobs straight from the network (port ${if (9100 in open) 9100 else 515})")
            if (isOpen(631) && !isLikeComputer) add(DeviceKind.PRINTER, 15, "It takes print jobs (port 631)")
            if (isOpen(62078) && !takesAirPlay) add(DeviceKind.PHONE, 60, "The port for pairing iPhones and iPads is open (62078)", APPLE_PHONE)
            if (isOpen(554, 34567, 37777)) add(DeviceKind.CAMERA, 30, "It has a port for video streams open")
            if (isOpen(8009)) add(DeviceKind.STREAMER, 25, "It has the port of Google Cast open (8009)")
            if (isOpen(6466, 9197) || 8001 in open && 8002 in open) add(DeviceKind.TV, 45, "It has a port open that only TVs use")
            if (isOpen(8060)) add(DeviceKind.STREAMER, 40, "It has the port of Roku open (8060)")
            if (isOpen(1400)) add(DeviceKind.SPEAKER, 50, "It has the port of Sonos open (1400)")
            if (isOpen(6668, 9999, 55443, 6053, 8123)) add(DeviceKind.SMART_HOME, 40, "It has a port open that smart home devices use")
            if (isOpen(5060)) add(DeviceKind.PHONE_VOIP, 25, "It has the port for internet calls open (5060)")
            if (isOpen(8291, 7547, 53)) add(DeviceKind.ROUTER, 20, "It has a port open that routers use")
            if (isOpen(3306, 5432, 6379, 8006)) add(DeviceKind.SERVER, 25, "It runs a database or virtual machines")
            if (isOpen(389) && isOpen(88)) add(DeviceKind.SERVER, 60, "It manages the logins of a network (ports 88 and 389)")
            if (5000 in open && 5001 in open || 32400 in open) add(DeviceKind.STORAGE, 25, "It has ports open that storage boxes use")
            if (isOpen(10001)) add(DeviceKind.ACCESS_POINT, 15, "It has the port of Ubiquiti's access points open (10001)")
        }

        private fun descriptions() {
            device.wsd?.let {
                if (it.isCamera) add(DeviceKind.CAMERA, 60, "It answers as a network camera (ONVIF)")
                if (it.isPrinter) add(DeviceKind.PRINTER, 50, "It tells Windows that it is a printer or scanner")
                if (it.isComputer) add(DeviceKind.COMPUTER, 40, "It tells Windows that it is a computer", WINDOWS)
            }
            for (type in device.upnp.map { it.deviceType }.distinct()) when (type) {
                "InternetGatewayDevice", "WANDevice" -> add(DeviceKind.ROUTER, 45, "Over UPnP it calls itself a router")
                "WLANAccessPointDevice" -> add(DeviceKind.ACCESS_POINT, 50, "Over UPnP it calls itself an access point")
                "MediaRenderer" -> add(DeviceKind.TV, 20, "Over UPnP it plays videos or music")
                "MediaServer" -> add(DeviceKind.STORAGE, 12, "Over UPnP it offers videos or music")
                "Printer" -> add(DeviceKind.PRINTER, 50, "Over UPnP it calls itself a printer")
                "ZonePlayer" -> add(DeviceKind.SPEAKER, 60, "Over UPnP it calls itself a Sonos player")
                "dial" -> add(DeviceKind.STREAMER, 25, "It can be told to start a video app")
            }
        }

        private fun words() {
            val names = device.names.joinToString(" ").replace('_', ' ')
            for (rule in nameRules) rule.pattern.find(names)?.let { match -> add(rule.kind, rule.weight, "It is called “${around(names, match.range)}”", rule.type, isExact = true) }
            val words = buildString {
                append(names).append(' ').append(device.model).append(' ').append(device.vendor.orEmpty()).append(' ')
                append(device.snmp?.description.orEmpty()).append(' ').append(device.dnsName).append(' ').append(device.mdnsName).append(' ')
                device.upnp.forEach { append(it.manufacturer).append(' ').append(it.modelDescription).append(' ').append(it.friendlyName).append(' ') }
                device.ports.forEach { result -> result.service?.let { append(it.product).append(' ').append(it.detail).append(' ') } }
            }.lowercase()
            for ((pattern, kind, weight) in wordRules) pattern.find(words)?.let { add(kind, weight, "Its name, model or maker contains “${it.value.trim()}”") }
        }

        /** The words around a find, so that people see where it is from. */
        private fun around(text: String, range: IntRange): String {
            val from = text.lastIndexOf(' ', range.first).let { if (it < 0) 0 else it + 1 }
            val to = text.indexOf(' ', range.last).let { if (it < 0) text.length else it }
            return text.substring(from, to).take(40)
        }
    }

    /** How Apple's screen sharing gives its version. No other VNC server is known to do so. */
    private const val APPLE_SCREEN = "Protocol 3.889"

    private class NameRule(pattern: String, val kind: DeviceKind, val weight: Int, val type: String) {
        val pattern = Regex(pattern, RegexOption.IGNORE_CASE)
    }

    private val nameRules = listOf(
        NameRule("""macbook[- ]?air""", DeviceKind.COMPUTER, 50, "MacBook Air"),
        NameRule("""macbook[- ]?pro""", DeviceKind.COMPUTER, 50, "MacBook Pro"),
        NameRule("""macbook(?![- ]?(air|pro))""", DeviceKind.COMPUTER, 50, "MacBook"),
        NameRule("""\bimac\b""", DeviceKind.COMPUTER, 50, "iMac"),
        NameRule("""\bmac[- ]?mini\b""", DeviceKind.COMPUTER, 50, "Mac mini"),
        NameRule("""\bmac[- ]?studio\b""", DeviceKind.COMPUTER, 50, "Mac Studio"),
        NameRule("""\b(desktop|laptop)-[a-z0-9]{5,}\b""", DeviceKind.COMPUTER, 40, WINDOWS),
        NameRule("""\biphone""", DeviceKind.PHONE, 50, "iPhone"),
        NameRule("""\bipad""", DeviceKind.PHONE, 50, "iPad"),
        NameRule("""\btab(let)?\b|\btab[- ]?[a-z]?\d|\bpad\b|\b(mate|media)pad\b""", DeviceKind.PHONE, 35, TABLET),
    )

    private val tablet = Regex("""\b(tab|tablet|pad|\w+pad|tab\w?\d+)\b""", RegexOption.IGNORE_CASE)
    private val television = Regex("""\b(tv|bravia|set.?top|stb|android tv|google tv)\b""", RegexOption.IGNORE_CASE)

    private val wordRules = listOf(
        Triple(Regex("""\bpixel\b|galaxy|oneplus|redmi|\bpoco\b|\bvivo\b|\boppo\b|realme|\bandroid(?!.?tv)|motorola|\bhonor\b"""), DeviceKind.PHONE, 35),
        Triple(Regex("""desktop|laptop|thinkpad|\blenovo\b|\bdell\b|windows|asustek|micro-star|gigabyte|\bintel\b|\bliteon\b|azurewave|workstation"""), DeviceKind.COMPUTER, 20),
        Triple(Regex("""printer|laserjet|officejet|deskjet|envy|\bepson|\bcanon\b|brother|kyocera|lexmark|xerox|ricoh"""), DeviceKind.PRINTER, 35),
        Triple(Regex("""android ?tv|google ?tv|bravia|\bsmart ?tv|\b\[tv]|webos|tizen|\bvizio\b|hisense|\btcl\b|\bqled|\boled"""), DeviceKind.TV, 40),
        Triple(Regex("""chromecast|\broku\b|fire ?tv|\baftt|apple ?tv|mi ?box|nvidia shield"""), DeviceKind.STREAMER, 45),
        Triple(Regex("""sonos|\bbose\b|homepod|\becho\b|google home|nest (mini|audio)|soundbar|harman|denon|yamaha"""), DeviceKind.SPEAKER, 40),
        Triple(Regex("""camera|hikvision|dahua|ezviz|\breolink|\bwyze|\barlo\b|\bring\b|ipcam|webcam|\bnvr\b|\bdvr\b|onvif|cp ?plus"""), DeviceKind.CAMERA, 40),
        Triple(Regex("""playstation|\bps[45]\b|xbox|nintendo|sony interactive"""), DeviceKind.CONSOLE, 50),
        Triple(Regex("""synology|\bqnap|diskstation|truenas|freenas|\bunraid|western digital|my ?cloud|netapp|\bnas\b"""), DeviceKind.STORAGE, 50),
        Triple(Regex("""\brouter\b|mikrotik|openwrt|dd-wrt|\btp-link|netgear|d-link|zyxel|\bzte\b|gateway|\btenda\b|\blinksys|eero|fritz!?box|gpon|\bont\b|keenetic|arris|sagemcom|technicolor"""), DeviceKind.ROUTER, 15),
        Triple(Regex("""ubiquiti|\bunifi|aruba|ruckus|cambium|access point|aironet|\bmeraki"""), DeviceKind.ACCESS_POINT, 25),
        Triple(Regex("""smart ?(bulb|light|lamp)|\blifx|yeelight|philips lighting|signify|\bwiz\b"""), DeviceKind.LIGHT, 40),
        Triple(Regex("""smart ?(plug|socket)"""), DeviceKind.PLUG, 40),
        Triple(Regex("""espressif|tuya|shelly|sonoff|\bhue\b|xiaomi.*(home|light)|smart ?switch|\btasmota|wled|kasa|\btapo\b|thermostat|nest\b|ecobee|aqara|itead|home ?assistant"""), DeviceKind.SMART_HOME, 35),
        Triple(Regex("""yealink|grandstream|polycom|snom|\bvoip|sip-t\d"""), DeviceKind.PHONE_VOIP, 45),
        Triple(Regex("""proxmox|vmware|ubuntu|debian|centos|raspberry|supermicro|\besxi|\bserver\b"""), DeviceKind.SERVER, 15),
    )
}

/** Tells printers from computers that let others use the printer connected to them. */
object PrintQueues {
    val types = setOf("ipp", "ipps", "printer")

    /** Such a queue lies under "printers/" and often carries the state that CUPS adds. Its name is "HP LaserJet @ Asha's MacBook". */
    private fun isShared(service: MdnsService): Boolean = service.txt["rp"].orEmpty().let { path ->
        path.startsWith("printers/") || path.isEmpty() && (service.label.contains(" @ ") || "printer-state" in service.txt || "printer-type" in service.txt)
    }

    /** The queues among a device's services that belong to a computer. What they say about maker and model is about the printer behind it. */
    fun shared(services: List<MdnsService>): Set<MdnsService> {
        val queues = services.filter { it.typeName in types }
        val certain = queues.filter(::isShared)
        val names = certain.map { it.label }
        return queues.filterTo(HashSet()) { it in certain || it.txt["rp"].isNullOrEmpty() && it.label in names }
    }
}
