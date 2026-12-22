package app.sideline.radio.ui.player

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.FRAME
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.LiveRoute
import app.sideline.radio.ui.nav.NavigationState
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** The development phone's window: the pixels from the mini player's top to the window's. */
private const val MINI_TOP = 1862f

/** The development phone's 125 dp a second, and its touch slop. */
private const val MIN_FLING = 351.6f
private const val SLOP = 22.5f

/** Frames enough for any of the card's springs to end. */
private const val TO_THE_END = 200

/** The turns that let what was launched reach its wait for a frame. */
private const val TURNS = 5

/** The player card's positions: what heads it where, what a finger does to it, and where it comes to rest. */
class PlayerMotionTest {

    @Test
    fun `a flick decides where a card let go goes, and a slow one goes to the nearer end`() {
        assertTrue(releaseOpens(position = 0.1f, velocity = -MIN_FLING, MIN_FLING))
        assertFalse(releaseOpens(position = 0.9f, velocity = MIN_FLING, MIN_FLING))
        assertTrue(releaseOpens(position = 0.5f, velocity = MIN_FLING - 1f, MIN_FLING))
        assertFalse(releaseOpens(position = 0.49f, velocity = -(MIN_FLING - 1f), MIN_FLING))
    }

    @Test
    fun `a drag from the mini player opens past half way and springs back short of it, and writes no route before it is let go`() = card(PlayerPlace.Mini) {
        motion.grab()
        assertEquals(-0.4f * MINI_TOP, motion.drag(-0.4f * MINI_TOP), 1f)
        assertEquals(0.4f, motion.progress, 0.001f)
        assertTrue(motion.held)
        assertEquals(PlayerPlace.Mini, motion.wanted)
        assertEquals(PlayerPlace.Mini, motion.release(velocity = 0f, minFling = MIN_FLING, slop = SLOP))
        frames(TO_THE_END)
        assertEquals(0f, motion.progress, 0f)

        motion.grab()
        motion.drag(-0.6f * MINI_TOP)
        assertEquals(PlayerPlace.Open, motion.release(velocity = 0f, minFling = MIN_FLING, slop = SLOP))
        frames(TO_THE_END)
        assertEquals(1f, motion.progress, 0f)
        assertFalse(motion.moving)
    }

    @Test
    fun `a touch that catches a moving card, or a second tap, leaves it heading where it was`() = card(PlayerPlace.Mini) {
        motion.follow(PlayerPlace.Open)
        frames(3)
        val caught = motion.progress
        assertTrue("$caught", caught > 0f && caught < 0.5f)

        motion.grab()
        frames(5)
        assertEquals("held where it was caught", caught, motion.progress, 0f)
        assertEquals(PlayerPlace.Open, motion.release(velocity = 0f, minFling = MIN_FLING, slop = SLOP))
        frames(TO_THE_END)
        assertEquals(1f, motion.progress, 0f)
    }

    @Test
    fun `the route following a release keeps the one spring and the finger's speed`() {
        fun settling(follow: Boolean): List<Float> {
            val seen = mutableListOf<Float>()
            card(PlayerPlace.Mini) {
                motion.grab()
                motion.drag(-0.2f * MINI_TOP)
                assertEquals(PlayerPlace.Open, motion.release(velocity = -6000f, minFling = MIN_FLING, slop = SLOP))
                repeat(12) { frame ->
                    // The route changes a frame or two after the finger is gone.
                    if (follow && frame == 2) motion.follow(PlayerPlace.Open)
                    frames(1)
                    seen += motion.progress
                }
            }
            return seen
        }
        val followed = settling(follow = true)
        assertEquals(settling(follow = false), followed)
        // The finger's 6000 px/s carries it from the first frame with time behind it.
        val step = followed[1] - followed[0]
        assertTrue("moved $step", step * MINI_TOP > 6000f * FRAME.inWholeMilliseconds / 1000 / 2)
    }

    @Test
    fun `Stop goes into the mini player and on down as one motion`() = card(PlayerPlace.Open) {
        motion.follow(PlayerPlace.Mini)
        frames(3)
        val between = motion.progress
        motion.follow(PlayerPlace.Gone)
        frames(2)
        assertTrue("goes on down from $between", motion.progress < between)
        assertTrue("and away: ${motion.away}", motion.away > 0f && motion.away < 1f)
        frames(TO_THE_END)
        assertEquals(0f, motion.progress, 0f)
        assertEquals(1f, motion.away, 0f)
        assertFalse(motion.onScreen)
    }

    @Test
    fun `a card that is leaving takes no finger`() = card(PlayerPlace.Open) {
        motion.follow(PlayerPlace.Gone)
        frames(3)
        motion.grab()
        assertEquals(0f, motion.drag(-200f), 0f)
        assertNull(motion.release(velocity = -6000f, minFling = MIN_FLING, slop = SLOP))
        frames(TO_THE_END)
        assertFalse(motion.onScreen)
    }

    @Test
    fun `a page's own scroll let go moves nothing`() = card(PlayerPlace.Open) {
        assertNull(motion.release(velocity = -6000f, minFling = MIN_FLING, slop = SLOP))
        assertNull(motion.release(velocity = 0f, minFling = MIN_FLING, slop = SLOP))
        assertEquals(1f, motion.progress, 0f)
        assertTrue(motion.covering)
    }

