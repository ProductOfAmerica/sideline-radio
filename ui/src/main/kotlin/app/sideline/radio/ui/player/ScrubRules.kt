package app.sideline.radio.ui.player

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

// The rules of a scrub along the seek bar: its target moves by the finger's travel along the track times a rate, which
// is finer the higher the finger is held above where it went down.

/** How far under the start of its band a finger comes back down before it leaves the band. */
private val BAND_HYSTERESIS = 8.dp

/** The most the finest band moves for each dp of travel, and the most of the full band's rate it moves at. */
private val FINEST_RATE = 1.seconds
private const val FINEST_SHARE = 4

/** Ticks are never closer than this much of the finger's travel. */
private val TICK_TRAVEL = 16.dp

private val TICK_STEPS = listOf(1.seconds, 5.seconds, 10.seconds, 30.seconds, 1.minutes, 5.minutes, 10.minutes, 15.minutes, 30.minutes)

/** A passed step is felt at most this often. */
private val TICK_GAP = 60.milliseconds

/** A scrub under way: where a release would land, how fine it moves, and how far above its start the finger is. */
internal data class Scrub(val target: Duration, val band: ScrubBand, val lift: Dp)

/** How fine a scrub moves, by how far above its start the finger is: [from] and up. */
internal enum class ScrubBand(val from: Dp) { Full(0.dp), Fine(48.dp), Finest(120.dp) }

/** What a scrub lets the hand feel as it goes: a band entered, else a step of the band passed. */
internal class ScrubTicks {
    /** When a passed step was last felt, by the events' uptime. */
    private var passedAt: Duration? = null

    /** What the move from [before] to [after] at [uptime] is felt as, on a track [track] wide across [length]; null for nothing. */
    fun take(before: Scrub, after: Scrub, length: Duration, track: Dp, uptime: Duration): HapticFeedbackType? {
        if (after.band != before.band) return HapticFeedbackType.SegmentTick
        val step = tickStep(scrubPerDp(after.band, length, track)).inWholeMilliseconds
        val passed = before.target.inWholeMilliseconds / step != after.target.inWholeMilliseconds / step
        val soon = passedAt?.let { last -> uptime - last < TICK_GAP } == true
        if (!passed || soon) return null
        passedAt = uptime
        return HapticFeedbackType.SegmentFrequentTick
    }
}

/** The band of a finger [lift] above its start that was in this one: up as soon as a band starts, down only [BAND_HYSTERESIS] under it. */
internal fun ScrubBand.moved(lift: Dp): ScrubBand {
    val up = ScrubBand.entries.lastOrNull { band -> lift >= band.from } ?: ScrubBand.Full
    val down = ScrubBand.entries.lastOrNull { band -> lift >= band.from - BAND_HYSTERESIS } ?: ScrubBand.Full
    return when {
        up > this -> up
        down < this -> down
        else -> this
    }
}

/**
 * How far a dp of travel moves the target in [band], on a track [track] wide across [duration]: in the full band the
 * thumb follows the finger, in the finest a dp is [FINEST_RATE] at most, and the fine band is half way between the two
 * by ratio.
 */
internal fun scrubPerDp(band: ScrubBand, duration: Duration, track: Dp): Duration {
    val full = duration / track.value.toDouble()
    val finest = minOf(FINEST_RATE, full / FINEST_SHARE)
    return when (band) {
        ScrubBand.Full -> full
        ScrubBand.Fine -> sqrt(full.toDouble(DurationUnit.SECONDS) * finest.toDouble(DurationUnit.SECONDS)).seconds
        ScrubBand.Finest -> finest
    }
}

/**
 * This scrub once the finger has gone [travel] along the track and stands [lift] above its start, on a track [track]
 * wide across [length]. A new band changes the rate of this travel and later, never where the target already is.
 */
internal fun Scrub.dragged(travel: Dp, lift: Dp, length: Duration, track: Dp): Scrub {
    val next = band.moved(lift)
    val moved = target + scrubPerDp(next, length, track) * travel.value.toDouble()
    return Scrub(moved.coerceIn(Duration.ZERO, length), next, lift)
}

/** The step whose passing is felt where a dp of travel is [perDp]: the first of [TICK_STEPS] that takes [TICK_TRAVEL] or more. */
internal fun tickStep(perDp: Duration): Duration = TICK_STEPS.firstOrNull { step -> step >= perDp * TICK_TRAVEL.value.toDouble() } ?: TICK_STEPS.last()

/** The stops between the ends that a screen reader's swipe steps over, for an item of [duration]. */
internal fun talkBackSteps(duration: Duration): Int {
    val step = when {
        duration <= 10.minutes -> 10.seconds
        duration <= 1.hours -> 30.seconds
        duration <= 2.hours -> 1.minutes
        else -> 5.minutes
    }
    return ((duration / step).roundToInt() - 1).coerceAtLeast(0)
}

/** [time] in words, as "1 hour 23 minutes", with its seconds only [withSeconds]. */
internal fun spokenTime(time: Duration, withSeconds: Boolean): String = time.toComponents { hours, minutes, seconds, _ ->
    val parts = listOfNotNull(
        counted(hours, "hour").takeIf { hours > 0 },
        counted(minutes.toLong(), "minute").takeIf { minutes > 0 },
        counted(seconds.toLong(), "second").takeIf { withSeconds && seconds > 0 },
    )
    parts.joinToString(" ").ifEmpty { counted(0, if (withSeconds) "second" else "minute") }
}

/**
 * Where the seek bar stands, for a screen reader: in a [live] window how far behind live, else the time of the length.
 * Seconds are said only for a short item, so that a focused bar is not read again twice a second, and for less than a
 * minute behind live, which whole minutes cannot say.
 */
internal fun spokenPosition(position: Duration, duration: Duration, live: Boolean): String {
    val withSeconds = duration < 10.minutes
    if (!live) return "${spokenTime(position, withSeconds)} of ${spokenTime(duration, withSeconds)}"
    val behind = duration - position
    return if (behind < 1.seconds) "Live" else "${spokenTime(behind, withSeconds || behind < 1.minutes)} behind live"
}

private fun counted(count: Long, unit: String): String = if (count == 1L) "1 $unit" else "$count ${unit}s"
