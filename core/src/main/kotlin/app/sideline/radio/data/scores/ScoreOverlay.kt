package app.sideline.radio.data.scores

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import kotlin.time.Instant

/** The feed's score of a game, its sides the row's way round, and how far it can be trusted. */
data class GameScore(val home: String, val away: String, val state: ScoreState)

/** What a [GameScore] is. */
sealed interface ScoreState {
    /**
     * In play, the feed current. [detail] is ESPN's short detail, the clock ("9:55 - 1st"). For the playing game it is
     * as far as its listener has heard: a later change may still be waiting ([Heard]).
     */
    data class Current(val detail: String) : ScoreState

    /** In play when the feed was last current, at [at]. No clock, as it has run on since. */
    data class AsOf(val at: Instant) : ScoreState

    /** Over by the feed, before Varsity Network posts its own result. A final cannot change, so it is never as of. */
    data object Final : ScoreState

    /**
     * In play as the listener of this game last heard it, behind live or with a change waiting while the lag is not yet
     * measured ([HeldGame]), with the clock then. Never live.
     */
    data class Held(val detail: String) : ScoreState
}

/**
 * This row as the listener is shown it, from the row as Varsity Network has it and the [board] (the feed's): its status
 * from [statusFor], and its [Matchup.gameScore]. Two sources, one rule: for a game the feed holds, the feed's score
 * shows whenever it has one, in play or the final it saw; otherwise Varsity Network's result, which once posted takes
 * over from the feed's final. In play, a topic not current shows its score as of when it last was. A row the board
 * holds nothing for is as it was, so with no board the lists read as before live scores. The playing game's [hold]
 * beats the feed while its listener is behind live or has a change still to hear, and hides a result Varsity Network
 * posted since while it says so ([HeldGame.hidesResult]).
 */
internal fun Matchup.withBoard(board: Board, hold: HeldGame?): Matchup {
    val key = feedKey ?: return this
    val seen = board.seen(key, hold) ?: return this
    return withSeen(key, seen)
}

/**
 * [key]'s game as a row of it on air shows it, for the session: the feed's score in play or its final, the [hold]
 * included; null before the game starts or when the board holds nothing for it.
 */
fun FeedKey.scoreOn(board: Board, hold: HeldGame? = null): GameScore? {
    val seen = board.seen(this, hold) ?: return null
    return when (seen.match.event.phase) {
        Phase.Pre -> null
        Phase.In -> seen.score()
        Phase.Post -> seen.match.score(ScoreState.Final)
    }
}

/**
 * The status table: a broadcast's status by Varsity Network ([status], as [app.sideline.radio.data.present] reads it) and its game's [phase] in the
 * feed, [current] or not. The feed decides in play and over; Varsity Network decides listed (not open) and
 * playable, and over once it posts a result. A replay never changes, and a game with no clock time has no key.
 * [start] is the game's start, which a broadcast on air shows again while the feed has not started its game.
 */
internal fun statusFor(status: BroadcastStatus, phase: Phase, current: Boolean, start: Instant): BroadcastStatus = when (status) {
    // Not open, a result posted, no clock time, a replay: Varsity Network's.
    is BroadcastStatus.StartsAt, is BroadcastStatus.Final, is BroadcastStatus.Untimed, is BroadcastStatus.Replay -> status

    is BroadcastStatus.Pregame -> pregameIn(status, phase)

    is BroadcastStatus.OnAir -> onAirIn(status, phase, current, start)
}

/** The games of a sport's topics for [Board.live], each once. */
internal class SportGames(board: Board, sport: String) {
    private val games = topicsOf(sport).asSequence().mapNotNull { topic -> board.topics[topic]?.held() }
        .sortedByDescending { (_, asOf) -> asOf ?: Instant.DISTANT_FUTURE }
        .flatMap { (events, asOf) -> events.map { event -> event to asOf } }
        .distinctBy { (event, _) -> event.uid }
        .toList()

