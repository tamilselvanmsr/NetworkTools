package io.github.tamilselvanmsr.networktools.core.control

import java.util.UUID

/** What a Bluetooth device shouts to everybody around, several times a second. */
class Advert(val name: String, val services: Set<Int>, val longServices: Set<UUID>, val makers: Map<Int, ByteArray>, val data: Map<Int, ByteArray>, val appearance: Int) {
    companion object {
        val Empty = Advert("", emptySet(), emptySet(), emptyMap(), emptyMap(), 0)

        /** Each part tells its length and kind. Whatever is cut off gets left out. */
        fun parse(bytes: ByteArray): Advert {
            var name = ""
            val services = mutableSetOf<Int>()
            val longServices = mutableSetOf<UUID>()
            val makers = mutableMapOf<Int, ByteArray>()
            val data = mutableMapOf<Int, ByteArray>()
            var appearance = 0
            fun number(at: Int) = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
            var at = 0
            while (at + 1 < bytes.size) {
                val size = bytes[at].toInt() and 0xFF
                val end = at + 1 + size
                if (size == 0 || end > bytes.size) break
                val start = at + 2
                when (bytes[at + 1].toInt() and 0xFF) {
                    0x02, 0x03 -> for (index in start..end - 2 step 2) services += number(index)
                    0x06, 0x07 -> for (index in start..end - 16 step 16) longServices += uuid(bytes, index)
                    0x08, 0x09 -> String(bytes, start, end - start).trim('\u0000', ' ').let { if (it.length > name.length) name = it }
                    0x16 -> if (size >= 3) data[number(start)] = bytes.copyOfRange(start + 2, end)
                    0x19 -> if (size >= 3) appearance = number(start)
                    0xFF -> if (size >= 3) makers[number(start)] = bytes.copyOfRange(start + 2, end)
                }
                at = end
            }
            return Advert(name.filterNot { it.isISOControl() }, services, longServices, makers, data, appearance)
        }

        private fun uuid(bytes: ByteArray, at: Int): UUID {
            fun part(from: Int) = (0..7).fold(0L) { sum, index -> (sum shl 8) or (bytes[at + from - index].toLong() and 0xFF) }
            return UUID(part(15), part(7))
        }
    }
}

/**
 * Something that is around and sends over Bluetooth.
 *
 * @param signal in dBm. Null for one that is not in the air, but that the phone knows
 * @param hint what one can do about it if this app cannot control it
 * @param isClassic whether it speaks the Bluetooth of old, which carries music and calls
 * @param links what it is connected for, such as "Music" and "Calls"
 * @param battery in percent, where the phone has been told
 * @param offers the services that it announces
 * @param twin the address under which it also speaks the new kind of Bluetooth
 * @param guess what one without a name most likely is, such as "Windows laptop"
 * @param inputs what Android makes of a connected keyboard, mouse or gamepad
 */
data class Beacon(
    val address: String, val name: String, val maker: String, val kind: GadgetKind, val signal: Int?, val canConnect: Boolean, val obeys: Boolean, val isPaired: Boolean = false, val isConnected: Boolean = false,
    val readings: List<Pair<String, String>> = emptyList(), val hint: String = "", val details: Map<String, String> = emptyMap(), val seen: Long = 0,
    val isClassic: Boolean = false, val links: Set<String> = emptySet(), val battery: Int? = null, val offers: Set<String> = emptySet(), val twin: String = "", val guess: String = "", val inputs: List<InputPart> = emptyList(),
) {
    /** Whether it has been heard lately, or is connected. */
    val isHere: Boolean get() = isConnected || signal != null

    val title: String get() = name.ifEmpty { guess.ifEmpty { if (maker.isEmpty()) "Without a name" else "$maker device" } }

    /** "Mouse by Apple", as far as the title does not say so already. */
    val summary: String get() = listOf(kind.label.takeIf { kind != GadgetKind.OTHER }.orEmpty(), maker.takeIf { !title.contains(it, ignoreCase = true) }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" by ")

    /** Phones, watches and trackers change their address every few minutes, so that nobody can follow them. */
    fun toGadget(): Gadget = twin.ifEmpty { address }.let { Gadget("ble:$it", Way.BLUETOOTH, kind, it, 0, maker, "", name, details) }

    /** The page for what this phone plays through it. */
    fun toSound(): Gadget = Gadget("sound:$address", Way.SOUND, if (kind.isSound) kind else GadgetKind.SPEAKER, address, 0, maker, "", name)
}

