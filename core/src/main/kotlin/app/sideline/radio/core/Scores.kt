package app.sideline.radio.core

import app.sideline.radio.data.scores.Demand
import app.sideline.radio.data.scores.Frame
import app.sideline.radio.data.scores.ScoreSocket
import app.sideline.radio.data.scores.SocketEvent
import app.sideline.radio.data.scores.lingerEnds
import app.sideline.radio.data.scores.silentAt
import kotlin.time.Duration
import kotlin.time.Instant

/** The one wanter of the [Scores.demand]: the core, for every surface on screen and the game played live ([CoreState.followed]). */
internal const val CORE_WANTER = 1

/**
 * The live scores as the core follows them ([CoreState.scores]): ESPN's socket ([ScoreSocket.after]) and what is wanted
 * of it ([Demand.after]), the tries to connect by number, and each wait as the moment it ends, which the one wake
 * ([CoreStep.WakeAt]) comes at ([dueAt]).
 */
data class Scores(
    val socket: ScoreSocket = ScoreSocket(),
    /** Off until the switch is read. The core is its one wanter ([CORE_WANTER]). */
    val demand: Demand = Demand(scoresOn = false),
    /** The number of the try under way or open; null with none. What comes of any other is let go. */
    val attempt: Int? = null,
    /** The tries made in this process: the next is numbered one more. */
    val attempts: Int = 0,
    /** When the next try is due, after a connection ended ([SocketEvent.RetryDue]); null with none waited for. */
    val retryAt: Instant? = null,
    /** When each topic that lost its place on the connection open now subscribes again ([SocketEvent.ResyncDue]). */
    val resyncAt: Map<String, Instant> = emptyMap(),
    /** When the topics wanted next change with nothing else changing ([app.sideline.radio.data.scores.Wants.changesAt]); null for never, and while scores are off. */
    val wantsChangeAt: Instant? = null,
)

/** The next moment a wait of the live scores ends: the connection's silence, a try, a topic's resync, a linger or a change of what is wanted. */
internal fun Scores.dueAt(): Instant? = (listOfNotNull(socket.silentAt(), retryAt, demand.lingerEnds(), wantsChangeAt.takeIf { demand.scoresOn }) + resyncAt.values).minOrNull()

/** What the score socket's port tells the core, through [ScoreLink]. */
sealed interface ScoreEvent : CoreEvent {
    /**
     * [event] on try [attempt]'s connection: it opened, a message came, it ended, or a checkpoint fetched for it was read
     * or failed ([SocketEvent.Opened], [SocketEvent.Arrived], [SocketEvent.Ended], [SocketEvent.CheckpointRead],
     * [SocketEvent.CheckpointFailed]).
     */
    data class OnAttempt(val attempt: Int, val event: SocketEvent) : ScoreEvent

    /** The device has a network for apps again (ConnectivityManager's default network became available). */
    data object NetworkReturned : ScoreEvent
}

/** What the score socket's port carries out for the core ([ScoreLink]). Never waits on the clock: the core wakes for that. */
sealed interface ScoreStep : CoreStep {
    /** Ask for a host and open a socket to it, as try [attempt], and post what comes of it as [ScoreEvent.OnAttempt]s. */
    data class Connect(val attempt: Int) : ScoreStep

    /** Send [text] on the socket try [attempt] opened. */
    data class Send(val attempt: Int, val text: String) : ScoreStep

    /** Fetch [checkpoint] for try [attempt], and post it read or failed. */
    data class Fetch(val attempt: Int, val checkpoint: Frame.Checkpoint) : ScoreStep

    /**
     * Let try [attempt] go, and all it started (none when null): its socket closed as the protocol asks when no try
     * follows ([retryAfter] null), else cancelled at once. [reason] says why; the next try waits [retryAfter].
     */
    data class Drop(val attempt: Int?, val reason: String, val retryAfter: Duration?) : ScoreStep

    /** Cancel the socket try [attempt] opened after it was dropped. */
    data class Cancel(val attempt: Int) : ScoreStep

    /** [topic] lost its place for [reason], and subscribes again in [delay]: nothing to carry out, as the core wakes for it, but to tell of it. */
    data class Lost(val topic: String, val reason: String, val delay: Duration) : ScoreStep
}
