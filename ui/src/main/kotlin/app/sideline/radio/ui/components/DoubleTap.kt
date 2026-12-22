package app.sideline.radio.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

val LocalDoubleTapGuard = staticCompositionLocalOf { DoubleTapGuard() }

/** One touch target: a second tap further off is on something else. */
private val SAME_SPOT = 48.dp

/** A tap that clicked something: where on the screen, in pixels, and when, since the device started. */
internal data class ClickedTap(val at: Offset, val time: Duration)

/**
 * Whether a press at [at] on the screen, at [time], is the second tap of a double tap whose first was this, and so is to
 * click nothing. A press [leftOut], on a control that takes every tap, never is.
 */
internal fun ClickedTap?.swallows(at: Offset, time: Duration, within: Duration, slop: Float, leftOut: Boolean): Boolean = this != null && !leftOut && time - this.time <= within && (at - this.at).getDistance() <= slop

/**
 * What [ignoringSecondTaps] remembers, shared by the app's window and each sheet's, so that a second tap that lands in
 * another window than the first is seen as one.
 */
class DoubleTapGuard(
    /** Told of each press that reaches a root under this, swallowed or not. */
    internal val onPress: () -> Unit = {},
) {
    internal var clicked: ClickedTap? = null

    /** Whether the current press reached a control that takes every tap ([countsEveryTap]). */
    internal var leftOut = false

    /** Where the controls that take every tap are, for a press to be told before it reaches them. */
    private val controls = mutableSetOf<Place>()

    internal fun add(control: Place) {
        controls += control
    }

    internal fun remove(control: Place) {
        controls -= control
    }

    internal fun isOverControl(at: Offset): Boolean = controls.any { it.bounds()?.contains(at) == true }
}

/**
 * A double tap is one tap: after a tap that clicked something, a press soon after on the same spot clicks nothing under
 * this, whatever has come up there since. A drag from it still drags. For the root of a window.
 */
fun Modifier.ignoringSecondTaps(guard: DoubleTapGuard): Modifier {
    val window = Place()
    return onPlaced { window.coordinates = it }.pointerInput(guard) {
        awaitEachGesture { watchTap(guard, window) }
    }
}

/**
 * Each tap on this counts, however soon after another: two taps on a skip are two skips. Nor does a tap on it make the
 * next one a second tap.
 */
@Composable
internal fun Modifier.countsEveryTap(): Modifier {
    val guard = LocalDoubleTapGuard.current
    val control = remember { Place() }
    DisposableEffect(guard, control) {
        guard.add(control)
        onDispose { guard.remove(control) }
    }
    return onPlaced { control.coordinates = it }.pointerInput(guard) {
        awaitEachGesture {
            // After the root of the window has seen the press.
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            guard.leftOut = true
        }
    }
}

/** Where a node is, once it has been placed. */
internal class Place {
    var coordinates: LayoutCoordinates? = null

    /** [position] in the node, on the screen. */
    fun onScreen(position: Offset): Offset = coordinates?.takeIf { it.isAttached }?.localToScreen(position) ?: position

    /** The node on the screen, or null while it is nowhere. */
    fun bounds(): Rect? = coordinates?.takeIf { it.isAttached }?.let { it.size.toSize().toRect().translate(it.localToScreen(Offset.Zero)) }
}

/** One finger from press to lift, which a second tap has consumed before anything under the root sees it. */
private suspend fun AwaitPointerEventScope.watchTap(guard: DoubleTapGuard, window: Place) {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    guard.leftOut = false
    guard.onPress()
    val first = guard.clicked
    val at = window.onScreen(down.position)
    fun isSecond(leftOut: Boolean) = first.swallows(
        at = at,
        time = down.uptimeMillis.milliseconds,
        within = viewConfiguration.doubleTapTimeoutMillis.milliseconds,
        slop = SAME_SPOT.toPx(),
        leftOut = leftOut,
    )
    // The press comes here before it comes to the control under it, so a control is known by where it is.
    if (isSecond(leftOut = guard.isOverControl(at))) down.consume()
    val lift = awaitTapLift(down.id, down.position) ?: return
    // By now a control left out has said so itself, which one covered by something else does not.
    val swallowed = isSecond(leftOut = guard.leftOut)
    if (swallowed) lift.consume()
    // Consumed by now where something under the root took it as a click.
    awaitPointerEvent(PointerEventPass.Final)
    val startsGuard = !swallowed && !guard.leftOut
    if (startsGuard && lift.isConsumed) guard.clicked = ClickedTap(at = window.onScreen(lift.position), time = lift.uptimeMillis.milliseconds)
}

/** The lift of [pointer], seen on its way down the tree, or null once it has moved too far from [from] to be a tap. */
private suspend fun AwaitPointerEventScope.awaitTapLift(pointer: PointerId, from: Offset): PointerInputChange? {
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == pointer } ?: return null
        if ((change.position - from).getDistance() > viewConfiguration.touchSlop) return null
        if (change.changedToUpIgnoreConsumed()) return change
    }
}