object Beacons {
    private val companies = mapOf(
        0x0001 to "Nokia", 0x0055 to "Poly", 0x0067 to "Jabra", 0x0076 to "Creative", 0x0089 to "GN", 0x00CC to "Beats", 0x0114 to "Xiaomi", 0x01FC to "Wahoo", 0x022B to "Tesla", 0x0618 to "Audio-Technica", 0x0006 to "Microsoft", 0x004C to "Apple", 0x0059 to "Nordic", 0x0075 to "Samsung", 0x0087 to "Garmin", 0x008A to "Jawbone", 0x009E to "Bose", 0x00C4 to "LG", 0x00CD to "Microchip", 0x00D2 to "AMS", 0x00E0 to "Google", 0x0100 to "TomTom", 0x0103 to "Bang & Olufsen",
        0x012D to "Sony", 0x0157 to "Huami", 0x0171 to "Amazon", 0x01A9 to "Canon", 0x01AB to "Meta", 0x01D1 to "Polar", 0x01DA to "Logitech", 0x01DD to "Philips", 0x027D to "Huawei", 0x02E5 to "Espressif", 0x02FF to "Silicon Labs", 0x038F to "Xiaomi", 0x03C1 to "Ember", 0x0494 to "Sennheiser", 0x0499 to "Ruuvi",
        0x04D8 to "Harman", 0x0553 to "Nintendo", 0x0583 to "Oppo", 0x05A7 to "Sonos", 0x060F to "Signify", 0x067C to "Tile", 0x072F to "OnePlus", 0x0757 to "Vivo", 0x07D0 to "Tuya", 0x08A4 to "Realme", 0x0969 to "SwitchBot", 0x0A78 to "Tuya", 0x8801 to "Govee", 0x8802 to "Govee", 0xEC88 to "Govee", 0x0057 to "Harman", 0x0310 to "SGL",
    )
    private val members = mapOf(
        0xFEFF to "Jabra", 0xFEFE to "GN", 0xFE2C to "Google", 0xFEAA to "Google", 0xFEF3 to "Google", 0xFCF1 to "Google", 0xFD6F to "Exposure notification", 0xFE95 to "Xiaomi", 0xFDAA to "Xiaomi", 0xFD5A to "Samsung", 0xFD69 to "Samsung", 0xFEED to "Tile", 0xFEEC to "Tile", 0xFE0F to "Signify", 0xFE9F to "Google", 0xFEB8 to "Meta", 0xFD3D to "SwitchBot", 0xFD50 to "Tuya", 0xFE07 to "Sonos",
        0xFEBE to "Bose", 0xFDD2 to "Bose", 0xFE59 to "Nordic", 0xFE00 to "Amazon", 0xFE03 to "Amazon", 0xFE15 to "Amazon", 0xFFF6 to "Matter", 0xFCB2 to "Apple",
    )

    /** What the Bluetooth of old says about a device: a major class and a finer one below it. */
    fun kindOf(deviceClass: Int): GadgetKind = when (deviceClass and 0x1FFC) {
        0x043C, 0x0438, 0x0444 -> GadgetKind.TV
        0x0424, 0x042C -> GadgetKind.BOX
        // Worn on the head, or for free hands.
        0x0404, 0x0408, 0x0418 -> GadgetKind.HEADSET
        0x0420 -> GadgetKind.CAR
        0x0430, 0x0434 -> GadgetKind.CAMERA
        else -> when (deviceClass and 0x1F00) {
            0x0100 -> GadgetKind.COMPUTER
            0x0200 -> GadgetKind.PHONE
            0x0400 -> GadgetKind.SPEAKER
            0x0500 -> inputOf(deviceClass and 0xFF)
            0x0600 -> if (deviceClass and 0x80 != 0) GadgetKind.PRINTER else if (deviceClass and 0x20 != 0) GadgetKind.CAMERA else GadgetKind.OTHER
            0x0700 -> GadgetKind.WATCH
            // Scales, thermometers and what else measures people.
            0x0900 -> GadgetKind.SENSOR
            else -> GadgetKind.OTHER
        }
    }

    /** The finer class of keyboards and the like: two bits for typing and pointing, and four for everything else. */
    private fun inputOf(minor: Int): GadgetKind = when (minor and 0x3C) {
        0x04, 0x08 -> GadgetKind.GAMEPAD
        // A tablet to draw on, or a trackpad, which says that it points.
        0x14 -> if (minor and 0x80 != 0) GadgetKind.TRACKPAD else GadgetKind.PEN
        0x1C -> GadgetKind.PEN
        else -> when (minor and 0xC0) {
            0x40 -> GadgetKind.KEYBOARD
            0x80 -> GadgetKind.MOUSE
            else -> GadgetKind.INPUT
        }
    }

