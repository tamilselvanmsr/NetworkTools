package io.github.tamilselvanmsr.networktools.core.terminal

/**
 * How a character looks, packed into one number: 25 bits each for text and background, then the marks.
 * A colour is 0 for the usual one, 1 to 256 for an entry of the palette, or has bit 24 set and then red, green and blue.
 */
@JvmInline
value class Style(val bits: Long) {
    val text: Int get() = (bits and COLOR).toInt()
    val background: Int get() = (bits shr 25 and COLOR).toInt()
    fun has(mark: Long): Boolean = bits and mark != 0L
    fun with(mark: Long, on: Boolean) = Style(if (on) bits or mark else bits and mark.inv())
    fun withText(color: Int) = Style(bits and COLOR.inv() or color.toLong())
    fun withBackground(color: Int) = Style(bits and (COLOR shl 25).inv() or (color.toLong() shl 25))

    companion object {
        private const val COLOR = 0x1FFFFFFL
        const val BOLD = 1L shl 50
        const val DIM = 1L shl 51
        const val ITALIC = 1L shl 52
        const val UNDERLINE = 1L shl 53
        const val INVERSE = 1L shl 54
        const val HIDDEN = 1L shl 55
        const val STRUCK = 1L shl 56
        const val RGB = 1 shl 24
        val PLAIN = Style(0)
    }
}

/** One row of the screen. */
class TextLine(columns: Int, fill: Style = Style.PLAIN) {
    /** Code points. 0 is an empty place, [TAIL] the second half of a wide character. */
    var chars = IntArray(columns)
        private set
    var styles = LongArray(columns) { fill.bits }
        private set

    /** Accents and the like, by the place that they belong to. */
    private var marks: HashMap<Int, String>? = null

    /** The text goes on in the next line without a break. */
    var isWrapped = false

    fun marksAt(column: Int): String? = marks?.get(column)
    fun addMark(column: Int, code: Int) {
        val all = marks ?: HashMap<Int, String>().also { marks = it }
        val before = all[column].orEmpty()
        if (before.length < 16) all[column] = before + String(Character.toChars(code))
    }

    fun set(column: Int, code: Int, style: Long) {
        chars[column] = code
        styles[column] = style
        marks?.remove(column)
    }

    /** Half of a wide character makes no sense. */
    fun mend(column: Int) {
        if (column !in chars.indices) return
        if (chars[column] == TAIL && column > 0) set(column - 1, 0, styles[column - 1])
        if (column + 1 < chars.size && chars[column + 1] == TAIL) set(column + 1, 0, styles[column + 1])
    }

    fun clear(from: Int, to: Int, style: Style) {
        for (column in from.coerceAtLeast(0)..<to.coerceAtMost(chars.size)) set(column, 0, style.bits)
    }

    fun shift(from: Int, by: Int, to: Int, style: Style) {
        if (by > 0) for (column in to - 1 downTo from + by) move(column - by, column) else for (column in from..<to + by) move(column - by, column)
        if (by > 0) clear(from, minOf(from + by, to), style) else clear(maxOf(to + by, from), to, style)
    }

    private fun move(from: Int, to: Int) {
        val mark = marks?.get(from)
        set(to, chars[from], styles[from])
        if (mark != null) marks!![to] = mark
    }

    fun copyFrom(other: TextLine, from: Int, to: Int, count: Int) {
        for (index in 0..<count) {
            set(to + index, other.chars[from + index], other.styles[from + index])
            other.marks?.get(from + index)?.let { mark -> (marks ?: HashMap<Int, String>().also { marks = it })[to + index] = mark }
        }
    }

    fun resize(columns: Int) {
        chars = chars.copyOf(columns)
        styles = styles.copyOf(columns)
    }

    /** One past the last place with something in it. */
    val length: Int get() = chars.indexOfLast { it != 0 } + 1

    fun text(from: Int = 0, to: Int = chars.size): String {
        val out = StringBuilder()
        for (column in from.coerceAtLeast(0)..<minOf(to, length)) when (val code = chars[column]) {
            0 -> out.append(' ')
            TAIL -> Unit
            else -> {
                out.appendCodePoint(code)
                marksAt(column)?.let(out::append)
            }
        }
        return out.toString()
    }

    companion object {
        const val TAIL = -1
    }
}

/**
 * Turns what a command line writes into a screen, as xterm does. Not safe for several threads: callers lock the terminal itself.
 *
 * @param answer takes what the terminal has to say, such as where the cursor is
 */
class Terminal(columns: Int, rows: Int, private val most: Int = 5000, private val answer: (ByteArray) -> Unit = {}) {
    var columns = columns
        private set
    var rows = rows
        private set
    private var screen = Array(rows) { TextLine(columns) }
    private val history = ArrayDeque<TextLine>()

    /** Set aside while a program such as an editor has the whole screen. */
    private var mainScreen: Array<TextLine>? = null

