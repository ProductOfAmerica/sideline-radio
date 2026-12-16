package app.sideline.radio.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameTimeFollowTest {

    private val none: GameTimeFollow? = null

    @Test
    fun `a start with no follow running begins one, and the starts that come while it runs are taken by it`() {
        val begun = none.started(1)
        assertEquals(GameTimeFollow(firstStartId = 1, newestStartId = 1), begun)
        assertEquals(GameTimeFollow(firstStartId = 1, newestStartId = 3), begun.started(2).started(3))
    }

    @Test
    fun `a follow with no start since it began ends for good`() {
        assertNull(none.started(1).ended())
    }

    @Test
    fun `a start that reaches the service as its follow ends is followed again, and that follow ends for good with no start since`() {
        // Start 2 comes after the follow begun at start 1 has found nothing more to follow, before its end is taken.
        val again = none.started(1).started(2).ended()
        assertEquals(GameTimeFollow(firstStartId = 2, newestStartId = 2), again)
        assertNull(again?.ended())
    }
}