    /** What the new kind of Bluetooth says about a device: a category and a finer one below it. */
    fun kindOfLook(appearance: Int): GadgetKind {
        val finer = appearance and 0x3F
        return when (appearance shr 6) {
            0x01 -> GadgetKind.PHONE
            0x02 -> if (finer == 7) GadgetKind.PHONE else GadgetKind.COMPUTER
            0x03 -> GadgetKind.WATCH
            0x05 -> GadgetKind.TV
            0x08, 0x09 -> GadgetKind.TRACKER
            0x0F -> when (finer) {
                1 -> GadgetKind.KEYBOARD
                2 -> GadgetKind.MOUSE
                3, 4 -> GadgetKind.GAMEPAD
                5, 7 -> GadgetKind.PEN
                9 -> GadgetKind.TRACKPAD
                else -> GadgetKind.INPUT
            }
            0x0C, 0x15 -> GadgetKind.SENSOR
            0x16, 0x1F -> GadgetKind.LIGHT
            0x17 -> GadgetKind.FAN
            0x18, 0x1A, 0x1B -> GadgetKind.CLIMATE
            0x19 -> GadgetKind.AIR
            0x1C -> GadgetKind.LOCK
            0x1E -> if (finer in 1..3) GadgetKind.PLUG else GadgetKind.OTHER
            0x21 -> GadgetKind.SPEAKER
            0x23 -> GadgetKind.CAR
            0x24 -> if (finer == 12 || finer == 13) GadgetKind.VACUUM else GadgetKind.OTHER
            0x25, 0x29 -> GadgetKind.HEADSET
            0x27 -> if (finer in 6..9) GadgetKind.PLAYER else if (finer == 10) GadgetKind.BOX else GadgetKind.SPEAKER
            0x28 -> if (finer == 3) GadgetKind.PROJECTOR else GadgetKind.TV
            else -> GadgetKind.OTHER
        }
    }

    /**
     * What a device is, by everything that is known: its class, its name, and what Android makes of its buttons. The class is right for most, but
     * it only knows few kinds, and cars often call themselves hands-free devices.
     */
    fun settle(byClass: GadgetKind, name: String, inputs: List<InputPart> = emptyList()): GadgetKind {
        val byName = kindOf(name)
        val byButtons = Inputs.kindOf(inputs)
        return when {
            byClass.isSound && byName == GadgetKind.CAR -> byName
            byClass == GadgetKind.OTHER -> if (byName == GadgetKind.OTHER || byName == GadgetKind.INPUT && byButtons != GadgetKind.OTHER) byButtons else byName
            !byClass.isInput -> byClass
            byName.isInput && byName != GadgetKind.INPUT -> byName
            byClass != GadgetKind.INPUT || byButtons == GadgetKind.OTHER -> byClass
            else -> byButtons
        }
    }

