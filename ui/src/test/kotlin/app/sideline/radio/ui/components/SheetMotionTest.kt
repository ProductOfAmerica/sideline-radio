package app.sideline.radio.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import app.sideline.radio.ui.FRAME
import app.sideline.radio.ui.Frames
import app.sideline.radio.ui.NoNodes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration.Companion.milliseconds

/** A sheet's height in pixels: how far below its place it is once down. */
private const val HEIGHT_PIXELS = 2000f

/** How far down a sheet has been dragged before it is let go, less than half way. */
private const val DRAGGED_PIXELS = 300f

/** The development phone's: 450 dpi. */
private const val PIXELS_PER_DP = 2.8125f

/** A flick, well over the speed that decides where a sheet goes (125 dp a second). */
private const val FLICK_PIXELS_PER_SECOND = 3000f

/** A sheet only nudged down, and let go still drifting down under that speed: it goes back up. */
private const val NUDGED_PIXELS = 20f
private const val DRIFT_PIXELS_PER_SECOND = 300f

private const val BACK_HALFWAY = 0.5f

class SheetMotionTest {

    @Test
    fun `from rest a slide is about as quick as the 280 ms tween and ends soon after it looks still`() {
        val state = sheet()
        val offsets = mutableListOf<Float>()
        val frames = Frames { offsets += state.place.requireOffset() }

        runBlocking(frames) { state.slide(SheetPlace.Down) }

        val byThen = offsets[(280.milliseconds / FRAME).toInt()]
        assertTrue("at $byThen after 280 ms", byThen >= HEIGHT_PIXELS * 0.99f)
        assertEquals(HEIGHT_PIXELS, state.place.requireOffset(), 0f)
        // A spring left at its default 0.01 px takes over 550 ms here.
        assertTrue("window held for ${frames.elapsed}", frames.elapsed <= 420.milliseconds)
    }

    @Test
    fun `a sheet flicked shut keeps the finger's speed and is landing until it arrives`() {
        val state = sheet()
        state.place.dispatchRawDelta(DRAGGED_PIXELS)
        val steps = mutableListOf<Step>()

        runBlocking(Frames { steps += Step(state.place.requireOffset(), state.landing) }) { state.place.fling(landingFling(state), FLICK_PIXELS_PER_SECOND) }

        // The second frame is the first with time behind it: the finger would have covered this much.
        val moved = steps[1].offset - DRAGGED_PIXELS
        assertTrue("moved $moved px", moved >= FLICK_PIXELS_PER_SECOND * FRAME.inWholeMilliseconds / 1000)
        assertTrue(steps.all { it.landing })
        assertFalse(state.landing)
        assertEquals(HEIGHT_PIXELS, state.place.requireOffset(), 0f)
    }

    @Test
    fun `a sheet let go drifting down that stays never lands, though its spring first carries it down`() {
        val state = sheet()
        state.place.dispatchRawDelta(NUDGED_PIXELS)
        val steps = mutableListOf<Step>()

        runBlocking(Frames { steps += Step(state.place.requireOffset(), state.landing) }) { state.place.fling(landingFling(state), DRIFT_PIXELS_PER_SECOND) }

        assertTrue(steps.any { it.offset > NUDGED_PIXELS })
        assertFalse(steps.any { it.landing })
        assertEquals(0f, state.place.requireOffset(), 0f)
    }

    @Test
    fun `a called off back gesture eases the sheet back rather than snapping it`() {
        val back = Animatable(BACK_HALFWAY)
        val shares = mutableListOf<Float>()

        runBlocking(Frames { shares += back.value }) { back.animateTo(0f, BACK_RETURN) }

        assertTrue(shares[2] > 0f && shares[2] < BACK_HALFWAY)
        assertEquals(0f, back.value)
    }

    /** A sheet in its place, [HEIGHT_PIXELS] tall. */
    private fun sheet(): SheetState = SheetState(up = true).also { state ->
        state.place.updateAnchors(
            DraggableAnchors {
                SheetPlace.Down at HEIGHT_PIXELS
                SheetPlace.Up at 0f
            },
            SheetPlace.Up,
        )
    }

    /** The fling [Sheet] gives [state], its Foundation part composed as [Sheet] composes it. */
    private fun landingFling(state: SheetState): LandingFling {
        lateinit var settle: TargetedFlingBehavior
        val recomposer = Recomposer(EmptyCoroutineContext)
        val composition = Composition(NoNodes, recomposer)
        composition.setContent {
            CompositionLocalProvider(LocalDensity provides Density(PIXELS_PER_DP)) { settle = AnchoredDraggableDefaults.flingBehavior(state.place, animationSpec = SLIDE) }
        }
        composition.dispose()
        recomposer.cancel()
        return LandingFling(settle, state)
    }

    /** What one frame of a fling drew: where the sheet was, and whether it was marked as landing. */
    private data class Step(val offset: Float, val landing: Boolean)
}
