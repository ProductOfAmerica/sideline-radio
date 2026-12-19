package app.sideline.radio.data

import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.api.primaryBackgroundColor

private val SCHOOL_ENTRY: Comparator<Source> = compareByDescending<Source> { it.sports.size }.thenBy { it.sourceUid }

// Entries of the school list that share a school id are one school (owner's decision, 2026-12-06). On
// 2026-12-05, 2 of the list's 205 entries had a twin, each pair with one name and one logo: South
// Carolina (oas-1513, an old football entry, and oas-2245, which carries its games) and Kansas (oas-2053
// and oas-2566). Every saved broadcast's source had its entry's school id, and none was missing from the list.

/**
 * Which entries of the school list are one school: those that share a school id ([Source.globalSchoolId]).
 * An entry with no id, or zero, and a national programming source each stay an entry of their own.
 */
data class SameSchool(private val entries: Map<String, Set<String>>) {

    /** [sourceUid] and the other entries of its school. */
    fun of(sourceUid: String): Set<String> = entries[sourceUid] ?: setOf(sourceUid)

    /** As kept on the device (Favorites): each school of more than one entry, its entries joined by spaces, "oas-1513 oas-2245". */
    fun kept(): Set<String> = entries.values.mapTo(HashSet()) { it.sorted().joinToString(" ") }

    companion object {
        /** Before this device has a school list: each entry a school of its own. */
        val Unknown = SameSchool(emptyMap())
    }
}

fun sameSchool(sources: List<Source>): SameSchool = SameSchool(
    bySchool(sources).filter { it.size > 1 }.flatMap { school ->
        val ids = school.mapTo(LinkedHashSet()) { source -> source.sourceUid }
        ids.map { id -> id to ids }
    }.toMap(),
)

/** [SameSchool.kept] read back. */
fun keptSameSchool(kept: Set<String>): SameSchool = SameSchool(
    kept.flatMap { school ->
        val ids = school.split(' ').toSet()
        ids.map { id -> id to ids }
    }.toMap(),
)

/**
 * Who is starred, the one rule every screen, the widget and the reminders read (through Favorites.teams): a
 * school is starred when [stored] holds any of its entries, and then every one of its entries counts.
 */
fun starredSources(stored: Set<String>, sameSchool: SameSchool): Set<String> = stored.flatMapTo(HashSet(), sameSchool::of)

/**
 * [stored] after a tap on the star of [sourceUid]'s school. A star writes every entry of the school, so what
 * is stored reads the same where no school list is at hand; an unstar removes every one, as one left behind
 * would keep the school starred.
 */
fun toggledStar(stored: Set<String>, sourceUid: String, sameSchool: SameSchool): Set<String> {
    val school = sameSchool.of(sourceUid)
    return if (school.any(stored::contains)) stored - school else stored + school
}

/**
 * The school list with one entry per school, as Search lists it: of a school's entries, the one listing the
 * most sports, which names the school and gives its logo and website (the pairs' names and logos were the same).
 * That is the athletics entry in both pairs: South Carolina's oas-1513 (football, gamecocksonline.com) and
 * Kansas's oas-2566 (five sports, kuathletics.com), where the other lists only "general" on a streaming site.
 * Of two that list as many, the smaller id, so the choice does not move between answers.
 */
fun oneEntryPerSchool(sources: List<Source>): List<Source> = bySchool(sources).map { it.minWith(SCHOOL_ENTRY) }

/** The sports of the school whose entries are [entries]: the kept entry's ([oneEntryPerSchool]), then any more the others list. */
fun schoolSports(sources: List<Source>, entries: Set<String>): List<Sport> = sources.asSequence().filter { it.sourceUid in entries }.sortedWith(SCHOOL_ENTRY).flatMap { it.sports }.distinct().toList()

/**
 * Each school's primary color by its school id ([Source.globalSchoolId], which a game's [app.sideline.radio.data.api.Team.globalId]
 * also names): the kept entry's ([oneEntryPerSchool]), else another entry's. A school with no color is left out.
 */
fun schoolColors(sources: List<Source>): Map<Int, ArgbColor> = bySchool(sources).mapNotNull { entries ->
    val id = entries.first().schoolId ?: return@mapNotNull null
    entries.sortedWith(SCHOOL_ENTRY).firstNotNullOfOrNull { entry -> entry.colors.primaryBackgroundColor() }?.let { color -> id to color }
}.toMap()

/** Each school's entries, in the list's order. */
private fun bySchool(sources: List<Source>): Collection<List<Source>> = // An entry that is no school of its own groups by its sourceUid, a string, which no school id equals.
    sources.groupBy<Source, Any> { it.schoolId ?: it.sourceUid }.values

private val Source.schoolId: Int? get() = globalSchoolId?.takeIf { it != 0 && kind != SourceKind.NationalProgramming }