    val byStart = GamesByStart(games.map { (event, _) -> event })

    private val asOf = games.associate { (event, asOf) -> event.uid to asOf }

    /** When [game]'s topic was last current; null while it is. */
    fun asOf(game: FeedEvent): Instant? = asOf.getValue(game.uid)
}

/** [key]'s game as the topics have it now, as the playing game's line ([Heard]) and hold keep it; null while they have none. */
fun Board.toHold(key: FeedKey): HeldGame? = live(key)?.let { seen -> HeldGame(key.sport, seen.match.event, seen.asOf) }

/** This row with its game as the board holds it, [seen]. */
private fun Matchup.withSeen(key: FeedKey, seen: Seen): Matchup {
    val phase = seen.match.event.phase
    // With the result hidden the row reads as when it was on air, so that it never gets ahead of a final not yet heard.
    val shownStatus: (BroadcastStatus) -> BroadcastStatus = { status -> if (seen.hidesResult && status is BroadcastStatus.Final) BroadcastStatus.OnAir(status.endsAt) else status }
    val decided = statusFor(shownStatus(status), phase, current = seen.asOf == null, start = key.start)
    val score = when {
        decided is BroadcastStatus.OnAir && phase == Phase.In -> seen.score()
        decided is BroadcastStatus.Final && shownStatus(status) !is BroadcastStatus.Final -> seen.match.score(ScoreState.Final)
        else -> null
    }
    // The crews broadcast the same game.
    return copy(status = decided, gameScore = score, crews = crews.map { crew -> crew.copy(status = statusFor(shownStatus(crew.status), phase, current = seen.asOf == null, start = key.start)) })
}

/** The game in play as [Seen] has it: held behind, as of when its topic was last current, or current. */
private fun Seen.score(): GameScore = match.score(
    when {
        behind -> ScoreState.Held(match.event.shortDetail)
        asOf != null -> ScoreState.AsOf(asOf)
        else -> ScoreState.Current(match.event.shortDetail)
    },
)

/** A game the [board] holds, as of [asOf] when not current; [behind] and [hidesResult] as the hold has them. */
private data class Seen(val match: FeedMatch, val asOf: Instant?, val behind: Boolean = false, val hidesResult: Boolean = false)

/** The key's game as [hold] has it, else as its topics have it ([live]). */
private fun Board.seen(key: FeedKey, hold: HeldGame?): Seen? {
    val held = hold?.takeIf { game -> game.sport == key.sport }
    val match = held?.let { game -> key.matchIn(listOf(game.event)) } ?: return live(key)
    return Seen(match, asOf = held.asOf.takeUnless { held.behind }, behind = held.behind, hidesResult = held.hidesResult)
}

/**
 * The key's game on its sport's topics. A game on two of them (a football game between teams of the two groups)
 * counts once, as a current topic has it, else the one heard from last.
 */
private fun Board.live(key: FeedKey): Seen? {
    val games = gamesOf(key.sport)
    val match = key.matchIn(games.byStart) ?: return null
    return Seen(match, asOf = games.asOf(match.event))
}

private fun FeedMatch.score(state: ScoreState) = GameScore(home = home.score, away = away.score, state = state)

private fun pregameIn(status: BroadcastStatus.Pregame, phase: Phase): BroadcastStatus = when (phase) {
    Phase.Pre -> status
    Phase.In -> BroadcastStatus.OnAir(status.endsAt)
    Phase.Post -> BroadcastStatus.Final(status.endsAt)
}

private fun onAirIn(status: BroadcastStatus.OnAir, phase: Phase, current: Boolean, start: Instant): BroadcastStatus = when (phase) {
    // A topic not current says nothing of whether the game has started since: Varsity Network's clock decides.
    Phase.Pre -> if (current) BroadcastStatus.Pregame(time = start, endsAt = status.endsAt) else status

    Phase.In -> status

    Phase.Post -> BroadcastStatus.Final(status.endsAt)
}
