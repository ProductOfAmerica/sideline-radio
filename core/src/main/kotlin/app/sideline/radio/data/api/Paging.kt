package app.sideline.radio.data.api

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerializationException
import java.io.IOException
import kotlin.time.Instant

const val PAGE_TAKE = 50

fun endOfLocalDay(now: Instant, zone: TimeZone): Instant = now.toLocalDateTime(zone).date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)

/**
 * Each of these once, its first copy. A row's key is its item's id, and Compose throws on two rows of one key: an answer
 * that repeats an item would close the app, and today's list kept on this device would close it again at each start.
 */
fun List<ContentItem>.withoutRepeats(): List<ContentItem> = distinctBy(ContentItem::contentUid)

/**
 * [this] list followed by what [page] adds to it. A page asked for before the oldest item shown
 * repeats some of them: the API's boundary is inclusive and loose (three items on 2026-12-05). So the
 * last page is never empty, as it repeats the oldest item: a page that adds nothing is the end.
 */
fun List<ContentItem>.plusPage(page: List<ContentItem>): List<ContentItem> {
    val shown = mapTo(HashSet()) { it.contentUid }
    return this + page.filter { shown.add(it.contentUid) }
}

/** Where the next page of a newest-first list starts: before its oldest item. Null for an empty list, which has no next page. */
fun List<ContentItem>.nextPageBefore(): Instant? = minOfOrNull { it.publishDate }

/** An answer that arrived but does not decode into the models: the API's format changed. */
class UnreadableResponse(message: String, cause: SerializationException) : IOException(message, cause)
