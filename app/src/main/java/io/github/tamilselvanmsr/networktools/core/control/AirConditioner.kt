package io.github.tamilselvanmsr.networktools.core.control

enum class AcMode(val label: String) { COOL("Cool"), HEAT("Heat"), DRY("Dry"), FAN("Fan"), AUTO("Auto") }

/** How an air conditioner is to run. @param fan 0 for automatic, up to 3 for the strongest */
data class AcState(val on: Boolean = true, val mode: AcMode = AcMode.COOL, val temperature: Int = 24, val fan: Int = 0, val swing: Boolean = false) {
    fun write(): String = "${if (on) 1 else 0} ${mode.name} $temperature $fan ${if (swing) 1 else 0}"

    companion object {
        fun parse(text: String): AcState? = runCatching { text.split(' ').let { (on, mode, temperature, fan, swing) -> AcState(on == "1", AcMode.valueOf(mode), temperature.toInt(), fan.toInt(), swing == "1") } }.getOrNull()
    }
}

/**
 * The languages of air conditioners. Unlike other remote controls, theirs know the whole state and send all of it with
 * every press. Most brands use the electronics of one of these makers.
 *
 * @param brands where it is known to be in use
 */
enum class AcScheme(val label: String, val brands: List<String>, val range: IntRange) {
    COOLIX("Coolix", listOf("Midea", "Carrier", "Beko", "Bosch", "Toshiba", "Trane", "Electrolux", "Comfee", "Kaysun", "Airwell", "Lennox", "Tadiran", "Sinclair", "Kastron", "Blue Star"), 17..30),
    MIDEA("Midea", listOf("Midea", "Carrier", "Comfee", "Pioneer", "Keystone", "Danby", "Electrolux", "Insignia", "Mr. Cool"), 17..30),
    LG("LG", listOf("LG", "General Electric"), 16..30),
    LG_NEW("LG, newer", listOf("LG"), 16..30),
    SAMSUNG("Samsung", listOf("Samsung"), 16..30),
    GREE("Gree", listOf("Gree", "Lloyd", "Tornado", "Cooper & Hunter", "Trane", "Green", "RusClimate", "Vailland", "Ultimate", "Electrolux", "EKOKAI"), 16..30),
    DAIKIN("Daikin", listOf("Daikin"), 16..30),
    DAIKIN_NEW("Daikin, newer", listOf("Daikin"), 16..30),
    MITSUBISHI("Mitsubishi Electric", listOf("Mitsubishi"), 16..31),
    PANASONIC("Panasonic", listOf("Panasonic"), 16..30),
    FUJITSU("Fujitsu", listOf("Fujitsu", "O General", "General"), 16..30),
    TOSHIBA("Toshiba", listOf("Toshiba", "Carrier"), 17..30),
    VOLTAS("Voltas", listOf("Voltas"), 16..30),
    TCL("TCL", listOf("TCL", "Daewoo", "Electrolux", "Teknopoint", "Leberg"), 16..31),
    TCL_OTHER("TCL for other brands", listOf("Mitsubishi", "LG", "Shivaki", "Tora", "Black & Decker", "Teknopoint", "TCL"), 16..31),
    HAIER("Haier", listOf("Haier", "Daichi", "Mabe"), 16..30),
    ELECTRA("Electra", listOf("Electra", "AUX", "Blue Star", "Frigidaire", "Centek", "AEG", "Subtropic", "Delonghi"), 16..32),
    ;

    fun signal(wanted: AcState): IrSignal {
        val state = wanted.copy(temperature = wanted.temperature.coerceIn(range))
        return IrSignal(
            38_000,
            when (this) {
                COOLIX -> coolix(state)
                MIDEA -> midea(state)
                LG -> lg(state, 8500, 4250, 550)
                LG_NEW -> lg(state, 3200, 9900, 480)
                SAMSUNG -> samsung(state)
                GREE -> gree(state)
                DAIKIN -> daikin(state)
                DAIKIN_NEW -> daikinNew(state)
                MITSUBISHI -> mitsubishi(state)
                PANASONIC -> panasonic(state)
                FUJITSU -> fujitsu(state)
                TOSHIBA -> toshiba(state)
                VOLTAS -> voltas(state)
                TCL -> tcl(state, isOwn = true)
                TCL_OTHER -> tcl(state, isOwn = false)
                HAIER -> haier(state)
                ELECTRA -> electra(state)
            },
        )
    }