    private val tvNames = Regex("""\b(tv|bravia|viera)\b|\[TV]""", RegexOption.IGNORE_CASE)
    private val speakerNames = Regex("""speaker|sound ?bar|\bspeak\d* ?\d+|jbl (flip|charge|go|xtreme|boombox|partybox|clip|pulse|bar)|boombox|megaboom|wonderboom|stone \d|echo (dot|show|studio)|homepod|soundlink|\bsrs-|\bht-""", RegexOption.IGNORE_CASE)
    private val carNames = Regex("""\bcar\b|\bcar ?(kit|play|audio|radio)|carplay|android auto|hyundai|toyota|\bhonda\b|\bkia\b|suzuki|\bnexa\b|mahindra|\btata motors|\bbmw\b|\baudi\b|mercedes|volkswagen|\bvw\b|skoda|\bford\b|renault|nissan|\btesla\b|\bvolvo\b""", RegexOption.IGNORE_CASE)
    private val headsetNames = Regex("""head ?set|head ?phone|ear ?phone|earbud|\bbuds?\b|buds ?\d|airpods|jabra|\bevolve|plantronics|\bpoly\b|voyager|blackwire|sennheiser|momentum|\bepos\b|\bWH-|\bWF-|\bWI-|quiet ?comfort|\bQC ?\d|\bbose\b|soundcore|airdopes|rockerz|\bboat\b|\bbeats\b|freebuds|\benco\b|\bear ?\(|jbl|skullcandy|shokz|aftershokz|hyperx|\btws\b|noise-cancel|\bpods?\b""", RegexOption.IGNORE_CASE)
    private val watchNames = Regex("""watch|\bband\b|\bband ?\d|fitbit|amazfit|garmin|forerunner|\bfenix|whoop|\bfit ?\d""", RegexOption.IGNORE_CASE)
    private val phoneNames = Regex("""phone|\bipad\b|galaxy (s|a|m|f|z|note|tab)|\bpixel|redmi|\bpoco\b|oneplus|realme|\bvivo\b|\boppo\b|\bmoto\b|\bSM-[A-Z]\d""", RegexOption.IGNORE_CASE)
    private val comboNames = Regex("""keyboard.*(mouse|trackpad|touchpad)|mouse.*keyboard|\bcombo\b""", RegexOption.IGNORE_CASE)
    private val trackpadNames = Regex("""track ?pad|touch ?pad""", RegexOption.IGNORE_CASE)
    private val mouseNames = Regex("""\bmouse\b|\bmx (master|anywhere|vertical|ergo)|trackball|\btriathlon\b|\bpebble m\d|\bm\d{3}\b""", RegexOption.IGNORE_CASE)
    private val keyboardNames = Regex("""keyboard|\bmx (keys|mechanical)|keychron|keys-to-go|\bnuphy\b|\bpebble keys|\bk\d{3}\b""", RegexOption.IGNORE_CASE)
    private val gamepadNames = Regex("""game ?pad|joy ?stick|controller|dualsense|dualshock|joy-con|\bxbox\b|8bitdo|gamesir|\bstadia""", RegexOption.IGNORE_CASE)
    private val penNames = Regex("""\bpen\b|\bs ?pen\b|pencil|stylus|wacom|intuos|\bhuion|xp-?pen""", RegexOption.IGNORE_CASE)
    private val trackerNames = Regex("""air ?tag|smart ?tag|chipolo|\bnut ?(find|mini|track)|\btracker\b""", RegexOption.IGNORE_CASE)
    private val printerNames = Regex("""printer|laser ?jet|office ?jet|desk ?jet|smart ?tank|\benvy\b|pixma|\becotank|instax|selphy""", RegexOption.IGNORE_CASE)
    private val lockNames = Regex("""\bdoor ?lock|smart ?lock|\bnuki\b|\byale\b|\bschlage\b""", RegexOption.IGNORE_CASE)
    private val sensorNames = Regex("""thermo ?meter|\bsensor\b|hygro|temp(erature)?[ _-]?humi|\bLYWSD|\bATC_|\bruuvi|\bmeter\b|\bscale\b""", RegexOption.IGNORE_CASE)
    private val computerNames = Regex("""macbook|\bimac\b|laptop|desktop-|thinkpad|\bpc\b|surface""", RegexOption.IGNORE_CASE)

    /** What a device is, going by what it calls itself. */
    fun kindOf(name: String): GadgetKind = when {
        name.isEmpty() -> GadgetKind.OTHER
        BleTongue.isLight(name) -> GadgetKind.LIGHT
        tvNames.containsMatchIn(name) -> GadgetKind.TV
        comboNames.containsMatchIn(name) -> GadgetKind.INPUT
        trackpadNames.containsMatchIn(name) -> GadgetKind.TRACKPAD
        keyboardNames.containsMatchIn(name) -> GadgetKind.KEYBOARD
        mouseNames.containsMatchIn(name) -> GadgetKind.MOUSE
        printerNames.containsMatchIn(name) -> GadgetKind.PRINTER
        speakerNames.containsMatchIn(name) -> GadgetKind.SPEAKER
        headsetNames.containsMatchIn(name) -> GadgetKind.HEADSET
        carNames.containsMatchIn(name) -> GadgetKind.CAR
        watchNames.containsMatchIn(name) -> GadgetKind.WATCH
        gamepadNames.containsMatchIn(name) -> GadgetKind.GAMEPAD
        penNames.containsMatchIn(name) -> GadgetKind.PEN
        trackerNames.containsMatchIn(name) -> GadgetKind.TRACKER
        lockNames.containsMatchIn(name) -> GadgetKind.LOCK
        sensorNames.containsMatchIn(name) -> GadgetKind.SENSOR
        phoneNames.containsMatchIn(name) -> GadgetKind.PHONE
        computerNames.containsMatchIn(name) -> GadgetKind.COMPUTER
        Regex("plug|socket|switch", RegexOption.IGNORE_CASE).containsMatchIn(name) -> GadgetKind.PLUG
        Regex("\\bfan\\b", RegexOption.IGNORE_CASE).containsMatchIn(name) -> GadgetKind.FAN
        Regex("vacuum|roborock", RegexOption.IGNORE_CASE).containsMatchIn(name) -> GadgetKind.VACUUM
        else -> GadgetKind.OTHER
    }

