package app.sideline.radio.core

import app.sideline.radio.data.scores.DemandEvent
import app.sideline.radio.data.scores.SocketEvent
import app.sideline.radio.data.scores.SocketStep
import app.sideline.radio.data.scores.after
import app.sideline.radio.data.scores.board
import app.sideline.radio.data.scores.lingerEnds
import app.sideline.radio.data.scores.silentAt
import app.sideline.radio.data.scores.topics
import app.sideline.radio.time.hasPassed
import kotlin.time.Instant

/** The times, at most, the topics wanted are worked out in a turn: letting a topic go can make the board want it again once, as a topic let go keeps what it held. */
private const val MAX_SETTLING_PASSES = 3

/**
 * [event] applied to the live scores. What comes of a try other than the one under way is let go, as it is of a
 * connection already dropped; a socket that opened only after its try was dropped is cancelled, here, the one place
 * that sees it.
 */
internal fun CoreState.after(event: ScoreEvent): CoreTurn = when (event) {
    is ScoreEvent.OnAttempt -> when {
        event.attempt == scores.attempt -> CoreTurn(this).onSocket(event.event)
        event.event is SocketEvent.Opened -> CoreTurn(this, listOf(ScoreStep.Cancel(event.attempt)))
        else -> CoreTurn(this)
    }

    ScoreEvent.NetworkReturned -> CoreTurn(this).onSocket(SocketEvent.NetworkReturned)
}

/**
 * [this] turn with the live scores brought up to it from [before]: at a [woke], each wait that has ended
 * ([Scores.dueAt]); the switch, when it was read; the topics wanted worked out again when what they are read from
 * changed, the board and the hold included, or when they were due to change ([Followed.wants]); and the socket told of
 * any change of the topics to follow, until the board that makes wants no other.
 */
internal fun CoreTurn.scored(before: CoreState, woke: Boolean): CoreTurn {
    val waited = if (woke) waited() else this
    val switched = if (waited.state.choices.switches !== before.choices.switches) waited.switched() else waited
    val scores = switched.state.scores
    val after = switched.state
    val due = woke && scores.wantsChangeAt.hasPassed(after.now)
    val moved = after.followed != before.followed || after.board !== before.board || after.hold != before.hold
    val worthWorkingOut = moved || due
    val wanting = if (scores.demand.scoresOn && worthWorkingOut) switched.wantedAgain() else switched
    return wanting.settled(told = before.scores.demand.topics())
}

/**
 * This turn with the socket told the topics to follow, when they are no longer those it was [told], and the topics
 * wanted worked out again from the board that makes, again while that changes them, [passes] times at most. The socket
 * is always told the last.
 */
private tailrec fun CoreTurn.settled(told: Set<String>, passes: Int = MAX_SETTLING_PASSES): CoreTurn {
    val topics = state.scores.demand.topics()
    if (topics == told) return this
    val board = state.board
    val wanted = onSocket(SocketEvent.Wanted(topics))
    val again = passes > 1 && wanted.state.board !== board && wanted.state.scores.demand.scoresOn
    return if (again) wanted.wantedAgain().settled(topics, passes - 1) else wanted
}

/** This turn with each wait of the live scores that has ended by its time carried on: the try, the silence, the resyncs in the order due, then the linger. */
private fun CoreTurn.waited(): CoreTurn {
    val now = state.now
    val retried = if (state.scores.retryAt.hasPassed(now)) withScores { copy(retryAt = null) }.onSocket(SocketEvent.RetryDue) else this
    val silent = if (retried.state.scores.socket.silentAt().hasPassed(now)) retried.onSocket(SocketEvent.Silent(now)) else retried
    val resyncs = silent.state.scores.resyncAt.entries.filter { (_, at) -> at <= now }.sortedBy { (_, at) -> at }
    val resynced = resyncs.fold(silent) { turn, (topic, _) -> turn.withScores { copy(resyncAt = resyncAt - topic) }.onSocket(SocketEvent.ResyncDue(topic)) }
    val lingerEnds = resynced.state.scores.demand.lingerEnds()
    return if (lingerEnds != null && lingerEnds <= now) resynced.withScores { copy(demand = demand.after(DemandEvent.LingerDue(now))) } else resynced
}

/**
 * This turn with the switch as read. Switched on, what is wanted is worked out first, with scores still off, so that
 * what was wanted before they went off does not linger; switched off, nothing is followed and nothing lingers.
 */
private fun CoreTurn.switched(): CoreTurn {
    val on = state.choices.switches?.scores
    if (on == null || on == state.scores.demand.scoresOn) return this
    val wanting = if (on) wantedAgain() else this
    return wanting.withScores { copy(demand = demand.after(DemandEvent.Switched(on)), wantsChangeAt = wantsChangeAt.takeIf { on }) }
}

/** This turn with the topics the core wants worked out again, from what it follows, the board and the hold at its time. */
private fun CoreTurn.wantedAgain(): CoreTurn {
    val now = state.now
    val wants = state.followed.wants(state.board, now, state.hold)
    return withScores { copy(demand = demand.after(DemandEvent.Want(CORE_WANTER, wants.topics, now)), wantsChangeAt = wants.changesAt) }
}

/** This turn with [event] applied to the socket: its steps for the port, its waits as moments, and the board made again when the socket shows another. */
private fun CoreTurn.onSocket(event: SocketEvent): CoreTurn {
    val scores = state.scores
    val turn = scores.socket.after(event)
    if (turn.socket === scores.socket && turn.steps.isEmpty()) return this
    val taken = turn.steps.fold(ScoresTurn(scores.copy(socket = turn.socket))) { taken, step -> taken.taking(step, state.now) }
    // Made again only when it differs, so that its readers keep sharing what it caches.
    val board = turn.socket.board().takeUnless { board -> board == state.board }
    val after = if (board == null) state.copy(scores = taken.scores) else state.copy(scores = taken.scores, board = board).withHold(before = state.listening)
    return CoreTurn(after, steps + taken.steps)
}

private fun CoreTurn.withScores(change: Scores.() -> Scores): CoreTurn = CoreTurn(state.copy(scores = state.scores.change()), steps)

/** The scores after a turn of the socket, with what the port is to carry out. */
private data class ScoresTurn(val scores: Scores, val steps: List<ScoreStep> = emptyList())

/** [step] of the socket taken at [now]: carried out by the port for the try under way, or a wait kept as the moment it ends. */
private fun ScoresTurn.taking(step: SocketStep, now: Instant): ScoresTurn = when (step) {
    // A retry still due would come during this try, the network having come back before it.
    SocketStep.Connect -> (scores.attempts + 1).let { attempt -> ScoresTurn(scores.copy(attempt = attempt, attempts = attempt, retryAt = null), steps + ScoreStep.Connect(attempt)) }

    is SocketStep.Send -> copy(steps = steps + ScoreStep.Send(checkNotNull(scores.attempt) { "a send with no connection" }, step.text))

    is SocketStep.Fetch -> copy(steps = steps + ScoreStep.Fetch(checkNotNull(scores.attempt) { "a fetch with no connection" }, step.checkpoint))

    // What the connection started ends with it.
    is SocketStep.Drop -> ScoresTurn(
        scores.copy(attempt = null, retryAt = step.retryAfter?.let { wait -> now + wait }, resyncAt = emptyMap()),
        steps + ScoreStep.Drop(scores.attempt, step.reason, step.retryAfter),
    )

    is SocketStep.Resync -> ScoresTurn(scores.copy(resyncAt = scores.resyncAt + (step.topic to now + step.delay)), steps + ScoreStep.Lost(topic = step.topic, reason = step.reason, delay = step.delay))
}
