package io.github.tamilselvanmsr.networktools.core.control

/** What a device is, which decides what its page looks like. */
enum class GadgetKind(val label: String, val plural: String) {
    TV("TV", "TVs"),
    BOX("TV box", "TV boxes"),
    SPEAKER("Speaker", "Speakers and receivers"),
    HEADSET("Headset", "Headphones and headsets"),
    LIGHT("Light", "Lights"),
    PLUG("Plug", "Plugs and switches"),
    FAN("Fan", "Fans"),
    AIR("Air conditioner", "Air conditioners"),
    PROJECTOR("Projector", "Projectors"),
    PLAYER("Player", "DVD and Blu-ray players"),
    CLIMATE("Heater or purifier", "Heaters, purifiers and humidifiers"),
    CAMERA("Camera", "Cameras"),
    VACUUM("Vacuum cleaner", "Vacuum cleaners"),
    COMPUTER("Computer", "Computers"),
    PHONE("Phone", "Phones and tablets"),
    WATCH("Watch or band", "Watches and bands"),
    INPUT("Keyboard or mouse", "Keyboards and mice"),
    KEYBOARD("Keyboard", "Keyboards"),
    MOUSE("Mouse", "Mice"),
    TRACKPAD("Trackpad", "Trackpads"),
    GAMEPAD("Gamepad", "Gamepads"),
    PEN("Pen", "Pens and drawing tablets"),
    CAR("Car", "Cars"),
    PRINTER("Printer", "Printers"),
    LOCK("Lock", "Locks"),
    SENSOR("Sensor", "Sensors"),
    TRACKER("Tracker", "Trackers"),
    HUB("Hub", "Hubs"),
    OTHER("Device", "Other devices"),
    ;

    /** Whether it is there to be listened to. */
    val isSound: Boolean get() = this == SPEAKER || this == HEADSET || this == CAR

    /** Whether it types, points or plays on this phone. */
    val isInput: Boolean get() = this in INPUT..PEN
}

/** The buttons that this app knows how to arrange. Remote controls have others too, which it shows by their names. */
enum class Key(val label: String) {
    POWER("Power"), POWER_ON("On"), POWER_OFF("Off"),
    VOLUME_UP("Volume up"), VOLUME_DOWN("Volume down"), MUTE("Mute"), CHANNEL_UP("Channel up"), CHANNEL_DOWN("Channel down"),
    UP("Up"), DOWN("Down"), LEFT("Left"), RIGHT("Right"), OK("OK"), BACK("Back"), HOME("Home"), MENU("Menu"), EXIT("Exit"),
    INFO("Info"), GUIDE("Guide"), SOURCE("Source"), SETTINGS("Settings"), SEARCH("Search"), ASSISTANT("Assistant"), APPS("Apps"),
    PLAY("Play"), PAUSE("Pause"), PLAY_PAUSE("Play or pause"), STOP("Stop"), NEXT("Next"), PREVIOUS("Previous"), REWIND("Rewind"), FORWARD("Fast forward"), RECORD("Record"), EJECT("Eject"),
    RED("Red"), GREEN("Green"), YELLOW("Yellow"), BLUE("Blue"),
    D0("0"), D1("1"), D2("2"), D3("3"), D4("4"), D5("5"), D6("6"), D7("7"), D8("8"), D9("9"), DASH("–"), LAST("Last channel"),
    SUBTITLE("Subtitles"), AUDIO("Audio"), TELETEXT("Teletext"), PICTURE("Picture"), ASPECT("Aspect"), LIVE_TV("Live TV"),
    NETFLIX("Netflix"), YOUTUBE("YouTube"), PRIME("Prime Video"), DISNEY("Disney+"),
    SPEED("Speed"), SPEED_UP("Faster"), SPEED_DOWN("Slower"), SWING("Swing"), TIMER("Timer"), MODE("Mode"), SLEEP("Sleep"), BOOST("Boost"), REVERSE("Reverse"), LIGHT("Light"), NATURAL("Natural wind"),
    BRIGHTER("Brighter"), DIMMER("Dimmer"), WARMER("Warmer"), COOLER("Cooler"), WHITE("White"), FLASH("Flash"), STROBE("Strobe"), FADE("Fade"), SMOOTH("Smooth"), NIGHT("Night light"),
    TEMPERATURE_UP("Warmer"), TEMPERATURE_DOWN("Cooler"), COOL("Cool"), HEAT("Heat"), DRY("Dry"), AUTO("Auto"), FAN_ONLY("Fan"),
    BLUETOOTH("Bluetooth"), USB("USB"), AUX("AUX"), HDMI("HDMI"), OPTICAL("Optical"), BASS_UP("More bass"), BASS_DOWN("Less bass"), EQUALIZER("Sound mode"), FREEZE("Freeze"),
    ;

