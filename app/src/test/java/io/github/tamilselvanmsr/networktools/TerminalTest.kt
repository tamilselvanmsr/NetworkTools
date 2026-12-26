package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.terminal.BoxLines
import io.github.tamilselvanmsr.networktools.core.terminal.CharWidth
import io.github.tamilselvanmsr.networktools.core.terminal.Palette
import io.github.tamilselvanmsr.networktools.core.terminal.Style
import io.github.tamilselvanmsr.networktools.core.terminal.Terminal
import io.github.tamilselvanmsr.networktools.core.terminal.TerminalKey
import io.github.tamilselvanmsr.networktools.core.terminal.TerminalKeys
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

class TerminalTest {
    private val answers = ByteArrayOutputStream()
    private fun terminal(columns: Int = 10, rows: Int = 4, most: Int = 100) = Terminal(columns, rows, most) { answers.write(it) }
    private fun Terminal.shown() = (historySize..<historySize + rows).map { line(it).text().trimEnd() }
    private fun Terminal.style(column: Int, row: Int = 0) = Style(line(historySize + row).styles[column])

    @Test
    fun `writes, wraps and scrolls`() {
        val terminal = terminal()
        terminal.write("one\r\ntwo\r\n0123456789ab\r\nlast\r\nend")
        assertEquals(listOf("0123456789", "ab", "last", "end"), terminal.shown())
        assertEquals(2, terminal.historySize)
        assertEquals("one", terminal.line(0).text().trimEnd())
        assertEquals("one\ntwo\n0123456789ab\nlast\nend", terminal.text(0, 0, 5, 10))
        assertEquals(3 to 3, terminal.cursorX to terminal.cursorY)
        // The cursor waits at the edge, so a full line followed by a break leaves no empty one.
        val full = terminal()
        full.write("0123456789\r\nx")
        assertEquals(listOf("0123456789", "x", "", ""), full.shown())
    }

    @Test
    fun `moves, erases and shifts`() {
        val terminal = terminal()
        terminal.write("abcdefghij\u001B[1;3H\u001B[2P\u001B[1@X")
        assertEquals("abXefghij", terminal.shown()[0])
        terminal.write("\u001B[1;4H\u001B[K\u001B[4;1Hbottom\u001B[2;2Hmid\u001B[1J")
        assertEquals(listOf("", "", "", "bottom"), terminal.shown())
        terminal.write("\u001B[2J\u001B[H1\r\n2\r\n3\r\n4\u001B[2;3r\u001B[3;1H\nx")
        assertEquals("Only the lines between the borders move", listOf("1", "3", "x", "4"), terminal.shown())
        terminal.write("\u001B[2;1H\u001BM")
        assertEquals(listOf("1", "", "3", "4"), terminal.shown())
        terminal.write("\u001B[r\u001B[1;1H\u001B[2L")
        assertEquals(listOf("", "", "1", ""), terminal.shown())
        terminal.write("\u001B[3M")
        assertEquals(listOf("", "", "", ""), terminal.shown())
    }

    @Test
    fun `knows colours in every notation`() {
        val terminal = terminal(20)
        terminal.write("\u001B[1;31mA\u001B[0;38;5;208mB\u001B[38;2;1;2;3;44mC\u001B[38:2::4:5:6mD\u001B[m\u001B[97;4:3mE\u001B[4:0;7mF")
        assertTrue(terminal.style(0).has(Style.BOLD))
        assertEquals(2, terminal.style(0).text)
        assertEquals(0xFF8700, Palette.rgb(terminal.style(1).text))
        assertEquals(0x010203, Palette.rgb(terminal.style(2).text))
        assertEquals(5, terminal.style(2).background)
        assertEquals(0x040506, Palette.rgb(terminal.style(3).text))
        assertEquals(16, terminal.style(4).text)
        assertTrue(terminal.style(4).has(Style.UNDERLINE))
        assertTrue(!terminal.style(5).has(Style.UNDERLINE) && terminal.style(5).has(Style.INVERSE))
        assertEquals(0xEEEEEE, Palette.rgb(256))
    }

    @Test
    fun `wide characters and accents`() {
        val terminal = terminal()
        terminal.write("漢字e\u0301😀|")
        assertEquals("漢字e\u0301😀|", terminal.shown()[0])
        assertEquals(8, terminal.cursorX)
        terminal.write("\u001B[1;2HX")
        assertEquals("Half a character is none", " X字e\u0301😀|", terminal.shown()[0])
        terminal.write("\u001B[2;10H漢")
        assertEquals("It does not fit at the edge", listOf("", "漢"), terminal.shown().subList(1, 3))
        assertEquals(listOf(1, 2, 2, 0, 0, 1), listOf('a'.code, 0x6F22, 0x1F600, 0x301, 0x200D, 0x2500).map(CharWidth::of))
        // In pieces, as it comes from the network, and with a broken one.
        val slow = terminal()
        "é漢".toByteArray().forEach { slow.write(byteArrayOf(it)) }
        slow.write(byteArrayOf(0xE6.toByte(), 'x'.code.toByte(), 0xFF.toByte()))
        assertEquals("é漢\uFFFDx\uFFFD", slow.shown()[0])
    }