    /** The lengths of light and dark that make up ones and zeros. */
    private class Clock(val light: Int, val one: Int, val zero: Int, val isLowFirst: Boolean = true) {
        fun bytes(vararg bytes: Int): List<Int> = bytes.flatMap { byte -> (0..7).flatMap { index -> listOf(light, if ((byte shr (if (isLowFirst) index else 7 - index)) and 1 == 1) one else zero) } }
    }

    private fun <T> AcMode.pick(cool: T, heat: T, dry: T, fan: T, auto: T): T = when (this) {
        AcMode.COOL -> cool
        AcMode.HEAT -> heat
        AcMode.DRY -> dry
        AcMode.FAN -> fan
        AcMode.AUTO -> auto
    }

    /** Three bytes, each followed by its opposite, and all of it twice. */
    private fun coolix(state: AcState): List<Int> {
        val temperature = intArrayOf(0, 1, 3, 2, 6, 7, 5, 4, 12, 13, 9, 8, 10, 11)[state.temperature - 17]
        // In these modes, the unit decides about the wind.
        val fan = if (state.mode == AcMode.AUTO || state.mode == AcMode.DRY) 0 else intArrayOf(5, 4, 2, 1)[state.fan]
        val last = if (state.mode == AcMode.FAN) 0xE4 else (temperature shl 4) or (state.mode.pick(0, 3, 1, 1, 2) shl 2)
        val clock = Clock(560, 1680, 560, isLowFirst = false)
        fun message(a: Int, b: Int, c: Int) = listOf(4480, 4480).let { start -> start + clock.bytes(a, a.inv(), b, b.inv(), c, c.inv()) + listOf(560, 5200) }.let { it + it }
        if (!state.on) return finished(message(0xB2, 0x7B, 0xE0))
        return finished(message(0xB2, (fan shl 5) or 0x1F, last))
    }

    private fun midea(state: AcState): List<Int> {
        val first = (if (state.on) 0x80 else 0) or (state.fan shl 3) or state.mode.pick(0, 3, 1, 4, 2)
        val bytes = intArrayOf(0xA1, first, 0x40 or (state.temperature - 17), 0xFF, 0xFF)
        fun turned(byte: Int) = Integer.reverse(byte) ushr 24
        val all = bytes + turned(-bytes.sumOf(::turned) and 0xFF)
        val clock = Clock(560, 1680, 560, isLowFirst = false)
        fun message(bytes: IntArray) = listOf(4480, 4480) + clock.bytes(*bytes) + listOf(560, 5600)
        return finished(message(all) + message(IntArray(all.size) { all[it].inv() }))
    }

    private fun lg(state: AcState, start: Int, pause: Int, light: Int): List<Int> {
        // Six steps: the temperature, how strong, and the sum of the digits.
        var value = 0x8800000
        value = value or if (!state.on) 0xC0050 else (state.mode.pick(0, 4, 1, 2, 3) shl 12) or ((state.temperature - 15) shl 8) or (intArrayOf(5, 0, 2, 4)[state.fan] shl 4)
        val sum = (1..4).sumOf { (value shr (it * 4)) and 0xF } and 0xF
        value = value or sum
        return finished(listOf(start, pause) + (27 downTo 0).flatMap { listOf(light, if ((value shr it) and 1 == 1) 1600 else 550) } + light)
    }

    private fun samsung(state: AcState): List<Int> {
        val power = if (state.on) 0xF0 else 0xC0
        val fan = intArrayOf(0, 2, 4, 5)[state.fan].let { if (state.mode == AcMode.AUTO) 6 else it }
        val parts = listOf(
            intArrayOf(0x02, 0x02, 0x00, 0, 0, 0, power), intArrayOf(0x01, 0x02, 0x00, 0, 0, 0, 0),
            intArrayOf(0x01, 0x02, if (state.swing) 0xA0 else 0xF0, 0x71, (state.temperature - 16) shl 4, 1 or (fan shl 1) or (state.mode.pick(1, 4, 2, 3, 0) shl 4), power),
        )
        val clock = Clock(586, 1432, 436)
        return finished(
            listOf(690, 17844) + parts.flatMap { part ->
                val sum = (part.sumOf(Integer::bitCount)) xor 0xFF
                part[1] = part[1] or ((sum and 0xF) shl 4)
                part[2] = part[2] or ((sum shr 4) and 0xF)
                listOf(3086, 8864) + clock.bytes(*part) + listOf(586, 2886)
            },
        )
    }

