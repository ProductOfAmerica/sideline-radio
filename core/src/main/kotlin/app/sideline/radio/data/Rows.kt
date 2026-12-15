package app.sideline.radio.data

import app.sideline.radio.data.api.ContextFilter
import kotlinx.datetime.TimeZone

// What the lists do with a loaded list of rows: one row per linked game, the filter chips, and
// the order of today's rows.

/**
 * This loaded list with one row per linked game. Broadcasts the API links as one game ([Matchup.crews])
 * give way to the one that represents them, in the place of the first of them: of those that carry
 * the game ([Matchup.carriesGame]; all of them when none does), a crew of a [starred] school, else
 * the home team's, else (a neutral site, or no game) the first of them; of two that qualify, the
 * first listed, a school's English call before its Spanish one ([isSecondLanguageCall]). Two
 * broadcasts of a game the API does not link stay two rows.
 *
 * Group after [filteredBy] and before [todayRows], and offer [chips] from the list before it is
 * grouped: a row keeps only its own sport and conference, not its crews'.
 */
fun List<Matchup>.linkedAsRows(starred: Set<String>): List<Matchup> {
    val position = withIndex().associate { (index, row) -> row.id to index }
    // Each position points to another of its game, and the chain ends at one for the whole game.
    val parent = IntArray(size) { it }
    fun root(index: Int): Int = if (parent[index] == index) index else root(parent[index])
    forEachIndexed { index, row ->
        row.crews.forEach { crew -> position[crew.id]?.let { other -> parent[root(other)] = root(index) } }
    }
    return indices.groupBy(::root).values.map { group ->
        // A countdown or tailgate show linked to the game does not stand for it.
        val rows = group.map(::get).let { rows -> rows.filter { row -> row.carriesGame }.ifEmpty { rows } }.sortedBy { row -> row.isSecondLanguageCall }
        rows.firstOrNull { row -> row.sourceUids.any(starred::contains) }
            ?: rows.firstOrNull { row -> row.game?.site == Site.Home }
            ?: rows.first()
    }
}

/** A filter a list offers over what it has loaded. */
sealed interface Chip {
    val label: String

    data class SportChip(val sport: Sport) : Chip {
        override val label: String get() = sport.label
    }

    data class ConferenceChip(val conference: Conference) : Chip {
        override val label: String get() = conference.name
    }
}

/** The chips this list offers: its sports, then its conferences, each in a fixed order. */
fun List<Matchup>.chips(): List<Chip> = asSequence().mapNotNull { it.genderedSport }.distinct().sortedWith(SPORT_ORDER).map(Chip::SportChip).toList() +
    asSequence().mapNotNull { it.conference }.distinct().sortedWith(CONFERENCE_ORDER).map(Chip::ConferenceChip).toList()

/** The rows [chip] keeps. */
fun List<Matchup>.filteredBy(chip: Chip): List<Matchup> = filter { row ->
    when (chip) {
        is Chip.SportChip -> row.genderedSport == chip.sport
        is Chip.ConferenceChip -> row.conference == chip.conference
    }
}

/** The same filter, for a request the server filters (measured 2026-12-05: `sport=` and `conference=`). */
val Chip.filter: ContextFilter
    get() = when (this) {
        is Chip.SportChip -> ContextFilter(sports = listOf(sport.key))
        is Chip.ConferenceChip -> ContextFilter(conferences = listOf(conference.key))
    }

/** Today's rows as they are listed: the listener's teams' first, then the rest; each on air, later, then finished. */
data class TodayRows(val mine: ByStatus, val others: ByStatus) {
    /** In the order they are shown, and the launch warms their logos in. */
    val inOrder: List<Matchup> get() = mine.onAir + mine.later + mine.finished + others.onAir + others.later + others.finished
}

/**
 * Today's live list split for [starred], the listener's teams, in [zone], theirs. The one order of
 * Live's Today rows, which the launch warms the first of. A live list holds no replays, so neither
 * split has any.
 */
fun List<Matchup>.todayRows(starred: Set<String>, zone: TimeZone = TimeZone.currentSystemDefault()): TodayRows {
    val (mine, others) = partition { row -> row.sourceUids.any(starred::contains) }
    return TodayRows(mine = mine.byStatus(zone), others = others.byStatus(zone))
}

/**
 * A school's call of a game in a second language. Every one in the saved responses is titled as the
 * school's English call with " - Spanish" after it: Oklahoma's against Michigan, Southern Illinois and
 * Oklahoma State, and Tennessee's against Furman (2026-12-05).
 */
private val Matchup.isSecondLanguageCall: Boolean get() = title.endsWith(" - Spanish")
