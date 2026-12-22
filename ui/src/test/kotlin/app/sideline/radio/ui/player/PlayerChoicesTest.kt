package app.sideline.radio.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerChoicesTest {

    @Test
    fun `a speed is written as short as it is`() {
        assertEquals(listOf("0.8×", "1×", "1.25×", "1.5×", "1.75×", "2×"), PLAYBACK_SPEEDS.map(::speedText))
    }
}
