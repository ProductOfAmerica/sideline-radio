package app.sideline.radio.ui.player

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

// One pixel to a dp: the track is 322 wide, 7 in from each side, as on the development phone.
private const val WIDTH = 336
private const val HEIGHT = 48
private const val INSET = 7f
private const val TRACK_WIDTH = 322f
private const val SLOP = 8f
private const val MIDDLE = 24f

private val LENGTH = 5.hours

/** An hour in of five: the thumb is here along the box. */
private const val THUMB_X = INSET + TRACK_WIDTH / 5

/** A finger on the track, away from the thumb. */
private const val AWAY_X = 200f

private const val FIRST = 1L
private const val SECOND = 2L

class ScrubGestureTest {

    @Test
    fun `a tap seeks to the tapped place`() {
        val press = Press().down(touchX = INSET + TRACK_WIDTH / 2).up()

        press.assertSeeks(LENGTH / 2)
        assertTrue(press.shown.isEmpty())
    }

    @Test
    fun `a grabbed thumb may go straight up first, and then moves finely from the playhead`() {
        // Ten pixels off the thumb's center, 9 minutes of this item: the scrub does not jump there.
        val press = Press().down(touchX = THUMB_X + 10f)
            .move(touchY = MIDDLE - 20f)
            .move(touchY = MIDDLE - 130f)
            .move(touchX = THUMB_X + 40f, touchY = MIDDLE - 130f)
            .up()

        // 30 dp along at a second a dp.
        press.assertSeeks(1.hours + 30.seconds)
        assertEquals(1.hours, press.shown.first().target)
        assertEquals(ScrubBand.Finest, press.shown.last().band)
        assertEquals(listOf(HapticFeedbackType.SegmentTick), press.felt.filter { it == HapticFeedbackType.SegmentTick })
        // A parent draggable would take the gesture up again on a change left unconsumed.
        assertTrue(press.afterDown().all { it.isConsumed })
    }

    @Test
    fun `a grabbed thumb let go where it was grabbed seeks nothing, and one that never moved is a tap`() {
        assertNull(Press().down(touchX = THUMB_X).move(touchY = MIDDLE - 60f).up().seek())
        Press().down(touchX = THUMB_X + 5f).up().assertSeeks(1.hours + LENGTH * (5.0 / TRACK_WIDTH))
    }

    @Test
    fun `a drag along the track elsewhere jumps to the finger, then moves with it`() {
        val press = Press().down(touchX = AWAY_X).move(touchX = AWAY_X + 20f).move(touchX = AWAY_X + 30f).up()

        press.assertSeeks(LENGTH * ((AWAY_X + 30f - INSET) / TRACK_WIDTH.toDouble()))
        assertEquals((LENGTH * ((AWAY_X + 20f - INSET) / TRACK_WIDTH.toDouble())).inWholeSeconds, press.shown.first().target.inWholeSeconds)
    }

    @Test
    fun `a cancel seeks nothing`() {
        assertNull(Press().down(touchX = THUMB_X).move(touchX = THUMB_X + 40f).cancel().seek())
        assertNull(Press().down(touchX = THUMB_X).cancel().seek())
        assertNull(Press().down(touchX = AWAY_X).move(touchX = AWAY_X + 20f).cancel().seek())
        assertNull(Press().down(touchX = AWAY_X).cancel().seek())
    }

    @Test
    fun `a second finger is consumed and moves nothing, and the first finger's lift seeks`() {
        val press = Press().down(touchX = THUMB_X)
            .move(touchX = THUMB_X + 20f)
            .move(touchX = THUMB_X + 30f)
            .second(touchX = 20f)
            .second(touchX = 120f)
            .move(touchX = THUMB_X + 40f)
            .up()

        // The scrub began 20 along, at the playhead, so it moved 20.
        press.assertSeeks(1.hours + LENGTH * (20.0 / TRACK_WIDTH))
        assertTrue(press.afterDown().all { it.isConsumed })
    }

    @Test
    fun `a drag the page takes is left to it`() {
        // Up the page, away from the thumb: the page's scroll consumes it once it is past the slop.
        val press = Press().down(touchX = AWAY_X).move(touchY = MIDDLE - 20f, parentTakes = true).move(touchX = AWAY_X + 40f, touchY = MIDDLE - 40f).up()

        assertNull(press.seek())
        assertTrue(press.shown.isEmpty())
    }

    @Test
    fun `a change another took before it got here ends the scrub with no seek`() {
        val grabbed = Press().down(touchX = THUMB_X).move(touchX = THUMB_X + 40f, takenBefore = true).up()
        val scrubbing = Press().down(touchX = THUMB_X).move(touchX = THUMB_X + 40f).move(touchX = THUMB_X + 60f, takenBefore = true).up()

        assertNull(grabbed.seek())
        assertNull(scrubbing.seek())
    }