    private val brands = listOf(
        "jabra" to "Jabra", "evolve" to "Jabra", "plantronics" to "Poly", "poly " to "Poly", "voyager" to "Poly", "bose" to "Bose", "sony" to "Sony", "wh-" to "Sony", "wf-" to "Sony", "srs-" to "Sony", "jbl" to "JBL", "sennheiser" to "Sennheiser", "momentum" to "Sennheiser", "epos" to "EPOS", "airpods" to "Apple",
        "iphone" to "Apple", "ipad" to "Apple", "macbook" to "Apple", "homepod" to "Apple", "galaxy" to "Samsung", "samsung" to "Samsung", "boat" to "boAt", "airdopes" to "boAt", "rockerz" to "boAt", "beats" to "Beats", "soundcore" to "Anker", "realme" to "realme", "oneplus" to "OnePlus", "redmi" to "Xiaomi", "mi " to "Xiaomi",
        "xiaomi" to "Xiaomi", "pixel" to "Google", "echo" to "Amazon", "fitbit" to "Fitbit", "amazfit" to "Amazfit", "garmin" to "Garmin", "logitech" to "Logitech", "mx " to "Logitech", "marshall" to "Marshall", "nothing" to "Nothing", "oppo" to "OPPO", "vivo" to "vivo", "motorola" to "Motorola", "moto " to "Motorola", "lg " to "LG",
        "[tv] " to "Samsung", "bravia" to "Sony", "philips" to "Philips", "noise" to "Noise", "skullcandy" to "Skullcandy", "magic mouse" to "Apple", "magic keyboard" to "Apple", "magic trackpad" to "Apple", "imac" to "Apple", "apple" to "Apple", "airtag" to "Apple",
        "xbox" to "Microsoft", "surface" to "Microsoft", "dualsense" to "Sony", "dualshock" to "Sony", "joy-con" to "Nintendo", "keychron" to "Keychron", "8bitdo" to "8BitDo", "wacom" to "Wacom", "smarttag" to "Samsung", "smart tag" to "Samsung", "canon" to "Canon", "epson" to "Epson", "hp " to "HP",
    )

    /** Who made it, going by what it calls itself. "" if that does not tell. */
    fun makerOf(name: String): String = name.lowercase().let { small -> brands.firstOrNull { (start) -> small.startsWith(start) || " $start" in small }?.second.orEmpty() }

    private val services = mapOf(
        0x1805 to "Time", 0x1809 to "Thermometer", 0x180A to "Device information", 0x180D to "Heart rate", 0x180F to "Battery", 0x1810 to "Blood pressure", 0x1812 to "Keyboard and mouse", 0x1816 to "Cycling", 0x1818 to "Cycling power", 0x181A to "Environment", 0x181C to "User data", 0x1826 to "Fitness machine",
        0x1844 to "Volume control", 0x184E to "LE Audio", 0x184F to "LE Audio broadcast", 0x1853 to "LE Audio", 0x1854 to "Hearing aid", 0xFDF0 to "Hearing aid", 0xFE2C to "Fast Pair", 0xFE95 to "Mi Home", 0xFEAA to "Eddystone", 0xFD6F to "Exposure notification", 0xFEED to "Tile", 0xFFF6 to "Matter", 0xFEF3 to "Nearby Share",
        0xFE59 to "Firmware update", 0xFCD2 to "BTHome sensor", 0xFD5A to "SmartTag",
    )

    /** Whom to listen for while Android wants to know names: the makers and services with something to say at home. Pairs of a maker and a service, one of them null. */
    val wanted: List<Pair<Int?, Int?>> = listOf(0x0067, 0x0055, 0x009E, 0x012D, 0x0075, 0x00C4, 0x0494, 0x01DA, 0x038F, 0x0157, 0x0969, 0xEC88, 0x07D0).map { it to null } + listOf(0xFE2C, 0xFE95, 0xFE0F, 0xFFF6, 0xFD3D).map { null to it }

    /** How far away something is, roughly: walls and pockets weaken a signal as much as metres do. */
    fun distance(signal: Int): String {
        val metres = Math.pow(10.0, (-59 - signal) / 24.0)
        return if (metres < 1) "right here" else if (metres < 10) "about ${Math.round(metres)}\u00A0m" else "10\u00A0m or more"
    }

