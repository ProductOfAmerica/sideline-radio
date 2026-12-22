package app.sideline.radio.data.scores

import app.sideline.radio.data.shortTeamName
import app.sideline.radio.time.truncatedTo
import java.util.Collections
import java.util.WeakHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * Wide enough for every start difference between Varsity Network and ESPN of a broadcast whose two names both
 * name a game: of 452 such broadcasts in six sports from 2026-12-03 to 12, 446 had none, the rest 5 to 45
 * minutes. Narrow enough that the same two teams on another day never fit: the closest two games of the same
 * two teams then were 19 hours apart, a women's hockey series (research/slice-checks/scores4, measured 2026-12-13).
 */
val START_WINDOW: Duration = 1.hours

// Each key's names, worked out once for all the changes of the live scores its rows are matched at, for as long as a
// row holds the key: a map whose keys are weakly held.
private val NAMES: MutableMap<FeedKey, KeyNames> = Collections.synchronizedMap(WeakHashMap())

// The sports whose teams' shortDisplayName and abbreviation name them too. In men's and women's basketball neither names
// two teams, nor equals another team's location, alias row or other field, over ESPN's team lists of 2026-12-13, its
// dated scoreboards of 2026-12-03 to 12 and every topic checkpoint recorded by then. Football's do ("OSU" is Ohio State
// and Ohio State Newark), and in hockey neither named a Varsity Network spelling of that week that its location did not.
private val SHORT_NAMED = setOf("mbball", "wbball")

private const val RANK = """(?:\d+|RV|NR)"""

// Every form in the team names of the Varsity Network Live lists and replays read on 2026-12-12 and 13:
// "#7 St. John's", "#14/15 UCLA", "#11/#12 Clarkson", "(15) Merrimack", "(RV) Vermont", "(18/17) Minnesota",
// "(RV/NR) North Carolina", "15/15 Alabama", "No 11/9 Kansas", "No. 12/11 Arizona", "No. 24/RV Kentucky", "5-seed Ole Miss".
// None of the 899 locations in ESPN's team lists of the six sports, nor any of Varsity Network's 203 school
// names, begins with one (both lists read 2026-12-13).
private val RANK_PREFIX = Regex("""^(?:#$RANK(?:/#?$RANK)?|\($RANK(?:/$RANK)?\)|$RANK/$RANK|No\.? $RANK(?:/$RANK)?|\d+-seed) """)

/**
 * What names a broadcast's game, as Varsity Network writes it: the content API's sport key ("mbball"),
 * the game's start, and its two teams as the row names them. [home] is the broadcasting school, not the
 * home team, so the two crews of one game have their names the other way round. It is null for a broadcast
 * that names no school, whose game only [away] can find.
 */
data class FeedKey(val sport: String, val start: Instant, val home: String?, val away: String)

/** The key of a game with a [sport], a clock time ([start]) and an opponent ([away]); null for any other. */
fun feedKey(sport: String?, start: Instant?, home: String?, away: String?): FeedKey? {
    if (sport == null || start == null) return null
    return away?.let { opponent -> FeedKey(sport, start, home, opponent) }
}

/** The feed's [event] for a key, its teams the key's way round. */
data class FeedMatch(val event: FeedEvent, val home: FeedTeam, val away: FeedTeam)

/**
 * The one game in [events] this key names, starting within [START_WINDOW] of the key's start: one with both
 * names, one on each team, either way round; else one with one of them and starting the same minute, whose
 * other team is the other side. Of several, the one starting nearest wins; a tie, or a game where the names
 * fit both ways round, is no match. Null when none fits. A name names a team only when it is the team's location,
 * its short name or abbreviation in a sport of [SHORT_NAMED], or a row of [ALIASES] gives the team's id.
 */
fun FeedKey.matchIn(events: List<FeedEvent>): FeedMatch? {
    val from = start - START_WINDOW
    val to = start + START_WINDOW
    return matchNear(events.filter { event -> event.start >= from && event.start <= to })
}

/** As [matchIn] all of [games]' events, reading only those starting near this key's start. */
fun FeedKey.matchIn(games: GamesByStart): FeedMatch? = matchNear(games.near(start))