    @Test
    fun `the mini player comes and goes at once, and opens from its place`() = card(PlayerPlace.Gone) {
        motion.follow(PlayerPlace.Mini)
        assertEquals(0f, motion.away, 0f)
        assertFalse(motion.moving)
        motion.follow(PlayerPlace.Gone)
        assertEquals(1f, motion.away, 0f)
        assertFalse(motion.moving)

        motion.follow(PlayerPlace.Open)
        assertEquals(0f, motion.away, 0f)
        assertEquals(0f, motion.progress, 0f)
        frames(TO_THE_END)
        assertEquals(1f, motion.progress, 0f)
    }

    @Test
    fun `a back gesture shows the way down, goes on from there when it is done, and eases back when it is not`() = card(PlayerPlace.Open) {
        motion.back(1f)
        assertEquals(0.75f, motion.progress, 0f)
        motion.cancelBack()
        frames(TO_THE_END)
        assertEquals(1f, motion.progress, 0f)

        motion.back(1f)
        motion.follow(PlayerPlace.Mini)
        assertEquals("no jump back up", 0.75f, motion.progress, 0f)
        frames(2)
        assertTrue(motion.progress < 0.75f)
        frames(TO_THE_END)
        assertEquals(0f, motion.progress, 0f)
    }

    @Test
    fun `a card let go low under drive mode, which the route cannot follow, goes back up`() = card(PlayerPlace.Open) {
        val navigation = NavigationState(LiveRoute, LiveRoute, mapOf<NavKey, List<NavKey>>(LiveRoute to listOf(LiveRoute, PlayerRoute)))
        val navigator = Navigator(navigation)
        motion.grab()
        motion.drag(0.8f * MINI_TOP)
        navigator.navigate(DriveRoute)
        letGo(motion, navigator, velocity = 0f, minFling = MIN_FLING, slop = SLOP)
        frames(TO_THE_END)
        assertEquals(1f, motion.progress, 0f)
        assertTrue(navigation.playerOpen)
    }

    @Test
    fun `a scroll with no finger leaves the card alone, and a finger's moves it`() = card(PlayerPlace.Open) {
        val scroll = PlayerScroll(motion) {}
        val down = Offset(x = 0f, y = 500f)
        assertEquals(Offset.Zero, scroll.onPostScroll(consumed = Offset.Zero, available = down, source = NestedScrollSource.UserInput))
        assertFalse(motion.held)
        motion.touched = true
        assertEquals(down, scroll.onPostScroll(consumed = Offset.Zero, available = down, source = NestedScrollSource.UserInput))
        assertTrue(motion.held)
    }

    @Test
    fun `a flick of the page that ends at its top does not close the card`() = card(PlayerPlace.Open) {
        var letGo = 0
        val scroll = PlayerScroll(motion) { letGo++ }
        assertEquals(Velocity.Zero, scroll.onPostFling(consumed = Velocity.Zero, available = Velocity(x = 0f, y = 6000f)))
        assertEquals(0, letGo)
    }

    @Test
    fun `a back gesture leaves the page solid, and what goes on from it fades from there`() = card(PlayerPlace.Open) {
        motion.back(1f)
        assertEquals(1f, motion.pageProgress, 0f)
        motion.follow(PlayerPlace.Mini)
        assertEquals("no jump", 1f, motion.pageProgress, 0f)
        frames(TO_THE_END)
        assertEquals(0f, motion.pageProgress, 0f)
    }

    @Test
    fun `a card caught on its way down from a back gesture keeps how clear its page is`() = card(PlayerPlace.Open) {
        motion.back(1f)
        motion.follow(PlayerPlace.Mini)
        frames(3)
        motion.grab()
        val caught = motion.pageProgress
        motion.release(velocity = -6000f, minFling = MIN_FLING, slop = SLOP)
        assertEquals("no step", caught, motion.pageProgress, 0f)
        frames(TO_THE_END)
        assertEquals(1f, motion.pageProgress, 0f)
    }

    @Test
    fun `a card that nothing shows is there at once`() = card(PlayerPlace.Open) {
        motion.follow(PlayerPlace.Gone, atOnce = true)
        assertFalse(motion.onScreen)
        assertFalse(motion.pageShown)
        assertFalse(motion.moving)
        motion.follow(PlayerPlace.Open, atOnce = true)
        assertTrue(motion.covering)
    }

    @Test
    fun `with the system's animations off a card arrives on the first frame`() = card(
        PlayerPlace.Mini,
        object : MotionDurationScale {
            override val scaleFactor = 0f
        },
    ) {
        motion.follow(PlayerPlace.Open)
        frames(1)
        assertEquals(1f, motion.progress, 0f)
        assertFalse(motion.moving)
        motion.follow(PlayerPlace.Gone)
        frames(1)
        assertFalse(motion.onScreen)
    }

    /** Runs [test] on a card at rest where [initial] says, its frames a 90 Hz screen's, sent by the test. */
    private fun card(initial: PlayerPlace, context: CoroutineContext = EmptyCoroutineContext, test: suspend Card.() -> Unit) {
        val clock = BroadcastFrameClock()
        runBlocking(clock + context) {
            val motion = PlayerMotion(this, initial)
            motion.miniTop = MINI_TOP
            Card(motion, this, clock).test()
            // A spring the test leaves short of its end would wait for a frame for good.
            coroutineContext.cancelChildren()
        }
    }

    private class Card(val motion: PlayerMotion, private val scope: CoroutineScope, private val clock: BroadcastFrameClock) {
        private var time = 0L

        /** Draws [count] frames: what waits for one is run first, and what it then does. */
        suspend fun frames(count: Int) {
            repeat(count) {
                scope.run()
                time += FRAME.inWholeNanoseconds
                clock.sendFrame(time)
                scope.run()
            }
        }

        private suspend fun CoroutineScope.run() = repeat(TURNS) { yield() }
    }
}