    private fun gree(state: AcState): List<Int> {
        val first = state.mode.pick(1, 4, 2, 3, 0) or (if (state.on) 8 else 0) or (state.fan shl 4) or (if (state.swing) 0x40 else 0)
        // Its lamp is on, and the newer ones want to see the power here, too.
        val bytes = intArrayOf(first, state.temperature - 16, 0x20 or (if (state.on) 0x40 else 0), 0x50, if (state.swing) 1 else 0, 0x20, 0, 0)
        bytes[7] = ((10 + (0..3).sumOf { bytes[it] and 0xF } + (4..6).sumOf { bytes[it] shr 4 }) and 0xF) shl 4
        val clock = Clock(620, 1600, 540)
        return finished(listOf(9000, 4500) + clock.bytes(*bytes.copyOf(4)) + listOf(620, 540, 620, 1600, 620, 540, 620, 19980) + clock.bytes(*bytes.copyOfRange(4, 8)) + 620)
    }

    private fun daikin(state: AcState): List<Int> =
        daikin(intArrayOf(0x11, 0xDA, 0x27, 0x00, 0xC5, 0x00, 0x00), intArrayOf(0x11, 0xDA, 0x27, 0x00, 0x42, 0x00, 0x00), daikin(state, 8) + intArrayOf(0x00, 0x00, 0x06, 0x60, 0x00, 0x00, 0xC1, 0x80, 0x00))

    private fun daikinNew(state: AcState): List<Int> = daikin(daikin(state, 0) + intArrayOf(0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0xC5, 0x00, 0x00))

    private fun daikin(state: AcState, always: Int): IntArray {
        val temperature = if (state.mode == AcMode.DRY) 0xC0 else if (state.mode == AcMode.FAN) 25 * 2 else state.temperature * 2
        val mode = (state.mode.pick(3, 4, 2, 6, 0) shl 4) or always or (if (state.on) 1 else 0)
        return intArrayOf(0x11, 0xDA, 0x27, 0x00, 0x00, mode, temperature, 0x00, (intArrayOf(0xA, 3, 5, 7)[state.fan] shl 4) or (if (state.swing) 0xF else 0))
    }

    private fun daikin(vararg messages: IntArray): List<Int> {
        val clock = Clock(428, 1280, 428)
        val start = List(5) { listOf(428, 428) }.flatten() + listOf(428, 25_000)
        return finished(start + messages.flatMap { bytes -> listOf(3500, 1728) + clock.bytes(*bytes, bytes.sum() and 0xFF) + listOf(428, 29_000) })
    }

    private fun mitsubishi(state: AcState): List<Int> {
        val clock = Clock(450, 1300, 420)
        val fan = (if (state.fan == 0) 0x80 else intArrayOf(0, 1, 2, 3)[state.fan]) or 0x40 or (if (state.swing) 0x38 else 0)
        val bytes = intArrayOf(0x23, 0xCB, 0x26, 0x01, 0x00, if (state.on) 0x20 else 0, state.mode.pick(0x18, 0x08, 0x10, 0x38, 0x20), state.temperature - 16, state.mode.pick(0x36, 0x30, 0x32, 0x36, 0x30), fan, 0, 0, 0, 0, 0, 0, 0)
        val message = listOf(3400, 1750) + clock.bytes(*bytes, bytes.sum() and 0xFF) + listOf(440, 17_100)
        return finished(message + message)
    }

    private fun panasonic(state: AcState): List<Int> {
        val clock = Clock(432, 1296, 432)
        val temperature = if (state.mode == AcMode.FAN) 27 else state.temperature
        val bytes = intArrayOf(
            0x02, 0x20, 0xE0, 0x04, 0x00, (state.mode.pick(3, 4, 2, 6, 0) shl 4) or 8 or (if (state.on) 1 else 0), temperature shl 1, 0x80, (intArrayOf(0xA, 3, 5, 7)[state.fan] shl 4) or (if (state.swing) 0xF else 1), 0x0D,
            0x00, 0x0E, 0xE0, 0x00, 0x00, 0x81, 0x00, 0x00,
        )
        return finished(listOf(3456, 1728) + clock.bytes(0x02, 0x20, 0xE0, 0x04, 0x00, 0x00, 0x00, 0x06) + listOf(432, 10_000) + listOf(3456, 1728) + clock.bytes(*bytes, bytes.sum() and 0xFF) + 432)
    }

