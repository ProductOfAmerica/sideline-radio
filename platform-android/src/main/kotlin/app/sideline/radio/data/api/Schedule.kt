package app.sideline.radio.data.api

import app.sideline.radio.data.playoffs.withoutRoundsNotReached
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

// Each list here leaves out the playoff rounds a school did not reach (withoutRoundsNotReached).

/** Live and scheduled audio broadcasts from 12 hours before [now] to the end of the local day ([liveAndUpcomingRequest]). */
suspend fun ContentApi.liveAndUpcoming(
    now: Instant,
    zone: TimeZone,
    filters: List<ContextFilter> = emptyList(),
): List<ContentItem> = list(liveAndUpcomingRequest(now, zone, filters)).withoutRoundsNotReached(now, espn)

/**
 * Scheduled audio broadcasts opening in the seven local days after today, in the order they
 * open, at most [UPCOMING_TAKE] of them ([upcomingRequest]): the result says how far the list
 * is whole. [filters] narrows it, for example to the listener's teams.
 */
suspend fun ContentApi.upcoming(now: Instant, zone: TimeZone, filters: List<ContextFilter> = emptyList()): Scheduled = upcoming(now, zone, filters, UPCOMING_TAKE)

private suspend fun ContentApi.upcoming(now: Instant, zone: TimeZone, filters: List<ContextFilter>, take: Int): Scheduled {
    val scheduled = scheduledFrom(get(upcomingRequest(now, zone, filters, take)), take)
    return scheduled.copy(items = scheduled.items.withoutRoundsNotReached(now, espn))
}

/** As [upcoming], whole: up to [WEEK_TAKE], cut and reported as there should a week ever hold more. */
suspend fun ContentApi.upcomingWeek(now: Instant, zone: TimeZone, filters: List<ContextFilter> = emptyList()): Scheduled = upcoming(now, zone, filters, WEEK_TAKE)

/** What a school's page looks for its next game in ([nextGameRequest]). */
suspend fun ContentApi.nextGames(now: Instant, zone: TimeZone, filters: List<ContextFilter>): List<ContentItem> = list(nextGameRequest(now, zone, filters)).withoutRoundsNotReached(now, espn)
