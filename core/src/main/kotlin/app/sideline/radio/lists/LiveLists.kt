package app.sideline.radio.lists

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Chip
import app.sideline.radio.data.ListedStart
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.TodayRows
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.chips
import app.sideline.radio.data.dayIn
import app.sideline.radio.data.filteredBy
import app.sideline.radio.data.linkedAsRows
import app.sideline.radio.data.listedOrder
import app.sideline.radio.data.shownStart
import app.sideline.radio.data.statusAt
import app.sideline.radio.data.todayRows
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.DateTimeFormat
import kotlinx.datetime.format.DayOfWeekNames
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.format.Padding
import kotlinx.datetime.format.char
import kotlinx.datetime.plus
import kotlin.time.Instant

private val DAY_LABEL: DateTimeFormat<LocalDate> = LocalDate.Format {
    dayOfWeek(DayOfWeekNames.ENGLISH_FULL)
    chars(", ")
    monthName(MonthNames.ENGLISH_ABBREVIATED)
    char(' ')
    day(Padding.NONE)
}

// What Live does with a loaded list, in the order data/Rows.kt sets: chips from the whole list, then
// the chosen chip's filter, then one row per linked game, then the groups.

/** Live's two lists. */
enum class LiveDay { Today, Upcoming }

/** Live's rows for today, in the order data/Rows.kt sets: linked first, then split by team and status, the days being [zone]'s. */
fun List<Matchup>.liveRows(starred: Set<String>, zone: TimeZone): TodayRows = linkedAsRows(starred).todayRows(starred, zone)

/**
 * The chips [rows] offer, and [chosen] after them when the list no longer has it (a refresh can take
 * its last game away), so the chip still shows as chosen and can be cleared.
 */
fun offeredChips(rows: List<Matchup>, chosen: Chip?): List<Chip> {
    val chips = rows.chips()
    return if (chosen == null || chosen in chips) chips else chips + chosen
}

/** The rows [chip] keeps: all of them for All (null). */
fun List<Matchup>.keptBy(chip: Chip?): List<Matchup> = if (chip == null) this else filteredBy(chip)

/** The week ahead as Upcoming lists it. */
data class UpcomingRows(
    /** The listener's teams over all seven days. */
    val mine: List<Matchup>,
    /** The rest by the day they start. Days with none are left out. */
    val days: List<UpcomingDay>,
)

data class UpcomingDay(val date: LocalDate, val rows: List<Matchup>)

/**
 * This week, already narrowed by its chip, with one row per linked game: the listener's teams'
 * ([starred]) first, over all seven days, then the rest by the day they start in [zone]. Each in the
 * order they start, a game with no clock time after its day's timed games. [madeAt] is when the
 * rows were made, which their status dates from.
 */
fun List<Matchup>.upcomingRows(starred: Set<String>, zone: TimeZone, madeAt: Instant): UpcomingRows {
    val order = compareBy(listedOrder(zone)) { row: Matchup -> row.listedStart(madeAt) }
    val (mine, others) = linkedAsRows(starred).sortedWith(order).partition { row -> row.sourceUids.any(starred::contains) }
    val days = others.groupBy { it.listedStart(madeAt).dayIn(zone) }.map { (date, rows) -> UpcomingDay(date, rows) }
    return UpcomingRows(mine, days)
}

/**
 * The next moment after [now] at which these broadcasts of the week, made into rows then, are in another order in
 * [upcomingRows] with none reading otherwise: a row on air or over is listed at the time the rows are made, so it passes
 * the start of each row not started. Starting turns most such rows to on air anyway; a game that starts before its
 * broadcast opens is the one whose start changes nothing else. Null when none will.
 */
fun List<ContentItem>.nextUpcomingPass(now: Instant): Instant? = mapNotNull { item -> (item.statusAt(now, TimeZone.UTC) as? BroadcastStatus.NotStarted)?.let(::shownStart) }
    .filter { start -> start > now }.minOrNull()

/** "Tomorrow", or "Saturday, Dec 12", as Upcoming names a day after [today]. */
fun dayLabel(date: LocalDate, today: LocalDate): String = if (date == today.plus(1, DateTimeUnit.DAY)) "Tomorrow" else DAY_LABEL.format(date)

/** What a row of the week is listed by: the start it shows, or the day of a game with no clock time. */
private fun Matchup.listedStart(madeAt: Instant): ListedStart = when (val status = status) {
    is BroadcastStatus.NotStarted -> ListedStart.At(shownStart(status))

    is BroadcastStatus.Untimed -> ListedStart.Untimed(status.day)

    // The week starts tomorrow, so nothing in it is on air before midnight. One that is, past it, is listed when the rows were made.
    is BroadcastStatus.OnAir, is BroadcastStatus.Final -> ListedStart.At(madeAt)

    is BroadcastStatus.Replay -> ListedStart.At(status.date)
}
