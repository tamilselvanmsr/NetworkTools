package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.code.QrCode
import io.github.tamilselvanmsr.networktools.core.code.QrMatrix
import io.github.tamilselvanmsr.networktools.core.code.QrReader
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QrTest {
    private val sample = "WIFI:T:WPA;S:Home Sweet Home;P:correct horse battery staple;H:false;;"

    /** Values from the standard's own example and from published tables, so that other readers and writers agree with this one. */
    @Test
    fun `agrees with the standard`() {
        val hello = intArrayOf(32, 91, 11, 120, 209, 114, 220, 77, 67, 64, 236, 17, 236, 17, 236, 17)
        assertArrayEquals(intArrayOf(196, 35, 39, 119, 235, 215, 231, 226, 93, 23), QrCode.Field.checks(hello, 10))
        assertEquals(0b111011111000100, QrCode.format(QrCode.Level.LOW, 0))
        assertEquals(0b110011000101111, QrCode.format(QrCode.Level.LOW, 4))
        assertEquals(0b101010000010010, QrCode.format(QrCode.Level.MEDIUM, 0))
        assertEquals(0b100000011001110, QrCode.format(QrCode.Level.MEDIUM, 5))
        assertEquals(0b000111110010010100, QrCode.versionBits(7))
        assertEquals(21, QrCode.write("Hi").size)
    }

    @Test
    fun `reads what it has written`() {
        for (level in QrCode.Level.entries) for (length in listOf(1, 14, 40, 90, 180, 300, 420)) {
            val text = (0..<length).map { "aZ09 :;äß"[it % 9] }.joinToString("")
            assertEquals("$level $length", text, QrCode.read(QrCode.write(text, level)))
        }
    }

    @Test
    fun `repairs a damaged code and gives up on a ruined one`() {
        val code = QrCode.write(sample, QrCode.Level.HIGH)
        val random = Random(7)
        repeat(40) { code[9 + random.nextInt(code.size - 18), 9 + random.nextInt(code.size - 18)] = random.nextBoolean() }
        assertEquals(sample, QrCode.read(code))
        for (y in 9..<code.size - 9) for (x in 9..<code.size - 9) code[x, y] = random.nextBoolean()
        assertNull(QrCode.read(code))
    }

    /** Draws a code into a picture as a phone's settings would, turned by some degrees. */
    private fun picture(code: QrMatrix, width: Int, height: Int, module: Double, centerX: Double, centerY: Double, degrees: Double, paper: Int = 255, ink: Int = 0, around: Int = 240): IntArray {
        val (cosine, sine) = cos(Math.toRadians(degrees)) to sin(Math.toRadians(degrees))
        return IntArray(width * height) { at ->
            val (dx, dy) = at % width + 0.5 - centerX to at / width + 0.5 - centerY
            val x = Math.floor((dx * cosine + dy * sine) / module + code.size / 2.0).toInt()
            val y = Math.floor((-dx * sine + dy * cosine) / module + code.size / 2.0).toInt()
            if (x in 0..<code.size && y in 0..<code.size) (if (code[x, y]) ink else paper) else if (x in -4..code.size + 3 && y in -4..code.size + 3) paper else around
        }
    }

    @Test
    fun `finds a code in a screenshot`() {
        val code = QrCode.write(sample)
        assertEquals("light", sample, QrReader.read(540, 1170, picture(code, 540, 1170, 9.0, 270.0, 420.0, 0.0)))
        assertEquals("in a dark theme", sample, QrReader.read(540, 1170, picture(code, 540, 1170, 7.3, 270.0, 500.0, 0.0, around = 18)))
        assertEquals("the other way round", sample, QrReader.read(540, 900, picture(code, 540, 900, 8.0, 270.0, 420.0, 0.0, paper = 10, ink = 235, around = 10)))
        assertEquals("small", sample, QrReader.read(300, 300, picture(code, 300, 300, 3.4, 150.0, 150.0, 0.0)))
        assertEquals("turned", sample, QrReader.read(700, 700, picture(code, 700, 700, 8.0, 350.0, 350.0, 12.0)))
        assertEquals("upside down", sample, QrReader.read(700, 700, picture(code, 700, 700, 8.0, 350.0, 350.0, 180.0)))
        assertNull("nothing there", QrReader.read(200, 200, IntArray(40_000) { (it * 7919) % 256 }))
        assertNotNull(QrReader.read(900, 900, picture(QrCode.write("x".repeat(300)), 900, 900, 9.0, 450.0, 450.0, 0.0)))
    }
}
