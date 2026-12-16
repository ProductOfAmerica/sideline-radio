package app.sideline.radio.data.api

private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.!~*'()"

/**
 * One filter object of the API's `contexts` parameter. Its keys narrow together (a school's basketball, verified on
 * Tennessee's archives), and filters joined with `|` are "or": one request lists the broadcasts of several (2026-12-06).
 */
data class ContextFilter(
    val sourceUids: List<String> = emptyList(),
    val sports: List<String> = emptyList(),
    /** Words to search for; null to search for none. */
    val query: String? = null,
    /**
     * Conference keys ("sec"), as `conference=`: a `conferenceShortname=` key does not filter (on 2026-12-05 it gave
     * 33 broadcasts of many conferences, `conference=sec` the 2 SEC ones). It matches an item's
     * `contexts[].conferenceShortname`, not its `sportConferenceShortname` (UMass basketball is under "mid-americ",
     * not "atlantic_1"; two requests, 2026-12-05).
     */
    val conferences: List<String> = emptyList(),
)

/**
 * Encodes filters the way the API expects: `key=value&key=value` per filter with every value
 * percent-encoded, filters joined with `|`. The HTTP layer encodes the whole string once more.
 */
fun encodeContexts(filters: List<ContextFilter>): String = filters.joinToString("|") { filter ->
    buildList {
        if (filter.sourceUids.isNotEmpty()) add("sourceUid=" + encodeComponent(filter.sourceUids.joinToString(",")))
        if (filter.sports.isNotEmpty()) add("sport=" + encodeComponent(filter.sports.joinToString(",")))
        if (filter.conferences.isNotEmpty()) add("conference=" + encodeComponent(filter.conferences.joinToString(",")))
        if (!filter.query.isNullOrBlank()) add("query=" + encodeComponent(filter.query))
    }.joinToString("&")
}

/** JavaScript's `encodeURIComponent`, which is what the API's own client uses. */
private fun encodeComponent(value: String): String = buildString {
    for (octet in value.toByteArray(Charsets.UTF_8)) {
        val ascii = octet.toInt().toChar()
        if (octet >= 0 && ascii in UNRESERVED) append(ascii) else append("%%%02X".format(octet.toUByte().toInt()))
    }
}
