package app.sideline.radio.ui.player

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** How the player's page is laid out in a window. */
class PlayerShapeTest {

    @Test
    fun `a narrow window has one column across it, and a short wide one the two halves`() {
        assertEquals(PlayerShape(sideBySide = false, widest = Dp.Infinity), playerShape(DpSize(width = 360.dp, height = 800.dp)))
        assertEquals(PlayerShape(sideBySide = true, widest = Dp.Infinity), playerShape(DpSize(width = 832.dp, height = 384.dp)))
    }

    @Test
    fun `a tall wide window has a column in the middle, or two halves from 840 dp`() {
        assertEquals(PlayerShape(sideBySide = false, widest = 560.dp), playerShape(DpSize(width = 800.dp, height = 1280.dp)))
        assertEquals(PlayerShape(sideBySide = true, widest = 1080.dp), playerShape(DpSize(width = 1280.dp, height = 800.dp)))
        assertEquals(PlayerShape(sideBySide = true, widest = 1080.dp), playerShape(DpSize(width = 840.dp, height = 900.dp)))
    }
}
