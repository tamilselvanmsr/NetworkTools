package io.github.tamilselvanmsr.networktools.core.control

import io.github.tamilselvanmsr.networktools.core.net.NetBinder
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/** The languages that this app speaks with other people's devices. Where a device understands several, the first one here can do the most. */
enum class Way(val label: String, /** What a person has to do the first time, or "" for nothing. */ val effort: String = "") {
    ANDROID_TV("Android TV remote", "The TV shows a code to type in, once"),
    SAMSUNG("Samsung TV", "The TV asks once whether to allow it"),
    LG("LG webOS TV", "The TV asks once whether to allow it"),
    ROKU("Roku"),
    FIRE_TV("Fire TV", "The TV shows a code to type in, once"),
    VIZIO("Vizio SmartCast", "The TV shows a code to type in, once"),
    SONY("Sony Bravia", "The TV shows a code to type in, once"),
    PHILIPS("Philips TV"),
    PANASONIC("Panasonic TV"),
    DENON("Denon and Marantz"),
    YAMAHA("Yamaha MusicCast"),
    ONKYO("Onkyo and Pioneer"),
    SOUNDTOUCH("Bose SoundTouch"),
    KODI("Kodi"),
    CAST("Google Cast"),
    RENDERER("UPnP player"),
    WIZ("WiZ"),
    YEELIGHT("Yeelight", "Turn on LAN Control for it in the Yeelight app first"),
    LIFX("LIFX"),
    KASA("TP-Link Kasa"),
    TAPO("TP-Link Tapo", "Needs the login of the Tapo app, which stays on this phone"),
    MAGIC_HOME("Magic Home"),
    GOVEE("Govee", "Turn on LAN Control for it in the Govee app first"),
    TASMOTA("Tasmota"),
    SHELLY("Shelly"),
    WLED("WLED"),
    HUE("Philips Hue", "Press the button on the bridge, once"),
    NANOLEAF("Nanoleaf", "Hold its power button until the light blinks, once"),
    ELGATO("Elgato Key Light"),
    BROADLINK("Broadlink hub"),
    BLUETOOTH("Bluetooth"),
    INFRARED("Infrared"),
    KEYBOARD("Bluetooth remote", "The device asks once whether to pair with this phone"),
    SOUND("Bluetooth sound"),
    ;

    /** What carries the orders. */
    val medium: String get() = if (this == BLUETOOTH || this == KEYBOARD || this == SOUND) "Bluetooth" else if (this == INFRARED) "infrared" else "the network"
}

/** Devices that say by themselves how they are, without disturbing anybody. */
private val telling = setOf(Way.WIZ, Way.YEELIGHT, Way.LIFX, Way.KASA, Way.TAPO, Way.MAGIC_HOME, Way.GOVEE, Way.TASMOTA, Way.SHELLY, Way.WLED, Way.HUE, Way.NANOLEAF, Way.ELGATO, Way.DENON, Way.YAMAHA, Way.ONKYO, Way.SOUNDTOUCH, Way.ROKU, Way.CAST, Way.RENDERER, Way.SOUND, Way.INFRARED)
val Way.tells: Boolean get() = this in telling

/**
 * Whether the device wants something from the person before it lets the phone in, such as the code on its screen. That never begins by itself. Whoever
 * makes the phone a keyboard has chosen the device for that already, and some lamps only need a setting in their own app.
 */
val Way.asks: Boolean get() = effort.isNotEmpty() && this != Way.YEELIGHT && this != Way.GOVEE && this != Way.KEYBOARD

/** Whether it reaches the device without a network. */
val Way.isNear: Boolean get() = this >= Way.BLUETOOTH

/**
 * A device that can be told what to do.
 *
 * @param key stays the same, also when the device gets another address
 * @param details what [way] needs to know about it
 */
