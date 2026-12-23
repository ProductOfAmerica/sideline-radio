package app.sideline.radio.ui.player

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class ArrowStepTest {

    @Test
    fun `left and right step the seek bar 10 s, held to its ends`() {
        assertEquals(50.seconds, arrowStep(Key.DirectionLeft, position = 1.minutes, duration = 2.minutes))
        assertEquals(70.seconds, arrowStep(Key.DirectionRight, position = 1.minutes, duration = 2.minutes))
        assertEquals(Duration.ZERO, arrowStep(Key.DirectionLeft, position = 4.seconds, duration = 2.minutes))
        assertEquals(2.minutes, arrowStep(Key.DirectionRight, position = 115.seconds, duration = 2.minutes))
    }

    @Test
    fun `any other key is left to the rest of the screen`() {
        assertNull(arrowStep(Key.DirectionUp, position = 1.minutes, duration = 2.minutes))
        assertNull(arrowStep(Key.Tab, position = 1.minutes, duration = 2.minutes))
    }
}
