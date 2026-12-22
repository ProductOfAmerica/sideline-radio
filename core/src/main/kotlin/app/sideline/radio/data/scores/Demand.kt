package app.sideline.radio.data.scores

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * How long a topic is still followed once nothing wants it, so that a screen made again (a rotation, which
 * the app does not handle itself) does not drop the connection and open another. Rotating Live left 0.19 to
 * 0.31 s between one follower ending and the next starting on a debug build, 0.05 to 0.07 s on release (8
 * rotations each, measured 2026-12-12); 5 s leaves room for a slower phone, and an idle connection held that
 * long costs little.
 */
val LINGER: Duration = 5.seconds

/** The topics a screen's rows want followed at a moment, and [changesAt], when that next changes with nothing else changing. */
data class Wants(val topics: Set<String>, val changesAt: Instant?)

/**
 * The topics these rows (as [app.sideline.radio.data.present] makes them with no board) want followed at [now], by what the [board] holds with the playing game's [hold]. A game wants its
 * sport's topics while it is due or on air and the feed's final is not on the board: before then nothing can change
 * it, and after it nothing will. A game is due from [START_WINDOW] before its start, the earliest a game in the feed can
 * start and still be the one its key names ([matchIn]). This covers a game over with no result from Varsity Network
 * yet, which shows on air until it posts one: its topic is wanted until the board holds it current, then the
 * game's final is on the board and stays there once its topic is let go ([ScoreSocket.kept]), or it is in play and
 * still wanted. A topic that held no such game while current, since the game was due, has nothing to wait for: of
 * a sport with two topics, the one its game is not on is let go once current.
 * The game-time service ([keepsGameTime]) wants topics too.
 */
fun List<Matchup>.wants(board: Board, now: Instant, hold: HeldGame? = null): Wants {
    val topics = mutableSetOf<String>()
    for (row in this) {
        val key = row.feedKey ?: continue
        // A row of a sport whose topics are all wanted already adds none.
        if (!topics.containsAll(topicsOf(key.sport))) topics += key.wanted(row.dueAt(key), board, now, hold)
    }
    val changesAt = mapNotNull { row -> row.feedKey?.let(row::dueAt)?.takeIf { due -> due > now } }.minOrNull()
    return Wants(topics, changesAt)
}

/** Whether the feed was heard since this game was due and has no such game; false while a topic of it waits, is refused or was never read. */
fun FeedKey.isMissing(board: Board, hold: HeldGame?): Boolean = scoreOn(board, hold) == null && topicsOf(sport).all { topic -> board.lacks(topic, this, since = start - START_WINDOW) }

/** The topics this game wants at [now] while the media service plays it live ([app.sideline.radio.core.Followed.playing]): as its row wants them, open. */
fun FeedKey.wants(board: Board, now: Instant, hold: HeldGame? = null): Wants {
    val due = start - START_WINDOW
    return Wants(wanted(due, board, now, hold).toSet(), changesAt = due.takeIf { it > now })
}

/**
 * Whether the game-time service runs for the widget's [rows] (as [app.sideline.radio.data.present] makes them with no board) at [now]: while they want a
 * topic ([wants], with the [board] and the playing game's [hold]), so while a game is due or in play and its final is not on the board. A game called off or
 * postponed, which the feed leaves out, or one it does not hold, is let go once its topic is current without it;
 * one whose topic never gets there (refused, or no connection) is let go at its broadcast's end.
 */
fun List<Matchup>.keepsGameTime(board: Board, now: Instant, hold: HeldGame? = null): Boolean = any { row ->
    val notEndedBy = row.endsAt().let { ends -> ends == null || ends > now }
    val wantsTopics = row.feedKey?.let { key -> key.wanted(row.dueAt(key), board, now, hold).isNotEmpty() } == true
    notEndedBy && wantsTopics
}

/**
 * Who wants which topics: each wanter's own, and those let go in the last [LINGER], kept until it ends. [scoresOn]
 * is the setting: off, nothing is followed, whatever is wanted, and nothing lingers.
 */
