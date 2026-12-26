package io.github.tamilselvanmsr.networktools.ui.terminal

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.InputType
import android.view.ActionMode
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import io.github.tamilselvanmsr.networktools.core.terminal.BoxLines
import io.github.tamilselvanmsr.networktools.core.terminal.CharWidth
import io.github.tamilselvanmsr.networktools.core.terminal.Palette
import io.github.tamilselvanmsr.networktools.core.terminal.Style
import io.github.tamilselvanmsr.networktools.core.terminal.Terminal
import io.github.tamilselvanmsr.networktools.core.terminal.TerminalKey
import io.github.tamilselvanmsr.networktools.core.terminal.TerminalKeys
import io.github.tamilselvanmsr.networktools.core.terminal.TextLine
import io.github.tamilselvanmsr.networktools.platform.TerminalSession
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Ctrl and Alt from the row of keys: one tap holds them for one key, two taps until the next. */
class HeldKeys {
    enum class State { OFF, ONCE, LOCKED }

    var control by mutableStateOf(State.OFF)
    var alt by mutableStateOf(State.OFF)

    fun next(state: State): State = State.entries[(state.ordinal + 1) % State.entries.size]

    /** Which are held for the key that is being pressed now. */
    fun take(): Pair<Boolean, Boolean> {
        val held = (control != State.OFF) to (alt != State.OFF)
        if (control == State.ONCE) control = State.OFF
        if (alt == State.ONCE) alt = State.OFF
        return held
    }
}

