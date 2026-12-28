package io.github.tamilselvanmsr.networktools.core.lan

import io.github.tamilselvanmsr.networktools.core.net.AirPlay
import io.github.tamilselvanmsr.networktools.core.net.AppleModels
import io.github.tamilselvanmsr.networktools.core.net.Mac
import io.github.tamilselvanmsr.networktools.core.net.MdnsService
import io.github.tamilselvanmsr.networktools.core.net.NetBios
import io.github.tamilselvanmsr.networktools.core.net.Smb
import io.github.tamilselvanmsr.networktools.core.net.SmartDevice
import io.github.tamilselvanmsr.networktools.core.net.Snmp
import io.github.tamilselvanmsr.networktools.core.net.Ubiquiti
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

/** What somebody has put right by hand. It wins over everything that the app finds out. */
data class Correction(val name: String = "", /** Null leaves it to the app. */ val kind: DeviceKind? = null)

/** What earlier scans learnt about a device, for when it is offline or a quick look finds less. */
data class Remembered(
    val name: String = "",
    val aliases: List<String> = emptyList(),
    val manufacturer: String = "",
    val model: String = "",
    val kind: DeviceKind = DeviceKind.UNKNOWN,
    val os: String = "",
    val services: List<DeviceService> = emptyList(),
    /** How sure the app was of the kind, in the weights of [Clue]. */
    val strength: Int = 0,
    /** The more exact word for the kind, such as "Mac". */
    val type: String = "",
    val isGuess: Boolean = false,
    val clues: List<String> = emptyList(),
    /** Whose connection a router serves. */
    val provider: String = "",
    val attached: List<Attachment> = emptyList(),
    val correction: Correction? = null,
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
    val airplay: AirPlay.Info? = null,
    val ubiquiti: Ubiquiti.Reply? = null,
    /** The ports with which it powers others, if it is a switch that tells. */
    val powered: List<Snmp.PoweredPort> = emptyList(),
    /** What the Wi-Fi in use says about its box, if this is the box. */
    val wifi: WifiPoint? = null,
    /** The name of the Wi-Fi in use. Only the router has it. */
    val ssid: String = "",
    /** What hangs on this router. Null if nobody has looked. */
    val attached: List<Attachment>? = null,
    /** Whether a scan has asked it everything, and not just whether it is there. */
    val isScanned: Boolean = false,
    /** The phone or tablet that a model code in one of its names stands for. */
    val product: Product? = null,
    val remembered: Remembered? = null,
    val kind: DeviceKind = DeviceKind.UNKNOWN,
    val os: String = "",
    /** How sure the app is of the kind, in the weights of [Clue]. */
    val strength: Int = 0,
    /** The more exact word for the kind, such as "Mac". Empty if there is none. */
    val type: String = "",
    /** Whether [type], or the kind without it, is no more than likely. */
    val isGuess: Boolean = false,
    /** What speaks for the kind, in sentences. The best comes first. */
    val clues: List<String> = emptyList(),
) {
    val correction: Correction? get() = remembered?.correction

    /** The kind as exactly as the evidence allows: "MacBook Air", "Probably phone or tablet". */
    val typeLabel: String get() = type.ifEmpty { kind.label }.let { if (isGuess && kind != DeviceKind.UNKNOWN) "Probably ${if (it in brands || it.drop(1).any(Char::isUpperCase)) it else it.replaceFirstChar(Char::lowercase)}" else it }

    /** Whether it belongs to the network itself, so that its maker says more about it than its name. */
    private val isRouting: Boolean get() = isGateway || kind == DeviceKind.ROUTER || kind == DeviceKind.ACCESS_POINT

    /** Whose router it is. Empty for everything else. */
    val router: RouterIdentity by lazy(LazyThreadSafetyMode.PUBLICATION) { if (isRouting) RouterBrands.identify(this) else RouterIdentity() }

    /** What hangs on this router, as of now or of the last scan. */
    val attachments: List<Attachment> get() = attached ?: remembered?.attached.orEmpty()

    /** What it announces about itself, without the printers that it only shares. */
    private val own: List<MdnsService> by lazy(LazyThreadSafetyMode.PUBLICATION) { services - PrintQueues.shared(services) }

    /** Apple's code for it, such as "Mac16,12", or "". */
    val appleModel: String get() = (listOf(airplay?.model.orEmpty()) + own.flatMap { service -> listOf("model", "rpMd", "am").mapNotNull { service.txt[it] } }).firstOrNull { AppleModels.family(it) != null }.orEmpty()

    val hasPrivateMac: Boolean get() = mac != null && vendor == null && Mac.isRandomized(mac)

    /** Who made it, from what the device says. Falls back to the MAC address, which can name the chip maker instead. */
    val manufacturer: String
        get() = listOf(
            apiMaker, router.maker, product?.brand.orEmpty(), smart?.brand.orEmpty(), airplay?.manufacturer.orEmpty(), if (ubiquiti != null) "Ubiquiti" else "", upnp.firstOrNull { it.manufacturer.isNotBlank() }?.manufacturer.orEmpty(),
            if (appleModel.isNotEmpty() || own.any { it.typeName in appleTypes } || type in appleKinds) "Apple" else "",
            txt("manufacturer", "mf", "usb_MFG", "vendor"), remembered?.manufacturer.orEmpty(), vendor.orEmpty(),
        ).firstOrNull { it.isNotBlank() }.orEmpty()

    val model: String
        get() = listOf(
            product?.let { "${it.name} (${it.code})" }.orEmpty(),
            apiModel,
            smart?.model.orEmpty(),
            appleModel.let { code -> AppleModels.nameOf(code)?.let { "$it ($code)" } }.orEmpty(),
            airplay?.model.orEmpty(),
            ubiquiti?.model.orEmpty(),
            upnp.firstOrNull { it.model.isNotBlank() }?.model.orEmpty(),
            txt("md", "model", "ty", "am", "rpMd", "modelid", "usb_MDL"),
            wsd?.hardware.orEmpty(),
            wifi?.model.orEmpty(),
            remembered?.model.orEmpty(),
        ).firstOrNull { it.isNotBlank() }.orEmpty()

    private fun txt(vararg keys: String): String = keys.firstNotNullOfOrNull { key -> own.firstNotNullOfOrNull { it.txt[key]?.takeIf(String::isNotBlank) } }.orEmpty()

    /** Every name the device goes by, the most human first. */
    val names: List<String>
        get() = (
            listOf(apiName, smart?.name.orEmpty(), airplay?.name.orEmpty(), ubiquiti?.name.orEmpty()) +
                own.mapNotNull { it.txt["fn"] } +
                QuickShare.nameOf(services) +
                upnp.map { it.friendlyName }.filterNot { it.contains(ip) } +
                own.filter { service -> friendlyTypes.any { service.type.startsWith(it) } }.map { it.label.substringAfter('@') } +
                own.filter { it.typeName !in machineTypes }.map { it.label.substringAfter('@') } +
                listOf(mdnsName, netbios?.name.orEmpty(), smb?.computer.orEmpty(), snmp?.name.orEmpty(), if (role.isEmpty()) dnsName.substringBefore('.') else dnsName, wsd?.name.orEmpty())
            ).map { it.trim() }.filter { it.isNotEmpty() && !looksGenerated(it) && !it.equals("_gateway", ignoreCase = true) }.distinctBy { it.lowercase() }

    /** Its own name, or what it is sold as when its name is only a code. Null when it has told nobody. */
    val givenName: String?
        get() {
            val own = names.firstOrNull { !isGeneric(it) && !isOnlyAWord(it) }
            if (product != null && (own == null || own.contains(product.code, ignoreCase = true))) return product.name
            return own ?: remembered?.name?.takeIf { it.isNotEmpty() && !isOnlyAWord(it) }
        }

    /** Routers go by names such as "Unit" or "Airtel-CPE-0001", or by that of their model. Those say less than whose they are. */
    private fun isOnlyAWord(name: String): Boolean = isRouting && (RouterBrands.isNoName(name) || upnp.any { it.friendlyName.trim() == name && (RouterBrands.makerIn(name) != null || it.model.isNotEmpty() && name.contains(it.model, ignoreCase = true)) })

    /** The best title for it. */
    val name: String get() = correction?.name?.ifEmpty { null } ?: givenName ?: fallbackName

    private val fallbackName: String
        get() = when {
            smart != null -> smart.label
            isGateway && router.provider.isNotEmpty() -> "${router.provider} router"
            type in appleKinds && !isGuess && model.startsWith(type) -> model.replace(appleCode, "")
            model.isNotEmpty() -> if (manufacturer.isEmpty() || model.contains(manufacturer.substringBefore(' '), ignoreCase = true)) model else "$manufacturer $model"
            role.isNotEmpty() && role != ScanPlan.BEHIND_VPN -> role
            isGateway -> if (router.maker.isNotEmpty()) "${router.maker} router" else "Router"
            kind == DeviceKind.ACCESS_POINT && router.maker.isNotEmpty() -> "${router.maker} access point"
            kind == DeviceKind.PHONE && type == Evidence.TABLET -> if (vendor != null) "$shortVendor tablet" else "Tablet"
            kind == DeviceKind.PHONE && os.startsWith("Android") -> if (vendor != null) "$shortVendor phone" else "Android phone"
            type.isNotEmpty() && !isGuess -> type
            vendor != null -> "$shortVendor device"
            else -> pageTitle ?: names.firstOrNull() ?: if (kind != DeviceKind.UNKNOWN) typeLabel else "Unnamed device"
        }

    /** "Xiaomi" for "Xiaomi Communications". */
    private val shortVendor: String get() = RouterBrands.short(vendor.orEmpty())

    /** One line to go under the title: who made a router, or else what the device is and what else it is called. */
    val subtitle: String
        get() {
            fun isNews(text: String) = text.isNotEmpty() && !name.contains(text, ignoreCase = true) && !text.contains(name, ignoreCase = true)
            if (isGateway) return listOf(router.maker.takeUnless { model.contains(it, ignoreCase = true) }.orEmpty(), model.takeIf(::isNews).orEmpty()).filter { it.isNotEmpty() && !name.contains(it, ignoreCase = true) }.joinToString(" ")
            val what = typeLabel.takeIf { kind != DeviceKind.UNKNOWN && isNews(type.ifEmpty { kind.label }) }.orEmpty()
            val more = listOf(router.maker.takeIf(::isNews).orEmpty(), aliases.firstOrNull().orEmpty(), model.takeIf(::isNews).orEmpty()).firstOrNull { it.isNotEmpty() }.orEmpty()
            // A model such as "MacBook Air M3" says already that it is a MacBook Air.
            return listOf(what.takeUnless { more == model && more.contains(it, ignoreCase = true) }.orEmpty(), more).filter { it.isNotEmpty() }.joinToString(" · ")
        }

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
    fun remember(checked: Set<Int> = emptySet()): Remembered = if (correction?.kind != null) DeviceClassifier.classify(copy(remembered = remembered?.copy(correction = null))).remember(checked).copy(correction = correction) else Remembered(
        givenName.orEmpty(), aliases, manufacturer.takeIf { it != vendor }.orEmpty(), model, kind, os.takeUnless { it.startsWith("Probably") }.orEmpty(),
        offers.filterNot { it.remembered && it.port in checked }.map { DeviceService(it.port, it.protocol, it.name, it.title, it.software) },
        strength, type, isGuess, clues, router.provider, attachments, correction,
    )

    /** After a scan: what was open earlier and is not any more says nothing about the device now. */
    fun scanned(checked: Set<Int>): LanDevice = DeviceClassifier.classify(copy(isScanned = true, remembered = remembered?.let { old -> old.copy(services = old.services.filterNot { it.port in checked && ports.none { port -> port.port == it.port } }) }))

    /** Every text in which a model code might turn up. */
    fun identityTexts(): List<String> = listOf(apiName, apiModel, dnsName.substringBefore('.'), mdnsName, netbios?.name.orEmpty(), wsd?.hardware.orEmpty()) +
        own.flatMap { service -> listOf(service.label) + service.txt.values.filter { it.length < 80 } } +
        upnp.flatMap { listOf(it.model, it.friendlyName, it.server) } + ports.mapNotNull { it.service }.flatMap { listOf(it.product, it.detail) }

    companion object {
        private val friendlyTypes = listOf("_airplay.", "_raop.", "_companion-link.", "_device-info.", "_smb.", "_ipp.", "_ipps.", "_printer.", "_hap.", "_androidtvremote2.", "_spotify-connect.", "_sonos.", "_workstation.", "_plexmediasvr.", "_home-assistant.", "_esphomelib.", "_wled.")

        /** Their instance names are codes for programs, not names for people. */
        private val machineTypes = setOf("FC9F5ED42C8A", "adb", "adb-tls-connect", "adb-tls-pairing", "googlecast", "googlezone", "googlerpc", "matter", "matterc", "matterd", "meshcop", "sleep-proxy", "apple-mobdev2", "remotepairing", "rdlink", "trel", "ewelink", "tuya", "miio", "amzn-wplay", "amzn-alexa")
        private val appleCode = Regex(""" \([A-Za-z]+\d+,\d+\)$""")
        private val appleTypes = setOf("companion-link", "apple-mobdev2", "remotepairing", "touch-able", "rdlink", "homekit")
        /** Words that keep their capital letter within a sentence. */
        private val brands = setOf(Evidence.MAC)
        private val appleKinds = setOf(Evidence.MAC, Evidence.APPLE_PHONE, "iPhone", "iPad", "Apple TV", "HomePod", "MacBook", "MacBook Air", "MacBook Pro", "iMac", "Mac mini", "Mac Studio", "Mac Pro")
        private val generated = Regex("""[0-9a-fA-F]{12,}|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-|^(ip-)?\d+([-.]\d+){3}|^[0-9a-fA-F]{2}([:-][0-9a-fA-F]{2}){5}$""")
        private val generic = Regex("""^(android|android[-_ ][0-9a-z]{6,}|android\.local|localhost|unknown|null|none|default|linux|esp[-_]?[0-9a-f]{4,6}|wlan\d|lwip\d?|espressif|device)(\.local|\.lan)?$""", RegexOption.IGNORE_CASE)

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

/** Decides what a device is by weighing the [Evidence]. */
object DeviceClassifier {
    /** What a person says counts. After that, what an earlier look has learnt from strong evidence stands until something convincing speaks against it. */
    fun classify(device: LanDevice): LanDevice {
        val clues = Evidence.of(device)
        val (best, strength) = clues.groupBy { it.kind }.mapValues { (_, all) -> all.sumOf { it.weight } }.maxByOrNull { it.value }?.takeIf { it.value >= FAINTEST }?.toPair() ?: (DeviceKind.UNKNOWN to 0)
        val known = device.remembered?.takeIf { it.kind != DeviceKind.UNKNOWN }
        val isKnownBetter = known != null && (strength == 0 || known.strength > strength && (known.kind == best || strength < Evidence.CONVINCING))
        val found = if (known != null && isKnownBetter) {
            device.copy(kind = known.kind, strength = known.strength, type = known.type, isGuess = known.isGuess, clues = known.clues)
        } else {
            val reasons = clues.filter { it.kind == best }.sortedByDescending { it.weight }
            // A model or a name is more exact than what the open ports suggest, even if those weigh more.
            val type = reasons.filter { it.type.isNotEmpty() }.groupBy { it.type }.maxWithOrNull(compareBy({ (_, all) -> all.any { it.isExact } }, { (_, all) -> all.sumOf { it.weight } }))
            device.copy(kind = best, strength = strength, type = type?.key.orEmpty(), isGuess = isGuess(best, strength, type?.key.orEmpty(), type?.value?.sumOf { it.weight } ?: 0), clues = reasons.map { it.text }.distinct())
        }
        val wanted = device.correction?.kind
        val settled = if (wanted == null || wanted == found.kind) found.copy(isGuess = found.isGuess && wanted == null) else found.copy(kind = wanted, type = "", isGuess = false, clues = listOf("You said so"))
        return settled.copy(os = os(settled))
    }

    private fun isGuess(kind: DeviceKind, strength: Int, type: String, typeWeight: Int): Boolean = kind != DeviceKind.UNKNOWN && if (type.isEmpty()) strength < LIKELY else typeWeight < LIKELY_TYPE

    private const val FAINTEST = 10
    private const val LIKELY = 30
    private const val LIKELY_TYPE = 35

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
        }
        val apple = when (AppleModels.family(device.appleModel)) {
            AppleModels.Family.TV -> "tvOS"
            AppleModels.Family.SPEAKER -> "HomePod software"
            AppleModels.Family.MAC -> "macOS"
            AppleModels.Family.IPHONE -> "iOS"
            AppleModels.Family.IPAD -> "iPadOS"
            else -> null
        }
        if (apple != null) return "$apple ${device.services.firstNotNullOfOrNull { it.txt["osvers"] }.orEmpty()}".trim()
        val text = listOf(device.snmp?.description.orEmpty(), device.ports.joinToString(" ") { "${it.service?.product.orEmpty()} ${it.service?.detail.orEmpty()} ${it.service?.banner.orEmpty()}" }, device.upnp.joinToString(" ") { it.server }, device.model, device.names.joinToString(" ")).joinToString(" ")
        for ((pattern, name) in versioned) pattern.find(text)?.let { match -> return listOf(name, match.groupValues.getOrNull(1).orEmpty()).filter { it.isNotEmpty() }.joinToString(" ") }
        val types = device.services.map { it.typeName }
        return when {
            text.contains("iPhone") -> "iOS"
            text.contains("iPad") -> "iPadOS"
            text.contains("MacBook") || text.contains("iMac") || device.type == Evidence.MAC && !device.isGuess -> "macOS"
            device.type == "Apple TV" -> "tvOS"
            device.ports.any { it.port == 62078 } || "apple-mobdev2" in types -> "iOS or iPadOS"
            device.product != null || "androidtvremote2" in types || text.contains("Android", ignoreCase = true) -> "Android"
            "FC9F5ED42C8A" in types && device.kind != DeviceKind.COMPUTER -> "Android"
            text.contains("Chromecast") -> "Google Cast"
            text.contains("Windows") || text.contains("Microsoft") || device.wsd?.isComputer == true || device.type == Evidence.WINDOWS && !device.isGuess -> "Windows"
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
