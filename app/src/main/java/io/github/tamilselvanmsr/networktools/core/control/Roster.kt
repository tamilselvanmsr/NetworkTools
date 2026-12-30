package io.github.tamilselvanmsr.networktools.core.control

/**
 * How everybody with Bluetooth stands to this phone, so that a glance tells who is connected and who could be.
 *
 * @param connected to this phone right now
 * @param available in range but not connected: the phone's own first, then the nearest
 * @param nameless in range as well, but nobody can tell what they are
 * @param paired with this phone, and either away or silent. Most headphones only answer whom they know, so they show up here although they are on
 * @param earlier in range at some other time
 * @param newSince whoever has first been seen after this counts as new, in milliseconds since 1970
 */
class Roster(val connected: List<Beacon>, val available: List<Beacon>, val nameless: List<Beacon>, val paired: List<Beacon>, val earlier: List<Beacon>, val newSince: Long) {
    companion object {
        /**
         * @param isOwn those that the app itself has a line to, or that are listed among the devices that take orders
         */
        fun of(beacons: List<Beacon>, book: List<SeenDevice>, now: Long, isOwn: (Beacon) -> Boolean = { false }): Roster {
            val others = beacons.filterNot(isOwn)
            val (connected, rest) = others.partition { it.isConnected }
            val (here, away) = rest.partition { it.isHere }
            val (known, nameless) = here.partition { it.name.isNotEmpty() || it.guess.isNotEmpty() || it.isPaired }
            val present = beacons.flatMapTo(HashSet()) { listOf(it.address, it.twin) }
            // On the very first look, everybody is new, which tells nobody anything.
            val oldest = book.minOfOrNull { it.first } ?: Long.MAX_VALUE / 2
            return Roster(
                connected, known.sortedWith(compareByDescending<Beacon> { it.isPaired }.thenByDescending { it.signal ?: -200 }).take(MOST), nameless.sortedByDescending { it.signal ?: -200 }.take(MOST), away.filter { it.isPaired }.sortedBy { it.title.lowercase() },
                book.filter { it.address !in present }.take(MOST).map { it.toBeacon() }, maxOf(oldest + 60_000, now - 3_600_000),
            )
        }

        private const val MOST = 80

        /** "TV, Printer and 4 more". */
        fun some(names: List<String>, most: Int = 3): String = when {
            names.isEmpty() -> ""
            names.size == 1 -> names[0]
            names.size <= most -> names.dropLast(1).joinToString() + " and " + names.last()
            else -> names.take(most - 1).joinToString() + " and ${names.size - most + 1} more"
        }
    }
}

/** How a device is, in a few words. "" when it does not say. */
fun Doing.brief(): String {
    val air = climate
    return when {
        air != null -> if (air.on) "${air.mode.label} · ${air.temperature}°" else "Off"
        title.isNotEmpty() -> title
        on == true && speed != null -> "On · Speed $speed"
        on == true && brightness != null -> "On · $brightness%"
        on == true && volume != null -> "On · Volume $volume"
        on != null -> if (on) "On" else "Off"
        volume != null -> "Volume $volume"
        else -> ""
    }
}

/** What a button of a widget does. One touch has to be enough, so there are only small steps and no values to set. */
enum class Quick(val label: String, private val key: Key) {
    POWER("Turn on or off", Key.POWER),
    QUIETER("Quieter", Key.VOLUME_DOWN), LOUDER("Louder", Key.VOLUME_UP), MUTE("Mute", Key.MUTE),
    PREVIOUS("Previous", Key.PREVIOUS), PLAY("Play or pause", Key.PLAY_PAUSE), NEXT("Next", Key.NEXT),
    DIMMER("Dimmer", Key.DIMMER), BRIGHTER("Brighter", Key.BRIGHTER),
    SLOWER("Slower", Key.SPEED_DOWN), FASTER("Faster", Key.SPEED_UP),
    COOLER("One degree cooler", Key.TEMPERATURE_DOWN), WARMER("One degree warmer", Key.TEMPERATURE_UP),
    UP("Up", Key.UP), DOWN("Down", Key.DOWN), LEFT("Left", Key.LEFT), RIGHT("Right", Key.RIGHT), OK("OK", Key.OK), BACK("Back", Key.BACK), HOME("Home", Key.HOME),
    NIGHT_LIGHT("Night light", Key.NIGHT), WARM_WHITE("Warm white", Key.WARMER), DAYLIGHT("Daylight", Key.WHITE),
    ;

