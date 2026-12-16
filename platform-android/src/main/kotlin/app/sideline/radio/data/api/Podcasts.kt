package app.sideline.radio.data.api

import kotlinx.datetime.TimeZone
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

// Podcasts. Their requests ask up to the end of the local day so the URL holds all day
// (core-main/data/api/PodcastRequests.kt); items published after [now] are dropped here.

/** Every podcast show, the most recently updated first. */
suspend fun ContentApi.podcastShows(now: Instant, zone: TimeZone): List<ContentItem> {
    val shows = get<List<ContentItem>>(podcastShowsRequest(now, zone))
    savedCopies?.save("shows.json", shows)
    return shows.filter { it.publishDate <= now }
}

/** The last answer to [podcastShows], kept on this device ([SavedCopies]) for a day, or null. */
suspend fun ContentApi.savedPodcastShows(now: Instant): List<ContentItem>? = savedCopies?.read("shows.json", maxAge = 24.hours, now)?.filter { it.publishDate <= now }

/** The latest episodes of the show [showUid], newest first. */
suspend fun ContentApi.podcastEpisodes(showUid: String, now: Instant, zone: TimeZone): List<ContentItem> = get<List<ContentItem>>(podcastEpisodesRequest(showUid, now, zone)).filter { it.publishDate <= now }

/** The latest episodes of every show, newest first. An episode names its show by [ContentItem.parentContentUid] only. */
suspend fun ContentApi.latestEpisodes(now: Instant, zone: TimeZone): List<ContentItem> = get<List<ContentItem>>(latestEpisodesRequest(now, zone)).filter { it.publishDate <= now }

/** As [podcastEpisodes], the page published before [before]: the oldest shown, for the show's whole history. */
suspend fun ContentApi.podcastEpisodesBefore(showUid: String, before: Instant): List<ContentItem> = get(podcastEpisodesBeforeRequest(showUid, before))
