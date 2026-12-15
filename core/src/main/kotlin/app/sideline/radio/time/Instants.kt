package app.sideline.radio.time

import kotlin.time.Duration
import kotlin.time.Instant

/** 1970-01-01T00:00:00Z, the start of the epoch: what "from the beginning" is as a bound. */
val EPOCH: Instant = Instant.fromEpochSeconds(0)

/** This instant rounded down to a whole number of [unit]s since the epoch, as java.time's `truncatedTo` rounds it, for a [unit] of a second or more. */
fun Instant.truncatedTo(unit: Duration): Instant {
    val seconds = unit.inWholeSeconds
    require(seconds > 0 && unit == Duration.parse("${seconds}s")) { "a unit of whole seconds: $unit" }
    return Instant.fromEpochSeconds(epochSeconds - epochSeconds.mod(seconds))
}
