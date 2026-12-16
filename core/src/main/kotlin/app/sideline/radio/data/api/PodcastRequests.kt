package app.sideline.radio.data.api

import app.sideline.radio.time.EPOCH
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** Every show at once (139 on 2026-12-04). No paging parameter is known, so a show left out is out of reach. */
private const val SHOWS_TAKE = 200

// Podcasts, asked for with the parameters the official app sends. Their `dateBefore=now` becomes the end of the
// local day so the URL holds all day; the answer then holds items published after now, which the caller drops.

/** Every podcast show, the most recently updated first. */
fun podcastShowsRequest(now: Instant, zone: TimeZone): ContentRequest = content(
    "includeParentContent" to "1",
    typeParameter(ContentType.Podcast),
    // A show's expireDate is a year after its newest episode.
    "order" to "expireDate",
    "orderDirection" to "DESC",
    "dateAfter" to EPOCH.toString(),
    "dateBefore" to endOfLocalDay(now, zone).toString(),
    "take" to SHOWS_TAKE.toString(),
    "contexts" to "",
)

/** The latest episodes of the show [showUid], newest first. */
fun podcastEpisodesRequest(showUid: String, now: Instant, zone: TimeZone): ContentRequest = episodesRequest(before = endOfLocalDay(now, zone), showUid = showUid)

/**
 * The latest episodes of every show, newest first. An episode names its show by [ContentItem.parentContentUid] only.
 * As in [podcastEpisodesRequest], to the end of the local day so the URL holds all day.
 */
fun latestEpisodesRequest(now: Instant, zone: TimeZone): ContentRequest = episodesRequest(before = endOfLocalDay(now, zone), showUid = null)

/** As [podcastEpisodesRequest], the page published before [before]: the oldest shown, for the show's whole history. */
fun podcastEpisodesBeforeRequest(showUid: String, before: Instant): ContentRequest = episodesRequest(before = before, showUid = showUid)

/** Podcast episodes published before [before], newest first: of the show [showUid], or of every show when it is null. */
private fun episodesRequest(before: Instant, showUid: String?): ContentRequest = content(
    buildList {
        // The show comes from itemRequest; a copy on every episode is a third of the response.
        add("includeParentContent" to "0")
        add(typeParameter(ContentType.PodcastEpisode))
        add("streamType" to "audio")
        add("isLive" to "false")
        if (showUid != null) add("parentContentUid" to showUid)
        add("order" to "publishDate")
        add("orderDirection" to "DESC")
        add("dateAfter" to EPOCH.toString())
        add("dateBefore" to before.toString())
        // About 2.8 KB each, uncompressed. A page of 50 reached two months back on the busiest show.
        add("take" to PAGE_TAKE.toString())
        add("contexts" to "")
    },
)
