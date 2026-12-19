package app.sideline.radio.data

import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.withBoard
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/**
 * One team's half of a game row. [name] is null for the home side of a broadcast that names no school, which the
 * screens leave blank (" v Yale"). [schoolId] is its school's id, as a source's [app.sideline.radio.data.api.Source.globalSchoolId]
 * names it, or null when the API gives none.
 */
data class Side(val name: String?, val logoUrl: String?, val score: String?, val schoolId: Int? = null)

/**
 * What [StatusFacts.at] gives: a [Replay] for a broadcast that is not live, an [Untimed] one for a game with no clock
 * time, and any other [liveStatus] makes. In each with one, [endsAt] is the scheduled end, when the API gives one.
 */
sealed interface BroadcastStatus {
    /** Open, and its game has started or it has no game start. */
    data class OnAir(val endsAt: Instant?) : BroadcastStatus

    /**
     * Open, and its game is over by the API's result or the live score feed ([withBoard]). The broadcast
     * stays open until [endsAt], a rough guess: there may be a postgame show, or nothing.
     */
    data class Final(val endsAt: Instant?) : BroadcastStatus

    /** A live broadcast whose game has not started. Read its start with [shownStart]. */
    sealed interface NotStarted : BroadcastStatus {
        val time: Instant
    }

    /** Not open yet; it can be played from [opens]. */
    data class StartsAt(override val time: Instant, val opens: Instant, val endsAt: Instant?) : NotStarted

    /** Open and playable before its game. */
    data class Pregame(override val time: Instant, val endsAt: Instant?) : NotStarted

    /**
     * A live game with no clock time: its time is to be decided, or it runs all day ([kind]). It
     * is on [day], and its window is no start (Bowling Green's opened at 08:00Z for one minute on
     * 2026-12-05). It shows "Time TBD" or "All day" and is not reminded of.
     */
    sealed interface Untimed : BroadcastStatus {
        val day: LocalDate
        val kind: Kind

        enum class Kind { TimeTbd, AllDay }
    }

    /** Not open yet; it can be played from [opens]. */
    data class UntimedNotOpen(override val day: LocalDate, override val kind: Untimed.Kind, val opens: Instant, val endsAt: Instant?) : Untimed

    /**
     * Open, with no result yet. Nobody knows whether its game has started, so it is neither
     * [Pregame] nor [OnAir]: it plays as a pregame does and still shows "Time TBD" or "All day".
     */
    data class UntimedOpen(override val day: LocalDate, override val kind: Untimed.Kind, val endsAt: Instant?) : Untimed

    /** A finished broadcast kept to listen back to. [date] is when its game started, if it was a game. */
    data class Replay(val date: Instant) : BroadcastStatus
}

/**
 * The start time a row shows until its game starts: the game's start when the API gives one, and
 * otherwise when the broadcast opens. Rows, the widget's, a reminder and what a tap on a row not
 * yet open says all read it here, so they cannot disagree.
 */
fun shownStart(status: BroadcastStatus.NotStarted): Instant = status.time

/** A broadcast as the lists show it. [away] is null for shows that are not a game. */
data class Matchup(
    val id: String,
    val title: String,
    val home: Side,
    val away: Side?,
    /** "Basketball", as today's rows, the widget and a reminder write it. */
    val sport: String?,
    val status: BroadcastStatus,
    val streamUrl: String?,
    /** The sourceUid of each school or network behind the broadcast: what favorites match on. */
    val sourceUids: List<String>,
    // The redesign.
    /** "Men's basketball": the game's sport or, when it gives none, the broadcast's contexts'. Null when neither names one the app knows. */
    val genderedSport: Sport?,
    val conference: Conference?,
    /** The school or network whose broadcast this is: what a row's star stars. */
    val school: School?,
    /** "Georgia crew", or the broadcast's own title when another broadcast linked to it is by the same school. */
    val crew: String,
    /** Null for a broadcast with no game. */
    val game: GameDetails?,
    /** The other broadcasts linked to this one as the same game, in the API's order. */
    val crews: List<Crew>,
    /**
     * False for a live broadcast whose window does not hold its game's start: a show linked to the
     * game, such as Army's tailgate show (window 18:00 to 19:30Z, kickoff 20:00Z, 2026-12-12). True
     * when that cannot be told: a replay, or a game with no clock time.
     */
    val carriesGame: Boolean,
    // Live scores.
    /** What finds this game in ESPN's feed. Null for a broadcast with no game, no opponent, no sport or no clock time. */
    val feedKey: FeedKey?,
    /** The feed's score in play, or its final before Varsity Network's own ([withBoard]); [Side.score] stays Varsity Network's result. */
    val gameScore: GameScore?,
)