    /** Lines that have fallen off the top for good, so that places in the text keep their numbers. */
    var dropped = 0L
        private set
    val historySize: Int get() = if (isFullScreen) 0 else history.size
    val isFullScreen: Boolean get() = mainScreen != null
    var cursorX = 0
        private set
    var cursorY = 0
        private set
    private var isAtEdge = false
    private var style = Style.PLAIN
    private var top = 0
    private var bottom = rows - 1
    private var tabs = BooleanArray(columns) { it % 8 == 0 }
    private var isOrigin = false
    private var wraps = true
    private var inserts = false
    private var charsets = booleanArrayOf(false, false)
    private var charset = 0
    private var last = 0
    var title = ""
        private set
    var showsCursor = true
        private set
    var hasAppCursor = false
        private set
    var hasAppKeypad = false
        private set
    var isReversed = false
        private set
    var bracketsPaste = false
        private set

    /** 0 for a block, 1 for an underline, 2 for a bar. */
    var cursorShape = 0
        private set

    /** 0 when the program wants no taps, else the number of the mode that it chose. */
    var mouseMode = 0
        private set
    private var hasWideMouse = false

    /** Goes up with every change, so that a view knows when to draw. */
    var version = 0L
        private set
    var bells = 0
        private set

    private class Saved(val x: Int, val y: Int, val style: Style, val isAtEdge: Boolean, val isOrigin: Boolean, val charsets: BooleanArray, val charset: Int)

    private var saved: Saved? = null
    private var savedMain: Saved? = null

    /** Counted from the oldest line that is still there. */
    fun line(index: Int): TextLine = if (isFullScreen) screen[index] else if (index < history.size) history[index] else screen[index - history.size]

    // Reading

    private enum class State { TEXT, ESCAPE, CONTROL, TITLE, IGNORED, CHARSET }

    private var state = State.TEXT
    private var isEndingString = false
    private val parameters = StringBuilder()
    private val string = StringBuilder()
    private var charsetSlot = 0
    private var pending = 0
    private var missing = 0
    private var least = 0

    fun write(bytes: ByteArray, start: Int = 0, length: Int = bytes.size) {
        for (index in start..<start + length) take(bytes[index].toInt() and 0xFF)
        version++
    }

    fun write(text: String) = write(text.toByteArray())

    /** Puts UTF-8 together. Broken pieces become a replacement character. */
    private fun take(byte: Int) {
        if (missing > 0) {
            if (byte and 0xC0 == 0x80) {
                pending = pending shl 6 or (byte and 0x3F)
                if (--missing == 0) handle(if (pending < least || pending > 0x10FFFF || pending in 0xD800..0xDFFF) 0xFFFD else pending)
                return
            }
            missing = 0
            handle(0xFFFD)
        }
        when {
            byte < 0x80 -> handle(byte)
            byte in 0xC2..0xDF -> begin(byte and 0x1F, 1, 0x80)
            byte in 0xE0..0xEF -> begin(byte and 0x0F, 2, 0x800)
            byte in 0xF0..0xF4 -> begin(byte and 0x07, 3, 0x10000)
            else -> handle(0xFFFD)
        }
    }

    private fun begin(bits: Int, count: Int, smallest: Int) {
        pending = bits
        missing = count
        least = smallest
    }

    private fun handle(code: Int) {
        if (state == State.TITLE || state == State.IGNORED) return inString(code)
        when (code) {
            0x1B -> {
                state = State.ESCAPE
                return
            }
            0x18, 0x1A -> {
                state = State.TEXT
                return
            }
            in 0..0x1F -> return control(code)
            0x7F -> return
        }
        when (state) {
            State.TEXT -> put(code)
            State.ESCAPE -> escape(code)
            State.CONTROL -> if (code in 0x40..0x7E) {
                state = State.TEXT
                sequence(code.toChar(), parameters.toString())
            } else if (parameters.length < 256) {
                parameters.append(code.toChar())
            }
            State.CHARSET -> {
                state = State.TEXT
                if (charsetSlot < 2) charsets[charsetSlot] = code == '0'.code
            }
            else -> Unit
        }
    }

    private fun inString(code: Int) {
        if (isEndingString || code == 0x07 || code == 0x9C) {
            val isTitle = state == State.TITLE
            state = State.TEXT
            val wasEscape = isEndingString
            isEndingString = false
            if (isTitle) command(string.toString())
            // Anything but the proper end starts a sequence of its own.
            if (wasEscape && code != '\\'.code) escape(code)
        } else if (code == 0x1B) {
            isEndingString = true
        } else if (code == 0x18 || code == 0x1A) {
            state = State.TEXT
        } else if (string.length < 4096) {
            string.appendCodePoint(code)
        }
    }

    private fun control(code: Int) {
        when (code) {
            0x07 -> bells++
            0x08 -> {
                isAtEdge = false
                if (cursorX > 0) cursorX--
            }
            0x09 -> {
                isAtEdge = false
                cursorX = (cursorX + 1..<columns).firstOrNull { tabs[it] } ?: (columns - 1)
            }
            0x0A, 0x0B, 0x0C -> feed()
            0x0D -> {
                isAtEdge = false
                cursorX = 0
            }
            0x0E -> charset = 1
            0x0F -> charset = 0
        }
    }