data class Gadget(
    val key: String, val way: Way, val kind: GadgetKind, val address: String, val port: Int = 0,
    val maker: String = "", val model: String = "", val name: String = "", val details: Map<String, String> = emptyMap(),
) {
    val title: String get() = name.ifEmpty { listOf(maker, model).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { "${way.label} at $address" } }
    val subtitle: String get() = listOf(listOf(maker, model).filter { it.isNotEmpty() && !title.contains(it, ignoreCase = true) }.joinToString(" "), address).filter { it.isNotEmpty() }.joinToString(" · ")

    fun toJson(): JSONObject = JSONObject().put("key", key).put("way", way.name).put("kind", kind.name).put("address", address).put("port", port).put("maker", maker).put("model", model).put("name", name).put("details", JSONObject(details))

    companion object {
        fun fromJson(json: JSONObject): Gadget? {
            val way = Way.entries.firstOrNull { it.name == json.optString("way") } ?: return null
            val details = json.optJSONObject("details") ?: JSONObject()
            return Gadget(
                json.optString("key").ifEmpty { return null }, way, GadgetKind.entries.firstOrNull { it.name == json.optString("kind") } ?: GadgetKind.OTHER, json.optString("address"), json.optInt("port"),
                json.optString("maker"), json.optString("model"), json.optString("name"), details.keys().asSequence().associateWith { details.optString(it) },
            )
        }
    }
}

/**
 * A device as its owner sees it, with all the ways to control it. The best one comes first.
 *
 * @param name what the owner calls it, or "" for its own name
 */
data class Appliance(val id: String, val ways: List<Gadget>, val name: String = "", val kind: GadgetKind = kindOf(ways)) {
    val best: Gadget get() = ways.first()
    val address: String get() = best.address
    val maker: String get() = ways.firstNotNullOfOrNull { it.maker.ifEmpty { null } }.orEmpty()
    val model: String get() = ways.firstNotNullOfOrNull { it.model.ifEmpty { null } }.orEmpty()
    val title: String get() = name.ifEmpty { ways.firstNotNullOfOrNull { it.name.ifEmpty { null } } ?: best.title }
    val subtitle: String get() = listOf(listOf(maker, model).filter { it.isNotEmpty() && !title.contains(it, ignoreCase = true) }.joinToString(" "), address.takeIf { !best.way.isNear }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { best.way.label }

    /** The same device, seen again: it may have moved to another address, or offer more than before. */
    fun meets(other: Appliance): Boolean = ways.any { way -> other.ways.any { it.key == way.key } }
    fun updated(seen: Appliance): Appliance {
        val all = (seen.ways + ways.filter { old -> seen.ways.none { it.way == old.way } }.map { if (it.way.isNear || seen.best.way.isNear) it else it.copy(address = seen.address) }).sortedBy { it.way }
        return copy(ways = all, kind = if (kind == kindOf(ways)) kindOf(all) else kind)
    }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("kind", kind.name).put("ways", org.json.JSONArray(ways.map { it.toJson() }))

    companion object {
        fun fromJson(json: JSONObject): Appliance? {
            val ways = json.optJSONArray("ways")?.let { all -> (0..<all.length()).mapNotNull { index -> all.optJSONObject(index)?.let(Gadget::fromJson) } }.orEmpty().ifEmpty { return null }
            return Appliance(json.optString("id").ifEmpty { return null }, ways, json.optString("name"), GadgetKind.entries.firstOrNull { it.name == json.optString("kind") } ?: kindOf(ways))
        }

        private fun kindOf(ways: List<Gadget>) = ways.firstOrNull { it.kind != GadgetKind.OTHER }?.kind ?: GadgetKind.OTHER

        /** One entry for everything that answers at the same address. A group of speakers is a device of its own. */
        fun of(gadgets: Collection<Gadget>): List<Appliance> = gadgets.groupBy { if (it.address.isEmpty() || it.way.isNear || "group" in it.details) it.key else it.address }.values.map { same ->
            val ways = same.distinctBy { it.way }.sortedBy { it.way }
            Appliance(ways.first().key, ways)
        }.sortedWith(compareBy({ it.kind }, { it.title.lowercase() }))
    }
}

/** What can be set to a value rather than pressed. */
enum class Dial(val label: String) { VOLUME("Volume"), BRIGHTNESS("Brightness"), WARMTH("Warmth"), SPEED("Speed"), POSITION("Position"), SATURATION("Saturation") }

/**
 * Something with a name to choose from, such as an app, an input or a light scene.
 *
 * @param isMissing whether the device did not have it the last time
 * @param isThere whether the device has it for sure. An Android TV never says which apps it has, so some of them are neither
 */
data class Choice(val id: String, val title: String, val group: String = "", val isMissing: Boolean = false, val isThere: Boolean = !isMissing)

/** What a device can do. This may turn out only after talking to it. */
data class Skills(
    val keys: Set<Key> = emptySet(),
    /** Whether it can be turned on and off for sure, instead of only the other way round. */
    val switches: Boolean = false,
    val volume: Boolean = false, val brightness: Boolean = false, val color: Boolean = false,
    /** In kelvin. */
    val warmth: IntRange? = null,
    /** How many speeds there are. */
    val speeds: Int = 0,
    val position: Boolean = false,
    val choices: List<Choice> = emptyList(),
    /** Whether it takes text from a keyboard. */
    val text: Boolean = false,
    /** Whether it has a pointer that can be moved. */
    val pointer: Boolean = false,
    /** Whether it plays or opens an address from the web. */
    val links: Boolean = false,
    /** Whether it listens to what somebody says into the phone. */
    val voice: Boolean = false,
    /** Lights and plugs may have several parts that switch by themselves. */
    val parts: List<Choice> = emptyList(),
    /** The temperatures of an air conditioner that takes an [AcState]. */
    val climate: IntRange? = null,
) {
    /** For the journal. */
    fun describe(): String = listOfNotNull(
        if (keys.isEmpty()) null else "Buttons: ${keys.joinToString { it.label }}", if (switches) "Can be turned on and off for sure" else null,
        listOfNotNull(if (volume) "volume" else null, if (brightness) "brightness" else null, if (color) "colour" else null, warmth?.let { "warmth ${it.first} to ${it.last} K" }, if (speeds > 0) "$speeds speeds" else null, if (position) "position" else null, if (text) "text" else null, if (pointer) "pointer" else null, if (links) "links" else null, climate?.let { "${it.first} to ${it.last} °C" }).ifEmpty { null }?.let { "Takes: ${it.joinToString()}" },
        if (choices.isEmpty()) null else "To choose from: ${choices.take(40).joinToString { it.title }}", if (parts.isEmpty()) null else "Parts: ${parts.joinToString { it.title }}",
    ).joinToString("\n")
}

/** What a device is doing. Null means that it does not say. */
data class Doing(
    val on: Boolean? = null, val volume: Int? = null, val muted: Boolean? = null, val brightness: Int? = null, val color: Int? = null, val warmth: Int? = null, val speed: Int? = null,
    val playing: Boolean? = null, val title: String = "", val source: String = "", /** In seconds. */ val position: Int? = null, val length: Int? = null, val scene: String = "",
    /** Such as "12.4 W". */
    val facts: List<Pair<String, String>> = emptyList(),
    /** By the identifiers of the parts. */
    val parts: Map<String, Boolean> = emptyMap(),
    /** Whether a text field is waiting for input. */
    val wantsText: Boolean = false,
    val climate: AcState? = null,
)

/** A button may be touched shortly, or stay down for a while. */
enum class Touch { TAP, DOWN, UP }

/** How a device gets to the person in front of the phone. The functions wait. */
interface Host {
    /** Shows what to do while the device waits for an answer on its own screen. "" takes it away. */
    fun hint(text: String)

