package app.sideline.radio.core

import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** Where the time is read, so that a test can set it. */
fun interface Clock {
    fun now(): Instant

    /** The listener's zone, whose days the surfaces name: the system's. */
    fun zone(): TimeZone = TimeZone.currentSystemDefault()
}
