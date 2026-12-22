package app.sideline.radio.ui.player

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

/** The development phone's window, its bar with the buttons under it, and the mini player on it. */
private const val WIDTH = 1080f
private const val HEIGHT = 2340f
private const val BAR = 315f
private const val MINI = 163f
private const val INSET = 17f

/** What the card looks like along its way from the mini player to the window. */
class PlayerMorphTest {

    @Test
    fun `at its ends the card is the mini player on the bar, and the whole window`() {
        assertEquals(Rect(left = 17f, top = 1862f, right = 1063f, bottom = 2025f), bounds(progress = 0f))
        assertEquals(Rect(left = 0f, top = 0f, right = WIDTH, bottom = HEIGHT), bounds(progress = 1f))
    }

    @Test
    fun `its bottom edge is the top of the bar as the bar slides away`() {
        for (progress in listOf(0.25f, 0.5f, 0.9f)) {
            assertEquals(HEIGHT - BAR + progress * BAR, bounds(progress).bottom, 0.001f)
        }
    }

    @Test
    fun `the mini player's parts are gone by a quarter of the way, and the page comes in over the second half`() {
        assertEquals(1f, miniAlpha(0f), 0f)
        assertEquals(0.5f, miniAlpha(0.125f), 0f)
        assertEquals(0f, miniAlpha(0.25f), 0f)
        assertEquals(0f, miniAlpha(1f), 0f)
        assertEquals(0f, pageAlpha(0.5f), 0f)
        assertEquals(0.5f, pageAlpha(0.75f), 0f)
        assertEquals(1f, pageAlpha(1f), 0f)
    }

    @Test
    fun `the page is drawn with the hero's art on the mini player's, never below the card's top, and in its place when open`() {
        val top = 931f
        assertEquals(0.5f * (1943f - 500f), pageShift(progress = 0.5f, miniCentreY = 1943f, heroCentreY = 500f, top), 0f)
        assertEquals("held to the card", top, pageShift(progress = 0f, miniCentreY = 1943f, heroCentreY = 500f, top), 0f)
        assertEquals("never up", 0f, pageShift(progress = 0.5f, miniCentreY = 300f, heroCentreY = 500f, top), 0f)
        assertEquals(0f, pageShift(progress = 1f, miniCentreY = 1943f, heroCentreY = 500f, top = 0f), 0f)
        // With either end's art unknown, the page rides the card's top.
        assertEquals(top, pageShift(progress = 0.5f, miniCentreY = null, heroCentreY = 500f, top), 0f)
        assertEquals(top, pageShift(progress = 0.5f, miniCentreY = 1943f, heroCentreY = null, top), 0f)
    }

    private fun bounds(progress: Float): Rect = cardBounds(progress, window = Size(WIDTH, HEIGHT), mini = Rect(left = INSET, top = HEIGHT - BAR - MINI, right = WIDTH - INSET, bottom = HEIGHT - BAR))
}
