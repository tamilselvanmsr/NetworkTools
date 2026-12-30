package io.github.tamilselvanmsr.networktools

import io.github.tamilselvanmsr.networktools.core.control.TvPlaces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPlacesTest {
    private fun height(place: TvPlaces, letters: Float): Float {
        val parts = listOf(48f + if (place.hasCaptions) 5f + 15f * letters else 0f, place.stage, place.second, if (place.hasPlayer) place.player + 12f else 0f, if (place.appRows > 0) place.appRows * (71f + 16f * (letters - 1)) + (place.appRows - 1) * 8f else 0f).filter { it > 0 }
        return place.status + TvPlaces.GAP + 2 * TvPlaces.EDGE + parts.sum() + (parts.size - 1) * 8f
    }

    @Test
    fun `everything fits into the window of every phone`() {
        for (width in listOf(328f, 361f, 380f, 416f)) for (height in 500..900 step 20) for (letters in listOf(0.85f, 1f, 1.3f)) {
            val place = TvPlaces.of(height.toFloat(), width, hasStatus = true, isWriting = false, appCount = 9, hasPlayer = true, letters = letters)
            assertTrue("$width x $height at $letters: $place needs ${height(place, letters)}", height(place, letters) <= height + 5f)
            assertTrue("a thumb still hits everything: $place", place.stage >= 148 && place.second >= 48 && place.first >= 48)
            assertTrue("nothing touches at the sides: $place", place.stage + 2 * place.rocker <= place.width - 12)
        }
    }

    @Test
    fun `more room goes to the arrows and to the apps`() {
        fun at(height: Float, apps: Int = 9) = TvPlaces.of(height, 380f, true, false, apps, true, 1f)
        assertTrue(at(740f).stage > at(520f).stage)
        assertEquals(2, at(800f).appRows)
        assertEquals(1, at(800f, apps = 4).appRows)
        assertEquals(0, at(800f, apps = 0).appRows)
        assertEquals("the apps give way first", 0, at(440f).appRows)
    }
}
