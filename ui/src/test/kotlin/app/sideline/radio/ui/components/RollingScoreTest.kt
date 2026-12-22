package app.sideline.radio.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Positions are in line heights: 0 in the line, -1 the line above it, 1 the line below. */
private const val IN_LINE = 0f
private const val ABOVE = -1f
private const val BELOW = 1f

private const val EXACT = 0f

class RollingScoreTest {

    @Test
    fun `up to a greater number the old digit starts in the line and leaves above, as the new one comes from below`() {
        val roll = roll(from = "8", to = "9")

        val start = roll.rolled(order = 0, Duration.ZERO)
        val end = roll.rolled(order = 0, roll.time)

        assertEquals(IN_LINE, roll.leaving(start), EXACT)
        assertEquals(BELOW, roll.coming(start), EXACT)
        assertEquals(ABOVE, roll.leaving(end), EXACT)
        assertEquals(IN_LINE, roll.coming(end), EXACT)
    }

    @Test
    fun `down to a smaller number they go the other way`() {
        val roll = roll(from = "9", to = "8")

        val start = roll.rolled(order = 0, Duration.ZERO)
        val end = roll.rolled(order = 0, roll.time)

        assertEquals(IN_LINE, roll.leaving(start), EXACT)
        assertEquals(ABOVE, roll.coming(start), EXACT)
        assertEquals(BELOW, roll.leaving(end), EXACT)
        assertEquals(IN_LINE, roll.coming(end), EXACT)
    }

    @Test
    fun `only the digits that changed move, the rightmost first, a gained or lost one with them`() {
        assertEquals(listOf(0), roll(from = "41", to = "43").moving)
        assertEquals(listOf(1), roll(from = "41", to = "51").moving)
        assertEquals(listOf(0, 1), roll(from = "9", to = "10").moving)
        assertEquals(listOf(0, 1), roll(from = "10", to = "9").moving)
        assertEquals(listOf(0, 1, 2), roll(from = "99", to = "102").moving)
    }

    @Test
    fun `each changed digit starts a few hundredths after the one to its right, and all have arrived at the end`() {
        val roll = roll(from = "99", to = "102")
        val early = 30.milliseconds

        assertTrue(roll.rolled(order = 0, early) > 0f)
        assertEquals(0f, roll.rolled(order = 1, early), EXACT)
        assertEquals(0f, roll.rolled(order = 2, early), EXACT)
        val midway = 100.milliseconds
        assertTrue(roll.rolled(order = 0, midway) > roll.rolled(order = 1, midway))
        assertTrue(roll.rolled(order = 1, midway) > roll.rolled(order = 2, midway))
        assertEquals(List(3) { 1f }, (0..2).map { order -> roll.rolled(order, roll.time) })
    }

    @Test
    fun `one digit is there in about a third of a second, and never past its place`() {
        val roll = roll(from = "8", to = "9")

        assertTrue("${roll.time}", roll.time in 300.milliseconds..370.milliseconds)
        assertTrue((0..400 step 5).all { at -> roll.rolled(order = 0, at.milliseconds) <= 1f })
    }

    @Test
    fun `a number that stays, or is not a number, does not roll`() {
        assertNull(scoreRoll(from = "7", to = "7"))
        assertNull(scoreRoll(from = "", to = "7"))
        assertNull(scoreRoll(from = "7", to = "F"))
    }

    private fun roll(from: String, to: String): ScoreRoll = checkNotNull(scoreRoll(from, to)) { "$from to $to rolls" }
}
