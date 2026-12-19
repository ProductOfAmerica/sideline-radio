package app.sideline.radio.rules

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.playableAt
import app.sideline.radio.data.shownStart
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.DateTimeFormat
import kotlinx.datetime.format.DayOfWeekNames
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.format.Padding
import kotlinx.datetime.format.char
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

// Spelled out, in English, as the app has always written them: the device's locale does not enter.
private val START_TIME: DateTimeFormat<LocalTime> = LocalTime.Format {
    amPmHour(Padding.NONE)
    char(':')
    minute()
    char(' ')
    amPmMarker(am = "am", pm = "pm")
}
private val WEEKDAY: DateTimeFormat<LocalDate> = LocalDate.Format { dayOfWeek(DayOfWeekNames.ENGLISH_ABBREVIATED) }
private val DAY_AND_DATE: DateTimeFormat<LocalDate> = LocalDate.Format {
    dayOfWeek(DayOfWeekNames.ENGLISH_ABBREVIATED)
    char(' ')
    monthName(MonthNames.ENGLISH_ABBREVIATED)
    char(' ')
    day(Padding.NONE)
}
private val REPLAY_DATE: DateTimeFormat<LocalDate> = LocalDate.Format {
    monthName(MonthNames.ENGLISH_ABBREVIATED)
    char(' ')
    day(Padding.NONE)
}
private val REPLAY_DATE_AND_YEAR: DateTimeFormat<LocalDate> = LocalDate.Format {
    monthName(MonthNames.ENGLISH_ABBREVIATED)
    char(' ')
    day(Padding.NONE)
    chars(", ")
    year()
}

// What a broadcast row says and what a first tap on one does, shared by the lists, the sheets, drive
// mode, the widget and the reminders.

/** "8:30 pm", as the rows, the widget and a reminder write a start time, in [zone]. */
fun startTime(time: Instant, zone: TimeZone): String = START_TIME.format(time.toLocalDateTime(zone).time)

/** "Sat 8:30 pm" in [zone], or "Sat Dec 12, 8:30 pm" outside the week from [today]: see [onDay]. */
fun dayAndTime(time: Instant, today: LocalDate, zone: TimeZone): String = onDay(time.toLocalDateTime(zone).date, today, startTime(time, zone))

/** The day [dayAndTime] writes before the start at [time] in [zone], on its own: "Sat", or "Sat Dec 12" outside the week from [today]. */
fun startDay(time: Instant, today: LocalDate, zone: TimeZone): String = dayName(time.toLocalDateTime(zone).date, today)

/** The day [dayAndUntimed] writes before "Time TBD" or "All day", on its own. */
fun untimedDay(status: BroadcastStatus.Untimed, today: LocalDate): String = dayName(status.day, today)

/**
 * [what] after the weekday of [day], as a list spanning days dates a start: "Sat 8:30 pm". A day
 * outside today and the six after it shares its weekday with one of them, so it gets its date too:
 * on a Saturday, a game a week away reads "Sat Dec 12, 8:30 pm", never like one today.
 */
internal fun onDay(day: LocalDate, today: LocalDate, what: String): String = if (inWeek(day, today)) "${dayName(day, today)} $what" else "${dayName(day, today)}, $what"

/** [day]'s weekday, with its date outside the week from [today]: see [onDay]. */
private fun dayName(day: LocalDate, today: LocalDate): String = if (inWeek(day, today)) WEEKDAY.format(day) else DAY_AND_DATE.format(day)

private fun inWeek(day: LocalDate, today: LocalDate): Boolean = day >= today && day < today.plus(1, DateTimeUnit.WEEK)

/** "Dec 4" in the year of [today], "Dec 4, 2025" in another, as a replay or an episode is dated in [zone]: see [publishedOn]. */
fun replayDate(date: Instant, today: LocalDate, zone: TimeZone): String = publishedOn(day = date.toLocalDateTime(zone).date, today = today)

/** [day] with its year outside the year of [today]: replays and episodes run back years, and without it a team's "Mar 21" (2025) under "Mar 20" (2026) reads as out of order. */
internal fun publishedOn(day: LocalDate, today: LocalDate): String = (if (day.year == today.year) REPLAY_DATE else REPLAY_DATE_AND_YEAR).format(day)

/** In the place of a start time, for a game with none. */
fun untimedLabel(kind: BroadcastStatus.Untimed.Kind): String = when (kind) {
    BroadcastStatus.Untimed.Kind.TimeTbd -> "Time TBD"
    BroadcastStatus.Untimed.Kind.AllDay -> "All day"
}

/** "Sat Time TBD" or "Sat All day", as [dayAndTime] writes a start. Its day is in no zone. */
fun dayAndUntimed(status: BroadcastStatus.Untimed, today: LocalDate): String = onDay(status.day, today, untimedLabel(status.kind))

/**
 * What a tap on [row] at [now] in [zone] says when its broadcast has not opened, so [playableAt] has
 * nothing to play: "Starts at 8:30 pm", or "Starts Sat 8:30 pm" on another day ([dayAndTime]), at the start the
 * row shows; "Time TBD" or "Sat Time TBD" ("All day", "Sat All day") for a game with no clock
 * time. Null otherwise, a pregame included: one that cannot be played lists no stream.
 */
fun notStartedNotice(row: Matchup, now: Instant, zone: TimeZone): String? {
    val today = now.toLocalDateTime(zone).date
    return when (val status = row.status) {
        is BroadcastStatus.StartsAt -> startsAtNotice(status, now, today, zone)
        is BroadcastStatus.UntimedNotOpen -> untimedNotice(status, now, today)
        is BroadcastStatus.Pregame, is BroadcastStatus.UntimedOpen, is BroadcastStatus.OnAir, is BroadcastStatus.Final, is BroadcastStatus.Replay -> null
    }
}

private fun startsAtNotice(status: BroadcastStatus.StartsAt, now: Instant, today: LocalDate, zone: TimeZone): String? {
    if (status.opens <= now) return null
    val start = shownStart(status)
    return if (start.toLocalDateTime(zone).date == today) "Starts at ${startTime(start, zone)}" else "Starts ${dayAndTime(start, today, zone)}"
}

// Without "Starts", which does not read before it.
private fun untimedNotice(status: BroadcastStatus.UntimedNotOpen, now: Instant, today: LocalDate): String? {
    if (status.opens <= now) return null
    return if (status.day == today) untimedLabel(status.kind) else dayAndUntimed(status, today)
}