    private fun fujitsu(state: AcState): List<Int> {
        val clock = Clock(448, 1182, 390)
        val bytes = if (!state.on) intArrayOf(0x14, 0x63, 0x00, 0x10, 0x10, 0x02, 0xFD) else {
            val body = intArrayOf(0x14, 0x63, 0x00, 0x10, 0x10, 0xFE, 0x09, 0x30, ((state.temperature - 16) shl 4) or 1, state.mode.pick(1, 4, 2, 3, 0), intArrayOf(0, 3, 2, 1)[state.fan] or (if (state.swing) 0x10 else 0), 0, 0, 0, 0x20)
            body + (-body.drop(7).sum() and 0xFF)
        }
        return finished(listOf(3324, 1574) + clock.bytes(*bytes) + 448)
    }

    private fun toshiba(state: AcState): List<Int> {
        val clock = Clock(580, 1600, 490, isLowFirst = false)
        val mode = if (state.on) state.mode.pick(1, 3, 2, 4, 0) else 7
        val bytes = intArrayOf(0xF2, 0x0D, 0x03, 0xFC, 0x01, (state.temperature - 17) shl 4, (intArrayOf(0, 2, 4, 6)[state.fan] shl 5) or mode, 0x00)
        val message = listOf(4400, 4300) + clock.bytes(*bytes, bytes.fold(0, Int::xor)) + listOf(580, 7400)
        return finished(message + message)
    }

    private fun voltas(state: AcState): List<Int> {
        val clock = Clock(1026, 2553, 554)
        val mode = state.mode.pick(8, 2, 4, 1, 8)
        val bytes = intArrayOf(0x33, mode or (intArrayOf(7, 4, 2, 1)[state.fan] shl 5), 0x08 or (if (state.on) 0x80 else 0) or (if (state.swing) 7 else 0), 0x10 or (state.temperature - 16), 0x3B, 0x3B, 0x3B, 0x11, 0x00)
        return finished(clock.bytes(*bytes, bytes.sum().inv() and 0xFF) + 1026)
    }

    private fun tcl(state: AcState, isOwn: Boolean): List<Int> {
        val clock = Clock(500, 1050, 325)
        val bytes = intArrayOf(0x23, 0xCB, 0x26, 0x01, 0x00, 0x20 or (if (state.on) 4 else 0), state.mode.pick(3, 1, 2, 7, 8), 31 - state.temperature, (if (isOwn) 0x40 else 0) or intArrayOf(0, 2, 3, 5)[state.fan] or (if (state.swing) 0x38 else 0), 0, 0, 0, if (isOwn) 0x80 else 0)
        return finished(listOf(3000, 1650) + clock.bytes(*bytes, bytes.sum() and 0xFF) + 500)
    }

    private fun haier(state: AcState): List<Int> {
        val clock = Clock(520, 1650, 550, isLowFirst = false)
        val bytes = intArrayOf(0xA6, ((state.temperature - 16) shl 4) or (if (state.swing) 0xC else 0), 0, 0, if (state.on) 0x40 else 0, intArrayOf(5, 3, 2, 1)[state.fan] shl 5, 0, state.mode.pick(1, 4, 2, 6, 0) shl 5, 0, 0, 0, 0, 5)
        return finished(listOf(3000, 3000, 3000, 4400) + clock.bytes(*bytes, bytes.sum() and 0xFF) + 520)
    }

    private fun electra(state: AcState): List<Int> {
        val clock = Clock(646, 1647, 547)
        val swing = if (state.swing) 0 else 7
        val bytes = intArrayOf(0xC3, swing or ((state.temperature - 8) shl 3), 0xE0, 0, intArrayOf(5, 3, 2, 1)[state.fan] shl 5, 0, state.mode.pick(1, 4, 2, 6, 0) shl 5, 0, 0, if (state.on) 0x20 else 0, 0, if (state.on) 5 else 0)
        return finished(listOf(9166, 4470) + clock.bytes(*bytes, bytes.sum() and 0xFF) + 646)
    }

    /** Ends with a pause, so that nothing follows too soon. */
    private fun finished(times: List<Int>): List<Int> = if (times.size % 2 == 1) times + 40_000 else times.dropLast(1) + 40_000
}
