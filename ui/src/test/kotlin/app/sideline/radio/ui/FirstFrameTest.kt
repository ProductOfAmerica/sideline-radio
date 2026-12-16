package app.sideline.radio.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

// SystemClock.uptimeMillis when the activity was created.
private val STARTED = 52.seconds

/** The gate that holds an activity's launch screen for its first frame: its phases, the cap, and the wait it leaves Live. */
class FirstFrameTest {

    private var now = STARTED
    private val gate = FirstFrameGate(STARTED, uptime = { now })

    @Test
    fun `on Live the rows go up, then the frame that composes them lets the launch screen go`() {
        val rowsUp = FirstFrame.Waiting.after(FirstFrameEvent.RowsReady)

        assertEquals(FirstFrame.RowsUp, rowsUp)
        assertEquals(FirstFrame.Shown, rowsUp.after(FirstFrameEvent.ScreenShown))
    }

    @Test
    fun `another screen first, or no rows to hold for, lets go at once`() {
        assertEquals(FirstFrame.Shown, FirstFrame.Waiting.after(FirstFrameEvent.ScreenShown))
    }

    @Test
    fun `once let go it stays let go, and Live's rows go up only once`() {
        assertEquals(FirstFrame.Shown, FirstFrame.Shown.after(FirstFrameEvent.ScreenShown))
        assertEquals("Live's wait ending after another screen let go", FirstFrame.Shown, FirstFrame.Shown.after(FirstFrameEvent.RowsReady))
        assertThrows(IllegalStateException::class.java) { FirstFrame.RowsUp.after(FirstFrameEvent.RowsReady) }
    }

    @Test
    fun `the launch screen is held until the first screen is shown`() {
        assertFalse(gate.mayDraw())
        gate.post(FirstFrameEvent.RowsReady)
        assertFalse("the rows are up but not yet composed", gate.mayDraw())

        gate.post(FirstFrameEvent.ScreenShown)

        assertTrue(gate.mayDraw())
    }

    @Test
    fun `an activity created after one of the process had its first frame up, as at a warm start, is not held`() {
        val later = FirstFrameGate(STARTED, uptime = { now }, shownBefore = true)

        assertTrue(later.mayDraw())
        assertEquals(FirstFrame.Shown, later.frame.value)
    }

    @Test
    fun `the launch screen is never held past the cap, whatever the first screen waits for`() {
        now = STARTED + MAX_HOLD
        assertFalse(gate.mayDraw())

        now = STARTED + MAX_HOLD + 1.milliseconds

        assertTrue(gate.mayDraw())
        assertEquals(FirstFrame.Waiting, gate.frame.value)
    }

    @Test
    fun `Live's rows wait for their images until a little before the cap, on the same clock`() {
        assertEquals(MAX_HOLD - ROWS_AFTER_LOGOS, gate.rowsTimeLeft())

        now = STARTED + 600.milliseconds

        assertEquals(MAX_HOLD - ROWS_AFTER_LOGOS - 600.milliseconds, gate.rowsTimeLeft())
        now = STARTED + MAX_HOLD
        assertTrue(gate.rowsTimeLeft().isNegative())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `what must not appear over the launch screen waits for it to go`() = runTest {
        val waiting = async { gate.shown() }
        gate.post(FirstFrameEvent.RowsReady)
        runCurrent()
        assertFalse(waiting.isCompleted)

        gate.post(FirstFrameEvent.ScreenShown)
        runCurrent()

        assertTrue(waiting.isCompleted)
    }
}
