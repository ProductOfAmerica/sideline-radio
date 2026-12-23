package app.sideline.radio.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

private const val THRESHOLD = 100f

class PullTest {

    @Test
    fun `a pull crosses where a release comes to refresh once, however far it goes on`() {
        assertEquals(listOf(false, false, true, false, false), crossings(40f, 50f, 10f, 30f, -20f))
    }

    @Test
    fun `a pull taken back under the threshold and over again crosses again`() {
        assertEquals(listOf(true, false, true, false, true), crossings(120f, -40f, 40f, -200f, 100f))
    }

    @Test
    fun `a release refreshes from the threshold on, and not short of it`() {
        assertEquals(Pull.Refreshing, Pull.Idle.next(PullEvent.Dragged(THRESHOLD)).next(PullEvent.Released(THRESHOLD)))
        assertEquals(Pull.Idle, Pull.Idle.next(PullEvent.Dragged(THRESHOLD - 1f)).next(PullEvent.Released(THRESHOLD)))
    }

    @Test
    fun `a refresh asked for without a pull starts one, and joins one already running`() {
        assertEquals(Pull.Refreshing, Pull.Idle.next(PullEvent.Asked))
        assertEquals(Pull.Refreshing, Pull.Idle.next(PullEvent.Dragged(THRESHOLD)).next(PullEvent.Asked))
        assertEquals(Pull.Refreshing, Pull.Refreshing.next(PullEvent.Asked))
    }

    /** Whether each of the [drags], one after the other from rest, took the pull over the threshold. */
    private fun crossings(vararg drags: Float): List<Boolean> {
        val pulls = drags.asList().runningFold<Float, Pull>(Pull.Idle) { pull, by -> pull.next(PullEvent.Dragged(by)) }
        return pulls.zipWithNext { before, after -> before.crosses(THRESHOLD, after) }
    }
}
