package app.sideline.radio.data.scores

import app.sideline.radio.sync.AtomicMap
import kotlin.time.Instant

/**
 * What the feed holds now, by topic: what the rows read, with the playing game's hold beside it ([HeldGame]). A topic
 * let go shows what it last held, as stale ([ScoreSocket.kept]).
 */
data class Board(
    val topics: Map<String, TopicState> = emptyMap(),
    /** Enough tries in a row to reach the socket have failed for Live to say so: see [ScoreSocket.board]. */
    val cannotConnect: Boolean = false,
) {
    // Made by the first row that reads them and kept for the rest: each change of the feed is a board that several
    // readers read row by row (see GamesByStart).
    // A cache of what the topics give, which equals and copy leave out on purpose.
    @Suppress("DataClassBodyProperty")
    private val onTopic = AtomicMap<String, GamesByStart>()

    // A cache of what the topics give, which equals and copy leave out on purpose.
    @Suppress("DataClassBodyProperty")
    private val ofSport = AtomicMap<String, SportGames>()

    /** The games [topic] holds now, or held when last current; none while it is waiting or missing. */
    internal fun gamesOn(topic: String): GamesByStart = onTopic.getOrPut(topic) { GamesByStart(topics[topic]?.held()?.first.orEmpty()) }

    /** The games of [sport]'s topics as its rows read them. */
    internal fun gamesOf(sport: String): SportGames = ofSport.getOrPut(sport) { SportGames(this, sport) }
}

/**
 * The playing game as its listener is shown it in place of the board's: [event] of a game of [sport] (the content
 * API's key) as the board had it once, [asOf] when its topic was not current then. With [behind] (behind live, or a
 * change waiting while the lag is not measured) it reads as held; else a later change is still to be heard ([Heard])
 * and it reads as live. Every row whose key names that event shows it, each crew's too. With [hidesResult] those rows
 * also leave out a result Varsity Network has posted. The core keeps it (app.sideline.radio.core.CoreState.hold).
 */
data class HeldGame(val sport: String, val event: FeedEvent, val asOf: Instant? = null, val behind: Boolean = true, val hidesResult: Boolean = behind)

/** One topic of the [Board]. */
sealed interface TopicState {
    /** Nothing held yet: connecting, or waiting for the topic's first checkpoint. */
    data object Waiting : TopicState

    /** The checkpoint and every change since, in order, on a connection still open. */
    data class Current(val events: List<FeedEvent>) : TopicState

    /** The connection ended, the feed lost its place, or the topic was let go: [last] is what it held. */
    data class Stale(val last: LastSeen) : TopicState

    /** The socket has no such topic: it refused the subscription. */
    data class Missing(val reason: String) : TopicState
}

/** The games a topic holds, with when it was last current if it is not now; null while it holds none. */
internal fun TopicState.held(): Pair<List<FeedEvent>, Instant?>? = when (this) {
    is TopicState.Current -> events to null
    is TopicState.Stale -> last.events to last.at
    TopicState.Waiting, is TopicState.Missing -> null
}

/** The games a topic held while current, and [at], the last moment it was heard from while it was. */
data class LastSeen(val events: List<FeedEvent>, val at: Instant)
