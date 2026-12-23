package app.sideline.radio.lists

import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.School
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.oneEntryPerSchool
import app.sideline.radio.data.toSchool

// What the words of a voice request name, by Search's own matching.

/**
 * The schools [query] names, already trimmed: those called exactly that, so that "Iowa" is not Iowa State; else those
 * Search matches ([schoolResults]), the listener's teams [starred] first; else, as a request often says more than a
 * name ("Iowa football"), the school with the longest name [query] starts with.
 */
fun schoolsSpoken(sources: List<Source>, query: String, starred: Set<String>): List<School> {
    if (query.isEmpty()) return emptyList()
    val matched = schoolResults(sources, query, starred)
    val exact = matched.filter { it.name.equals(query, ignoreCase = true) || it.fullName.equals(query, ignoreCase = true) }
    return exact.ifEmpty { matched }.ifEmpty { listOfNotNull(leading(sources, query)) }
}

/** The shows of [shows] whose title holds [query], already trimmed, ignoring case: one titled exactly that first. */
fun showsSpoken(shows: List<PodcastShow>, query: String): List<PodcastShow> = if (query.isEmpty()) {
    emptyList()
} else {
    shows.filter { it.title?.contains(query, ignoreCase = true) == true }.sortedByDescending { it.title.equals(query, ignoreCase = true) }
}

/** The school of [sources] with the longest name that [query] starts with as whole words, or null when none does. */
private fun leading(sources: List<Source>, query: String): School? = oneEntryPerSchool(sources).asSequence()
    .map { it.toSchool() }
    .filter { it.name.isNotEmpty() && query.startsWith("${it.name} ", ignoreCase = true) }
    .maxByOrNull { it.name.length }
