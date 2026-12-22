package app.sideline.radio.playback

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** How long before its end the sleep timer fades the sound out. */
internal val FADE = 20.seconds

/** The volume [remaining] before the timer's end: full until [FADE] is left, then falling as the square of what is left of it. */
internal fun fadeVolume(remaining: Duration): Float {
    val share = (remaining / FADE).coerceIn(0.0, 1.0)
    return (share * share).toFloat()
}