    /**
     * Phones, watches and others give themselves a new address every few minutes. The first two bits tell which kind of address it is.
     *
     * @param isClassic addresses of the old kind are always the maker's own
     */
    fun changesAddress(address: String, isClassic: Boolean): Boolean = !isClassic && address.take(2).toIntOrNull(16)?.let { it shr 6 == 1 } == true

    private fun plain(name: String) = name.lowercase().removePrefix("le-").removePrefix("le_").removePrefix("le ").removeSuffix("-le").removeSuffix("_le").removeSuffix(" le").removeSuffix("(ble)").removeSuffix("-ble").trim()

    /** Whoever has a name of their own given by a person: two of them with the same one, both connected to this phone, are one. */
    private val personal = setOf(GadgetKind.PHONE, GadgetKind.WATCH, GadgetKind.COMPUTER)

    /** Whether [part] is only another address of [owner]. */
    private fun isPart(part: Beacon, owner: Beacon): Boolean = when {
        part.name.isEmpty() -> !part.isClassic && !part.isPaired && owner.isClassic && owner.isConnected && part.maker.isNotEmpty() && part.maker == owner.maker && owner.kind.isSound
        plain(part.name) != plain(owner.name) -> false
        owner.isClassic && !part.isClassic -> true
        !owner.isConnected || !part.isConnected -> false
        // A phone, for instance, that keeps one line for its calls and another one for its messages.
        owner.kind in personal || part.kind in personal -> true
        // The left and the right one of a pair.
        "LE Audio" in owner.links && "LE Audio" in part.links -> true
        else -> !owner.isClassic && !part.isPaired
    }

    /**
     * A headset speaks the old and the new kind of Bluetooth at once, each under an address of its own, and would be listed twice. So would a
     * phone or a watch that is connected in two ways. This puts both together.
     */
    fun merge(all: Collection<Beacon>): List<Beacon> {
        // The old kind of Bluetooth speaks for the device, as it has the sound, and otherwise whoever is connected and known best.
        val order = compareByDescending<Beacon> { it.isClassic }.thenByDescending { it.isConnected }.thenByDescending { (it.links - "Data").size }.thenByDescending { it.isPaired }.thenBy { it.address }
        val owners = all.filter { it.name.isNotEmpty() && (it.isClassic || it.isConnected) }.sortedWith(order).toMutableList()
        if (owners.isEmpty()) return all.toList()
        val parts = HashMap<String, MutableList<Beacon>>()
        val taken = HashSet<String>()
        for (beacon in all.sortedWith(order.reversed())) {
            val others = owners.filter { it.address != beacon.address && it.address !in taken && isPart(beacon, it) }
            // Without a name, it has to be clear whose address it is.
            val owner = (if (beacon.name.isEmpty()) others.singleOrNull() else others.firstOrNull()) ?: continue
            taken += beacon.address
            parts.getOrPut(owner.address) { mutableListOf() } += beacon
            // Whoever has been put together already moves along.
            parts.remove(beacon.address)?.let { parts.getValue(owner.address) += it }
        }
        return all.filter { it.address !in taken }.map { beacon ->
            parts[beacon.address].orEmpty().fold(beacon) { whole, part ->
                whole.copy(
                    maker = whole.maker.ifEmpty { part.maker }, kind = if (whole.kind == GadgetKind.OTHER) part.kind else whole.kind, signal = listOfNotNull(whole.signal, part.signal).maxOrNull(), canConnect = whole.canConnect || part.canConnect, obeys = whole.obeys || part.obeys,
                    isPaired = whole.isPaired || part.isPaired, isConnected = whole.isConnected || part.isConnected, links = whole.links + part.links, battery = whole.battery ?: part.battery,
                    guess = whole.guess.ifEmpty { part.guess }, inputs = whole.inputs.ifEmpty { part.inputs }, readings = whole.readings.ifEmpty { part.readings }, hint = whole.hint.ifEmpty { part.hint }, details = whole.details + part.details, seen = maxOf(whole.seen, part.seen), offers = whole.offers + part.offers,
                    twin = if (part.canConnect || whole.twin.isEmpty() && !part.isClassic) part.address else whole.twin,
                )
            }
        }
    }

    /** Whether [appliance], which the app itself is connected to, is this one. Then it need not be listed a second time. */
    fun isSame(beacon: Beacon, appliance: Appliance): Boolean =
        appliance.ways.any { it.way.isNear && (it.address.equals(beacon.address, ignoreCase = true) || beacon.twin.isNotEmpty() && it.address.equals(beacon.twin, ignoreCase = true)) } || beacon.name.isNotEmpty() && plain(beacon.name) == plain(appliance.title)

