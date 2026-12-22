package app.sideline.radio.ui.player

import androidx.compose.runtime.Composable
import app.sideline.radio.core.Clock
import app.sideline.radio.core.SleepChoice
import app.sideline.radio.core.SleepTimer
import app.sideline.radio.ui.components.rememberNow
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.Instant

private const val NAME = "Sleep timer"

/** What the sleep button shows and says: [label] under the moon while a timer runs, [description] for a screen reader. */
data class SleepShown(val label: String?, val description: String)

/** The sleep button for [timer], with [left] until it stops playback where that is known. */
internal fun sleepShown(timer: SleepTimer?, left: Duration?): SleepShown = when (timer?.choice) {
    null -> SleepShown(label = null, description = NAME)
    is SleepChoice.After -> SleepShown(label = left?.let(::timeLeft), description = listOfNotNull(NAME, left?.let { "${spokenLeft(it)} left" }).joinToString())
}

/** [left] as the button writes it: "45s", "29m", "4h05m". */
internal fun timeLeft(left: Duration): String {
    val shown = roundedUp(left)
    return when {
        shown < 1.minutes -> "${shown.inWholeSeconds}s"
        shown <= 1.hours -> "${shown.inWholeMinutes}m"
        else -> shown.toComponents { hours, minutes, _, _ -> "${hours}h${minutes.toString().padStart(2, '0')}m" }
    }
}

/** [left] in words, rounded as [timeLeft] writes it. */
internal fun spokenLeft(left: Duration): String {
    val shown = roundedUp(left)
    return spokenTime(shown, withSeconds = shown < 1.minutes)
}

/** When the countdown to [endsAt] reads otherwise than at [now]: each minute, then each second of the last one; null once it has passed. */
internal fun nextLeftChange(endsAt: Instant, now: Instant): Instant? {
    val left = endsAt - now
    if (left <= Duration.ZERO) return null
    val unit = if (left > 1.minutes) 1.minutes else 1.seconds
    return endsAt - unit * (ceil(left / unit) - 1)
}

/** The time until [timer] stops playback, counting down as [clock] has it; null where no timer runs. */
@Composable
internal fun rememberSleepLeft(timer: SleepTimer?, clock: Clock): Duration? {
    val endsAt = timer?.endsAt
    val now = rememberNow(timer, clock) { at -> endsAt?.let { end -> nextLeftChange(endsAt = end, now = at) } }
    return endsAt?.let { (it - now).coerceAtLeast(Duration.ZERO) }
}

/** [left] rounded up as the countdown shows it: to a second under a minute, else to a minute. */
private fun roundedUp(left: Duration): Duration {
    val whole = ceil(left.toDouble(DurationUnit.SECONDS)).seconds
    return if (whole < 1.minutes) whole else ceil(whole / 1.minutes).minutes
}
