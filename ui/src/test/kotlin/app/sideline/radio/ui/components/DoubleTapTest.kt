package app.sideline.radio.ui.components

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val WITHIN = 300.milliseconds

/** 48 dp on the development phone. */
private const val SLOP = 108f

/** Which press is the second tap of a double tap. */
class DoubleTapTest {

    private val first = ClickedTap(at = Offset(500f, 2000f), time = 10.seconds)

    @Test
    fun `a press soon after a click on the same spot is its second tap`() {
        assertTrue(second(first.at, 50.milliseconds))
        assertTrue(second(first.at + Offset(SLOP, 0f), WITHIN))
    }

    @Test
    fun `a later press, or one further off, is a tap of its own`() {
        assertFalse(second(first.at, WITHIN + 1.milliseconds))
        assertFalse(second(first.at + Offset(SLOP + 1f, 0f), 50.milliseconds))
    }

    @Test
    fun `a press on a control that takes every tap is never a second tap`() {
        assertFalse(second(first.at, 50.milliseconds, leftOut = true))
    }

    @Test
    fun `with nothing clicked yet no press is a second tap`() {
        assertFalse(null.swallows(at = first.at, time = first.time, within = WITHIN, slop = SLOP, leftOut = false))
    }

    private fun second(at: Offset, after: Duration, leftOut: Boolean = false) = first.swallows(at = at, time = first.time + after, within = WITHIN, slop = SLOP, leftOut = leftOut)
}