    private fun escape(code: Int) {
        state = State.TEXT
        when (code.toChar()) {
            '[' -> {
                state = State.CONTROL
                parameters.setLength(0)
            }
            ']' -> {
                state = State.TITLE
                string.setLength(0)
            }
            'P', '_', '^', 'X' -> {
                state = State.IGNORED
                string.setLength(0)
            }
            '(', ')', '*', '+', '-', '.', '/' -> {
                state = State.CHARSET
                charsetSlot = when (code.toChar()) {
                    '(' -> 0
                    ')', '-' -> 1
                    else -> 2
                }
            }
            '#', '%', ' ' -> {
                state = State.CHARSET
                charsetSlot = 9
            }
            '7' -> saved = save()
            '8' -> restore(saved)
            'D' -> feed()
            'E' -> {
                cursorX = 0
                feed()
            }
            'H' -> tabs[cursorX] = true
            'M' -> {
                isAtEdge = false
                if (cursorY == top) scroll(-1) else if (cursorY > 0) cursorY--
            }
            'Z' -> reply("\u001B[?62;22c")
            'c' -> reset()
            '=' -> hasAppKeypad = true
            '>' -> hasAppKeypad = false
        }
    }

    // Writing

    private fun put(original: Int) {
        val code = if (charsets[charset] && original in 0x60..0x7E) LINES[original - 0x60].code else original
        val width = CharWidth.of(code)
        if (width == 0) {
            val column = if (isAtEdge) cursorX else cursorX - 1
            if (column >= 0) screen[cursorY].run { addMark(if (chars[column] == TextLine.TAIL && column > 0) column - 1 else column, code) }
            return
        }
        if (isAtEdge || width == 2 && cursorX == columns - 1) {
            if (wraps) {
                screen[cursorY].isWrapped = true
                cursorX = 0
                feed()
            } else if (width == 2) {
                cursorX = (columns - 2).coerceAtLeast(0)
            }
            isAtEdge = false
        }
        val line = screen[cursorY]
        if (inserts) line.shift(cursorX, width, columns, style)
        line.mend(cursorX)
        line.set(cursorX, code, style.bits)
        if (width == 2 && cursorX + 1 < columns) {
            line.mend(cursorX + 1)
            line.set(cursorX, code, style.bits)
            line.set(cursorX + 1, TextLine.TAIL, style.bits)
        }
        last = code
        cursorX += width
        if (cursorX >= columns) {
            cursorX = columns - 1
            isAtEdge = true
        }
    }

    private val blank get() = Style.PLAIN.withBackground(style.background)

    private fun feed() {
        isAtEdge = false
        if (cursorY == bottom) scroll(1) else if (cursorY < rows - 1) cursorY++
    }

    /** Moves the lines between the borders up, or down for a negative number. */
    private fun scroll(by: Int, from: Int = top) {
        repeat(minOf(kotlin.math.abs(by), bottom - from + 1)) {
            if (by > 0) {
                val gone = screen[from]
                if (from == 0 && !isFullScreen) {
                    history.addLast(gone)
                    if (history.size > most) {
                        history.removeFirst()
                        dropped++
                    }
                }
                for (row in from..<bottom) screen[row] = screen[row + 1]
                screen[bottom] = TextLine(columns, blank)
            } else {
                for (row in bottom downTo from + 1) screen[row] = screen[row - 1]
                screen[from] = TextLine(columns, blank)
            }
        }
    }

    private fun reply(text: String) = answer(text.toByteArray())

