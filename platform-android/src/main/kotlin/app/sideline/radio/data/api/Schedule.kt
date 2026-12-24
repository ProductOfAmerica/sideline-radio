package app.sideline.radio.data.api

import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** Live and scheduled audio broadcasts from 12 hours before [now] to the end of the local day ([liveAndUpcomingRequest]). */
suspend fun ContentApi.liveAndUpcoming(
    now: Instant,
    zone: TimeZone,
    filters: List<ContextFilter> = emptyList(),
): List<ContentItem> = list(liveAndUpcomingRequest(now, zone, filters))

/**
 * Scheduled audio broadcasts opening in the seven local days after today, in the order they
 * open, at most [UPCOMING_TAKE] of them ([upcomingRequest]): the result says how far the list
 * is whole. [filters] narrows it, for example to the listener's teams.
 */
suspend fun ContentApi.upcoming(now: Instant, zone: TimeZone, filters: List<ContextFilter> = emptyList()): Scheduled = upcoming(now, zone, filters, UPCOMING_TAKE)

private suspend fun ContentApi.upcoming(now: Instant, zone: TimeZone, filters: List<ContextFilter>, take: Int): Scheduled = scheduledFrom(get(upcomingRequest(now, zone, filters, take)), take)

/** As [upcoming], whole: up to [WEEK_TAKE], cut and reported as there should a week ever hold more. */
suspend fun ContentApi.upcomingWeek(now: Instant, zone: TimeZone, filters: List<ContextFilter> = emptyList()): Scheduled = upcoming(now, zone, filters, WEEK_TAKE)

/** What a school's page looks for its next game in ([nextGameRequest]). */
suspend fun ContentApi.nextGames(now: Instant, zone: TimeZone, filters: List<ContextFilter>): List<ContentItem> = list(nextGameRequest(now, zone, filters))