    private fun Press.assertSeeks(expected: Duration) {
        val asked = checkNotNull(seek()) { "nothing to seek to" }
        assertEquals(expected.toDouble(DurationUnit.SECONDS), asked.toDouble(DurationUnit.SECONDS), 0.1)
    }

    /** A press on a seek bar an hour into five, written event by event and then played to the gesture. */
    private class Press {
        val shown = mutableListOf<Scrub>()
        val felt = mutableListOf<HapticFeedbackType>()
        private val events = ArrayDeque<Scripted>()
        private val delivered = mutableListOf<PointerEvent>()
        private var uptime = 0L
        private var at = Offset(x = 0f, y = MIDDLE)
        private var secondAt: Offset? = null

        fun down(touchX: Float): Press {
            at = Offset(x = touchX, y = MIDDLE)
            return add(change(FIRST, from = at, to = at, pressed = true, wasPressed = false))
        }

        fun move(touchX: Float = at.x, touchY: Float = at.y, parentTakes: Boolean = false, takenBefore: Boolean = false): Press {
            val from = at
            at = Offset(x = touchX, y = touchY)
            return add(change(FIRST, from = from, to = at, pressed = true, taken = takenBefore), parentTakes = parentTakes)
        }

        fun second(touchX: Float): Press {
            val from = secondAt
            val to = Offset(x = touchX, y = MIDDLE)
            secondAt = to
            return add(change(FIRST, from = at, to = at, pressed = true), change(SECOND, from = from ?: to, to = to, pressed = true, wasPressed = from != null))
        }

        fun up(): Press = add(change(FIRST, from = at, to = at, pressed = false))

        /** As the platform cancels: a lift whose change comes already consumed. */
        fun cancel(): Press = add(change(FIRST, from = at, to = at, pressed = false, taken = true))

        /** What the gesture asks to seek to, the whole script played to it. */
        fun seek(): Duration? {
            val bar = ScrubBar(playhead = { 1.hours }, length = { LENGTH }, show = { shown += it }, feel = { felt += it })
            var result: Result<Duration?>? = null
            val gesture: suspend AwaitPointerEventScope.() -> Duration? = { awaitSeek(awaitFirstDown(), bar) }
            gesture.startCoroutine(Finger(events, delivered), Continuation(EmptyCoroutineContext) { result = it })
            return checkNotNull(result) { "the gesture is still waiting" }.getOrThrow()
        }

        /** Every change of every event the gesture read after the down. */
        fun afterDown(): List<PointerInputChange> = delivered.drop(1).flatMap { it.changes }

        private fun add(vararg changes: PointerInputChange, parentTakes: Boolean = false): Press {
            events.addLast(Scripted(PointerEvent(changes.toList()), parentTakes))
            return this
        }

        private fun change(id: Long, from: Offset, to: Offset, pressed: Boolean, wasPressed: Boolean = true, taken: Boolean = false): PointerInputChange {
            uptime += 16
            return PointerInputChange(
                id = PointerId(id),
                uptimeMillis = uptime,
                position = to,
                pressed = pressed,
                previousUptimeMillis = uptime - 16,
                previousPosition = from,
                previousPressed = wasPressed,
                isInitiallyConsumed = taken,
            )
        }
    }

    /** An event, and whether a parent takes its drag as the event passes on to it after the Main pass. */
    private data class Scripted(val event: PointerEvent, val parentTakes: Boolean)

    /** A pointer input scope fed from [events]: it never waits. */
    private class Finger(private val events: ArrayDeque<Scripted>, private val delivered: MutableList<PointerEvent>) : AwaitPointerEventScope {
        override val density = 1f
        override val fontScale = 1f
        override val size = IntSize(width = WIDTH, height = HEIGHT)
        override val currentEvent: PointerEvent get() = latest.event
        override val viewConfiguration = object : ViewConfiguration {
            override val longPressTimeoutMillis = 500L
            override val doubleTapTimeoutMillis = 300L
            override val doubleTapMinTimeMillis = 40L
            override val touchSlop = SLOP
        }
        private lateinit var latest: Scripted

        override suspend fun awaitPointerEvent(pass: PointerEventPass): PointerEvent = if (pass == PointerEventPass.Final) passedOn() else next()

        private fun next(): PointerEvent {
            latest = checkNotNull(events.removeFirstOrNull()) { "the gesture waits for more than the script has" }
            delivered += latest.event
            return latest.event
        }

        /** The latest event again, as its Final pass gives it: after a parent had its turn with it. */
        private fun passedOn(): PointerEvent {
            if (latest.parentTakes) latest.event.changes.forEach { it.consume() }
            return latest.event
        }
    }
}
