package app.sideline.radio.lists

import app.sideline.radio.data.Matchup
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.School
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.matches
import app.sideline.radio.data.oneEntryPerSchool
import app.sideline.radio.data.toSchool

// What the words of a voice request name. One school is played for it, so the names are the schools' own: "play the
// Wildcats" would pick one of many.

/** The schools a voice request names ([schoolsSpoken]), never none, and how its words name them. */
data class SpokenSchools(val schools: List<School>, val by: SpokenBy)

/** How the words of a voice request name a school. */
enum class SpokenBy {
    /** It is called exactly that, by the school list or by a game. */
    Name,

    /** The words are part of its name. */
    Part,

    /** The words only start with its name and say more, so they may as well be a show's title. */
    Start,
}

/**
 * The schools [query] names, already trimmed: those called exactly that, so that "Iowa" is not Iowa State; else those a
 * game calls that ([calledSo], by school id, see [schoolsInGames]); else those with the words in their name ([matches]), the
 * listener's teams [starred] first; else, as a request often says more than a name ("Iowa football"), the school with the
 * longest name [query] starts with. Null when it names none.
 */
fun schoolsSpoken(sources: List<Source>, query: String, starred: Set<String>, calledSo: Set<Int> = emptySet()): SpokenSchools? {
    if (query.isEmpty()) return null
    val matched = schoolRows(sources, starred) { it.toSchool().matches(query) }
    val exact = matched.filter { it.name.equals(query, ignoreCase = true) || it.fullName.equals(query, ignoreCase = true) }
    val named = exact.ifEmpty { oneEntryPerSchool(sources).map { it.toSchool() }.filter { it.schoolId in calledSo } }
    return when {
        named.isNotEmpty() -> SpokenSchools(named, SpokenBy.Name)
        matched.isNotEmpty() -> SpokenSchools(matched, SpokenBy.Part)
        else -> leading(sources, query)?.let { SpokenSchools(listOf(it), SpokenBy.Start) }
    }
}

/** The ids of the schools a team of [rows] called [query] is: games say "Ole Miss" for the school the list calls Mississippi. */
fun schoolsInGames(rows: List<Matchup>, query: String): Set<Int> = rows.asSequence()
    .flatMap { sequenceOf(it.home, it.away) }
    .filterNotNull()
    .filter { it.name.equals(query, ignoreCase = true) }
    .mapNotNullTo(HashSet()) { it.schoolId }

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
