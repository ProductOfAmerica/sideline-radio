package app.sideline.radio.data.scores

import app.sideline.radio.rules.invalidTransition
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal const val CONNECT = """{"op":"C"}"""

/**
 * No message for this long ends the connection. In 4277 messages over 78 minutes recorded on 2026-12-12 the
 * longest wait between two was 18.6 s; with nothing else to send, the server sent B every 10 s. The C reply's "hbi" is 30.
 */
val SILENCE: Duration = 30.seconds

/** A connection, or a topic's following, that lasted this long ended for a reason of its own: the next try goes at once. */
val STEADY: Duration = 30.seconds

/** The wait before the next try after 0, 1, 2, 3, then 4 or more unsteady ends in a row; the stream's own reconnects wait 2, 4, 8 and 15 s. */
internal val BACKOFF: List<Duration> = listOf(0L, 2L, 4L, 8L, 15L).map { it.seconds }

/**
 * [BACKOFF], then twice as long each time, to 4 minutes. One event of a shape the app does not know leaves the whole
 * checkpoint unread, and the next is as likely to hold it, so the fetches fall off: 22 in a topic's first hour, then
 * 15 an hour, where [BACKOFF] alone fetches 243, then 240. The last wait is the longest a topic whose checkpoint reads
 * again (each H names a newer one) waits to be current.
 */
internal val UNREAD: List<Duration> = BACKOFF + listOf(30L, 60L, 120L, 240L).map { it.seconds }

/** Tries in a row that fail to connect before Live says so: one or two are a blip. */
internal const val CONNECTS_BEFORE_NOTICE = 3

// One connection carries every topic wanted, as the socket was built for (measured 2026-12-12): a topic is
// added with S and dropped with U, after which nothing more comes for it; message ids run per topic, so
// each topic's place is checked on its own (TopicPhase.kt); and S for a topic already subscribed sends its
// H again, at the newest checkpoint, then the R frames from there to now, which is how one topic finds its
// place again without the others losing theirs. A host reply's token opened no new connection a minute
// after it was given, so every connection asks for a new one.

/** ESPN's socket as the app follows it: the one connection, and each topic wanted on it. Changed only by [after]. */
data class ScoreSocket(
    val link: Link = Link.Idle,
    val topics: Map<String, TopicPhase> = emptyMap(),
    /** Tries in a row that ended before the server answered C. */
    val failedConnects: Int = 0,
    /** Connections in a row that ended before they had been open for [STEADY]: the next wait is chosen by it. */
    val unsteady: Int = 0,
    /** What each topic let go held while current, shown as stale until it is wanted again and current: a final the feed gave stays. */
    val kept: Map<String, LastSeen> = emptyMap(),
)

/** Where the connection stands. */
sealed interface Link {
    /** None, and none wanted. */
    data object Idle : Link

    /** None: the next try waits for [SocketEvent.RetryDue]. */
    data object Waiting : Link

    /** Asking for a host and opening the socket. OkHttp's timeouts bound it. */
    data object Connecting : Link

    /** Open since [since], with the session [sid] once the server answered C, last heard from at [heardAt]. */
    data class Open(val sid: String?, val since: Instant, val heardAt: Instant) : Link
}

/** What changes the [ScoreSocket]. Each [at] is when it happened. */
sealed interface SocketEvent {
    /** The topics something wants now. */
    data class Wanted(val topics: Set<String>) : SocketEvent

    data class Opened(val at: Instant) : SocketEvent

    data class Arrived(val frame: Frame, val at: Instant) : SocketEvent

    data class CheckpointRead(val checkpoint: Frame.Checkpoint, val snapshot: String, val at: Instant) : SocketEvent

    data class CheckpointFailed(val checkpoint: Frame.Checkpoint, val reason: String, val at: Instant) : SocketEvent

    /** No host to be had, or the socket failed or the server closed it. */
    data class Ended(val reason: String, val at: Instant) : SocketEvent

    /** The time [ScoreSocket.silentAt] gave came. */
    data class Silent(val at: Instant) : SocketEvent