    private fun kindOf(name: String, advert: Advert): GadgetKind {
        val byLook = kindOfLook(advert.appearance)
        val byName = kindOf(name)
        return when {
            // "Combo" or "Keyboard" in a name says less than the number for a mouse.
            byName == GadgetKind.INPUT && byLook.isInput || byName == GadgetKind.OTHER && byLook != GadgetKind.OTHER -> byLook
            byName != GadgetKind.OTHER -> byName
            0xFEFF in advert.services || advert.makers.containsKey(0x0067) || advert.makers.containsKey(0x0055) || isAirPods(advert) -> GadgetKind.HEADSET
            0xFEED in advert.services || 0xFEEC in advert.services || 0xFD5A in advert.services || 0xFD5A in advert.data -> GadgetKind.TRACKER
            0x1812 in advert.services -> GadgetKind.INPUT
            0x1809 in advert.services || 0x181A in advert.data || 0xFCD2 in advert.data -> GadgetKind.SENSOR
            else -> windows(advert)?.second ?: GadgetKind.OTHER
        }
    }

    /** AirPods and headphones from Beats show themselves to iPhones in a way of their own. */
    private fun isAirPods(advert: Advert) = advert.makers[0x4C]?.let { it.size >= 2 && it[0].toInt() == 0x07 && it[1].toInt() == 0x19 } == true

    /** Windows tells its neighbours what it runs on, and so do phones with Microsoft's apps. The numbers are in Microsoft's open specification MS-CDP. */
    private fun windows(advert: Advert): Pair<String, GadgetKind>? = advert.makers[0x0006]?.takeIf { it.size >= 2 && it[0].toInt() == 1 }?.let { data ->
        when (data[1].toInt() and 0x3F) {
            1 -> "Xbox" to GadgetKind.BOX
            6 -> "iPhone" to GadgetKind.PHONE
            7 -> "iPad" to GadgetKind.PHONE
            8 -> "Android phone" to GadgetKind.PHONE
            9 -> "Windows PC" to GadgetKind.COMPUTER
            12 -> "Linux computer" to GadgetKind.COMPUTER
            14 -> "Surface Hub" to GadgetKind.COMPUTER
            15 -> "Windows laptop" to GadgetKind.COMPUTER
            16 -> "Windows tablet" to GadgetKind.COMPUTER
            else -> null
        }
    }

    private fun guess(advert: Advert): String = when {
        isAirPods(advert) -> "AirPods or Beats"
        0xFEED in advert.services || 0xFEEC in advert.services -> "Tile tracker"
        0xFD5A in advert.services || 0xFD5A in advert.data -> "Galaxy SmartTag"
        // Whoever sends this waits to be paired with a computer.
        advert.makers[0x0006]?.firstOrNull()?.toInt() == 3 -> "Waiting to be paired"
        else -> windows(advert)?.first ?: Names.look(advert.appearance)
    }

    fun read(address: String, name: String, advert: Advert, signal: Int, canConnect: Boolean, seen: Long): Beacon {
        val called = name.ifEmpty { advert.name }
        val maker = advert.makers.keys.firstNotNullOfOrNull(companies::get) ?: (advert.services + advert.data.keys).firstNotNullOfOrNull(members::get) ?: makerOf(called).ifEmpty { advert.makers.keys.firstNotNullOfOrNull(Names::company).orEmpty() }
        val bot = (advert.data[0xFD3D] ?: advert.data[0x0D00])?.firstOrNull()?.toInt()?.and(0x7F)?.toChar()?.takeIf { maker == "SwitchBot" || advert.data.containsKey(0x0D00) }
        val kind = when (bot) {
            'g', 'j' -> GadgetKind.PLUG
            'u', 'r' -> GadgetKind.LIGHT
            'H', 'c', '{' -> GadgetKind.OTHER
            else -> kindOf(called, advert)
        }
        val obeys = canConnect && (kind == GadgetKind.LIGHT && maker !in listOf("Tuya", "Xiaomi") || bot != null && bot in "Hc{gj" || 0xFE0F in advert.services)
        val hint = when {
            obeys -> ""
            maker == "Tuya" -> "It only obeys who knows its secret key, and that lies with the maker (apps Smart Life, Tuya and others)."
            maker == "Apple" && 0x12 == advert.makers[0x4C]?.firstOrNull()?.toInt() -> "An AirTag or something else that Apple's network looks for."
            maker == "Tile" -> "A tracker. It only answers its owner's app."
            maker == "Matter" || 0xFFF6 in advert.data -> "It waits to be set up, for instance with Google Home."
            else -> ""
        }
        return Beacon(address, called, maker, kind, signal, canConnect, obeys, readings = readings(advert), hint = hint, details = if (bot == null) emptyMap() else mapOf("bot" to "$bot"), seen = seen, offers = (advert.services + advert.data.keys).mapNotNullTo(LinkedHashSet()) { services[it] ?: Names.service(it) }, guess = guess(advert))
    }

