package io.github.tamilselvanmsr.networktools.core.control

/**
 * How large each part of a TV's remote control is, so that all of it fits into the window. What little room there is goes to the buttons first, and
 * more of it to the arrows and a second row of apps. All numbers are in Android's units that do not depend on the screen.
 *
 * @param stage the side of the square with the arrows or the numbers
 * @param rocker the width of the long keys beside it
 * @param appRows how many rows of apps have room. The others are one touch away
 * @param width what the rows have from side to side
 */
data class TvPlaces(val status: Float, val first: Float, val hasCaptions: Boolean, val stage: Float, val rocker: Float, val second: Float, val player: Float, val hasPlayer: Boolean, val appRows: Int, val width: Float) {
    companion object {
        /** Between the line at the top and the remote control, at its sides, and at its upper and lower edge. */
        const val GAP = 8f
        const val SIDE = 12f
        const val EDGE = 12f

        /** How many apps stand in a row below the buttons, and on the page with all of them. */
        const val APPS = 5
        const val BOARD = 4

        /** The least between two rows. */
        private const val PAUSE = 8f
        private const val LEAST = 168f
        private const val MOST = 264f
        private const val WRITING = 64f

        /**
         * @param height of the window, or null where the page may be as long as it wants
         * @param width of the window without its edges
         * @param letters how much larger than usual the person wants them
         */
        fun of(height: Float?, width: Float, hasStatus: Boolean, isWriting: Boolean, appCount: Int, hasPlayer: Boolean, letters: Float): TvPlaces {
            val inner = width - 2 * SIDE
            val rocker = if (inner < 320) 52f else 60f
            // The arrows never touch the long keys.
            val widest = (inner - 2 * rocker - 16f).coerceIn(LEAST - 20f, MOST)
            val status = if (hasStatus) 44f else 0f
            val caption = 5f + 15f * letters
            val apps = 71f + 16f * (letters - 1f)
            val rows = if (appCount == 0) 0 else 1
            if (height == null) return TvPlaces(status, 52f, true, widest, rocker, 52f, 60f, hasPlayer, minOf((appCount + APPS - 1) / APPS, 2), inner)
            fun sum(stage: Float, hasCaptions: Boolean, second: Float, player: Float, appRows: Int): Float {
                val parts = listOf(48f + if (hasCaptions) caption else 0f, if (isWriting) WRITING else 0f, stage, second, if (hasPlayer) player + 12f else 0f, if (appRows > 0) appRows * apps + (appRows - 1) * 8f else 0f).filter { it > 0 }
                return parts.sum() + (parts.size - 1) * PAUSE + 2 * EDGE + if (hasStatus) status + GAP else 0f
            }
            val least = minOf(LEAST, widest)
            // The apps give way first, since they have a page of their own.
            var appRows = rows
            if (sum(least, false, 48f, 48f, appRows) > height) appRows = 0
            val hasCaptions = sum(least, true, 48f, 48f, appRows) <= height
            var stage = (least + height - sum(least, hasCaptions, 48f, 48f, appRows)).coerceIn(least, widest)
            val isRoomy = sum(stage, hasCaptions, 52f, 60f, appRows) <= height
            val second = if (isRoomy) 52f else 48f
            val player = if (isRoomy) 60f else 48f
            if (appRows == 1 && appCount > APPS && sum(stage, hasCaptions, second, player, 2) + 5 * 6f <= height) appRows = 2
            if (stage < LEAST) stage = least
            return TvPlaces(status, if (isRoomy) 52f else 48f, hasCaptions, stage, rocker, second, player, hasPlayer, appRows, inner)
        }
    }
}