    /** What stands between ESC [ and the letter: "?25", "38;5;196", "4:3". */
    private fun sequence(final: Char, text: String) {
        val mark = text.firstOrNull()?.takeIf { it in "?>=<" }
        val between = text.lastOrNull { it in ' '..'/' }
        val body = text.dropWhile { it in "?>=<" }.filter { it.isDigit() || it == ';' || it == ':' }
        val numbers = body.split(';').map { it.substringBefore(':').toIntOrNull() }
        fun number(index: Int, default: Int = 1) = numbers.getOrNull(index)?.takeIf { it > 0 || default == 0 }?.coerceAtMost(100_000) ?: default
        if (between != null) {
            when ("$between$final") {
                " q" -> cursorShape = when (number(0, 0)) {
                    3, 4 -> 1
                    5, 6 -> 2
                    else -> 0
                }
                "!p" -> softReset()
                "\$p" -> if (mark == '?') reply("\u001B[?${number(0, 0)};${modeState(number(0, 0))}\$y")
            }
            return
        }
        if (mark == '?') {
            when (final) {
                'h', 'l' -> numbers.forEach { if (it != null) mode(it, final == 'h') }
                'J' -> erase(number(0, 0))
                'K' -> eraseLine(number(0, 0))
                'n' -> if (number(0, 0) == 6) reply("\u001B[?${cursorY + 1};${cursorX + 1}R")
            }
            return
        }
        if (mark == '>') {
            if (final == 'c') reply("\u001B[>41;0;0c")
            return
        }
        if (mark != null) return
        if (final != 'm' && final != 'b' && final != 'n' && final != 'c') isAtEdge = false
        val upper = if (cursorY >= top) top else 0
        val lower = if (cursorY <= bottom) bottom else rows - 1
        val line = screen[cursorY]
        when (final) {
            '@' -> line.shift(cursorX, number(0), columns, blank)
            'A' -> cursorY = (cursorY - number(0)).coerceAtLeast(upper)
            'B', 'e' -> cursorY = (cursorY + number(0)).coerceAtMost(lower)
            'C', 'a' -> cursorX = (cursorX + number(0)).coerceAtMost(columns - 1)
            'D' -> cursorX = (cursorX - number(0)).coerceAtLeast(0)
            'E' -> {
                cursorY = (cursorY + number(0)).coerceAtMost(lower)
                cursorX = 0
            }
            'F' -> {
                cursorY = (cursorY - number(0)).coerceAtLeast(upper)
                cursorX = 0
            }
            'G', '`' -> cursorX = (number(0) - 1).coerceIn(0, columns - 1)
            'H', 'f' -> goTo(number(1) - 1, number(0) - 1)
            'I' -> repeat(number(0).coerceAtMost(columns)) { control(0x09) }
            'J' -> erase(number(0, 0))
            'K' -> eraseLine(number(0, 0))
            'L' -> if (cursorY in top..bottom) scroll(-number(0), cursorY)
            'M' -> if (cursorY in top..bottom) removeLines(number(0))
            'P' -> line.shift(cursorX, -number(0).coerceAtMost(columns - cursorX), columns, blank)
            'S' -> scroll(number(0))
            'T' -> if (numbers.size < 2) scroll(-number(0))
            'X' -> line.clear(cursorX, cursorX + number(0), blank)
            'Z' -> repeat(number(0).coerceAtMost(columns)) { cursorX = (cursorX - 1 downTo 0).firstOrNull { tabs[it] } ?: 0 }
            'b' -> if (last != 0) repeat(number(0).coerceAtMost(columns * rows)) { put(last) }
            'c' -> reply("\u001B[?62;22c")
            'd' -> goTo(cursorX, number(0) - 1)
            'g' -> if (number(0, 0) == 0) tabs[cursorX] = false else if (number(0, 0) == 3) tabs.fill(false)
            'h', 'l' -> if (4 in numbers) inserts = final == 'h'
            'm' -> paint(body)
            'n' -> if (number(0, 0) == 5) reply("\u001B[0n") else if (number(0, 0) == 6) reply("\u001B[${cursorY + 1 - if (isOrigin) top else 0};${cursorX + 1}R")
            'r' -> {
                val first = number(0) - 1
                val end = number(1, 0).let { if (it == 0) rows else it }.coerceAtMost(rows) - 1
                if (first < end) {
                    top = first
                    bottom = end
                    goTo(0, 0)
                }
            }
            's' -> saved = save()
            'u' -> restore(saved)
            't' -> if (number(0, 0) == 18) reply("\u001B[8;$rows;${columns}t")
        }
    }

    private fun goTo(x: Int, y: Int) {
        isAtEdge = false
        cursorX = x.coerceIn(0, columns - 1)
        cursorY = if (isOrigin) (y + top).coerceIn(top, bottom) else y.coerceIn(0, rows - 1)
    }

    private fun removeLines(count: Int) {
        repeat(minOf(count, bottom - cursorY + 1)) {
            for (row in cursorY..<bottom) screen[row] = screen[row + 1]
            screen[bottom] = TextLine(columns, blank)
        }
    }

    private fun erase(part: Int) {
        when (part) {
            0 -> {
                eraseLine(0)
                for (row in cursorY + 1..<rows) screen[row] = TextLine(columns, blank)
            }
            1 -> {
                eraseLine(1)
                for (row in 0..<cursorY) screen[row] = TextLine(columns, blank)
            }
            2 -> for (row in 0..<rows) screen[row] = TextLine(columns, blank)
            3 -> if (!isFullScreen) {
                dropped += history.size
                history.clear()
            }
        }
    }

    private fun eraseLine(part: Int) {
        val line = screen[cursorY]
        line.mend(cursorX)
        when (part) {
            0 -> line.clear(cursorX, columns, blank).also { line.isWrapped = false }
            1 -> line.clear(0, cursorX + 1, blank)
            2 -> line.clear(0, columns, blank).also { line.isWrapped = false }
        }
    }

    private fun mode(number: Int, on: Boolean) {
        when (number) {
            1 -> hasAppCursor = on
            5 -> isReversed = on
            6 -> {
                isOrigin = on
                goTo(0, 0)
            }
            7 -> wraps = on
            25 -> showsCursor = on
            47, 1047 -> useFullScreen(on)
            1048 -> if (on) saved = save() else restore(saved)
            1049 -> {
                if (on) saved = save()
                useFullScreen(on)
                if (!on) restore(saved)
            }
            66 -> hasAppKeypad = on
            9, 1000, 1002, 1003 -> mouseMode = if (on) number else 0
            1006 -> hasWideMouse = on
            2004 -> bracketsPaste = on
        }
    }