    /** For files, in the way in which people write them there. [named] finds the button again. */
    val plain: String get() = digit?.toString() ?: name.lowercase().replaceFirstChar(Char::uppercase)
    val digit: Int? get() = if (this in D0..D9) ordinal - D0.ordinal else null

    /** Whether it goes on for as long as somebody presses it. */
    val repeats: Boolean get() = this in repeating

    companion object {
        private val repeating = setOf(VOLUME_UP, VOLUME_DOWN, CHANNEL_UP, CHANNEL_DOWN, UP, DOWN, LEFT, RIGHT, REWIND, FORWARD, BRIGHTER, DIMMER, WARMER, COOLER, SPEED_UP, SPEED_DOWN, TEMPERATURE_UP, TEMPERATURE_DOWN, BASS_UP, BASS_DOWN)
        val digits = listOf(D0, D1, D2, D3, D4, D5, D6, D7, D8, D9)
        private val names: Map<String, Key> = buildMap {
            fun put(key: Key, vararg names: String) = names.forEach { put(it, key) }
            for (key in Key.entries) put(key.name.lowercase().replace("_", ""), key)
            for (digit in digits) put(digit, "${digit.digit}", "num${digit.digit}", "key${digit.digit}", "digit${digit.digit}", "number${digit.digit}", "btn${digit.digit}")
            put(POWER, "pwr", "power", "onoff", "powertoggle", "standby", "switch", "poweronoff", "tvpower")
            put(POWER_ON, "on", "poweron", "discreteon", "turnon")
            put(POWER_OFF, "off", "poweroff", "discreteoff", "turnoff")
            put(VOLUME_UP, "volup", "vol+", "volume+", "volumeup", "v+", "volumeplus", "volplus")
            put(VOLUME_DOWN, "voldn", "voldown", "vol-", "volume-", "volumedown", "v-", "volumeminus", "volminus", "volumedn")
            put(MUTE, "muting", "mutetoggle", "silence")
            put(CHANNEL_UP, "chnext", "chup", "ch+", "channel+", "channelup", "p+", "progup", "pr+", "prog+", "channelplus", "chplus", "pageup", "programup", "chanup")
            put(CHANNEL_DOWN, "chprev", "chdn", "chdown", "ch-", "channel-", "channeldown", "p-", "progdown", "pr-", "prog-", "channelminus", "chminus", "pagedown", "programdown", "chandown")
            put(UP, "arrowup", "navup", "cursorup", "dpadup", "uparrow", "menuup")
            put(DOWN, "arrowdown", "navdown", "cursordown", "dpaddown", "downarrow", "menudown", "dn")
            put(LEFT, "arrowleft", "navleft", "cursorleft", "dpadleft", "leftarrow", "menuleft")
            put(RIGHT, "arrowright", "navright", "cursorright", "dpadright", "rightarrow", "menuright")
            put(OK, "enter", "select", "confirm", "center", "navok", "menuselect", "set", "cursorenter")
            put(BACK, "return", "previousmenu", "goback")
            put(HOME, "smarthub", "homemenu", "smart", "hub")
            put(MENU, "mainmenu", "topmenu", "popupmenu", "discmenu")
            put(EXIT, "close", "clear", "cancel")
            put(INFO, "sourceinfo", "display", "information", "osd", "status", "i")
            put(GUIDE, "epg", "tvguide", "programguide")
            put(SOURCE, "input", "inputs", "tvinput", "inputselect", "tv/av", "tvav", "av", "inputsource", "sourceselect", "function")
            put(SETTINGS, "setup", "tools", "options", "option", "setting", "config", "quickmenu")
            put(SEARCH, "find")
            put(ASSISTANT, "voice", "mic", "microphone", "googleassistant", "alexa")
            put(APPS, "app", "myapps", "applist")
            put(PLAY_PAUSE, "playpause", "play/pause", "pauseplay", "playpausetoggle")
            put(NEXT, "skipforward", "skip+", "nexttrack", "trackup", "track+", "skipnext", "chapternext", "tracknext", "skip>")
            put(PREVIOUS, "prev", "skipback", "skip-", "previoustrack", "trackdown", "track-", "skipprev", "chapterprev", "trackprev", "skip<")
            put(REWIND, "rew", "fastba", "fastbackward", "rwd", "scanback", "fastrewind", "rw", "backward", "<<")
            put(FORWARD, "ff", "fastfo", "fastforward", "fwd", "scanforward", "fforward", ">>")
            put(RECORD, "rec")
            put(EJECT, "open", "openclose", "open/close")
            put(RED, "colorred", "redbutton", "ared", "r")
            put(GREEN, "colorgreen", "greenbutton", "g")
            put(YELLOW, "coloryellow", "yellowbutton")
            put(BLUE, "colorblue", "bluebutton", "b")
            put(DASH, "-/--", "--", "-", "dot", ".")
            put(LAST, "recall", "jump", "prevch", "previouschannel", "chreturn", "lastchannel", "qview", "flashback", "swap")
            put(SUBTITLE, "cc", "caption", "captions", "subtitles", "closedcaption", "sub")
            put(AUDIO, "language", "lang", "mts", "mtssap", "sap", "audiotrack")
            put(TELETEXT, "text", "ttx", "txt", "teletex")
            put(PICTURE, "picturemode", "pmode", "pic")
            put(ASPECT, "zoom", "ratio", "psize", "format", "aspectratio", "wide", "picturesize")
            put(LIVE_TV, "tv", "livetv", "dtv")
            put(PRIME, "primevideo", "amazon", "amazonprime")
            put(DISNEY, "disney+", "disneyplus")
            put(SPEED, "fanspeed", "wind", "windspeed", "speedcontrol", "fanpower")
            put(SPEED_UP, "speed+", "fan+", "fanup", "speedplus", "fanspeedup", "airflowup", "fasterfan", "wind+")
            put(SPEED_DOWN, "speed-", "fan-", "fandown", "speedminus", "fanspeeddown", "airflowdown", "wind-")
            put(SWING, "oscillate", "osc", "oscillation", "rotate", "oscil", "swingtoggle")
            put(TIMER, "time", "settimer", "clocktimer")
            put(MODE, "windmode", "fanmode")
            put(BOOST, "turbo", "max", "high5")
            put(REVERSE, "direction", "winter", "summerwinter")
            put(LIGHT, "lights", "lamp", "led", "lightonoff", "lighttoggle")
            put(NATURAL, "natural", "breeze", "nature", "naturalwind")
            put(BRIGHTER, "bright+", "brightness+", "brightnessup", "brightup", "lightup", "bright", "dimup", "brighter")
            put(DIMMER, "bright-", "brightness-", "brightnessdown", "brightdown", "lightdown", "dim", "dimdown", "darker", "dimmer")
            put(WARMER, "warm", "warmwhite", "ct+", "warm+")
            put(COOLER, "coolwhite", "coldwhite", "ct-", "cool+", "cold")
            put(WHITE, "w", "white1")
            put(NIGHT, "nightlight", "nightmode", "moon")
            put(TEMPERATURE_UP, "temp+", "tempup", "temperatureup", "temperature+", "tup", "heatup")
            put(TEMPERATURE_DOWN, "temp-", "tempdown", "tempdn", "temperaturedown", "temperature-", "tdown", "heatdown")
            put(DRY, "dehumidify", "dehum", "dh")
            put(FAN_ONLY, "fan", "fanonly", "ventilate")
            put(BLUETOOTH, "bt", "pair", "bluetoothpair")
            put(AUX, "auxin", "auxiliary", "linein", "line")
            put(HDMI, "hdmi1", "hdmiarc", "arc")
            put(OPTICAL, "opt", "opticalin", "toslink", "digital")
            put(BASS_UP, "bass+", "bassup", "subwooferup", "woofer+", "subup")
            put(BASS_DOWN, "bass-", "bassdown", "bassdn", "subwooferdown", "woofer-", "subdown")
            put(EQUALIZER, "eq", "sound", "soundmode", "smode", "soundeffect", "sfx", "preset", "equalizer")
            put(YOUTUBE, "yt")
            put(FREEZE, "still", "freezepicture")
            // Also as this app writes them itself.
            for (key in Key.entries) key.label.lowercase().filter { it.isLetterOrDigit() || it == '+' }.let { if (it.isNotEmpty() && it !in this) put(it, key) }
        }

        /** Which button a name means: "Vol_up", "VOL +" and "volume up" are all the same one. */
        fun named(name: String): Key? {
            // Some people put a small picture behind the name.
            val plain = name.filter { it.code < 0x2000 }.trim().lowercase()
            return names[plain.filterNot { it == ' ' || it == '_' || it == '.' && plain.length > 1 }] ?: names[plain.filterNot { it == ' ' || it == '_' || it == '-' || it == '.' || it == '/' }.ifEmpty { return null }]
        }

        /** Which picture suits a button with a name of its own: "Picture mode D" is about the picture. */
        fun like(name: String): Key? {
            val words = name.replace('_', ' ').trim().split(' ')
            return (words.size downTo 1).firstNotNullOfOrNull { named(words.take(it).joinToString(" ")) }?.takeIf { it.digit == null && it != POWER && it != POWER_ON && it != POWER_OFF && it != OK }
        }
    }
}