/** Whether the feed was heard since this game was due and has no such game; false while a topic of it waits, is refused or was never read. */
fun FeedKey.isMissing(board: Board, hold: HeldGame?): Boolean = scoreOn(board, hold) == null && topicsOf(sport).all { topic -> board.lacks(topic, this, since = start - START_WINDOW) }

/**
 * [events] in the order they start, so that [matchIn] reads only the games starting near a key's: each row of a board
 * then costs what those few games do, not what the whole topic does.
 */
class GamesByStart(events: List<FeedEvent>) {
    private val sorted = events.sortedBy(FeedEvent::start)

    /** Of the events, those starting within [START_WINDOW] of [start], all that [matchIn] reads for a key starting then; not a copy. */
    fun near(start: Instant): List<FeedEvent> {
        val from = start - START_WINDOW
        val to = start + START_WINDOW
        return sorted.subList(fromIndex = startingBefore { it < from }, toIndex = startingBefore { it <= to })
    }

    /** How many of the first events start at a time [before] holds for, which must hold for any time before one it holds for. */
    private inline fun startingBefore(before: (Instant) -> Boolean): Int {
        var low = 0
        var high = sorted.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (before(sorted[middle].start)) low = middle + 1 else high = middle
        }
        return low
    }
}

/** [matchIn] of [near], the games starting within [START_WINDOW] of this key's start. */
private fun FeedKey.matchNear(near: List<FeedEvent>): FeedMatch? {
    if (near.isEmpty()) return null
    val names = NAMES.getOrPut(this) { KeyNames(sport = sport, home = home?.let(::bare), away = bare(away)) }
    val both = near.mapNotNull { event -> names.bothOf(event) }
    val fits = both.ifEmpty { near.filter { event -> event.start.truncatedTo(1.minutes) == start.truncatedTo(1.minutes) }.mapNotNull { event -> names.oneOf(event) } }
    val nearest = fits.minOfOrNull { match -> (match.event.start - start).absoluteValue }
    return fits.singleOrNull { match -> (match.event.start - start).absoluteValue == nearest }
}

/** The key's names, each with its alias row's team id ([ALIASES]), looked up once for all the games they are compared with. */
private data class KeyNames(val sport: String, val home: String?, val away: String, val homeId: String? = home?.let { name -> ALIASES[AliasKey(sport, name)] }, val awayId: String? = ALIASES[AliasKey(sport, away)]) {
    fun bothOf(event: FeedEvent): FeedMatch? {
        val (first, second) = event.teams.takeIf { it.size == 2 } ?: return null
        val straight = names(team = first, name = home, aliasId = homeId) && names(team = second, name = away, aliasId = awayId)
        val crossed = names(team = second, name = home, aliasId = homeId) && names(team = first, name = away, aliasId = awayId)
        return when {
            straight && !crossed -> FeedMatch(event, home = first, away = second)
            crossed && !straight -> FeedMatch(event, home = second, away = first)
            else -> null
        }
    }

    /** The game by one name naming one of its teams, and nothing else named, the other team on the other side. */
    fun oneOf(event: FeedEvent): FeedMatch? {
        val (first, second) = event.teams.takeIf { it.size == 2 } ?: return null
        val readings = listOf(first to second, second to first).flatMap { (team, other) ->
            listOfNotNull(FeedMatch(event, home = team, away = other).takeIf { names(team = team, name = home, aliasId = homeId) }, FeedMatch(event, home = other, away = team).takeIf { names(team = team, name = away, aliasId = awayId) })
        }
        return readings.singleOrNull()
    }

    /**
     * Whether ESPN's [team] is the school Varsity Network calls [name]: its location, its short name or abbreviation in
     * a sport of [SHORT_NAMED], or its id by a row of [ALIASES], [aliasId]. A null [name] names no team.
     */
    private fun names(team: FeedTeam, name: String?, aliasId: String?): Boolean = team.location == name || (sport in SHORT_NAMED && (team.shortDisplayName == name || team.abbreviation == name)) || aliasId == team.id
}

/**
 * [name] without the ranks or seeds Varsity Network may put before a team ("#24 (7) Stanford"), then cut as
 * [shortTeamName] cuts API names: "No. 24 University of North Carolina" is "North Carolina".
 */
private tailrec fun bare(name: String): String {
    val prefix = RANK_PREFIX.find(name) ?: return shortTeamName(name)
    return bare(name.substring(prefix.range.last + 1))
}