    /** Asks for the code that a device shows. Null when the person gives up. */
    fun code(title: String, text: String, length: Int, isHex: Boolean): String?

    /** Asks for a name and a password. Null when the person gives up. */
    fun login(title: String, text: String): Pair<String, String>?

    /** What was agreed with this device earlier, such as a password that it has given out. */
    operator fun get(name: String): String?
    operator fun set(name: String, value: String?)

    /** Whether the person wants to be asked right now. Otherwise nothing may appear on the screen of the device. */
    fun mayPair(): Boolean = true
}

/** The device wants to be paired, but nobody has asked for that. */
class NotPaired : IOException("The device has to be paired with this phone")

/** The person has given up, or the device has said no. */
class NotAllowed(message: String) : IOException(message)

/** A device that does not know a command. */
class CannotDo(message: String = "This device cannot do that") : IOException(message)

/**
 * The line to a device. All functions wait for the device and fail with an [IOException] when it does not answer.
 * They come one at a time.
 */
abstract class Line(val gadget: Gadget, protected val binder: NetBinder) : AutoCloseable {
    private val abilities = MutableStateFlow(Skills())
    private val doing = MutableStateFlow(Doing())
    open val skills: StateFlow<Skills> get() = abilities
    open val state: StateFlow<Doing> get() = doing

    /** False when it has to be opened again. Lines without a lasting connection always say true. */
    open val isAlive: Boolean get() = true

    /** The least time between two values of a slider, in milliseconds. Some devices stop listening when they get too many. */
    open val pace: Long get() = 80

    /** Whether it wants to know when a button goes down and when it comes up. The others get [press] and, while the button stays down, [again]. */
    open val holds: Boolean get() = false