    @Test
    fun `editors get a screen of their own`() {
        val terminal = terminal()
        terminal.write("shell\r\n$ vim\u001B[?1049h\u001B[H\u001B[2Jtext\u001B[?25l\u001B[?1h\u001B[?2004h")
        assertEquals(listOf("text", "", "", ""), terminal.shown())
        assertTrue(terminal.isFullScreen && !terminal.showsCursor && terminal.hasAppCursor)
        assertEquals("\u001B[200~a\rb\u001B[201~", String(terminal.pasted("a\r\nb\u001B[201~\u0003".replace("[201~", ""))))
        terminal.write("\u001B[?1049l\u001B[?25h\u001B[?1l")
        assertEquals(listOf("shell", "$ vim", "", ""), terminal.shown())
        assertEquals(5 to 1, terminal.cursorX to terminal.cursorY)
    }

    @Test
    fun `answers questions and takes titles`() {
        val terminal = terminal(80, 24)
        terminal.write("\u001B[3;5H\u001B[6n\u001B[c\u001B[5n\u001B[?25\$p\u001B]0;me@nas: ~\u0007\u001B]2;vim\u001B\\done\u001BP+q544e\u001B\\!")
        assertEquals("\u001B[3;5R\u001B[?62;22c\u001B[0n\u001B[?25;1\$y", answers.toString("UTF-8"))
        assertEquals("vim", terminal.title)
        assertEquals("    done!", terminal.shown()[2])
        terminal.write("\u001B(0lqk\u001B(Bq")
        assertEquals("    done!┌─┐q", terminal.shown()[2])
    }

    @Test
    fun `text survives a change of size`() {
        val terminal = terminal(20, 5)
        val text = "a long line that needs more than one row\r\nsecond\r\n\$ "
        terminal.write(text)
        val before = terminal.text(0, 0, terminal.historySize + 4, 20).trimEnd()
        for ((columns, rows) in listOf(7 to 3, 33 to 10, 12 to 1, 80 to 24, 20 to 5)) {
            terminal.resize(columns, rows)
            assertEquals("$columns×$rows", before, terminal.text(0, 0, terminal.historySize + rows - 1, columns).trimEnd())
            terminal.line(terminal.historySize + terminal.cursorY).let { assertEquals("$columns×$rows", "\$", it.text().trim()) }
            assertEquals(2, terminal.cursorX)
        }
        assertEquals(listOf("a long line that nee", "ds more than one row", "second", "$", ""), terminal.shown())
    }

    @Test
    fun `keeps the numbers of lines when old ones go`() {
        val terminal = terminal(most = 10)
        repeat(50) { terminal.write("line $it\r\n") }
        assertEquals(10, terminal.historySize)
        assertEquals(37L, terminal.dropped)
        assertEquals("line 37", terminal.line(0).text().trimEnd())
        assertEquals(0..5, terminal(20).apply { write("a_b/c.  x") }.word(0, 3))
    }

    @Test
    fun `keys send what programs expect`() {
        fun key(key: TerminalKey, app: Boolean = false, shift: Boolean = false, alt: Boolean = false, control: Boolean = false) = String(TerminalKeys.of(key, app, shift, alt, control)).replace("\u001B", "^[")
        assertEquals("^[[A", key(TerminalKey.UP))
        assertEquals("^[OA", key(TerminalKey.UP, app = true))
        assertEquals("^[[1;5C", key(TerminalKey.RIGHT, control = true))
        assertEquals("^[[15~", key(TerminalKey.F5))
        assertEquals("^[[24~", key(TerminalKey.F12))
        assertEquals("^[[Z", key(TerminalKey.TAB, shift = true))
        assertArrayEquals(byteArrayOf(3), TerminalKeys.of("c", alt = false, control = true))
        assertArrayEquals(byteArrayOf(0x1B, 'x'.code.toByte()), TerminalKeys.of("x", alt = true, control = false))
        assertArrayEquals(byteArrayOf(0x1C), TerminalKeys.of("\\", alt = false, control = true))
        val terminal = terminal()
        assertNull(terminal.mouse(0, 1, 1, true))
        terminal.write("\u001B[?1000h\u001B[?1006h")
        assertEquals("\u001B[<64;3;4M", String(terminal.mouse(64, 2, 3, true)!!))
    }

    @Test
    fun `knows where the lines of a box go`() {
        fun sides(char: Char) = BoxLines.of(char.code)?.toString()
        assertEquals(listOf("0101", "1010", "0110", "0011", "1100", "1001", "1111"), "─│┌┐└┘┼".map(::sides))
        assertEquals(listOf("2222", "0303", "0330", "1300", "2111", "0110", "0001"), "╋═╔╘╀╭╴".map(::sides))
        assertNull(sides('x'))
    }

    @Test
    fun `nothing that comes in can break it`() {
        val random = Random(1)
        val pieces = listOf("\u001B[", "\u001B]", "\u001BP", ";", "?", "9999999999", "1", "0", "m", "H", "J", "K", "L", "M", "P", "@", "r", "S", "T", "X", "Z", "b", "h", "l", "1049", "漢", "e\u0301", "\n", "\r", "\t", "\b", "\u001B7", "\u001B8", "\u001BM", "\u001Bc", "\u0007", "abc", ":", " q", "!p", "38;5;", "38:2:")
        val terminal = terminal(13, 5, 20)
        repeat(60_000) { round ->
            terminal.write(if (random.nextInt(20) == 0) random.nextBytes(6).toString(Charsets.ISO_8859_1) else pieces.random(random))
            if (round % 500 == 0) terminal.resize(random.nextInt(2, 40), random.nextInt(1, 12))
            assertTrue(terminal.cursorX in 0..<terminal.columns && terminal.cursorY in 0..<terminal.rows)
        }
        terminal.text(0, 0, terminal.historySize + terminal.rows - 1, terminal.columns)
        assertFalse(terminal.historySize > 20)
    }
}
