package app.sideline.radio.data.api

import app.sideline.radio.time.truncatedTo
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

// Read by starredWeek too, whose stretch ends where the request does.
internal const val UPCOMING_DAYS = 7L

/** As many as today's list takes for one day, about 1.2 MB at most; the rest is cut and reported. */
const val UPCOMING_TAKE = 200

/**
 * The seven days whole: they held 441 broadcasts on 2026-12-05 (about 1.95 MB), which [UPCOMING_TAKE] cuts days short.
 * Cut and reported as there should a week ever hold more.
 */
const val WEEK_TAKE = 1000

private const val TODAY_SINCE_HOURS = 12L

/**
 * Live and scheduled audio broadcasts from 12 hours before [now] to the end of its day in [zone], narrowed by [filters].
 *
 * Both bounds are rounded so repeat calls share a URL and can be served from the HTTP cache.
 */
fun liveAndUpcomingRequest(now: Instant, zone: TimeZone, filters: List<ContextFilter>): ContentRequest = content(
    "includeParentContent" to "1",
    "type" to "av",
    "streamType" to "audio",
    "order" to "publishDate",
    "orderDirection" to "ASC",
    "isLive" to "true",
    "dateAfter" to (now - TODAY_SINCE_HOURS.hours).truncatedTo(1.hours).toString(),
    "dateBefore" to endOfLocalDay(now, zone).toString(),
    // The whole evening in one cached request; a smaller page can cut games off.
    "take" to "200",
    "contexts" to encodeContexts(filters),
)

/**
 * Scheduled audio broadcasts opening in the seven days after [now]'s day in [zone], in the order they open
 * (publishDate), at most [take] of them; [filters] narrows them, for example to the listener's teams. A busy day holds
 * over a hundred, so seven can be more than one response carries: see [scheduledFrom].
 *
 * Both bounds hold all day, so repeat calls share a URL.
 */
fun upcomingRequest(now: Instant, zone: TimeZone, filters: List<ContextFilter>, take: Int): ContentRequest {
    val tomorrow = now.toLocalDateTime(zone).date.plus(1, DateTimeUnit.DAY)
    return content(
        "includeParentContent" to "1",
        "type" to "av",
        "streamType" to "audio",
        "order" to "publishDate",
        "orderDirection" to "ASC",
        "isLive" to "true",
        "dateAfter" to tomorrow.atStartOfDayIn(zone).toString(),
        "dateBefore" to tomorrow.plus(UPCOMING_DAYS, DateTimeUnit.DAY).atStartOfDayIn(zone).toString(),
        "take" to take.toString(),
        "contexts" to encodeContexts(filters),
    )
}

/**
 * The answer [items] to an [upcomingRequest] of [take], cut honestly: a full page may leave out more that open at its
 * last opening or after it, so then the list is whole only before it.
 */
fun scheduledFrom(items: List<ContentItem>, take: Int): Scheduled {
    if (items.size < take) return Scheduled(items, listedUntil = null)
    val until = items.maxOf { it.publishDate }
    return Scheduled(items.filter { it.publishDate < until }, listedUntil = until)
}
