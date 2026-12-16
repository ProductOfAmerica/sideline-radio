package app.sideline.radio.data.api

import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/**
 * Live, scheduled and finished audio broadcasts whose title or school's full name holds [query],
 * newest first, up to three weeks ahead ([searchBroadcastsRequest], which refuses a blank [query]).
 */
suspend fun ContentApi.searchBroadcasts(query: String, now: Instant, zone: TimeZone): List<ContentItem> = get(searchBroadcastsRequest(query, now, zone))

/**
 * Podcast episodes whose title or school's full name holds [query], newest first; their show's title
 * is not matched. Shows are asked for too, as measured, but none was found by its title, so only
 * episodes are kept.
 */
suspend fun ContentApi.searchEpisodes(query: String, now: Instant, zone: TimeZone): List<ContentItem> = get<List<ContentItem>>(searchEpisodesRequest(query, now, zone)).filter { it.type == ContentType.PodcastEpisode.wire && it.publishDate <= now }