    /** Does it in the way that the device knows: by setting a value where it takes one, or else with a button. */
    fun perform(line: Line) {
        val skills = line.skills.value
        val doing = line.state.value
        val air = doing.climate
        when (this) {
            POWER -> {
                val on = doing.on ?: air?.on
                if (skills.switches && on != null) line.power(!on) else line.press(if (skills.keys.isEmpty() || Key.POWER in skills.keys) Key.POWER else if (on == true && Key.POWER_OFF in skills.keys) Key.POWER_OFF else Key.POWER_ON)
            }
            QUIETER, LOUDER -> if (key in skills.keys || !skills.volume) line.press(key) else line.turn(Dial.VOLUME, ((doing.volume ?: 30) + if (this == LOUDER) 5 else -5).coerceIn(0, 100))
            PLAY -> line.press(if (key in skills.keys || Key.PLAY !in skills.keys) key else if (doing.playing == true) Key.PAUSE else Key.PLAY)
            DIMMER, BRIGHTER -> if (skills.brightness) line.turn(Dial.BRIGHTNESS, ((doing.brightness ?: 50) + if (this == BRIGHTER) 20 else -20).coerceIn(1, 100)) else line.press(key)
            // Many remotes for fans have one button that goes round.
            SLOWER, FASTER -> if (skills.speeds > 0) line.turn(Dial.SPEED, ((doing.speed ?: 1) + if (this == FASTER) 1 else -1).coerceIn(1, skills.speeds)) else line.press(if (key in skills.keys || Key.SPEED !in skills.keys) key else Key.SPEED)
            COOLER, WARMER -> if (air != null) line.cool(air.copy(on = true, temperature = (air.temperature + if (this == WARMER) 1 else -1).coerceIn(skills.climate ?: 16..30))) else line.press(key)
            NIGHT_LIGHT, WARM_WHITE, DAYLIGHT -> {
                val scene = skills.choices.firstOrNull { it.title.equals(label, ignoreCase = true) }
                val warmth = skills.warmth
                when {
                    scene != null -> line.choose(scene)
                    warmth != null -> line.turn(Dial.WARMTH, (if (this == DAYLIGHT) 6500 else 2700).coerceIn(warmth))
                    skills.color -> line.paint(Paint.white(if (this == DAYLIGHT) 6500 else 2700))
                    key in skills.keys -> return line.press(key)
                    this != NIGHT_LIGHT -> throw CannotDo("This lamp has only one white")
                }
                if (scene == null && this == NIGHT_LIGHT) line.turn(Dial.BRIGHTNESS, 5)
            }
            else -> line.press(key)
        }
    }

    companion object {
        /** Lamps that can change their white, as far as the way to them tells. */
        private val shades = setOf(Way.WIZ, Way.YEELIGHT, Way.LIFX, Way.TAPO, Way.HUE, Way.NANOLEAF, Way.GOVEE, Way.MAGIC_HOME)

        /** The few that somebody wants most, for one line. */
        fun few(gadget: Gadget): List<Quick> = when (gadget.kind) {
            GadgetKind.TV, GadgetKind.BOX, GadgetKind.PROJECTOR -> listOf(POWER, QUIETER, LOUDER)
            GadgetKind.PLAYER -> listOf(POWER, PLAY, NEXT)
            GadgetKind.SPEAKER, GadgetKind.HEADSET, GadgetKind.CAR -> if (gadget.way == Way.SOUND) listOf(PLAY, QUIETER, LOUDER) else listOf(POWER, QUIETER, LOUDER)
            GadgetKind.LIGHT -> listOf(POWER, DIMMER, BRIGHTER)
            GadgetKind.FAN -> listOf(POWER, SLOWER, FASTER)
            GadgetKind.AIR -> listOf(POWER, COOLER, WARMER)
            GadgetKind.HUB -> if (gadget.way == Way.BROADLINK) emptyList() else listOf(POWER)
            else -> if (gadget.way == Way.KEYBOARD) listOf(PLAY, QUIETER, LOUDER) else listOf(POWER)
        }

        /** Everything for a widget that is the remote control of one device, line by line. Null leaves a gap. */
        fun pad(gadget: Gadget): List<List<Quick?>> = when (gadget.kind) {
            GadgetKind.TV, GadgetKind.BOX, GadgetKind.PROJECTOR, GadgetKind.PLAYER, GadgetKind.COMPUTER -> listOf(listOf(POWER, BACK, UP, HOME, LOUDER), listOf(MUTE, LEFT, OK, RIGHT, QUIETER), listOf(PREVIOUS, PLAY, DOWN, NEXT, null))
            GadgetKind.SPEAKER, GadgetKind.HEADSET, GadgetKind.CAR -> listOf(listOf(PREVIOUS, PLAY, NEXT), if (gadget.way == Way.SOUND) listOf(QUIETER, MUTE, LOUDER) else listOf(QUIETER, POWER, LOUDER))
            GadgetKind.LIGHT -> listOfNotNull(few(gadget), if (gadget.way in shades) listOf(NIGHT_LIGHT, WARM_WHITE, DAYLIGHT) else null)
            else -> listOf(few(gadget)).filter { it.isNotEmpty() }
        }
    }
}