    /** Connects and finds out what the device can do. */
    abstract fun open(host: Host)

    /** Finds out what the device is doing now. */
    open fun refresh() = Unit
    open fun press(key: Key, touch: Touch = Touch.TAP): Unit = throw CannotDo()

    /** The button is still down. */
    open fun again(key: Key) = press(key)
    open fun power(on: Boolean): Unit = press(if (on) Key.POWER_ON else Key.POWER_OFF)
    open fun turn(dial: Dial, value: Int): Unit = throw CannotDo()

    /** @param rgb 0xRRGGBB */
    open fun paint(rgb: Int): Unit = throw CannotDo()
    open fun choose(choice: Choice): Unit = throw CannotDo()

    /** Ends a light scene or an effect. @param before how the light was the last time that it had none */
    open fun leave(choice: Choice, before: Doing) {
        val skills = skills.value
        val warmth = skills.warmth
        val plain = skills.choices.firstOrNull { it.id != choice.id && it.title.lowercase() in plainLooks }
        when {
            plain != null -> choose(plain)
            warmth != null && (before.color == null || !skills.color) -> turn(Dial.WARMTH, (before.warmth ?: 2700).coerceIn(warmth))
            skills.color -> paint(before.color ?: 0xFFFFFF)
            skills.brightness -> turn(Dial.BRIGHTNESS, before.brightness ?: 100)
            else -> throw CannotDo("This device only knows how to change to another one")
        }
    }
    open fun switch(part: String, on: Boolean): Unit = throw CannotDo()

    /** Which of the parts the other commands are for. "" for all of them. */
    open fun focus(part: String) = Unit
    open fun type(text: String): Unit = throw CannotDo()

    /** Plays music or a film from the web, or opens a page. */
    open fun show(link: String): Unit = throw CannotDo()
    open fun move(x: Int, y: Int): Unit = throw CannotDo()
    open fun click(): Unit = throw CannotDo()
    open fun scroll(y: Int): Unit = throw CannotDo()
    open fun cool(state: AcState): Unit = throw CannotDo()
    override fun close() = Unit

    protected fun can(skills: Skills) {
        abilities.value = skills
    }

    protected fun now(edit: (Doing) -> Doing) = doing.update(edit)

    companion object {
        const val PATIENCE = 4000
        private val plainLooks = setOf("solid", "static", "*solid*", "none")
    }
}

/** Colours as the lights understand them. */
object Paint {
    fun red(rgb: Int) = (rgb shr 16) and 0xFF
    fun green(rgb: Int) = (rgb shr 8) and 0xFF
    fun blue(rgb: Int) = rgb and 0xFF
    fun of(red: Int, green: Int, blue: Int): Int = (red.coerceIn(0, 255) shl 16) or (green.coerceIn(0, 255) shl 8) or blue.coerceIn(0, 255)

    /** @return hue from 0 to 360, saturation and value from 0 to 1 */
    fun hsv(rgb: Int): Triple<Float, Float, Float> {
        val r = red(rgb) / 255f
        val g = green(rgb) / 255f
        val b = blue(rgb) / 255f
        val most = maxOf(r, g, b)
        val span = most - minOf(r, g, b)
        val hue = when {
            span == 0f -> 0f
            most == r -> ((g - b) / span + 6) % 6
            most == g -> (b - r) / span + 2
            else -> (r - g) / span + 4
        } * 60
        return Triple(hue, if (most == 0f) 0f else span / most, most)
    }

    fun rgb(hue: Float, saturation: Float, value: Float = 1f): Int {
        fun part(n: Int): Int {
            val k = (n + hue / 60) % 6
            return ((value - value * saturation * maxOf(0f, minOf(k, 4 - k, 1f))) * 255 + 0.5f).toInt()
        }
        return of(part(5), part(3), part(1))
    }

    /** About what white looks like at a temperature, after Tanner Helland's approximation. */
    fun white(kelvin: Int): Int {
        val t = kelvin.coerceIn(1000, 12000) / 100.0
        val red = if (t <= 66) 255.0 else 329.7 * Math.pow(t - 60, -0.1332)
        val green = if (t <= 66) 99.47 * Math.log(t) - 161.12 else 288.12 * Math.pow(t - 60, -0.0755)
        val blue = if (t >= 66) 255.0 else if (t <= 19) 0.0 else 138.52 * Math.log(t - 10) - 305.04
        return of(red.toInt(), green.toInt(), blue.toInt())
    }
}