data class Demand(val scoresOn: Boolean, val wanters: Map<Int, Set<String>> = emptyMap(), val lingering: Map<String, Instant> = emptyMap())

/** What changes the [Demand]. Each [at] is when it happened. */
sealed interface DemandEvent {
    /** [wanter] wants [topics] now, none of the others it wanted. */
    data class Want(val wanter: Int, val topics: Set<String>, val at: Instant) : DemandEvent

    /** [wanter] wants nothing more. */
    data class End(val wanter: Int, val at: Instant) : DemandEvent

    /** The time [lingerEnds] gave came. */
    data class LingerDue(val at: Instant) : DemandEvent

    /** The setting read [on], whether or not it changed. Off lets go of every lingering topic at once. */
    data class Switched(val on: Boolean) : DemandEvent
}

fun Demand.after(event: DemandEvent): Demand = when (event) {
    is DemandEvent.Want -> wantedBy(wanters + (event.wanter to event.topics), event.at)
    is DemandEvent.End -> wantedBy(wanters - event.wanter, event.at)
    is DemandEvent.LingerDue -> copy(lingering = lingering.filterValues { ends -> ends > event.at })
    is DemandEvent.Switched -> copy(scoresOn = event.on, lingering = lingering.takeIf { event.on }.orEmpty())
}

/** The topics to follow: those wanted, and those lingering; none with scores off. */
fun Demand.topics(): Set<String> = if (scoresOn) wanters.values.flatten().toSet() + lingering.keys else emptySet()

/** When the next lingering topic is let go; null with none. */
fun Demand.lingerEnds(): Instant? = lingering.values.minOrNull()

/**
 * A topic no wanter wants any more lingers from [at]; one wanted again stops lingering. With scores off none
 * lingers, as none is followed: switching them on then follows only what is wanted.
 */
private fun Demand.wantedBy(wanters: Map<Int, Set<String>>, at: Instant): Demand {
    val wanted = wanters.values.flatten().toSet()
    val letGo = if (scoresOn) this.wanters.values.flatten().toSet() - wanted - lingering.keys else emptySet()
    return copy(wanters = wanters, lingering = lingering.filterKeys { topic -> topic !in wanted } + letGo.associateWith { at + LINGER })
}

/**
 * The topics of this game's sport a broadcast of it, open from [dueAt] (null for one not open), wants at [now]: none
 * once the board shows it over, as a row of it on air would read it, the [hold] included.
 */
private fun FeedKey.wanted(dueAt: Instant?, board: Board, now: Instant, hold: HeldGame?): List<String> {
    val due = dueAt?.takeIf { due -> now >= due }
    return if (due == null || scoreOn(board, hold)?.state == ScoreState.Final) emptyList() else topicsOf(sport).filterNot { topic -> board.lacks(topic, this, since = due) }
}

/** When this broadcast ends, if it is one the feed can change ([dueAt]) and the API gives an end. */
private fun Matchup.endsAt(): Instant? = when (val status = status) {
    is BroadcastStatus.Pregame -> status.endsAt
    is BroadcastStatus.OnAir -> status.endsAt
    is BroadcastStatus.StartsAt, is BroadcastStatus.Final, is BroadcastStatus.Untimed, is BroadcastStatus.Replay -> null
}

/** When this broadcast's game, [key]'s, is due if the broadcast is open: null for any other, which the feed does not change. */
private fun Matchup.dueAt(key: FeedKey): Instant? = when (status) {
    is BroadcastStatus.Pregame, is BroadcastStatus.OnAir -> key.start - START_WINDOW
    is BroadcastStatus.StartsAt, is BroadcastStatus.Final, is BroadcastStatus.Untimed, is BroadcastStatus.Replay -> null
}

/** Whether [topic] was current, at or after [since], without [key]'s game: the feed has no such game. */
private fun Board.lacks(topic: String, key: FeedKey, since: Instant): Boolean = when (val state = topics[topic]) {
    is TopicState.Current -> key.matchIn(gamesOn(topic)) == null
    is TopicState.Stale -> state.last.at >= since && key.matchIn(gamesOn(topic)) == null
    TopicState.Waiting, is TopicState.Missing, null -> false
}
