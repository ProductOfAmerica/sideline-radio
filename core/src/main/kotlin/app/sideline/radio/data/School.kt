package app.sideline.radio.data

import app.sideline.radio.data.api.AlternateSource
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Game
import app.sideline.radio.data.api.Logo
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.api.primaryBackgroundColor

/** By the name shown, ignoring case; the id breaks ties between the few schools listed twice. */
val SCHOOL_ORDER: Comparator<School> = compareBy<School, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id }

/** One entry of the team list: a school, or one of the few networks and conferences the API lists with them. */
data class School(
    /** The API's sourceUid, which is what a favorite stores. */
    val id: String,
    /** Short, as the game rows write it: "Tennessee". */
    val name: String,
    /** As the API writes it, for search: "University of Tennessee". */
    val fullName: String,
    val logoUrl: String?,
    /** The school's primary brand color, or null when the API leaves it out. */
    val color: ArgbColor? = null,
    /** Its school's id, as its source's [Source.globalSchoolId] names it: a [Side.schoolId] of the same school. Null when the API gives none. */
    val schoolId: Int? = null,
)

/** Its logo is [schoolLogo]'s, found in [held]; a source alone holds no game to find it in. */
fun Source.toSchool(held: List<ContentItem> = emptyList()) = School(id = sourceUid, name = shortTeamName(name), fullName = name.trim(), logoUrl = schoolLogo(this, game = null, held), color = colors.primaryBackgroundColor(), schoolId = globalSchoolId)

/** The API sends "https://" for a source without a logo (3 of 205 on 2026-12-05). */
internal val Source.logoUrl: String? get() = usableLogo(logo)

/**
 * The logo of [source]'s broadcasts and of its school's rows: its own; else its [game]'s school's, which
 * is the same school (their two ids agreed in all 444 broadcasts with both on 2026-12-05); else the
 * logo a game in [held] carries for that school on either side, found by the school's id alone, never
 * by a name. [held] is what the screen already has, so nothing is asked for: each caller says what.
 * Null when none of them has one, and the badge stays empty.
 *
 * The three sources without a logo of their own on 2026-12-05 (Purdue's, Missouri's and Stanford's
 * streams) list their broadcasts with no game record, so only another school's game can carry their logo.
 */
internal fun schoolLogo(source: Source?, game: Game?, held: List<ContentItem>): String? = source?.logoUrl ?: game?.school?.logo ?: source?.globalSchoolId?.let { id -> held.firstNotNullOfOrNull { item -> item.game?.logoOf(id) } }

// The redesign.

/** A crew's school. Null when the API leaves out its id or name. */
internal fun AlternateSource.toSchool(): School? {
    val id = sourceUid
    val name = name
    if (id == null || name == null) return null
    return School(id = id, name = shortTeamName(name), fullName = name.trim(), logoUrl = usableLogo(logo), color = colors.primaryBackgroundColor(), schoolId = globalSchoolId)
}

/**
 * Whether [query] is part of the name shown or of the full name, whatever its case and punctuation. The name shown is cut
 * from the full name, so the full name decides both. Search finds a school by its other names too ([goesBy]).
 */
fun School.matches(query: String): Boolean {
    val asked = query.lettersAndDigits()
    return asked.isNotEmpty() && asked in fullName.lettersAndDigits()
}

/** What a source is, by its tags. */
enum class SourceKind { School, NationalProgramming, ConferenceNetwork }

/** The four national programming brands are also tagged as schools (2026-12-05). */
val Source.kind: SourceKind
    get() = when {
        tags?.isNationalProgramming == true -> SourceKind.NationalProgramming
        tags?.isConference == true -> SourceKind.ConferenceNetwork
        else -> SourceKind.School
    }

/**
 * The sports it has audio for, in the API's order as the school page draws them, from the school
 * list (a source inside a broadcast comes without them). "general" is no sport, and three keys the
 * API's sports list does not name (acrobaticstumbling, cheer, wgym, one school each on 2026-12-05)
 * have no name to show.
 */
val Source.sports: List<Sport> get() = sportGlobalShortnames.mapNotNull(::sportOf).distinct()

private fun usableLogo(logo: Logo?): String? = logo?.url?.takeIf { it.isNotBlank() && it != "https://" }

private fun Game.logoOf(schoolId: Int): String? = listOfNotNull(school, opponent).firstNotNullOfOrNull { side -> side.logo?.takeIf { logo -> side.globalId == schoolId && logo.isNotBlank() } }
