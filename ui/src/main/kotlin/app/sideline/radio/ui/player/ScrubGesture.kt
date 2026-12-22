package app.sideline.radio.ui.player

import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

// The seek track's one gesture: a tap seeks to where it lands, a drag scrubs (ScrubRules.kt) and seeks on release.
// Once a press is a scrub, or has grabbed the thumb, it consumes every change of every event, stationary ones and
// other fingers included: a parent draggable that lost a gesture takes it up again on any event whose changes are all
// unconsumed (Foundation's Draggable.kt), and a finger scrubbing straight up sends such events.

/** A finger that lands this near the thumb has grabbed it. */
private val THUMB_GRAB = 24.dp

/** What the gesture reads of the seek bar and tells it: the playhead and the length as they are when read. */
internal data class ScrubBar(
    val playhead: () -> Duration,
    /** Read again at each move of a scrub, so that a live window that grows is followed. */
    val length: () -> Duration,
    /** The scrub as it goes. */
    val show: (Scrub) -> Unit,
    /** What the hand should feel. */
    val feel: (HapticFeedbackType) -> Unit,
)

/**
 * Follows the press that went [down] on the track until it ends and gives where it asks to seek: a tap's place or a
 * scrub's target. Null for none: a press the page takes, a cancelled one, and a grabbed thumb let go with its target
 * where it was grabbed, which a seek would only rebuffer.
 */
internal suspend fun AwaitPointerEventScope.awaitSeek(down: PointerInputChange, bar: ScrubBar): Duration? = when (val press = awaitPress(down, bar)) {
    is Press.Tapped -> bar.length() * fractionAt(press.x)
    is Press.Scrubbing -> follow(down, press, bar)
    Press.Lost -> null
}

/** Where along the track [touchX] falls, 0 to 1. The track starts and ends a thumb's radius in from the sides. */
private fun AwaitPointerEventScope.fractionAt(touchX: Float): Double {
    val inset = THUMB_RADIUS.toPx()
    return ((touchX - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f).toDouble()
}

private suspend fun AwaitPointerEventScope.awaitPress(down: PointerInputChange, bar: ScrubBar): Press {
    val playhead = bar.playhead()
    val length = bar.length()
    val inset = THUMB_RADIUS.toPx()
    val heard = if (length > Duration.ZERO) (playhead / length).toFloat().coerceIn(0f, 1f) else 0f
    val grabbed = abs(down.position.x - (inset + (size.width - 2 * inset) * heard)) <= THUMB_GRAB.toPx()
    return if (grabbed) awaitGrabbed(down, playhead) else awaitSlop(down, bar)
}

/** A grabbed thumb drags on movement past the slop in any direction, so a finger may go straight up to scrub finely. */
private suspend fun AwaitPointerEventScope.awaitGrabbed(down: PointerInputChange, playhead: Duration): Press {
    while (true) {
        val change = awaitOwned(down.id) ?: return Press.Lost
        if (!change.pressed) return Press.Tapped(change.position.x)
        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return Press.Scrubbing(change, playhead, grabbed = true)
    }
}

/** Elsewhere on the track only a drag along it scrubs: a drag down or up the page scrolls it. */
private suspend fun AwaitPointerEventScope.awaitSlop(down: PointerInputChange, bar: ScrubBar): Press {
    val change = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
    if (change != null) {
        // Another finger's, when the first lifted before it moved: no scrub.
        return if (change.id != down.id) Press.Lost else Press.Scrubbing(change, bar.length() * fractionAt(change.position.x), grabbed = false)
    }
    val up = currentEvent.changes.firstOrNull { it.id == down.id }?.takeIf { it.changedToUp() } ?: return Press.Lost
    up.consume()
    return Press.Tapped(up.position.x)
}

/**
 * The pointer [id]'s change in the next event, with every change of that event consumed. Null when the gesture was
 * cancelled or another took it: a platform cancel comes as a lift whose change is already consumed, so that is read
 * before the lift is.
 */
private suspend fun AwaitPointerEventScope.awaitOwned(id: PointerId): PointerInputChange? {
    val event = awaitPointerEvent()
    val change = event.changes.firstOrNull { it.id == id }?.takeUnless { it.isConsumed }
    event.changes.forEach { it.consume() }
    return change
}

/** The target to seek to once the finger lifts, or null for none. A lift's own position is not applied. */
private suspend fun AwaitPointerEventScope.follow(down: PointerInputChange, press: Press.Scrubbing, bar: ScrubBar): Duration? {
    val ticks = ScrubTicks()
    var scrub = Scrub(press.from, ScrubBand.Full, 0.dp)
    var touchX = press.change.position.x
    bar.show(scrub)
    while (true) {
        val change = awaitOwned(down.id) ?: return null
        if (!change.pressed) return scrub.target.takeUnless { press.grabbed && it == press.from }
        val length = bar.length()
        val track = (size.width - 2 * THUMB_RADIUS.toPx()).toDp()
        val lift = (down.position.y - change.position.y).coerceAtLeast(0f).toDp()
        val next = scrub.dragged(travel = (change.position.x - touchX).toDp(), lift = lift, length, track)
        ticks.take(before = scrub, after = next, length, track, uptime = change.uptimeMillis.milliseconds)?.let(bar.feel)
        touchX = change.position.x
        scrub = next
        bar.show(scrub)
    }
}

/** How a press on the track turns out. */
private sealed interface Press {
    /** Let go without having moved past the slop, at [x]. */
    data class Tapped(val x: Float) : Press

    /** [change] crossed the slop: the scrub starts at [from], the thumb [grabbed] where it was, else brought to the finger. */
    data class Scrubbing(val change: PointerInputChange, val from: Duration, val grabbed: Boolean) : Press

    /** The page took it, or it was cancelled. */
    data object Lost : Press
}
