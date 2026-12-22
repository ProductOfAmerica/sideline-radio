package app.sideline.radio.ui.settings

import app.sideline.radio.reminders.Reminder
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** What "Today's reminders" lists at a moment, and [changesAt], when the clock alone next changes it. */
internal data class ScheduledToday(val reminders: List<Reminder>, val changesAt: Instant)

/**
 * Of the [scheduled] reminders, those still to go off today in the listener's [zone], the soonest
 * first. The list next changes by the clock when its first reminder goes off, or else at midnight.
 */
internal fun scheduledToday(scheduled: List<Reminder>, now: Instant, zone: TimeZone): ScheduledToday {
    val tomorrow = now.toLocalDateTime(zone).date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
    // As reminders() counts one due at this instant as gone off. Two at one time go by name, then by
    // broadcast, so a refresh that reorders the stored ones cannot swap them.
    val today = scheduled.filter { it.at > now && it.at < tomorrow }
        .sortedWith(compareBy(Reminder::at, Reminder::title, Reminder::contentUid))
    return ScheduledToday(today, today.firstOrNull()?.at ?: tomorrow)
}
