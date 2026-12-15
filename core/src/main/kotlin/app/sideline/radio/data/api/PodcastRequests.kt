package app.sideline.radio.data.api

import app.sideline.radio.time.EPOCH
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

// Podcasts, asked for with the parameters the official app sends. Their `dateBefore=now` becomes the end of the
// local day so the URL holds all day; the answer then holds items published after now, which the caller drops.

/** Every podcast show, the most recently updated first. */
fun podcastShowsRequest(now: Instant, zone: TimeZone): ContentRequest = content(
    "includeParentContent" to "1",
    "type" to "podcast",
    // A show's expireDate is a year after its newest episode.
    "order" to "expireDate",
    "orderDirection" to "DESC",
    "dateAfter" to EPOCH.toString(),
    "dateBefore" to endOfLocalDay(now, zone).toString(),
    // All of them (139 on 2026-12-04). No paging parameter is known, so a show left out is out of reach.
    "take" to "200",
    "contexts" to "",
)

/** The latest episodes of the show [showUid], newest first. */
fun podcastEpisodesRequest(showUid: String, now: Instant, zone: TimeZone): ContentRequest = content(
    // The show comes from itemRequest; a copy on every episode is a third of the response.
    "includeParentContent" to "0",
    "type" to "podcast-episode",
    "streamType" to "audio",
    "isLive" to "false",
    "parentContentUid" to showUid,
    "order" to "publishDate",
    "orderDirection" to "DESC",
    "dateAfter" to EPOCH.toString(),
    "dateBefore" to endOfLocalDay(now, zone).toString(),
    // About 2.8 KB each, uncompressed. 50 reach two months back on the busiest show.
    "take" to "50",
    "contexts" to "",
)

/** The latest episodes of every show, newest first. An episode names its show by [ContentItem.parentContentUid] only. */
fun latestEpisodesRequest(now: Instant, zone: TimeZone): ContentRequest = content(
    "includeParentContent" to "0",
    "type" to "podcast-episode",
    "streamType" to "audio",
    "isLive" to "false",
    "order" to "publishDate",
    "orderDirection" to "DESC",
    "dateAfter" to EPOCH.toString(),
    // As in podcastEpisodesRequest, the end of the local day so the URL holds all day.
    "dateBefore" to endOfLocalDay(now, zone).toString(),
    "take" to PAGE_TAKE.toString(),
    "contexts" to "",
)

/** As [podcastEpisodesRequest], the page published before [before]: the oldest shown, for the show's whole history. */
fun podcastEpisodesBeforeRequest(showUid: String, before: Instant): ContentRequest = content(
    "includeParentContent" to "0",
    "type" to "podcast-episode",
    "streamType" to "audio",
    "isLive" to "false",
    "parentContentUid" to showUid,
    "order" to "publishDate",
    "orderDirection" to "DESC",
    "dateAfter" to EPOCH.toString(),
    "dateBefore" to before.toString(),
    "take" to PAGE_TAKE.toString(),
    "contexts" to "",
)