/** A button of a remote control: a known one, or something special that only has a name. */
data class IrButton(val name: String, val code: IrCode) {
    val key: Key? get() = Key.named(name)

    /** "Vol_up" becomes "Vol up". */
    val label: String get() = name.replace('_', ' ').trim().replaceFirstChar(Char::uppercase)
}

/** All the buttons of a remote control. */
data class IrRemote(val brand: String, val model: String, val kind: GadgetKind, val buttons: List<IrButton>) {
    private val byKey: Map<Key, IrCode> by lazy { buildMap { for (button in buttons) button.key?.let { key -> if (key !in this) put(key, button.code) } } }
    val keys: Set<Key> get() = byKey.keys
    operator fun get(key: Key): IrCode? = byKey[key] ?: when (key) {
        // Few remotes have these, and the usual ones do as well.
        Key.POWER -> byKey[Key.POWER_ON] ?: byKey[Key.POWER_OFF]
        Key.PLAY_PAUSE -> byKey[Key.PLAY] ?: byKey[Key.PAUSE]
        Key.PLAY, Key.PAUSE -> byKey[Key.PLAY_PAUSE]
        else -> null
    }

    /** Those that have no place of their own on the page, or whose place is taken. */
    fun others(shown: Set<Key>): List<IrButton> = buttons.filter { button -> button.key.let { it == null || it !in shown || byKey[it] != button.code } }
    val title: String get() = listOf(brand, model).filter { it.isNotBlank() }.joinToString(" ")