    data object RetryDue : SocketEvent

    data class ResyncDue(val topic: String) : SocketEvent

    /** The device has a network for apps again (ConnectivityManager's default network became available). */
    data object NetworkReturned : SocketEvent
}

/** What the connection's owner does for a turn. */
sealed interface SocketStep {
    /** Asks for a host and opens a socket to it. */
    data object Connect : SocketStep

    data class Send(val text: String) : SocketStep

    data class Fetch(val checkpoint: Frame.Checkpoint) : SocketStep

    /** Closes the socket and forgets what it started; then, unless [retryAfter] is null, [SocketEvent.RetryDue] after it. */
    data class Drop(val reason: String, val retryAfter: Duration?) : SocketStep

    /** [SocketEvent.ResyncDue] for [topic] after [delay]. */
    data class Resync(val topic: String, val reason: String, val delay: Duration) : SocketStep
}

data class SocketTurn(val socket: ScoreSocket, val steps: List<SocketStep> = emptyList())

/** The one place the [ScoreSocket] changes, with what its owner does for it. */
fun ScoreSocket.after(event: SocketEvent): SocketTurn = when (event) {
    is SocketEvent.Wanted -> wanted(event.topics)

    is SocketEvent.Opened -> if (link == Link.Connecting) {
        SocketTurn(copy(link = Link.Open(sid = null, since = event.at, heardAt = event.at)), listOf(SocketStep.Send(CONNECT)))
    } else {
        invalidTransition(link, event)
    }

    is SocketEvent.Arrived -> arrived(event.frame, event.at)

    is SocketEvent.CheckpointRead -> fetched(event.checkpoint, event.at) { startAt(event.checkpoint, event.snapshot) }

    is SocketEvent.CheckpointFailed -> fetched(event.checkpoint, event.at) { FeedStep.Lost(event.reason) }

    is SocketEvent.Ended -> ended(event.reason, event.at)

    is SocketEvent.Silent -> {
        val open = link as? Link.Open ?: invalidTransition(link, event)
        // A message may have come after the watchdog was set.
        if (event.at < open.heardAt + SILENCE) SocketTurn(this) else ended("no message for ${SILENCE.inWholeSeconds} s", event.at)
    }

    // One set before the connection was dropped for want of a topic, or before the network came back.
    SocketEvent.RetryDue -> connectNow()

    is SocketEvent.ResyncDue -> resyncDue(event.topic)

    // A wait counted up while there was no network would only delay the first try that can work, so the ends
    // in a row are counted afresh, as they were for want of a network, and a try waited for starts now. A try
    // under way, or a connection open, is left to end or go on by itself.
    SocketEvent.NetworkReturned -> copy(unsteady = 0).connectNow()
}

/** The board the rows read. */
fun ScoreSocket.board(): Board = Board(kept.mapValues { (_, last) -> TopicState.Stale(last) } + topics.mapValues { (_, phase) -> phase.shown() }, cannotConnect = failedConnects >= CONNECTS_BEFORE_NOTICE)

/** When the open connection is to be ended for silence; null with none open. */
fun ScoreSocket.silentAt(): Instant? = (link as? Link.Open)?.let { it.heardAt + SILENCE }

internal fun ScoreSocket.withTopic(topic: String, phase: TopicPhase): ScoreSocket = copy(topics = topics + (topic to phase))

/** The wait before the next try after [unsteady] ends in a row, connections' or a topic's. */
internal fun waitAfter(unsteady: Int): Duration = BACKOFF[unsteady.coerceAtMost(BACKOFF.lastIndex)]

/** The wait before a topic asks for its checkpoint again, after [failed] in a row that did not read. */
internal fun waitUnread(failed: Int): Duration = UNREAD[failed.coerceAtMost(UNREAD.lastIndex)]

internal fun message(op: TopicOp, sid: String, topic: String): String = JsonObject(mapOf("op" to JsonPrimitive(op.wire), "sid" to JsonPrimitive(sid), "tc" to JsonPrimitive(topic))).toString()

