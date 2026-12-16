package app.sideline.radio.data.api

/**
 * A ceiling, not a page: the list of sources is shown whole. 205 sources on 2026-12-05, when the official app's take=200
 * dropped five of them.
 */
private const val SOURCES_TAKE = 1000

private const val CONTENT = "content"

/** Every school and network that broadcasts. Its address never changes, so the HTTP cache always holds the last copy. */
val sourcesRequest: ContentRequest = ContentRequest(
    path = listOf(CONTENT, "sources"),
    query = listOf(
        typeParameter(ContentType.Broadcast, ContentType.PodcastEpisode),
        "streamType" to "audio",
        "order" to "publishDate",
        "withContent" to "0",
        "take" to SOURCES_TAKE.toString(),
    ),
)

/**
 * One request to the content API: the path segments under its base address and the query parameters in the order
 * they are sent, none of them encoded. The app's adapter encodes each part once as it sends the request (ContentApi).
 * Two requests equal as values are one address, which the HTTP cache answers as one.
 */
data class ContentRequest(val path: List<String>, val query: List<Pair<String, String>> = emptyList())

/**
 * A request to the /content endpoint, which every list but the school list asks. The redesign's requests are built as
 * single requests on 2026-12-05 showed they work: a list narrowed to a sport or a conference takes a ContextFilter with
 * sports or conferences, which the server filters by (`sport=mbball` alone gave the day's 14 men's basketball
 * broadcasts of 126).
 */
internal fun content(vararg query: Pair<String, String>): ContentRequest = content(query.toList())

/** As [content], for parameters that are not all known where it is written. */
internal fun content(query: List<Pair<String, String>>): ContentRequest = ContentRequest(path = listOf(CONTENT), query = query)

/** The "type" parameter that asks for items of each of [types]. */
internal fun typeParameter(vararg types: ContentType): Pair<String, String> = "type" to types.joinToString(",", transform = ContentType::wire)

/** One item by its contentUid (it carries `alternates`). The endpoint answers with a single object, not a list. */
fun itemRequest(contentUid: String): ContentRequest = ContentRequest(path = listOf(CONTENT, contentUid), query = listOf("includeParentContent" to "1"))
