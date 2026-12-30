package io.github.tamilselvanmsr.networktools.core.control

/**
 * A search for a TV whose remote control is in no list. Most TVs of small brands speak NEC, where a code is only an address and a command. So the app
 * makes up power codes, the likeliest first, and sends them faster than anybody could press.
 */
object DeepSearch {
    /** How many codes fit into one signal. Android takes two seconds at most. */
    const val BLOCK = 17

    /** How many blocks back the right code may be when somebody says that the TV has reacted: a TV takes a moment, and so does a person. */
    private const val BACK = 5
    private const val MOST = 9_000

    /** Belongs to the remotes of factories, which change settings that nobody should touch. */
    private const val FACTORY = 0x88L

    /**
     * @param library tells which addresses and commands real TVs have
     * @return made-up power codes, without those that the library has itself
     */
    fun plan(library: IrLibrary, kind: GadgetKind): List<KnownIr> {
        val real = library.guesses(kind).mapNotNull { guess -> (guess.code as? KnownIr)?.takeIf { it.protocol == IrProtocol.NEC || it.protocol == IrProtocol.NEC_EXT && isDoubled(it.command) } }.toSet()
        val commands = real.groupingBy { it.command and 0xFF }.eachCount()
        val known = real.map { it.protocol to it.address }.toSet()
        // One byte with its opposite, or a zero and a byte. The others are as many as there are grains of sand, so only those that some TV has.
        val plain = (0L..255L).map { IrProtocol.NEC to it } + (1L..254L).map { IrProtocol.NEC_EXT to (it shl 8) }
        val addresses = (known + plain).filter { (protocol, address) -> (address and 0xFF) != FACTORY && !(protocol == IrProtocol.NEC_EXT && address shr 8 == FACTORY) }
        fun weight(address: Pair<IrProtocol, Long>) = if (address in known) 6 else if (address.first == IrProtocol.NEC && address.second < 0x20) 3 else if (address.first == IrProtocol.NEC && address.second.countOneBits() == 1) 3 else 1
        return addresses.flatMap { address -> commands.map { (command, count) -> Triple(address, command, weight(address) * count) } }.sortedByDescending { it.third }.asSequence()
            .map { (address, command, _) -> KnownIr(address.first, address.second, if (address.first == IrProtocol.NEC) command else command or ((command xor 0xFF) shl 8)) }.filter { it !in real }.take(MOST).toList()
    }

    private fun isDoubled(command: Long): Boolean = (command and 0xFF) xor (command shr 8) == 0xFFL

    /** Several codes one after the other in one signal. */
    fun signal(codes: List<KnownIr>): IrSignal = IrSignal(38_000, codes.flatMap { it.press().times })

    /** The codes that somebody may mean who says at [at] that something has happened. @param at of the block that was sent last */
    fun suspects(codes: List<KnownIr>, at: Int): List<KnownIr> = codes.subList((maxOf(0, at - BACK) * BLOCK).coerceAtMost(codes.size), ((at + 1) * BLOCK).coerceAtMost(codes.size))

    fun blocks(codes: List<KnownIr>): Int = (codes.size + BLOCK - 1) / BLOCK

    /** How long the blocks from [at] on take, in seconds. */
    fun seconds(codes: List<KnownIr>, at: Int): Int = ((codes.size - at * BLOCK).coerceAtLeast(0) * 0.112).toInt()

    /**
     * The remote control for a TV whose power button is known now. Remotes with the same address mostly have the same other buttons, too.
     *
     * @return the best such remotes, each with the power button that has worked, or one with nothing but that
     */
    fun remotes(library: IrLibrary, kind: GadgetKind, power: KnownIr, brand: String): List<IrRemote> {
        val button = IrButton(Key.POWER.plain, power)
        val same = library.entries.filter { it.kind == kind }.map { it.remote }.filter { remote -> remote.buttons.count { (it.code as? KnownIr)?.let { code -> code.protocol == power.protocol && code.address == power.address } == true } >= 5 }
        return same.sortedByDescending { it.buttons.size }.take(5).map { it.copy(buttons = listOf(button) + it.buttons.filter { other -> other.key != Key.POWER }) } + IrRemote(brand.ifEmpty { "My ${kind.label}" }, "", kind, listOf(button))
    }
}

/**
 * Finds the one code among several by halves: each answer leaves half of them.
 *
 * @param pool where the right one is
 * @param isTold whether the last one that is left has shown once more that it works
 */
data class Halving(val pool: List<KnownIr>, val isTold: Boolean = false) {
    /** What to send next. */
    val half: List<KnownIr> get() = pool.take((pool.size + 1) / 2)
    val found: KnownIr? get() = pool.singleOrNull()?.takeIf { isTold }

    /** How many more questions there are. */
    val left: Int get() = generateSequence(pool.size) { (it + 1) / 2 }.takeWhile { it > 1 }.count() + 1

    /** @param hasReacted to what [half] holds @return null when nothing is left, so that something else must have turned the TV off */
    fun answer(hasReacted: Boolean): Halving? = when {
        pool.size == 1 -> if (hasReacted) copy(isTold = true) else null
        hasReacted -> Halving(half)
        else -> Halving(pool.drop(half.size))
    }
}