/** A sport by the API's key ("mbball"), named as filter chips and the redesigned rows name it. */
data class Sport(val key: String, val label: String)

/** A conference by the API's key ("mid-americ"), with the API's own name for it ("Mid-American"). */
data class Conference(val key: String, val name: String)

/** Where a game is played, for the school whose broadcast it is. */
enum class Site { Home, Away, Neutral }

/** What the API tells of a game besides its teams and score. Each is null when the API leaves it out or blank. */
data class GameDetails(
    val site: Site?,
    /** "Statesboro, GA". */
    val city: String?,
    /** "Allen E. Paulson Stadium". */
    val venue: String?,
    /** The channel: "ESPN". */
    val tv: String?,
    val tournament: String?,
    val liveStatsUrl: String?,
    /** Where the game can be watched. */
    val watchUrl: String?,
    /** Posted once the game is over. */
    val boxScoreUrl: String?,
)

/** One of [Matchup.crews]: another broadcast of the row's game, which a crew switch offers. */
data class Crew(
    val id: String,
    /** As [Matchup.crew]. Null when the API gives it no title and no school of its own names it. */
    val label: String?,
    val school: School?,
    /** From its own window and the row's game, as the API gives an alternate no game of its own. */
    val status: BroadcastStatus,
    val streamUrl: String?,
)

/**
 * The school of [side], one of this row's teams, for the star beside its name and its color: the school of the row's own
 * broadcast or of one of its [crews] ([schoolAmong]). Null when none of its broadcasts is that school's.
 */
fun Matchup.schoolOf(side: Side): School? = side.schoolAmong(listOfNotNull(school) + crews.mapNotNull(Crew::school))

/**
 * This side's school among [schools], the schools of a game's broadcasts: matched by the school's id ([Side.schoolId])
 * and, where either has none or no id matches, by the name shown. Null when none is.
 */
fun Side.schoolAmong(schools: List<School>): School? {
    val byId = schoolId?.let { id -> schools.firstOrNull { school -> school.schoolId == id } }
    return byId ?: schools.firstOrNull { it.name == name }
}

/**
 * A row already made, with what [present] leaves out with scores off taken away: the scores, the game score, and the
 * links that give a result away. Its status stays as it is.
 */
fun Matchup.withoutScores(): Matchup = copy(home = home.withoutScore(), away = away?.withoutScore(), game = game?.withoutResult(status), gameScore = null)

fun Side.withoutScore(): Side = copy(score = null)

/** With scores off, a finished game's box score and live stats are withheld too: either gives its result away. */
internal fun GameDetails.withoutResult(status: BroadcastStatus): GameDetails = when (status) {
    is BroadcastStatus.Final, is BroadcastStatus.Replay -> GameDetails(site, city, venue, tv, tournament, liveStatsUrl = null, watchUrl, boxScoreUrl = null)
    is BroadcastStatus.OnAir, is BroadcastStatus.NotStarted, is BroadcastStatus.Untimed -> this
}

/** The trailing team's score is dimmed; with no scores yet, neither side is. */
fun isShownAtFullStrength(side: Side, other: Side?): Boolean {
    val mine = side.score?.toIntOrNull()
    val theirs = other?.score?.toIntOrNull()
    return mine == null || theirs == null || mine >= theirs
}

/** "Iowa and Liberty", or the broadcast's own title when it is not a game. */
val Matchup.headline: String get() = away?.let { "${home.name.orEmpty()} and ${it.name}" } ?: title
