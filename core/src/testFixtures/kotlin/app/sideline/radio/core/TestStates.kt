package app.sideline.radio.core

import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.CONNECTS_BEFORE_NOTICE
import app.sideline.radio.data.scores.Feed
import app.sideline.radio.data.scores.HeldGame
import app.sideline.radio.data.scores.ScoreSocket
import app.sideline.radio.data.scores.TopicFeed
import app.sideline.radio.data.scores.TopicPhase
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.time.EPOCH
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/**
 * The core's state at [now] in [zone], its stores read as [starred] and [scores], with [board], the playing game's [hold]
 * (as the core freezes it) and [catalog]: what a test asks a selector with.
 */
fun stateAt(now: Instant, starred: Set<String> = emptySet(), scores: Boolean = true, board: Board = Board(), catalog: Catalog = Catalog(), hold: HeldGame? = null, zone: TimeZone = TimeZone.UTC): CoreState = CoreState(
    now = now,
    zone = zone,
    choices = ListenerChoices(stars = starred, switches = Switches(scores = scores, tipOffReminders = false)),
    board = board,
    hold = hold,
    catalog = catalog,
)

/**
 * The turn at [at] in which the core takes [board] from its live scores: this state with its socket set to show it, as
 * the socket's own events would have left it, then a turn of the socket that changes nothing else (the network coming
 * back with no try waited for).
 */
fun CoreState.boardTurn(board: Board, at: Instant): CoreTurn = reduce(copy(scores = scores.copy(socket = socketShowing(board))), ScoreEvent.NetworkReturned, at)

/** A socket with no connection that shows [board]. */
private fun socketShowing(board: Board): ScoreSocket = ScoreSocket(
    topics = board.topics.mapNotNull { (topic, state) -> phaseShowing(state)?.let { phase -> topic to phase } }.toMap(),
    kept = board.topics.mapNotNull { (topic, state) -> (state as? TopicState.Stale)?.let { stale -> topic to stale.last } }.toMap(),
    failedConnects = if (board.cannotConnect) CONNECTS_BEFORE_NOTICE else 0,
)

/** A topic's phase that shows [state]; none for a topic let go, which the socket keeps apart. */
private fun phaseShowing(state: TopicState): TopicPhase? = when (state) {
    TopicState.Waiting -> TopicPhase.Subscribing(last = null, resyncs = 0, unread = 0)
    is TopicState.Current -> TopicPhase.Following(TopicFeed(Feed(emptyMap()), last = 0), state.events, since = EPOCH, heardAt = EPOCH, resyncs = 0)
    is TopicState.Missing -> TopicPhase.Refused(state.reason)
    is TopicState.Stale -> null
}