    /** What programs hear when they ask: 1 for on, 2 for off, 0 for "never heard of it". */
    private fun modeState(number: Int): Int = when (number) {
        1 -> hasAppCursor
        5 -> isReversed
        6 -> isOrigin
        7 -> wraps
        25 -> showsCursor
        47, 1047, 1049 -> isFullScreen
        1000, 1002, 1003 -> mouseMode == number
        1006 -> hasWideMouse
        2004 -> bracketsPaste
        else -> null
    }?.let { if (it) 1 else 2 } ?: 0

    private fun useFullScreen(on: Boolean) {
        if (on == isFullScreen) return
        if (on) {
            mainScreen = screen
            savedMain = saved
            screen = Array(rows) { TextLine(columns) }
        } else {
            screen = mainScreen!!
            mainScreen = null
            saved = savedMain
        }
        top = 0
        bottom = rows - 1
    }

    private fun save() = Saved(cursorX, cursorY, style, isAtEdge, isOrigin, charsets.copyOf(), charset)

    private fun restore(place: Saved?) {
        cursorX = (place?.x ?: 0).coerceAtMost(columns - 1)
        cursorY = (place?.y ?: 0).coerceAtMost(rows - 1)
        style = place?.style ?: Style.PLAIN
        isAtEdge = place?.isAtEdge == true
        isOrigin = place?.isOrigin == true
        charsets = place?.charsets?.copyOf() ?: booleanArrayOf(false, false)
        charset = place?.charset ?: 0
    }

    private fun softReset() {
        style = Style.PLAIN
        top = 0
        bottom = rows - 1
        isOrigin = false
        inserts = false
        wraps = true
        showsCursor = true
        hasAppCursor = false
        hasAppKeypad = false
        charsets = booleanArrayOf(false, false)
        charset = 0
        saved = null
    }

    private fun reset() {
        softReset()
        useFullScreen(false)
        erase(2)
        goTo(0, 0)
        tabs = BooleanArray(columns) { it % 8 == 0 }
        mouseMode = 0
        hasWideMouse = false
        bracketsPaste = false
        isReversed = false
        cursorShape = 0
        title = ""
    }

    /** Puts the terminal back in order after a program has left it in a mess. */
    fun tidy() {
        if (isFullScreen) {
            useFullScreen(false)
            restore(savedMain)
        }
        softReset()
        mouseMode = 0
        hasWideMouse = false
        bracketsPaste = false
        isReversed = false
        state = State.TEXT
        version++
    }

    private fun paint(text: String) {
        // Both "38;5;196" and "38:5:196" are in use, "4:3" as well.
        val parts = text.split(';')
        var at = 0
        while (at < parts.size) {
            val group = parts[at].split(':')
            val code = group[0].toIntOrNull() ?: 0
            when (code) {
                0 -> style = Style.PLAIN
                1 -> style = style.with(Style.BOLD, true)
                2 -> style = style.with(Style.DIM, true)
                3 -> style = style.with(Style.ITALIC, true)
                4 -> style = style.with(Style.UNDERLINE, group.getOrNull(1) != "0")
                7 -> style = style.with(Style.INVERSE, true)
                8 -> style = style.with(Style.HIDDEN, true)
                9 -> style = style.with(Style.STRUCK, true)
                21 -> style = style.with(Style.UNDERLINE, true)
                22 -> style = style.with(Style.BOLD, false).with(Style.DIM, false)
                23 -> style = style.with(Style.ITALIC, false)
                24 -> style = style.with(Style.UNDERLINE, false)
                27 -> style = style.with(Style.INVERSE, false)
                28 -> style = style.with(Style.HIDDEN, false)
                29 -> style = style.with(Style.STRUCK, false)
                in 30..37 -> style = style.withText(code - 30 + 1)
                39 -> style = style.withText(0)
                in 40..47 -> style = style.withBackground(code - 40 + 1)
                49 -> style = style.withBackground(0)
                in 90..97 -> style = style.withText(code - 90 + 9)
                in 100..107 -> style = style.withBackground(code - 100 + 9)
                38, 48, 58 -> {
                    val isInline = group.size > 1
                    val values = (if (isInline) group.drop(1) else parts.drop(at + 1)).map { it.toIntOrNull() }
                    val color = when (values.getOrNull(0)) {
                        5 -> values.getOrNull(1)?.takeIf { it in 0..255 }?.plus(1)
                        2 -> {
                            // With colons there may be an empty place for the colour space.
                            val rgb = if (isInline && values.size >= 5) values.subList(2, 5) else values.drop(1).take(3)
                            if (rgb.size == 3 && rgb.all { it == null || it in 0..255 }) Style.RGB or ((rgb[0] ?: 0) shl 16) or ((rgb[1] ?: 0) shl 8) or (rgb[2] ?: 0) else null
                        }
                        else -> null
                    }
                    if (!isInline) at += when (values.getOrNull(0)) {
                        5 -> 2
                        2 -> 4
                        else -> 0
                    }
                    if (color != null && code == 38) style = style.withText(color) else if (color != null && code == 48) style = style.withBackground(color)
                }
            }
            at++
        }
    }

