package app.sideline.radio.data.scores

import kotlin.time.Instant

/**
 * Where one wanted topic stands on the connection. [last] is what it held while it was current, if it ever was. Its
 * checkpoints in a row that do not read are counted across connections ([unread]), each waiting longer than the last
 * ([waitUnread]), until one reads.
 */
sealed interface TopicPhase {
    /**
     * Waiting for its H: subscribed, or to be once the session is open. Its changes until then are dropped,
     * since the H's replay carries them.
     */
    data class Subscribing(val last: LastSeen?, val resyncs: Int, val unread: Int) : TopicPhase

    /** It lost its place, and subscribes again at [SocketEvent.ResyncDue]. */
    data class Resyncing(val last: LastSeen?, val resyncs: Int, val unread: Int) : TopicPhase

    /**
     * Its H came and its checkpoint is being fetched. The messages after the H wait in [buffered], in order;
     * the H or the last of them came at [heardAt].
     */
    data class Fetching(val checkpoint: Frame.Checkpoint, val buffered: List<Frame.Numbered>, val heardAt: Instant, val last: LastSeen?, val resyncs: Int, val unread: Int) : TopicPhase

    /** Following [feed], whose games are [events], current since [since]. The last message it applied came at [heardAt]. */
    data class Following(val feed: TopicFeed, val events: List<FeedEvent>, val since: Instant, val heardAt: Instant, val resyncs: Int) : TopicPhase

    /** The server has no such topic. */
    data class Refused(val reason: String) : TopicPhase
}

internal fun TopicPhase.shown(): TopicState = when (this) {
    is TopicPhase.Following -> TopicState.Current(events)
    is TopicPhase.Subscribing -> last?.let(TopicState::Stale) ?: TopicState.Waiting
    is TopicPhase.Resyncing -> last?.let(TopicState::Stale) ?: TopicState.Waiting
    is TopicPhase.Fetching -> last?.let(TopicState::Stale) ?: TopicState.Waiting
    is TopicPhase.Refused -> TopicState.Missing(reason)
}

/** What [this] held while current: a following topic's games as of [heardAt], the open connection's last message. */
// Null only with no connection open, when no topic is following.
@Suppress("CanBeNonNullable")
internal fun TopicPhase.lastSeen(heardAt: Instant?): LastSeen? = when (this) {
    is TopicPhase.Following -> LastSeen(events, checkNotNull(heardAt) { "a topic following with no connection open" })
    is TopicPhase.Subscribing -> last
    is TopicPhase.Resyncing -> last
    is TopicPhase.Fetching -> last
    is TopicPhase.Refused -> null
}

/** A topic's H: its checkpoint is fetched, and what comes meanwhile is kept for after it. */
internal fun ScoreSocket.checkpoint(frame: Frame.Checkpoint, at: Instant, lastHeard: Instant): SocketTurn {
    val phase = topics[frame.topic] ?: return SocketTurn(this)
    return SocketTurn(withTopic(frame.topic, TopicPhase.Fetching(frame, buffered = emptyList(), heardAt = at, last = phase.lastSeen(lastHeard), resyncs = phase.resyncs(), unread = phase.unread())), listOf(SocketStep.Fetch(frame)))
}

internal fun ScoreSocket.numbered(frame: Frame.Numbered, at: Instant): SocketTurn = when (val phase = topics[frame.topic]) {
    is TopicPhase.Following -> when (val step = phase.feed.after(frame)) {
        is FeedStep.Moved -> moved(phase, frame, step.topic, at)
        is FeedStep.Lost -> lose(frame.topic, phase, step.reason, at)
    }

    is TopicPhase.Fetching -> SocketTurn(withTopic(frame.topic, phase.copy(buffered = phase.buffered + frame, heardAt = at)))

    is TopicPhase.Subscribing, is TopicPhase.Resyncing, is TopicPhase.Refused, null -> SocketTurn(this)
}

