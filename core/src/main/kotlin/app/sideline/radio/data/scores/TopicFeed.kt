package app.sideline.radio.data.scores

/** A topic's feed as of message [last]: its checkpoint and every message after it, in order. */
data class TopicFeed(val feed: Feed, val last: Long)

/** What a message does to a topic's feed. */
sealed interface FeedStep {
    data class Moved(val topic: TopicFeed) : FeedStep

    /** The feed can no longer be trusted: a message was missed, or one cannot be read or applied. */
    data class Lost(val reason: String) : FeedStep
}

/** The feed starting at [checkpoint], from [snapshot], the body at its URL. */
fun startAt(checkpoint: Frame.Checkpoint, snapshot: String): FeedStep = when (val read = feedOf(snapshot)) {
    is FeedRead.Read -> FeedStep.Moved(TopicFeed(read.feed, last = checkpoint.mid))
    is FeedRead.Unreadable -> FeedStep.Lost(read.reason)
}

// The server numbers a topic's checkpoints, changes and markers in one run, one by one (2026-12-12).

/** After the topic's next message. */
fun TopicFeed.after(frame: Frame.Numbered): FeedStep {
    if (frame.mid != last + 1) return FeedStep.Lost("message ${frame.mid} after $last")
    return when (frame) {
        is Frame.Marker -> FeedStep.Moved(copy(last = frame.mid))
        is Frame.Patch -> after(frame)
    }
}

/** After the topic's next message, one of changes: its mid is already checked. */
private fun TopicFeed.after(frame: Frame.Patch): FeedStep = when (val patches = frame.patches) {
    is Patches.Unreadable -> FeedStep.Lost(patches.reason)

    is Patches.Ops -> when (val change = feed.applied(patches.ops)) {
        is FeedChange.Changed -> FeedStep.Moved(TopicFeed(change.feed, last = frame.mid))
        is FeedChange.Unappliable -> FeedStep.Lost(change.reason)
    }
}