    /** Which button has this name, or one that means the same. */
    fun find(name: String): Int = Key.named(name).let { key -> buttons.indexOfFirst { it.name.equals(name.trim(), ignoreCase = true) || key != null && it.key == key } }

    /** Gives a button another meaning. Where another one has it already, the two change places, so that no code is lost. */
    fun renamed(index: Int, name: String): IrRemote {
        val before = buttons.getOrNull(index) ?: return this
        val holder = find(name).takeIf { it != index } ?: -1
        return copy(buttons = buttons.mapIndexed { place, button -> if (place == index) button.copy(name = name.trim()) else if (place == holder) button.copy(name = before.name) else button })
    }

    /** Adds a button, or gives the one with this name another code. */
    fun with(name: String, code: IrCode): IrRemote = find(name).let { at -> copy(buttons = if (at < 0) buttons + IrButton(name.trim(), code) else buttons.mapIndexed { place, button -> if (place == at) button.copy(code = code) else button }) }
    fun without(index: Int): IrRemote = copy(buttons = buttons.filterIndexed { place, _ -> place != index })

    /**
     * The commands of the same device that no button here has, those next to known ones first, since makers number related buttons in a row. The
     * real remote may have some of them, such as the buttons for apps. Empty where the codes tell too little.
     */
    fun free(): List<KnownIr> {
        val (group, own) = buttons.mapNotNull { button -> button.code.let { if (it is RawIr) it.known() else it } as? KnownIr }.groupBy { it.protocol to it.address }.maxByOrNull { it.value.size } ?: return emptyList()
        // A few buttons of a mixed remote tell too little about where they belong.
        if (own.size < 5 && own.size < buttons.size) return emptyList()
        val (protocol, address) = group
        val known = own.mapTo(HashSet()) { it.command }
        // In the longer form of NEC, the second half of a command mostly repeats the first one upside down.
        val isDoubled = protocol.room == 1 shl 16 && known.all { (it and 0xFF) xor (it shr 8) == 0xFFL }
        if (protocol.room > 256 && !isDoubled) return emptyList()
        val used = if (isDoubled) known.map { it and 0xFF } else known.toList()
        return (0L..<minOf(protocol.room, 256)).filter { it !in used }.sortedBy { free -> used.minOf { kotlin.math.abs(it - free) } }.map { KnownIr(protocol, address, if (isDoubled) it or ((it xor 0xFF) shl 8) else it) }
    }
}