    private fun command(text: String) {
        val value = text.substringAfter(';', "")
        when (text.substringBefore(';')) {
            "0", "2" -> title = value.filter { !it.isISOControl() }.take(200)
            // Editors ask, to choose colours that can be read on a dark background.
            "10" -> if (value == "?") reply("\u001B]10;rgb:e6e6/eded/f3f3\u001B\\")
            "11" -> if (value == "?") reply("\u001B]11;rgb:0d0d/1111/1717\u001B\\")
        }
    }

    // Size

    /** Lines that ran on over the edge are wrapped anew, so that no text is lost when the screen turns. */
    fun resize(newColumns: Int, newRows: Int) {
        if (newColumns == columns && newRows == rows || newColumns < 2 || newRows < 1) return
        val main = mainScreen ?: screen
        val place = if (isFullScreen) savedMain else null
        val (x, y) = if (isFullScreen) (place?.x ?: 0) to (place?.y ?: 0) else cursorX to cursorY
        val lines = history + main
        var end = maxOf(lines.indexOfLast { it.length > 0 } + 1, history.size + y + 1)
        end = minOf(end, lines.size)
        val result = ArrayList<TextLine>()
        var newX = 0
        var newY = 0
        var index = 0
        while (index < end) {
            var last = index
            while (last < end - 1 && lines[last].isWrapped) last++
            if (newColumns == columns) {
                for (at in index..last) {
                    if (at == history.size + y) {
                        newX = x
                        newY = result.size
                    }
                    result += lines[at]
                }
            } else {
                val whole = TextLine((last - index + 1) * columns)
                var cursor = -1
                for (at in index..last) {
                    whole.copyFrom(lines[at], 0, (at - index) * columns, columns)
                    if (at == history.size + y) cursor = (at - index) * columns + x
                }
                val length = maxOf(whole.length, cursor + 1, 1)
                var from = 0
                while (from < length) {
                    var count = minOf(newColumns, length - from)
                    if (count > 1 && from + count < length && whole.chars[from + count] == TextLine.TAIL) count--
                    val line = TextLine(newColumns)
                    line.copyFrom(whole, from, 0, count)
                    if (cursor in from..<from + count) {
                        newX = cursor - from
                        newY = result.size
                    }
                    from += count
                    line.isWrapped = from < length
                    result += line
                }
            }
            index = last + 1
        }
        val start = (result.size - newRows).coerceAtLeast(0).coerceAtMost(newY)
        history.clear()
        history.addAll(result.subList(0, start))
        while (history.size > most) {
            history.removeFirst()
            dropped++
        }
        val renewed = Array(newRows) { row -> result.getOrNull(start + row) ?: TextLine(newColumns) }
        if (isFullScreen) {
            mainScreen = renewed
            savedMain = place?.run { Saved(newX, newY - start, style, false, isOrigin, charsets, charset) }
            screen = Array(newRows) { row -> screen.getOrNull(row)?.also { it.resize(newColumns) } ?: TextLine(newColumns) }
            cursorX = cursorX.coerceAtMost(newColumns - 1)
            cursorY = cursorY.coerceAtMost(newRows - 1)
        } else {
            screen = renewed
            cursorX = newX.coerceAtMost(newColumns - 1)
            cursorY = (newY - start).coerceIn(0, newRows - 1)
        }
        isAtEdge = false
        tabs = BooleanArray(newColumns) { if (it < columns) tabs[it] else it % 8 == 0 }
        columns = newColumns
        rows = newRows
        top = 0
        bottom = rows - 1
        version++
    }

    // For people

    /** The text between two places, lines counted as in [line]. The end is not part of it. */
    fun text(fromLine: Int, fromColumn: Int, toLine: Int, toColumn: Int): String = buildString {
        for (index in fromLine.coerceAtLeast(0)..minOf(toLine, historySize + rows - 1)) {
            val line = line(index)
            append(line.text(if (index == fromLine) fromColumn else 0, if (index == toLine) toColumn else columns).let { if (line.isWrapped && index != toLine) it else it.trimEnd() })
            if (index != toLine && !line.isWrapped) append('\n')
        }
    }

    /** Where the word at a place begins and ends. */
    fun word(index: Int, column: Int): IntRange {
        val line = line(index)
        fun isPart(at: Int) = at in 0..<columns && (line.chars[at] == TextLine.TAIL || line.chars[at] > 0 && !Character.isWhitespace(line.chars[at]) && line.chars[at].toChar() !in "\"'`()[]{}<>|│")
        if (!isPart(column)) return column..column
        var from = column
        var to = column
        while (isPart(from - 1)) from--
        while (isPart(to + 1)) to++
        return from..to
    }

