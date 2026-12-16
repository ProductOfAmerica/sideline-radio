package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.endOfLocalDay
import app.sideline.radio.rules.Load

/**
 * What is known with the catalog's answers merged in, each in place of the known broadcasts it stands for, the
 * freshest first so that its copy of a broadcast wins: today's list, in place of everything known that opens before
 * its day ended, every time, as no answer about that day is newer; then the starred teams' week, in place of its
 * teams' broadcasts in its stretch, once.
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
        todayItems + known.filterNot { item -> item.publishDate < ended }
    }
    val week = (catalog.starred.load as? Load.Loaded)?.value
    return if (week == null || catalog.starred.asOf == reminders.mergedWeek) withToday else week.items + withToday.filterNot(week::standsFor)
}

/** Whether this answer stands for [item]: one of its teams' broadcasts opening in its stretch. */
private fun StarredWeek.standsFor(item: ContentItem): Boolean = item.publishDate >= from && item.publishDate < until && item.sources.any { source -> source.sourceUid in teams }
