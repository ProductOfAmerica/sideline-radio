package app.sideline.radio.data.api

import app.sideline.radio.time.EPOCH
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlin.time.Instant

private const val BLANK = "A search needs words: a blank one lists everything"

/** The official app's default: 21 days after the end of today. */
private const val SEARCH_DAYS_AHEAD = 21L

/**
 * Live, scheduled and finished audio broadcasts whose title or school's full name holds [query], newest first, up to
 * three weeks after [now]'s day in [zone]. A school's short name ("vandy") is not matched. A blank [query] is refused:
 * it would list everything.
 */
fun searchBroadcastsRequest(query: String, now: Instant, zone: TimeZone): ContentRequest {
    require(query.isNotBlank()) { BLANK }
    return content(
        "includeParentContent" to "1",
        typeParameter(ContentType.Broadcast),
        "streamType" to "audio",
        "order" to "publishDate",
        "orderDirection" to "DESC",
        "dateBefore" to endOfLocalDay(now, zone).plus(SEARCH_DAYS_AHEAD, DateTimeUnit.DAY, zone).toString(),
        "take" to PAGE_TAKE.toString(),
        "contexts" to encodeContexts(listOf(ContextFilter(query = query))),
    )
}

/**
 * Podcast shows and episodes whose title or school's full name holds [query], newest first, up to the end of [now]'s
 * day in [zone]. Shows are asked for too, as measured, though none was found by its title. A blank [query] is refused.
 */
fun searchEpisodesRequest(query: String, now: Instant, zone: TimeZone): ContentRequest {
    require(query.isNotBlank()) { BLANK }
    return content(
        "includeParentContent" to "1",
        typeParameter(ContentType.Podcast, ContentType.PodcastEpisode),
        "order" to "publishDate",
        "orderDirection" to "DESC",
        "dateAfter" to EPOCH.toString(),
        "dateBefore" to endOfLocalDay(now, zone).toString(),
        "take" to PAGE_TAKE.toString(),
        "contexts" to encodeContexts(listOf(ContextFilter(query = query))),
    )
}
