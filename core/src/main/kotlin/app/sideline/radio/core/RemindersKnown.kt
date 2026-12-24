package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.UPCOMING_DAYS
import app.sideline.radio.data.api.endOfLocalDay
import app.sideline.radio.rules.Load
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlin.time.Instant

/**
 * What is known with the catalog's answers merged in, each in place of the known broadcasts it stands for, the
 * freshest first so that its copy of a broadcast wins: today's list, in place of everything known that opens before
 * its day ended, every time, as no answer about that day is newer; then the starred teams' week, in place of its
 * teams' broadcasts in its stretch, once. An answer adds nothing that opens after the week, and a new week also
 * drops any such known before ([openingInWeekFrom]).
 */
internal fun CoreState.knownWithAnswers(): List<ContentItem> {
    val known = reminders.known.orEmpty()
    val today = catalog.today
    val todayItems = (today.load as? Load.Loaded)?.value
    val answeredAt = today.asOf
    val withToday = if (todayItems == null || answeredAt == null) {
        known
    } else {
        val ended = endOfLocalDay(answeredAt, zone)
        todayItems.openingInWeekFrom(ended, zone) + known.filterNot { item -> item.publishDate < ended }
    }
    val week = (catalog.starred.load as? Load.Loaded)?.value
    return if (week == null || catalog.starred.asOf == reminders.mergedWeek) withToday else (week.items + withToday.filterNot(week::standsFor)).openingInWeekFrom(week.from, zone)
}

/**
 * These without the ones that open after the week from [start], the last the server is asked about ([UPCOMING_DAYS]).
 * One known all the same would stay so whatever is answered next, as no answer stands for it until its own week.
 */
private fun List<ContentItem>.openingInWeekFrom(start: Instant, zone: TimeZone): List<ContentItem> {
    val end = start.plus(UPCOMING_DAYS, DateTimeUnit.DAY, zone)
    return filterNot { item -> item.publishDate > end }
}

/** Whether this answer stands for [item]: one of its teams' broadcasts opening in its stretch. */
private fun StarredWeek.standsFor(item: ContentItem): Boolean = item.publishDate >= from && item.publishDate < until && item.sources.any { source -> source.sourceUid in teams }
