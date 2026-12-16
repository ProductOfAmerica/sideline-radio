package app.sideline.radio.time

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 1970-01-01T00:00:00Z, the start of the epoch: what "from the beginning" is as a bound. */
val EPOCH: Instant = Instant.fromEpochSeconds(0)

/** Whether this instant is set and at or before [now]: a wait that has ended. Null, no wait, has not. */
fun Instant?.hasPassed(now: Instant): Boolean = this != null && this <= now

/** This instant rounded down to a whole number of [unit]s since the epoch, as java.time's `truncatedTo` rounds it, for a [unit] of a second or more. */
fun Instant.truncatedTo(unit: Duration): Instant {
    val seconds = unit.inWholeSeconds
    require(seconds > 0 && unit == seconds.seconds) { "a unit of whole seconds: $unit" }
    return Instant.fromEpochSeconds(epochSeconds - epochSeconds.mod(seconds))
}