    /** Many thermometers tell everybody what they measure. */
    internal fun readings(advert: Advert): List<Pair<String, String>> {
        fun byte(data: ByteArray, at: Int) = data[at].toInt() and 0xFF
        fun high(data: ByteArray, at: Int) = (data[at].toInt() shl 8) or byte(data, at + 1)
        fun low(data: ByteArray, at: Int) = (data[at + 1].toInt() shl 8) or byte(data, at)
        fun climate(temperature: Double?, humidity: Double?, battery: Int?) = listOfNotNull(temperature?.let { "Temperature" to "%.1f °C".format(it) }, humidity?.let { "Humidity" to "%.0f %%".format(it) }, battery?.let { "Battery" to "$it %" })
        // Govee: temperature and humidity share a number.
        advert.makers[0xEC88]?.takeIf { it.size >= 5 }?.let { data ->
            val both = (byte(data, 1) shl 16) or (byte(data, 2) shl 8) or byte(data, 3)
            val value = both and 0x7FFFFF
            return climate(value / 1000 / 10.0 * if (both and 0x800000 != 0) -1 else 1, value % 1000 / 10.0, byte(data, 4) and 0x7F)
        }
        // Ruuvi's fifth format.
        advert.makers[0x0499]?.takeIf { it.size >= 7 && it[0].toInt() == 5 }?.let { data -> return climate(high(data, 1) * 0.005, (high(data, 3) and 0xFFFF) * 0.0025, null) + ("Air pressure" to "%.0f hPa".format(((high(data, 5) and 0xFFFF) + 50_000) / 100.0)) }
        // Xiaomi's thermometers with software of the open kind.
        advert.data[0x181A]?.let { data ->
            if (data.size == 13) return climate(high(data, 6) / 10.0, byte(data, 8).toDouble(), byte(data, 9))
            if (data.size == 15) return climate(low(data, 6) / 100.0, (low(data, 8) and 0xFFFF) / 100.0, byte(data, 12))
        }
        // SwitchBot's meters.
        (advert.data[0xFD3D] ?: advert.data[0x0D00])?.takeIf { it.size >= 6 && (it[0].toInt() and 0x7F).toChar() in "Ti" }?.let { data ->
            val degrees = (byte(data, 4) and 0x7F) + (byte(data, 3) and 0x0F) / 10.0
            return climate(if (byte(data, 4) and 0x80 == 0) -degrees else degrees, (byte(data, 5) and 0x7F).toDouble(), byte(data, 2) and 0x7F)
        }
        // BTHome, an open form for sensors that people build.
        advert.data[0xFCD2]?.takeIf { it.isNotEmpty() && it[0].toInt() and 1 == 0 }?.let { data ->
            val found = mutableListOf<Pair<String, String>>()
            var at = 1
            while (at + 1 < data.size) {
                val kind = byte(data, at++)
                val size = when (kind) {
                    0x00, 0x01, 0x2E, 0x2F, in 0x0F..0x11, in 0x15..0x2D -> 1
                    0x02, 0x03, 0x0C, 0x45, 0x12, 0x14 -> 2
                    0x04, 0x05, 0x0A, 0x0B -> 3
                    else -> break
                }
                if (at + size > data.size) break
                fun value() = low(data, at)
                when (kind) {
                    0x01 -> found += "Battery" to "${byte(data, at)} %"
                    0x02 -> found += "Temperature" to "%.1f °C".format(value() / 100.0)
                    0x45 -> found += "Temperature" to "%.1f °C".format(value() / 10.0)
                    0x03 -> found += "Humidity" to "%.0f %%".format((value() and 0xFFFF) / 100.0)
                    0x2E -> found += "Humidity" to "${byte(data, at)} %"
                    0x12 -> found += "CO₂" to "${value() and 0xFFFF} ppm"
                    0x04 -> found += "Air pressure" to "%.0f hPa".format((((byte(data, at + 2) shl 16) or (value() and 0xFFFF))) / 100.0)
                }
                at += size
            }
            return found
        }
        return emptyList()
    }
}