/** The text files in which people collect and exchange remote controls. The Flipper Zero made them common. */
object IrFile {
    fun looksLike(text: String): Boolean = text.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("Filetype: IR") || Regex("(?m)^name:.*\\R(?:#.*\\R)?type: *(raw|parsed)").containsMatchIn(text)

    /** Leaves out what it does not understand. */
    fun parse(text: String): List<IrButton> {
        val buttons = mutableListOf<IrButton>()
        val fields = HashMap<String, String>()
        fun finish() {
            val name = fields["name"]
            if (name != null) code(fields)?.let { buttons += IrButton(name, it) }
            fields.clear()
        }
        for (line in text.lineSequence()) {
            if (!line.contains(':') || line.startsWith("#")) continue
            val key = line.substringBefore(':').trim().lowercase()
            if (key == "name") finish()
            fields[key] = line.substringAfter(':').trim()
        }
        finish()
        return buttons
    }

    /** Reads what people find on the web: files of remotes, or lines with a name and a code. */
    fun read(text: String): List<IrButton> = if (looksLike(text)) parse(text) else text.lineSequence().mapNotNull { line ->
        // "Power: 0000 006D ..." or "Power JgBQAAABJ..."
        val match = Regex("""^\s*"?(.*?)"?[\s:=,;]*"?((?:[0-9A-Fa-f]{4}\s+){5,}[0-9A-Fa-f]{4}|[A-Za-z0-9+/]{24,}={0,2}|(?:raw|radio|[A-Za-z0-9]+) [0-9A-Fa-f]+ [0-9A-Fa-f ]+)"?,?\s*$""").find(line) ?: return@mapNotNull null
        code(match.groupValues[2])?.let { IrButton(match.groupValues[1].trim().ifEmpty { "Button" }, it) }
    }.toList()

    /** A code in one of the usual ways to write it: Pronto's groups of digits, the hubs' letters, or a scheme with its two numbers. */
    fun code(text: String): IrCode? {
        val plain = text.trim()
        if (Pronto.looksLike(plain)) return Pronto.parse(plain)?.let { it.known() ?: it }
        if (plain.length >= 24 && plain.all { it.isLetterOrDigit() || it in "+/=" }) runCatching { java.util.Base64.getDecoder().decode(plain) }.getOrNull()?.takeIf { it.size > 8 && (it[0].toInt() == 0x26 || it[0] == 0xB2.toByte() || it[0] == 0xD7.toByte()) }?.let { return runCatching { BroadlinkLine.code(it) }.getOrNull() }
        return IrCode.parse(plain)
    }

    private fun code(fields: Map<String, String>): IrCode? = runCatching {
        when (fields["type"]) {
            "raw" -> RawIr(fields["frequency"]?.toIntOrNull() ?: 38_000, fields.getValue("data").trim().split(Regex("\\s+")).map { it.toInt() }).takeIf { it.isSane }?.let { it.known() ?: it }
            "radio" -> RadioCode(fields.getValue("frequency").toInt(), fields.getValue("data"))
            "parsed" -> KnownIr(IrProtocol.named(fields.getValue("protocol")) ?: return null, number(fields.getValue("address")), number(fields.getValue("command")))
            else -> null
        }
    }.getOrNull()

    /** "04 01 00 00", the smallest part first. */
    private fun number(text: String): Long = text.trim().split(Regex("\\s+")).foldIndexed(0L) { index, sum, byte -> sum or (byte.toLong(16) shl (index * 8)) }

    fun write(remote: IrRemote): String = buildString {
        append("Filetype: IR signals file\nVersion: 1\n# ${remote.title}\n")
        for (button in remote.buttons) {
            append("#\nname: ${button.name}\n")
            when (val code = button.code.let { if (it is KnownIr && !it.protocol.isCommon) it.press().let { signal -> RawIr(signal.carrier, signal.times) } else it }) {
                is KnownIr -> append("type: parsed\nprotocol: ${code.protocol.label}\naddress: ${bytes(code.address)}\ncommand: ${bytes(code.command)}\n")
                is RawIr -> append("type: raw\nfrequency: ${code.carrier}\nduty_cycle: 0.330000\ndata: ${code.times.joinToString(" ")}\n")
                is RadioCode -> append("type: radio\nfrequency: ${code.carrier}\ndata: ${code.data}\n")
            }
        }
    }

    private fun bytes(value: Long): String = (0..3).joinToString(" ") { "%02X".format((value shr (it * 8)) and 0xFF) }
}
