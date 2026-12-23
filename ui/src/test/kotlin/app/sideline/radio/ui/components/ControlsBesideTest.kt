package app.sideline.radio.ui.components

import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.player.TRANSPORT_MIN_WIDTH
import org.junit.Assert.assertEquals
import org.junit.Test

class ControlsBesideTest {
    @Test
    fun `halves a phone sideways`() {
        assertEquals(415, controlsBeside(space = 830, least = 336))
    }

    @Test
    fun `keeps the controls their buttons' width where half would squeeze them`() {
        assertEquals(336, controlsBeside(space = 592, least = 336))
    }

    @Test
    fun `the player's transport needs 348 dp for the gaps around its skips`() {
        assertEquals(348.dp, TRANSPORT_MIN_WIDTH)
    }
}