/** Draws a [Terminal] and hands on what people type, tap and paste. Compose has no text field that sends single keys. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class TerminalView(context: Context, private val held: HeldKeys, private val onTextSize: (Float) -> Unit) : View(context) {
    private var session: TerminalSession? = null
    private val terminal: Terminal? get() = session?.terminal
    private val density = resources.displayMetrics.density
    private val fonts = arrayOf(Typeface.MONOSPACE, Typeface.create(Typeface.MONOSPACE, Typeface.BOLD), Typeface.create(Typeface.MONOSPACE, Typeface.ITALIC), Typeface.create(Typeface.MONOSPACE, Typeface.BOLD_ITALIC))
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint()
    private var cellWidth = 1f
    private var cellHeight = 1f
    private var baseline = 0f
    private val margin = 6 * density
    private val shape = RectF()

    /** In points, as people know it from other programs. */
    var textSize = 13f
        set(value) {
            val next = value.coerceIn(6f, 32f)
            if (next == field) return
            field = next
            measureText()
            fit()
            invalidate()
        }

    /** The line at the top, counted from the first one ever, or null to follow the output. */
    private var anchor: Long? = null
    private val scroller = OverScroller(context)
    private var flingAt = 0
    private var rest = 0f

    /** Text that the keyboard is still putting together. */
    private var composing = ""

    private class Place(val line: Long, val column: Int) : Comparable<Place> {
        override fun compareTo(other: Place) = compareValuesBy(this, other, { it.line }, { it.column })
    }

    private var from: Place? = null
    private var to: Place? = null
    private var dragged = 0
    private var menu: ActionMode? = null

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        measureText()
    }

    fun show(next: TerminalSession) {
        if (session === next) return
        session?.onChange = null
        session = next
        anchor = null
        dropSelection()
        next.onChange = { postInvalidateOnAnimation() }
        fit()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        session?.onChange = null
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        session?.onChange = { postInvalidateOnAnimation() }
    }

    // Size

    private fun measureText() {
        paint.typeface = fonts[0]
        paint.textSize = textSize * density * resources.configuration.fontScale.coerceIn(0.85f, 1.3f)
        cellWidth = paint.measureText("MMMMMMMMMM") / 10
        cellHeight = ceil(paint.fontSpacing)
        baseline = -paint.fontMetrics.ascent
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) = fit()

    private fun fit() {
        if (width == 0 || height == 0) return
        dropSelection()
        session?.resize(((width - margin * 2) / cellWidth).toInt().coerceAtLeast(4), ((height - margin) / cellHeight).toInt().coerceAtLeast(2))
    }

    // Drawing

    private fun Terminal.top(): Int {
        val at = anchor ?: return historySize
        val index = at - dropped
        if (index >= historySize || isFullScreen) {
            anchor = null
            return historySize
        }
        return index.toInt().coerceAtLeast(0)
    }

    private fun color(value: Int, usual: Int): Int = if (value == 0) usual else 0xFF000000.toInt() or Palette.rgb(value)

    override fun onDraw(canvas: Canvas) {
        val terminal = terminal ?: return
        synchronized(terminal) {
            val paper = if (terminal.isReversed) INK else PAPER
            val ink = if (terminal.isReversed) PAPER else INK
            canvas.drawColor(paper)
            val top = terminal.top()
            val (first, last) = selection()
            for (row in 0..<terminal.rows) {
                val index = top + row
                if (index < terminal.historySize + terminal.rows) drawLine(canvas, terminal.line(index), margin / 2 + row * cellHeight, paper, ink, terminal.dropped + index, first, last)
            }
            val row = terminal.historySize + terminal.cursorY - top
            if (row in 0..<terminal.rows) drawCursor(canvas, terminal, row, paper)
            if (first != null && last != null) {
                drawHandle(canvas, terminal, top, first, isEnd = false)
                drawHandle(canvas, terminal, top, last, isEnd = true)
            }
        }
        if (scroller.computeScrollOffset()) {
            scrollLines(flingAt - scroller.currY / cellHeight.roundToInt())
            flingAt = scroller.currY / cellHeight.roundToInt()
            postInvalidateOnAnimation()
        }
    }

    private fun drawLine(canvas: Canvas, line: TextLine, y: Float, paper: Int, ink: Int, number: Long, first: Place?, last: Place?) {
        val chars = line.chars
        fun isMarked(column: Int): Boolean = first != null && last != null && Place(number, column).let { it >= first && it <= last }
        // Backgrounds come first, so that they do not cut off letters that lean over.
        var column = 0
        while (column < chars.size) {
            val style = line.styles[column]
            val marked = isMarked(column)
            var end = column + 1
            while (end < chars.size && line.styles[end] == style && isMarked(end) == marked) end++
            val look = Style(style)
            val back = if (marked) MARKED else if (look.has(Style.INVERSE)) color(look.text, ink) else color(look.background, paper)
            if (back != paper) {
                fill.color = back
                canvas.drawRect(margin + column * cellWidth, y, margin + end * cellWidth, y + cellHeight, fill)
            }
            column = end
        }
        column = 0
        while (column < chars.size) {
            val code = chars[column]
            if (code <= 32) {
                column++
                continue
            }
            val style = line.styles[column]
            prepare(Style(style), paper, ink)
            val x = margin + column * cellWidth
            if (code in 33..126 && line.marksAt(column) == null) {
                // Plain text goes in one piece.
                var end = column + 1
                while (end < chars.size && chars[end] in 32..126 && line.styles[end] == style && line.marksAt(end) == null) end++
                if (!Style(style).has(Style.HIDDEN)) canvas.drawText(String(chars, column, end - column), x, y + baseline, paint)
                decorate(canvas, Style(style), x, y, (end - column) * cellWidth)
                column = end
                continue
            }
            val width = if (column + 1 < chars.size && chars[column + 1] == TextLine.TAIL) 2 else 1
            if (!Style(style).has(Style.HIDDEN) && !drawShape(canvas, code, x, y)) {
                val text = String(Character.toChars(code)) + line.marksAt(column).orEmpty()
                val needed = paint.measureText(text)
                val room = cellWidth * width
                if (needed > room * 1.05f) {
                    canvas.save()
                    canvas.scale(room / needed, 1f, x, y)
                    canvas.drawText(text, x, y + baseline, paint)
                    canvas.restore()
                } else {
                    canvas.drawText(text, x + (room - needed) / 2, y + baseline, paint)
                }
            }
            decorate(canvas, Style(style), x, y, cellWidth * width)
            column += width
        }
    }

    private fun prepare(style: Style, paper: Int, ink: Int) {
        val isBold = style.has(Style.BOLD)
        paint.typeface = fonts[(if (isBold) 1 else 0) + if (style.has(Style.ITALIC)) 2 else 0]
        // Many programs expect the bright colours for bold text.
        val value = if (isBold && style.text in 1..8) style.text + 8 else style.text
        paint.color = if (style.has(Style.INVERSE)) color(style.background, paper) else color(value, ink)
        if (style.has(Style.DIM)) paint.alpha = 150
    }

    private fun decorate(canvas: Canvas, style: Style, x: Float, y: Float, width: Float) {
        if (style.has(Style.UNDERLINE)) canvas.drawRect(x, y + baseline + density, x + width, y + baseline + density * 2, paint)
        if (style.has(Style.STRUCK)) canvas.drawRect(x, y + baseline * 0.68f, x + width, y + baseline * 0.68f + density, paint)
    }

    /** Lines and blocks have to touch each other, which they do not in every font. */
    private fun drawShape(canvas: Canvas, code: Int, x: Float, y: Float): Boolean {
        val right = x + cellWidth
        val bottom = y + cellHeight
        fun block(left: Float, top: Float, end: Float, low: Float) = canvas.drawRect(x + cellWidth * left, y + cellHeight * top, x + cellWidth * end, y + cellHeight * low, paint)
        when (code) {
            0x2580 -> block(0f, 0f, 1f, 0.5f)
            in 0x2581..0x2588 -> block(0f, 1 - (code - 0x2580) / 8f, 1f, 1f)
            in 0x2589..0x258F -> block(0f, 0f, (0x2590 - code) / 8f, 1f)
            0x2590 -> block(0.5f, 0f, 1f, 1f)
            in 0x2591..0x2593 -> {
                val before = paint.alpha
                paint.alpha = before * (code - 0x2590) / 4
                block(0f, 0f, 1f, 1f)
                paint.alpha = before
            }
            0x2594 -> block(0f, 0f, 1f, 0.125f)
            0x2595 -> block(0.875f, 0f, 1f, 1f)
            in 0x2596..0x259F -> {
                // Upper left, upper right, lower left, lower right.
                val parts = intArrayOf(0b0010, 0b0001, 0b1000, 0b1011, 0b1001, 0b1110, 0b1101, 0b0100, 0b0110, 0b0111)[code - 0x2596]
                if (parts and 8 != 0) block(0f, 0f, 0.5f, 0.5f)
                if (parts and 4 != 0) block(0.5f, 0f, 1f, 0.5f)
                if (parts and 2 != 0) block(0f, 0.5f, 0.5f, 1f)
                if (parts and 1 != 0) block(0.5f, 0.5f, 1f, 1f)
            }
            else -> {
                val sides = BoxLines.of(code) ?: return false
                val thin = (cellWidth / 8).coerceAtLeast(1f)
                val middleX = (x + right) / 2
                val middleY = (y + bottom) / 2
                for (side in 0..3) {
                    val kind = sides[side] - '0'
                    if (kind == 0) continue
                    val half = (if (kind == 2) thin * 2 else thin) / 2
                    for (offset in if (kind == 3) floatArrayOf(-thin * 1.2f, thin * 1.2f) else floatArrayOf(0f)) when (side) {
                        0 -> canvas.drawRect(middleX + offset - half, y, middleX + offset + half, middleY + half, paint)
                        1 -> canvas.drawRect(middleX - half, middleY + offset - half, right, middleY + offset + half, paint)
                        2 -> canvas.drawRect(middleX + offset - half, middleY - half, middleX + offset + half, bottom, paint)
                        else -> canvas.drawRect(x, middleY + offset - half, middleX + half, middleY + offset + half, paint)
                    }
                }
            }
        }
        return true
    }

    private fun drawCursor(canvas: Canvas, terminal: Terminal, row: Int, paper: Int) {
        val x = margin + terminal.cursorX * cellWidth
        val y = margin / 2 + row * cellHeight
        if (composing.isNotEmpty()) {
            val width = composing.codePoints().toArray().sumOf(CharWidth::of) * cellWidth
            fill.color = MARKED
            canvas.drawRect(x, y, x + width, y + cellHeight, fill)
            prepare(Style.PLAIN.with(Style.UNDERLINE, true), paper, INK)
            canvas.drawText(composing, x, y + baseline, paint)
            return
        }
        if (!terminal.showsCursor) return
        fill.color = CURSOR
        when (terminal.cursorShape) {
            1 -> canvas.drawRect(x, y + cellHeight - density * 2, x + cellWidth, y + cellHeight, fill)
            2 -> canvas.drawRect(x, y, x + density * 2, y + cellHeight, fill)
            else -> if (isFocused) {
                canvas.drawRect(x, y, x + cellWidth, y + cellHeight, fill)
                val code = terminal.line(terminal.historySize + terminal.cursorY).chars[terminal.cursorX]
                if (code > 32) {
                    prepare(Style.PLAIN, paper, paper)
                    canvas.drawText(String(Character.toChars(code)), x, y + baseline, paint)
                }
            } else {
                fill.style = Paint.Style.STROKE
                fill.strokeWidth = density
                canvas.drawRect(x, y, x + cellWidth, y + cellHeight, fill)
                fill.style = Paint.Style.FILL
            }
        }
    }

    // Selecting

    private fun selection(): Pair<Place?, Place?> {
        val one = from ?: return null to null
        val two = to ?: return null to null
        return if (one <= two) one to two else two to one
    }

    private fun handleAt(terminal: Terminal, top: Int, place: Place, isEnd: Boolean): Pair<Float, Float> = (margin + (place.column + if (isEnd) 1 else 0) * cellWidth) to (margin / 2 + (place.line - terminal.dropped - top + 1) * cellHeight)

    private fun drawHandle(canvas: Canvas, terminal: Terminal, top: Int, place: Place, isEnd: Boolean) {
        val (x, y) = handleAt(terminal, top, place, isEnd)
        fill.color = CURSOR
        val size = 9 * density
        shape.set(x - size, y, x + size, y + size * 2)
        canvas.drawOval(shape, fill)
        if (isEnd) canvas.drawRect(x - size, y, x, y + size, fill) else canvas.drawRect(x, y, x + size, y + size, fill)
    }

    private fun placeAt(x: Float, y: Float): Place? = terminal?.let { terminal ->
        synchronized(terminal) {
            val row = ((y - margin / 2) / cellHeight).toInt().coerceIn(0, terminal.rows - 1)
            Place(terminal.dropped + terminal.top() + row, ((x - margin) / cellWidth).toInt().coerceIn(0, terminal.columns - 1))
        }
    }

    private fun dropSelection() {
        if (from == null) return
        from = null
        to = null
        dragged = 0
        menu?.finish()
        menu = null
        invalidate()
    }

    fun selectedText(): String {
        val terminal = terminal ?: return ""
        val (first, last) = selection()
        if (first == null || last == null) return ""
        return synchronized(terminal) { terminal.text((first.line - terminal.dropped).toInt(), first.column, (last.line - terminal.dropped).toInt(), last.column + 1) }
    }

    /** All of it, with what has scrolled away. */
    fun wholeText(): String = terminal?.let { synchronized(it) { it.text(0, 0, it.historySize + it.rows - 1, it.columns).trimEnd() } }.orEmpty()

    private val clipboard get() = context.getSystemService(ClipboardManager::class.java)

    fun copy(text: String) {
        if (text.isNotEmpty()) clipboard?.setPrimaryClip(ClipData.newPlainText("Terminal", text))
    }

    fun paste() {
        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        val terminal = terminal ?: return
        if (text.isNotEmpty()) send(synchronized(terminal) { terminal.pasted(text) })
    }

    private inner class Choices : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            menu.add(0, 1, 0, "Copy")
            menu.add(0, 2, 1, "Paste")
            menu.add(0, 3, 2, "Open").isVisible = false
            menu.add(0, 4, 3, "Select all")
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            menu.findItem(3).isVisible = link() != null
            return true
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            when (item.itemId) {
                1 -> copy(selectedText())
                2 -> paste()
                3 -> link()?.let { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, it.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                4 -> {
                    val terminal = terminal ?: return true
                    synchronized(terminal) {
                        from = Place(terminal.dropped, 0)
                        to = Place(terminal.dropped + terminal.historySize + terminal.cursorY, terminal.columns - 1)
                    }
                    invalidate()
                    return true
                }
            }
            dropSelection()
            return true
        }

        private fun link(): String? = selectedText().trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }

        override fun onDestroyActionMode(mode: ActionMode) {
            menu = null
            dropSelection()
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: android.graphics.Rect) {
            val terminal = terminal ?: return
            val (first, last) = selection()
            if (first == null || last == null) return
            val top = synchronized(terminal) { terminal.dropped + terminal.top() }
            val upper = (margin / 2 + (first.line - top) * cellHeight).toInt().coerceIn(0, height)
            val lower = (margin / 2 + (last.line - top + 1) * cellHeight + 24 * density).toInt().coerceIn(0, height)
            outRect.set(margin.toInt(), upper, (width - margin).toInt(), lower)
        }
    }

    // Touching

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent): Boolean {
            scroller.forceFinished(true)
            rest = 0f
            return true
        }

        override fun onSingleTapUp(event: MotionEvent): Boolean {
            if (from != null) {
                dropSelection()
                return true
            }
            performClick()
            val place = placeAt(event.x, event.y) ?: return true
            val terminal = terminal ?: return true
            synchronized(terminal) {
                val row = (place.line - terminal.dropped - terminal.historySize).toInt()
                if (row >= 0) for (isDown in listOf(true, false)) terminal.mouse(0, place.column, row, isDown)?.let(::send)
            }
            return true
        }

        override fun onLongPress(event: MotionEvent) {
            val place = placeAt(event.x, event.y) ?: return
            val terminal = terminal ?: return
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            val word = synchronized(terminal) { terminal.word((place.line - terminal.dropped).toInt(), place.column) }
            from = Place(place.line, word.first)
            to = Place(place.line, word.last)
            dragged = 2
            invalidate()
            menu = startActionMode(Choices(), ActionMode.TYPE_FLOATING)
        }

        override fun onScroll(first: MotionEvent?, event: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (from != null || pinch.isInProgress) return true
            rest += distanceY / cellHeight
            val lines = rest.toInt()
            if (lines != 0) {
                rest -= lines
                scrollLines(-lines)
            }
            return true
        }

        override fun onFling(first: MotionEvent?, event: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (from != null || abs(velocityY) < abs(velocityX)) return true
            flingAt = 0
            scroller.fling(0, 0, 0, -velocityY.toInt(), 0, 0, -1_000_000, 1_000_000)
            postInvalidateOnAnimation()
            return true
        }
    })

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        private var size = 0f
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            size = textSize
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            size *= detector.scaleFactor
            textSize = (size * 2).roundToInt() / 2f
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) = onTextSize(textSize)
    }).apply { isQuickScaleEnabled = false }

    /** Back into the past for a positive number. A program that fills the screen gets keys or the wheel instead. */
    private fun scrollLines(by: Int) {
        val terminal = terminal ?: return
        if (by == 0) return
        synchronized(terminal) {
            if (terminal.mouseMode != 0) {
                repeat(minOf(abs(by), 10)) { terminal.mouse(if (by > 0) 64 else 65, terminal.columns / 2, terminal.rows / 2, true)?.let(::send) }
            } else if (terminal.isFullScreen) {
                repeat(minOf(abs(by), 10)) { send(TerminalKeys.of(if (by > 0) TerminalKey.UP else TerminalKey.DOWN, terminal.hasAppCursor)) }
            } else {
                val next = (terminal.top() - by).coerceIn(0, terminal.historySize)
                anchor = if (next == terminal.historySize) null else terminal.dropped + next
            }
        }
        menu?.invalidateContentRect()
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val terminal = terminal ?: return false
        if (from != null) when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val (first, last) = selection()
                val top = synchronized(terminal) { terminal.top() }
                fun isNear(place: Place?, isEnd: Boolean) = place != null && handleAt(terminal, top, place, isEnd).let { (x, y) -> abs(event.x - x) < 26 * density && event.y - y in -16 * density..34 * density }
                dragged = if (isNear(last, true)) 2 else if (isNear(first, false)) 1 else 0
                if (dragged != 0) {
                    // The handles may have passed each other.
                    from = first
                    to = last
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> if (dragged != 0) {
                val place = placeAt(event.x, event.y - if (event.eventTime - event.downTime > 0 && menu != null) cellHeight * 0.8f else 0f) ?: return true
                if (dragged == 1) from = place else to = place
                menu?.hide(400)
                menu?.invalidate()
                if (event.y < cellHeight) scrollLines(1) else if (event.y > height - cellHeight / 2) scrollLines(-1)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragged != 0) {
                dragged = 0
                menu?.invalidateContentRect()
                gestures.onTouchEvent(MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL })
                return true
            }
        }
        pinch.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        showKeyboard()
        return true
    }

    fun showKeyboard() {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(this, 0)
    }

    // Typing

    fun send(bytes: ByteArray) {
        session?.say(bytes)
    }

    /** What people type brings the end of the text back into view. */
    private fun type(bytes: ByteArray) {
        send(bytes)
        dropSelection()
        if (anchor != null) {
            anchor = null
            invalidate()
        }
    }

    fun type(text: String) {
        val (control, alt) = held.take()
        type(TerminalKeys.of(text.replace("\r\n", "\r").replace('\n', '\r'), alt, control))
    }

    fun press(key: TerminalKey, shift: Boolean = false, alt: Boolean = false, control: Boolean = false) {
        val terminal = terminal ?: return
        val (heldControl, heldAlt) = held.take()
        type(TerminalKeys.of(key, terminal.hasAppCursor, shift, alt || heldAlt, control || heldControl))
    }

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(attributes: EditorInfo): InputConnection {
        // Suggestions make no sense for commands, and would keep the text back until a word is complete.
        attributes.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        attributes.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        composing = ""
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                composing = ""
                if (!text.isNullOrEmpty()) type(text.toString())
                invalidate()
                return true
            }

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                composing = text?.toString().orEmpty()
                invalidate()
                return true
            }

            override fun finishComposingText(): Boolean {
                if (composing.isNotEmpty()) commitText(composing, 1)
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                repeat(beforeLength.coerceAtMost(200)) { press(TerminalKey.BACKSPACE) }
                repeat(afterLength.coerceAtMost(200)) { press(TerminalKey.DELETE) }
                return true
            }

            override fun performEditorAction(actionCode: Int): Boolean {
                press(TerminalKey.ENTER)
                return true
            }
        }
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (session == null) return super.onKeyDown(code, event)
        if (event.isCtrlPressed && event.isShiftPressed && code == KeyEvent.KEYCODE_V) return paste().let { true }
        if (event.isCtrlPressed && event.isShiftPressed && code == KeyEvent.KEYCODE_C) return copy(selectedText()).let { true }
        if (event.isShiftPressed && (code == KeyEvent.KEYCODE_PAGE_UP || code == KeyEvent.KEYCODE_PAGE_DOWN)) {
            scrollLines((terminal!!.rows - 1) * if (code == KeyEvent.KEYCODE_PAGE_UP) 1 else -1)
            return true
        }
        val key = keys[code]
        if (key != null) {
            press(key, event.isShiftPressed, event.isAltPressed, event.isCtrlPressed)
            return true
        }
        val character = event.getUnicodeChar(event.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_ALT_ON).inv())
        // Accents that wait for a letter come through the keyboard's own connection.
        if (character <= 0) return super.onKeyDown(code, event)
        val (control, alt) = held.take()
        type(TerminalKeys.of(String(Character.toChars(character)), alt || event.isAltPressed && event.metaState and KeyEvent.META_ALT_RIGHT_ON == 0, control || event.isCtrlPressed))
        return true
    }

    companion object {
        const val PAPER = 0xFF0D1117.toInt()
        const val INK = 0xFFE6EDF3.toInt()
        private const val CURSOR = 0xFF58A6FF.toInt()
        private const val MARKED = 0xFF264F78.toInt()

        private val keys = mapOf(
            KeyEvent.KEYCODE_DPAD_UP to TerminalKey.UP, KeyEvent.KEYCODE_DPAD_DOWN to TerminalKey.DOWN, KeyEvent.KEYCODE_DPAD_LEFT to TerminalKey.LEFT, KeyEvent.KEYCODE_DPAD_RIGHT to TerminalKey.RIGHT,
            KeyEvent.KEYCODE_MOVE_HOME to TerminalKey.HOME, KeyEvent.KEYCODE_MOVE_END to TerminalKey.END, KeyEvent.KEYCODE_PAGE_UP to TerminalKey.PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN to TerminalKey.PAGE_DOWN,
            KeyEvent.KEYCODE_INSERT to TerminalKey.INSERT, KeyEvent.KEYCODE_FORWARD_DEL to TerminalKey.DELETE, KeyEvent.KEYCODE_DEL to TerminalKey.BACKSPACE, KeyEvent.KEYCODE_TAB to TerminalKey.TAB,
            KeyEvent.KEYCODE_ENTER to TerminalKey.ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER to TerminalKey.ENTER, KeyEvent.KEYCODE_ESCAPE to TerminalKey.ESCAPE,
        ) + (0..11).associate { KeyEvent.KEYCODE_F1 + it to TerminalKey.entries[TerminalKey.F1.ordinal + it] }
    }
}
