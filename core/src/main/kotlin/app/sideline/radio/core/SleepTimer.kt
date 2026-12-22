package app.sideline.radio.core

import kotlin.time.Duration
import kotlin.time.Instant

/** What the listener can set the sleep timer to. */
sealed interface SleepChoice {
    /** Playback stops [length] after the choice, whether it plays or not in between. */
    data class After(val length: Duration) : SleepChoice
}

/** The sleep timer the media service runs: its [choice], and when it stops playback, [endsAt], where that is known. */
data class SleepTimer(val choice: SleepChoice, val endsAt: Instant?)