    /** A tap or a turn of the wheel, for programs that listen for the mouse. Null when they do not. */
    fun mouse(button: Int, column: Int, row: Int, isDown: Boolean): ByteArray? {
        if (mouseMode == 0 || mouseMode == 9 && !isDown) return null
        val x = column.coerceIn(0, columns - 1) + 1
        val y = row.coerceIn(0, rows - 1) + 1
        if (hasWideMouse) return "\u001B[<$button;$x;$y${if (isDown) 'M' else 'm'}".toByteArray()
        if (x > 223 || y > 223) return null
        return byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), ((if (isDown) button else 3) + 32).toByte(), (x + 32).toByte(), (y + 32).toByte())
    }

    /** Pasted text, marked as such where the program asked for that. It cannot pretend to be typed. */
    fun pasted(text: String): ByteArray {
        val clean = text.replace("\r\n", "\n").replace('\n', '\r').filter { it == '\r' || it == '\t' || !it.isISOControl() }
        return (if (bracketsPaste) "\u001B[200~$clean\u001B[201~" else clean).toByteArray()
    }

    private companion object {
        /** What the letters from "`" to "~" mean in the character set for drawing lines. */
        const val LINES = "◆▒␉␌␍␊°±␤␋┘┐┌└┼⎺⎻─⎼⎽├┤┴┬│≤≥π≠£·"
    }
}

/** How many places a character takes. */
object CharWidth {
    private val wide = intArrayOf(
        0x1100, 0x115F, 0x231A, 0x231B, 0x2329, 0x232A, 0x23E9, 0x23EC, 0x23F0, 0x23F0, 0x23F3, 0x23F3, 0x25FD, 0x25FE, 0x2614, 0x2615, 0x2648, 0x2653, 0x267F, 0x267F, 0x2693, 0x2693, 0x26A1, 0x26A1, 0x26AA, 0x26AB, 0x26BD, 0x26BE, 0x26C4, 0x26C5, 0x26CE, 0x26CE,
        0x26D4, 0x26D4, 0x26EA, 0x26EA, 0x26F2, 0x26F3, 0x26F5, 0x26F5, 0x26FA, 0x26FA, 0x26FD, 0x26FD, 0x2705, 0x2705, 0x270A, 0x270B, 0x2728, 0x2728, 0x274C, 0x274C, 0x274E, 0x274E, 0x2753, 0x2755, 0x2757, 0x2757, 0x2795, 0x2797, 0x27B0, 0x27B0, 0x27BF, 0x27BF,
        0x2B1B, 0x2B1C, 0x2B50, 0x2B50, 0x2B55, 0x2B55, 0x2E80, 0x303E, 0x3041, 0x4DBF, 0x4E00, 0xA4CF, 0xA960, 0xA97F, 0xAC00, 0xD7A3, 0xF900, 0xFAFF, 0xFE10, 0xFE19, 0xFE30, 0xFE6F, 0xFF00, 0xFF60, 0xFFE0, 0xFFE6, 0x1F004, 0x1F004, 0x1F0CF, 0x1F0CF, 0x1F18E, 0x1F18E,
        0x1F191, 0x1F19A, 0x1F200, 0x1F320, 0x1F32D, 0x1F335, 0x1F337, 0x1F37C, 0x1F37E, 0x1F393, 0x1F3A0, 0x1F3CA, 0x1F3CF, 0x1F3D3, 0x1F3E0, 0x1F3F0, 0x1F3F4, 0x1F3F4, 0x1F3F8, 0x1F43E, 0x1F440, 0x1F440, 0x1F442, 0x1F4FC, 0x1F4FF, 0x1F53D, 0x1F54B, 0x1F54E,
        0x1F550, 0x1F567, 0x1F57A, 0x1F57A, 0x1F595, 0x1F596, 0x1F5A4, 0x1F5A4, 0x1F5FB, 0x1F64F, 0x1F680, 0x1F6C5, 0x1F6CC, 0x1F6CC, 0x1F6D0, 0x1F6D2, 0x1F6D5, 0x1F6D7, 0x1F6DC, 0x1F6DF, 0x1F6EB, 0x1F6EC, 0x1F6F4, 0x1F6FC, 0x1F7E0, 0x1F7EB, 0x1F7F0, 0x1F7F0,
        0x1F90C, 0x1F93A, 0x1F93C, 0x1F945, 0x1F947, 0x1F9FF, 0x1FA70, 0x1FAFF, 0x20000, 0x3FFFD,
    )

    fun of(code: Int): Int {
        if (code < 0x300) return if (code == 0xAD) 1 else 1
        when (Character.getType(code).toByte()) {
            Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT -> return 0
        }
        if (code in 0x1160..0x11FF) return 0
        var low = 0
        var high = wide.size / 2 - 1
        while (low <= high) {
            val middle = (low + high) / 2
            if (code < wide[middle * 2]) high = middle - 1 else if (code > wide[middle * 2 + 1]) low = middle + 1 else return 2
        }
        return 1
    }
}

/** What the keys send that are no letters. */
enum class TerminalKey { UP, DOWN, RIGHT, LEFT, HOME, END, PAGE_UP, PAGE_DOWN, INSERT, DELETE, TAB, ENTER, BACKSPACE, ESCAPE, F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12 }