/** The next try, now, if one is waited for. */
private fun ScoreSocket.connectNow(): SocketTurn = if (link == Link.Waiting) SocketTurn(copy(link = Link.Connecting), listOf(SocketStep.Connect)) else SocketTurn(this)

private fun ScoreSocket.wanted(wanted: Set<String>): SocketTurn {
    val added = wanted - topics.keys
    val removed = topics.keys - wanted
    val heardAt = (link as? Link.Open)?.heardAt
    val letGo = kept - added + removed.mapNotNull { topic -> topics.getValue(topic).lastSeen(heardAt)?.let { last -> topic to last } }
    // Counted afresh when something is wanted again.
    if (wanted.isEmpty()) return if (link == Link.Idle) SocketTurn(ScoreSocket(kept = letGo)) else SocketTurn(ScoreSocket(kept = letGo), listOf(SocketStep.Drop("no topic wanted", retryAfter = null)))
    val following = topics.filterKeys { it in wanted } + added.associateWith { topic -> TopicPhase.Subscribing(last = kept[topic], resyncs = 0, unread = 0) }
    val sid = (link as? Link.Open)?.sid
    return when {
        link == Link.Idle -> SocketTurn(copy(link = Link.Connecting, topics = following, kept = letGo), listOf(SocketStep.Connect))

        sid != null -> SocketTurn(
            copy(topics = following, kept = letGo),
            added.map { topic -> SocketStep.Send(message(TopicOp.Subscribe, sid = sid, topic = topic)) } + removed.map { topic -> SocketStep.Send(message(TopicOp.Unsubscribe, sid = sid, topic = topic)) },
        )

        // Subscribed all at once when the session opens.
        else -> SocketTurn(copy(topics = following, kept = letGo))
    }
}

private fun ScoreSocket.arrived(frame: Frame, at: Instant): SocketTurn {
    val open = link as? Link.Open ?: invalidTransition(link, frame)
    val heard = copy(link = open.copy(heardAt = at))
    return when (frame) {
        is Frame.Connected -> if (open.sid == null) {
            SocketTurn(heard.copy(link = open.copy(sid = frame.sid, heardAt = at), failedConnects = 0), topics.keys.map { topic -> SocketStep.Send(message(TopicOp.Subscribe, sid = frame.sid, topic = topic)) })
        } else {
            ended("a second C", at)
        }

        is Frame.Subscribed, is Frame.Unsubscribed, Frame.Heartbeat -> SocketTurn(heard)

        is Frame.Refused -> if (frame.topic in topics) SocketTurn(heard.withTopic(frame.topic, TopicPhase.Refused(frame.reason))) else SocketTurn(heard)

        is Frame.Checkpoint -> heard.checkpoint(frame, at, lastHeard = open.heardAt)

        is Frame.Numbered -> heard.numbered(frame, at)

        // Of no topic that can be told: none can be trusted.
        is Frame.Unreadable -> ended(frame.reason, at)
    }
}

/** The connection ended: every topic waits for its H on the next, showing what it held. */
private fun ScoreSocket.ended(reason: String, at: Instant): SocketTurn {
    val open = link as? Link.Open
    if (open == null && link != Link.Connecting) invalidTransition(link, reason)
    val steady = open != null && (at - open.since) >= STEADY
    val unsteady = if (steady) 0 else unsteady + 1
    // Before the socket opened, no topic got past Subscribing. A run of checkpoints that do not read goes on.
    val waiting = if (open == null) {
        topics
    } else {
        topics.mapValues { (_, phase) -> TopicPhase.Subscribing(phase.lastSeen(open.heardAt), resyncs = 0, phase.unread()) }
    }
    return SocketTurn(
        copy(link = Link.Waiting, topics = waiting, failedConnects = if (open?.sid != null) 0 else failedConnects + 1, unsteady = unsteady),
        listOf(SocketStep.Drop(reason, retryAfter = waitAfter(unsteady))),
    )
}
