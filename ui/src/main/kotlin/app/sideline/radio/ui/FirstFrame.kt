package app.sideline.radio.ui

import androidx.lifecycle.ViewModel
import app.sideline.radio.rules.invalidTransition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** The longest the launch screen is held for the first screen, counted from the moment the activity is created. */
internal val MAX_HOLD: Duration = 1_500.milliseconds

/**
 * How much sooner than the launch screen the wait for Live's first images gives up, on the same clock: a frame
 * that composes the rows before the launch screen goes. Unmeasured.
 */
internal val ROWS_AFTER_LOGOS: Duration = 100.milliseconds

// The way apps make a screen appear all at once: nothing is revealed until what it shows is already in memory. At
// launch that is Live's rows and the images they list. See
// https://developer.android.com/develop/ui/views/launch/splash-screen

/** How far an activity's first frame is: see [FirstFrameGate]. */
enum class FirstFrame {
    /** Live shows no rows of today yet: its part of the gate waits for them, and for the images they list (holdForRows). */
    Waiting,

    /** Live shows its rows: their images are in memory, or cannot be, or the wait for them ran out. */
    RowsUp,

    /** The first screen has been composed with something to show: the launch screen is let go. */
    Shown,
}

enum class FirstFrameEvent {
    /** Live's rows may go up. Posted once, by Live's part of the gate. */
    RowsReady,

    /** The first screen was composed with something to show: Live with its rows, or another screen. */
    ScreenShown,
}

/** The one place [FirstFrame] changes. */
fun FirstFrame.after(event: FirstFrameEvent): FirstFrame = when (this) {
    FirstFrame.Waiting -> when (event) {
        FirstFrameEvent.RowsReady -> FirstFrame.RowsUp

        // Another screen first, or no rows for Live to hold the launch screen for.
        FirstFrameEvent.ScreenShown -> FirstFrame.Shown
    }

    FirstFrame.RowsUp -> when (event) {
        FirstFrameEvent.RowsReady -> invalidTransition(this, event)
        FirstFrameEvent.ScreenShown -> FirstFrame.Shown
    }

    // Each frame after the first lets go again, and Live's wait can end after another screen let go.
    FirstFrame.Shown -> FirstFrame.Shown
}

/**
 * Holds an activity's launch screen until its first screen is composed with something to show, for at most
 * [MAX_HOLD] from [started], by [uptime] (SystemClock.uptimeMillis, as time since boot). On Live that is today's rows
 * with the images they list in memory; another screen lets go at once. A view model, so that the activity a rotation
 * makes, which shows no launch screen, finds it let go. [shownBefore] when an activity of this process already had its
 * first frame up: an activity created after it, as at a warm start, is not held, and draws what it has at once.
 */
class FirstFrameGate(private val started: Duration, private val uptime: () -> Duration, shownBefore: Boolean = false) : ViewModel() {
    private val mutableFrame = MutableStateFlow(if (shownBefore) FirstFrame.Shown else FirstFrame.Waiting)

    val frame: StateFlow<FirstFrame> = mutableFrame

    fun post(event: FirstFrameEvent) {
        mutableFrame.update { frame -> frame.after(event) }
    }

    /** Whether the activity may draw now: once its first screen is shown, or past the cap, as a slow disk or a first run must not look like a hang. */
    fun mayDraw(): Boolean = frame.value == FirstFrame.Shown || uptime() - started > MAX_HOLD

    /**
     * How long from now Live's rows may still wait for their images: until [ROWS_AFTER_LOGOS] before the cap, so
     * a slow start still puts them up before the launch screen goes. Zero or less once that has passed.
     */
    fun rowsTimeLeft(): Duration = started + MAX_HOLD - ROWS_AFTER_LOGOS - uptime()

    /** Returns once the first screen is shown: what must not appear over the launch screen waits for this. */
    suspend fun shown() {
        frame.first { frame -> frame == FirstFrame.Shown }
    }
}
