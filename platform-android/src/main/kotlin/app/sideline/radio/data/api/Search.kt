package app.sideline.radio.data.api

import app.sideline.radio.data.playoffs.withoutRoundsNotReached
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/**
 * Live, scheduled and finished audio broadcasts whose title or school's full name holds [query],
 * newest first, up to three weeks ahead ([searchBroadcastsRequest], which refuses a blank [query]),
 * without the playoff rounds a school did not reach, as the lists of Schedule.kt.
 */
suspend fun ContentApi.searchBroadcasts(query: String, now: Instant, zone: TimeZone): List<ContentItem> = list(searchBroadcastsRequest(query, now, zone)).withoutRoundsNotReached(now, espn)

/**
 * Podcast episodes whose title or school's full name holds [query], newest first; their show's title
 * is not matched. Shows are asked for too, as measured, but none was found by its title, so only
 * episodes are kept.
 */
suspend fun ContentApi.searchEpisodes(query: String, now: Instant, zone: TimeZone): List<ContentItem> = list(searchEpisodesRequest(query, now, zone)).filter { it.type == ContentType.PodcastEpisode.wire && it.publishDate <= now }
