package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.held
import app.sideline.radio.rules.Load
import kotlin.time.Instant

/**
 * [this] with [snapshot], read in at process start, or none: today's copy in the catalog ([restoredWith]), the
 * reminders' known broadcasts, the widget's next redraw and the games it last drew, the followed games, and what is kept
 * from then on. Only the first read counts: what is kept may have been written over since.
 */
internal fun CoreState.restored(snapshot: Snapshot?): CoreState {
    if (this.snapshot != null) return this
    val read = snapshot ?: Snapshot()
    return copy(
        catalog = catalog.restoredWith(read.today, now),
        snapshot = read,
        reminders = reminders.copy(known = read.starred),
        widget = widget.copy(redrawAt = read.widget.redrawAt, kept = read.widget.drawn),
        scoreCards = scoreCards.restored(read.followedGames),
    )
}

/**
 * [this] turn with a [CoreStep.Persist] when what is kept on this device is to change since [before]: today's list
 * answered, the reminders' known broadcasts changed, the board's scores moved ([movedFrom]), the games the widget
 * keeps moved ([written]), or the followed games changed. Never before the snapshot is read in, so that a write cannot replace it unread, and never for
 * the copy read in, which is kept already. A write takes the board's scores as they are then ([lastScores]), and keeps
 * those it has for the topics the board holds none of; and the widget's games and next redraw as they are then, the
 * redraw alone writing nothing, as it moves at each change of a score the widget shows.
 */
internal fun CoreTurn.persisted(before: CoreState): CoreTurn {
    val kept = state.snapshot ?: return this
    val today = state.catalog.today.keptOver(kept.today)
    val starred = state.reminders.known ?: kept.starred
    val widget = state.widget
    val widgetMoved = widget.kept !== kept.widget.drawn && widget.kept.written() != kept.widget.drawn.written()
    val followed = state.scoreCards.games
    val moved = today !== kept.today || starred !== kept.starred || state.board.movedFrom(before.board) || widgetMoved || followed !== kept.followedGames
    val snapshot = if (moved) {
        Snapshot(today = today, scores = kept.scores + state.board.lastScores(state.now), starred = starred, widget = KeptWidget(widget.redrawAt, widget.kept), followedGames = followed)
    } else {
        kept
    }
    return if (snapshot == kept) this else CoreTurn(state.copy(snapshot = snapshot), steps + CoreStep.Persist(snapshot))
}

/** Today's list as it is to be kept in place of [kept]: the last answer, whole, as of when it was answered; [kept] while the list holds no newer one. */
private fun Listing<List<ContentItem>>.keptOver(kept: KeptToday?): KeptToday? {
    val answered = (load as? Load.Loaded)?.value ?: return kept
    val at = asOf ?: return kept
    // A copy read in holds the time it was answered, which is the kept one's.
    return if (at == kept?.savedAt) kept else KeptToday(answered, at)
}

/**
 * Whether this board's scores differ from [before]'s in more than the games' scores and clocks: a topic followed,
 * let go or lost, or a game on one starting or ending. A score alone writes nothing, so that a busy evening does not
 * write the snapshot at each basket; the next write takes it.
 */
private fun Board.movedFrom(before: Board): Boolean = topics !== before.topics && (topics.keys != before.topics.keys || topics.any { (topic, state) -> state.movedFrom(before.topics.getValue(topic)) })

private fun TopicState.movedFrom(before: TopicState): Boolean {
    if (this !is TopicState.Current || before !is TopicState.Current) return this != before
    val eventsMoved = events.size != before.events.size || events.indices.any { at -> events[at].uid != before.events[at].uid || events[at].phase != before.events[at].phase }
    return events !== before.events && eventsMoved
}

/** The games each topic of this board holds, by topic: a current topic's as at [now], a stale one's as when last current. */
private fun Board.lastScores(now: Instant): Map<String, LastSeen> = topics.mapNotNull { (topic, state) -> state.held()?.let { (events, at) -> topic to LastSeen(events, at ?: now) } }.toMap()
