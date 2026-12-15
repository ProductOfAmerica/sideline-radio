package app.sideline.radio.lists

import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.latestEpisodes
import app.sideline.radio.data.api.podcastShows
import app.sideline.radio.data.toPodcastEpisode
import app.sideline.radio.data.toPodcastShow
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/**
 * Every show's newest episodes, as one page of the API lists them, each with its show: Listen's
 * Podcasts, and the first few under Live's lists. An episode names its show by id only, so the list of
 * shows comes too, the one All shows asks for (the HTTP cache keeps it six hours); a show it does not
 * have is null.
 */
suspend fun newestEpisodes(from: ContentApi, now: Instant, zone: TimeZone): List<LatestEpisode> = coroutineScope {
    val episodes = async { from.latestEpisodes(now, zone) }
    val shows = async { from.podcastShows(now, zone) }
    val byId = shows.await().associateBy { it.contentUid }
    episodes.await().map { item -> LatestEpisode(item.toPodcastEpisode(), byId[item.parentContentUid]?.toPodcastShow()) }
}
