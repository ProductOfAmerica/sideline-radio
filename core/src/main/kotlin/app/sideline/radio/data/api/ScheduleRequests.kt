package app.sideline.radio.data.api

import app.sideline.radio.time.truncatedTo
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

// Read by starredWeek too, whose stretch ends where the request does.
internal const val UPCOMING_DAYS = 7L

/**
 * One day's broadcasts at most, about 1.2 MB: today's list whole. A longer stretch asked for with it ([upcomingRequest])
 * is cut there and reported ([scheduledFrom]).
 */
const val UPCOMING_TAKE = 200

/**
 * The seven days whole: they held 441 broadcasts on 2026-12-05 (about 1.95 MB), which [UPCOMING_TAKE] cuts days short.
 * Cut and reported as there should a week ever hold more.
 */
const val WEEK_TAKE = 1000

private val TODAY_SINCE: Duration = 12.hours

// A season that has not started yet is inside it.
private const val NEXT_GAME_DAYS = 365L

/**
 * Live and scheduled audio broadcasts from 12 hours before [now] to the end of its day in [zone], narrowed by [filters].
 *
 * Both bounds are rounded so repeat calls share a URL and can be served from the HTTP cache.
 */
fun liveAndUpcomingRequest(now: Instant, zone: TimeZone, filters: List<ContextFilter>): ContentRequest = content(
    "includeParentContent" to "1",
    typeParameter(ContentType.Broadcast),
    "streamType" to "audio",
    "order" to "publishDate",
    "orderDirection" to "ASC",
    "isLive" to "true",
    "dateAfter" to (now - TODAY_SINCE).truncatedTo(1.hours).toString(),
    "dateBefore" to endOfLocalDay(now, zone).toString(),
    // The whole evening in one cached request; a smaller page can cut games off.
    "take" to UPCOMING_TAKE.toString(),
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
    return openingBetween(from = tomorrow.atStartOfDayIn(zone), until = tomorrow.plus(UPCOMING_DAYS, DateTimeUnit.DAY).atStartOfDayIn(zone), filters = filters, take = take)
}

/**
 * The broadcasts opening from the start of [now]'s day in [zone] to a year on, in the order they open, for a school's
 * page to find its next game in; [filters] narrows them to the school. One school's whole schedule fits: at most 88
 * broadcasts (316 KB) among 13 sources on 2026-12-22. Past [UPCOMING_TAKE] the latest are left out.
 *
 * From today, not tomorrow, so that an answer from before midnight still holds the next day's games after it. Both
 * bounds hold all day, so repeat calls share a URL.
 */
fun nextGameRequest(now: Instant, zone: TimeZone, filters: List<ContextFilter>): ContentRequest {
    val today = now.toLocalDateTime(zone).date
    return openingBetween(from = today.atStartOfDayIn(zone), until = today.plus(NEXT_GAME_DAYS, DateTimeUnit.DAY).atStartOfDayIn(zone), filters = filters, take = UPCOMING_TAKE)
}

/**
 * The answer [items] to an [upcomingRequest] of [take], cut honestly: a full page may leave out more that open at its
 * last opening or after it, so then the list is whole only before it. Repeats count towards a full page, and are
 * dropped after that ([withoutRepeats]).
 */
fun scheduledFrom(items: List<ContentItem>, take: Int): Scheduled {
    if (items.size < take) return Scheduled(items.withoutRepeats(), listedUntil = null)
    val until = items.maxOf { it.publishDate }
    return Scheduled(items.filter { it.publishDate < until }.withoutRepeats(), listedUntil = until)
}

private fun openingBetween(from: Instant, until: Instant, filters: List<ContextFilter>, take: Int): ContentRequest = content(
    "includeParentContent" to "1",
    typeParameter(ContentType.Broadcast),
    "streamType" to "audio",
    "order" to "publishDate",
    "orderDirection" to "ASC",
    "isLive" to "true",
    "dateAfter" to from.toString(),
    "dateBefore" to until.toString(),
    "take" to take.toString(),
    "contexts" to encodeContexts(filters),
)