object TerminalKeys {
    fun of(key: TerminalKey, hasAppCursor: Boolean, shift: Boolean = false, alt: Boolean = false, control: Boolean = false): ByteArray {
        val held = 1 + (if (shift) 1 else 0) + (if (alt) 2 else 0) + if (control) 4 else 0
        fun letter(final: Char, takesO: Boolean) = if (held > 1) "\u001B[1;$held$final" else if (takesO) "\u001BO$final" else "\u001B[$final"
        fun number(value: Int) = if (held > 1) "\u001B[$value;$held~" else "\u001B[$value~"
        fun plain(text: String) = if (alt) "\u001B$text" else text
        return when (key) {
            TerminalKey.UP -> letter('A', hasAppCursor)
            TerminalKey.DOWN -> letter('B', hasAppCursor)
            TerminalKey.RIGHT -> letter('C', hasAppCursor)
            TerminalKey.LEFT -> letter('D', hasAppCursor)
            TerminalKey.HOME -> letter('H', hasAppCursor)
            TerminalKey.END -> letter('F', hasAppCursor)
            TerminalKey.PAGE_UP -> number(5)
            TerminalKey.PAGE_DOWN -> number(6)
            TerminalKey.INSERT -> number(2)
            TerminalKey.DELETE -> number(3)
            TerminalKey.TAB -> if (shift) "\u001B[Z" else plain("\t")
            TerminalKey.ENTER -> plain("\r")
            TerminalKey.BACKSPACE -> plain(if (control) "\b" else "\u007F")
            TerminalKey.ESCAPE -> plain("\u001B")
            TerminalKey.F1 -> letter('P', true)
            TerminalKey.F2 -> letter('Q', true)
            TerminalKey.F3 -> letter('R', true)
            TerminalKey.F4 -> letter('S', true)
            else -> number(intArrayOf(15, 17, 18, 19, 20, 21, 23, 24)[key.ordinal - TerminalKey.F5.ordinal])
        }.toByteArray()
    }

    /** A letter together with Ctrl or Alt. */
    fun of(text: String, alt: Boolean, control: Boolean): ByteArray {
        var out = text
        if (control && text.length == 1) {
            val code = text[0].uppercaseChar().code
            out = when (code) {
                in 0x40..0x5F -> "${(code - 0x40).toChar()}"
                ' '.code, '2'.code -> "\u0000"
                '?'.code, '8'.code -> "\u007F"
                in '3'.code..'7'.code -> "${(code - '3'.code + 0x1B).toChar()}"
                '/'.code -> "\u001F"
                else -> text
            }
        }
        return ((if (alt) "\u001B" else "") + out).toByteArray()
    }
}

/** The 256 usual colours, as 0xRRGGBB. */
object Palette {
    private val basic = intArrayOf(0x484F58, 0xFF7B72, 0x3FB950, 0xD29922, 0x58A6FF, 0xBC8CFF, 0x39C5CF, 0xB1BAC4, 0x6E7681, 0xFFA198, 0x56D364, 0xE3B341, 0x79C0FF, 0xD2A8FF, 0x56D4DD, 0xFFFFFF)

    /** @param color as in [Style], not 0 */
    fun rgb(color: Int): Int {
        if (color and Style.RGB != 0) return color and 0xFFFFFF
        val index = color - 1
        if (index < 16) return basic[index]
        if (index >= 232) return (8 + (index - 232) * 10).let { it shl 16 or (it shl 8) or it }
        val cube = index - 16
        fun level(step: Int) = if (step == 0) 0 else 55 + step * 40
        return level(cube / 36) shl 16 or (level(cube / 6 % 6) shl 8) or level(cube % 6)
    }
}

/** Which way the lines of the characters from U+2500 to U+257F go. Fonts draw them with gaps, so the terminal draws them itself. */
object BoxLines {
    /** Up, right, down, left for each character: 0 for nothing, 1 thin, 2 thick, 3 double. */
    private val sides = (
        "0101 0202 1010 2020 0101 0202 1010 2020 0101 0202 1010 2020 0110 0210 0120 0220 0011 0012 0021 0022 1100 1200 2100 2200 1001 1002 2001 2002 " +
            "1110 1210 2110 1120 2120 2210 1220 2220 1011 1012 2011 1021 2021 2012 1022 2022 0111 0112 0211 0212 0121 0122 0221 0222 1101 1102 1201 1202 2101 2102 2201 2202 " +
            "1111 1112 1211 1212 2111 1121 2121 2112 2211 1122 1221 2212 1222 2122 2221 2222 0101 0202 1010 2020 " +
            "0303 3030 0310 0130 0330 0013 0031 0033 1300 3100 3300 1003 3001 3003 1310 3130 3330 1013 3031 3033 0313 0131 0333 1303 3101 3303 1313 3131 3333 " +
            "0110 0011 1001 1100 .... .... .... 0001 1000 0100 0010 0002 2000 0200 0020 0201 1020 0102 2010"
        ).split(' ')

    /** Null for characters without lines, and for the three diagonal ones. */
    fun of(code: Int): String? = sides.getOrNull(code - 0x2500)?.takeIf { it[0] != '.' }
}
