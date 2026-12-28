package io.github.tamilselvanmsr.networktools.core.control

/**
 * One of the ways in which something types or points on this phone, as Android sees it. A gamepad may have several: its buttons, its
 * touchpad, and the sensors for its movements.
 *
 * @param vendor and [product] tell the exact model, in the numbers of the makers. 0 for unknown
 * @param battery in percent, where Android knows
 */
data class InputPart(
    val name: String, val vendor: Int = 0, val product: Int = 0, val types: Boolean = false, val points: Boolean = false, val touches: Boolean = false, val plays: Boolean = false, val draws: Boolean = false,
    val battery: Int? = null, val isCharging: Boolean = false,
) {
    val isUseful: Boolean get() = types || points || touches || plays || draws

    /** "Keys, pointer", for the page of the device. */
    val abilities: List<String> get() = listOfNotNull(if (types) "Keys" else null, if (points) "Pointer" else null, if (touches) "Touchpad" else null, if (plays) "Buttons and sticks" else null, if (draws) "Pen" else null)
}

/** Keyboards, mice, trackpads and gamepads on this phone. */
object Inputs {
    private val endings = Regex("""\s*(\(avrcp\)|consumer control|system control|keyboard|mouse|touchpad|motion sensors|stylus|pen)$""", RegexOption.IGNORE_CASE)

    private fun plain(name: String) = name.trim().lowercase()

    /** What belongs to a device that goes by one of these names. Android adds a word for each part, such as "Wireless Controller Touchpad". */
    fun of(names: List<String>, all: List<InputPart>): List<InputPart> {
        val wanted = names.filter { it.isNotBlank() }.map(::plain)
        if (wanted.isEmpty()) return emptyList()
        return all.filter { part -> part.isUseful && plain(part.name).let { it in wanted || endings.replace(it, "") in wanted } }
    }

    fun kindOf(parts: List<InputPart>): GadgetKind = when {
        parts.none { it.isUseful } -> GadgetKind.OTHER
        parts.any { it.plays } -> GadgetKind.GAMEPAD
        parts.any { it.draws } && parts.none { it.types } -> GadgetKind.PEN
        parts.any { it.types } -> if (parts.any { it.points || it.touches }) GadgetKind.INPUT else GadgetKind.KEYBOARD
        parts.any { it.touches } -> GadgetKind.TRACKPAD
        else -> GadgetKind.MOUSE
    }

    fun battery(parts: List<InputPart>): Int? = parts.firstNotNullOfOrNull { it.battery }

    /** Apple counts its devices in the same way over cable and over Bluetooth, only under another number for itself. */
    private const val APPLE_USB = 0x05AC
    private const val APPLE_BLUETOOTH = 0x004C

    private val apple = mapOf(
        0x030D to "Magic Mouse", 0x0269 to "Magic Mouse 2", 0x0323 to "Magic Mouse (USB-C)", 0x030E to "Magic Trackpad", 0x0265 to "Magic Trackpad 2", 0x0324 to "Magic Trackpad (USB-C)", 0x0267 to "Magic Keyboard", 0x026C to "Magic Keyboard with numeric keypad",
        0x029C to "Magic Keyboard (2021)", 0x029A to "Magic Keyboard with Touch ID", 0x029F to "Magic Keyboard with Touch ID and numeric keypad", 0x0320 to "Magic Keyboard (USB-C)", 0x0321 to "Magic Keyboard with Touch ID (USB-C)", 0x0322 to "Magic Keyboard with Touch ID and numeric keypad (USB-C)",
    )
    private val others = mapOf(
        (0x054C to 0x0CE6) to "DualSense", (0x054C to 0x0DF2) to "DualSense Edge", (0x054C to 0x05C4) to "DualShock 4", (0x054C to 0x09CC) to "DualShock 4 (second version)", (0x045E to 0x02E0) to "Xbox One controller", (0x045E to 0x02FD) to "Xbox One controller", (0x045E to 0x0B13) to "Xbox controller",
        (0x045E to 0x0B05) to "Xbox Elite controller 2", (0x057E to 0x2006) to "Joy-Con (left)", (0x057E to 0x2007) to "Joy-Con (right)", (0x057E to 0x2009) to "Nintendo Switch Pro controller", (0x18D1 to 0x9400) to "Stadia controller",
    )
    private val makers = mapOf(APPLE_USB to "Apple", APPLE_BLUETOOTH to "Apple", 0x046D to "Logitech", 0x045E to "Microsoft", 0x054C to "Sony", 0x057E to "Nintendo", 0x18D1 to "Google", 0x04E8 to "Samsung", 0x3434 to "Keychron", 0x2DC8 to "8BitDo", 0x056A to "Wacom", 0x17EF to "Lenovo", 0x413C to "Dell", 0x03F0 to "HP", 0x1532 to "Razer", 0x2717 to "Xiaomi", 0x0B05 to "ASUS")

    /** The exact model by its numbers. "" for one that this app does not know by heart. */
    fun modelOf(vendor: Int, product: Int): String = (if (vendor == APPLE_USB || vendor == APPLE_BLUETOOTH) apple[product] else others[vendor to product]).orEmpty()
    fun makerOf(vendor: Int): String = makers[vendor].orEmpty()

    /** How the numbers are written everywhere: "05AC:0269". */
    fun number(part: InputPart): String = if (part.vendor == 0) "" else "%04X:%04X".format(part.vendor, part.product)
}