/** The checkpoint of [checkpoint] as [start] reads it, then every message that came while it was fetched. */
internal fun ScoreSocket.fetched(checkpoint: Frame.Checkpoint, at: Instant, start: () -> FeedStep): SocketTurn {
    val phase = topics[checkpoint.topic]
    // Another H came for it since, or it is no longer wanted.
    if (phase !is TopicPhase.Fetching || phase.checkpoint != checkpoint) return SocketTurn(this)
    val caughtUp = phase.buffered.fold(start()) { step, frame -> if (step is FeedStep.Moved) step.topic.after(frame) else step }

    // Never current this time, so never steady.
    fun failed(reason: String) = resync(checkpoint.topic, phase.last, resyncs = phase.resyncs + 1, unread = phase.unread + 1, reason)
    return when (caughtUp) {
        is FeedStep.Lost -> failed(caughtUp.reason)

        is FeedStep.Moved -> when (val games = caughtUp.topic.feed.read()) {
            is EventsRead.Read -> SocketTurn(withTopic(checkpoint.topic, TopicPhase.Following(caughtUp.topic, games.events, since = at, heardAt = phase.heardAt, resyncs = phase.resyncs)))
            is EventsRead.Unreadable -> failed(games.reason)
        }
    }
}

internal fun ScoreSocket.resyncDue(topic: String): SocketTurn {
    // One set before the connection ended or the topic was let go.
    val phase = topics[topic] as? TopicPhase.Resyncing ?: return SocketTurn(this)
    val sid = checkNotNull((link as? Link.Open)?.sid) { "$topic resyncing with no session" }
    return SocketTurn(withTopic(topic, TopicPhase.Subscribing(phase.last, resyncs = phase.resyncs, unread = phase.unread)), listOf(SocketStep.Send(message(TopicOp.Subscribe, sid = sid, topic = topic))))
}

internal fun TopicPhase.resyncs(): Int = when (this) {
    is TopicPhase.Following -> resyncs
    is TopicPhase.Subscribing -> resyncs
    is TopicPhase.Resyncing -> resyncs
    is TopicPhase.Fetching -> resyncs
    is TopicPhase.Refused -> 0
}

/** Its checkpoints in a row that did not read: none once one has. */
internal fun TopicPhase.unread(): Int = when (this) {
    is TopicPhase.Following -> 0
    is TopicPhase.Subscribing -> unread
    is TopicPhase.Resyncing -> unread
    is TopicPhase.Fetching -> unread
    is TopicPhase.Refused -> 0
}

/** [phase] moved to [feed] by [frame]; its games read again when a change moved it. */
private fun ScoreSocket.moved(phase: TopicPhase.Following, frame: Frame.Numbered, feed: TopicFeed, at: Instant): SocketTurn {
    if (frame !is Frame.Patch) return SocketTurn(withTopic(frame.topic, phase.copy(feed = feed, heardAt = at)))
    return when (val games = feed.feed.read(before = phase.feed.feed, readBefore = phase.events)) {
        is EventsRead.Read -> SocketTurn(withTopic(frame.topic, phase.copy(feed = feed, events = games.events, heardAt = at)))
        is EventsRead.Unreadable -> lose(frame.topic, phase, games.reason, at)
    }
}

/**
 * A topic that was following lost its place at [at]. It shows its games as of the last message it applied:
 * a message missed may have been sent right after it. One that followed for [STEADY] tries again at once.
 */
private fun ScoreSocket.lose(topic: String, phase: TopicPhase.Following, reason: String, at: Instant): SocketTurn {
    val steady = (at - phase.since) >= STEADY
    return resync(topic, LastSeen(phase.events, phase.heardAt), resyncs = if (steady) 0 else phase.resyncs + 1, unread = 0, reason)
}

/** It waits by its checkpoints in a row that did not read while it has any, else by its unsteady tries in a row. */
private fun ScoreSocket.resync(topic: String, last: LastSeen?, resyncs: Int, unread: Int, reason: String): SocketTurn {
    val wait = if (unread > 0) waitUnread(unread) else waitAfter(resyncs)
    return SocketTurn(withTopic(topic, TopicPhase.Resyncing(last, resyncs, unread)), listOf(SocketStep.Resync(topic, reason, wait)))
}
