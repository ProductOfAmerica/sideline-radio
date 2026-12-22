package app.sideline.radio.ui.components

import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior

// How a sheet moves: on springs with no bounce, which start at the finger's speed. A tween drops the velocity it is
// given (FloatTweenSpec.getValueFromNanos), so a sheet flicked shut stalled for a few frames before it moved.

/** From rest a spring this stiff is as far along as the 280 ms tween it replaced: all but 1 percent of the way at 250. */
private const val SHEET_STIFFNESS = 700f

/**
 * How near its place a sliding sheet counts as there. A spring's default, 0.01, is a long tail nobody sees, with the
 * sheet's window still up.
 */
private const val SETTLED_PIXELS = 1f

/** The same for [SheetState.back], a share of a gesture that moves a quarter of the sheet: under a pixel of any sheet. */
private const val SETTLED_SHARE = 0.001f

/** A sheet's slide to a place, in pixels. */
internal val SLIDE = spring(stiffness = SHEET_STIFFNESS, visibilityThreshold = SETTLED_PIXELS)

/** A sheet's way back up after a back gesture that was called off, over [SheetState.back]'s 0 to 1. */
internal val BACK_RETURN = spring(stiffness = SHEET_STIFFNESS, visibilityThreshold = SETTLED_SHARE)

/**
 * [settle], the fling that takes a sheet let go to a place, marking the sheet [SheetState.landing] while it is bound for
 * the place below. Its steps do not say where it is bound: a spring keeps the finger's speed, so one bound for Up can
 * first move down. What it has left to go does, and only down is there a place to land.
 */
internal class LandingFling(private val settle: TargetedFlingBehavior, private val state: SheetState) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        try {
            return with(settle) { performFling(initialVelocity) { left -> if (left > SETTLED_PIXELS) state.landing = true } }
        } finally {
            state.landing = false
        }
    }
}

/** Moves the sheet as a fling of [velocity] on it would, and settles it in a place. */
internal suspend fun AnchoredDraggableState<SheetPlace>.fling(fling: FlingBehavior, velocity: Float) {
    val state = this
    anchoredDrag { anchors ->
        val scope = object : ScrollScope {
            override fun scrollBy(pixels: Float): Float {
                val from = state.requireOffset()
                val to = (from + pixels).coerceIn(anchors.minPosition(), anchors.maxPosition())
                dragTo(to)
                return to - from
            }
        }
        with(fling) { scope.performFling(velocity) }
    }
}
