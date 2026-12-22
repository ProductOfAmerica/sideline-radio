package app.sideline.radio.data.scores

import app.sideline.radio.rules.BEHIND
import app.sideline.radio.rules.LiveEdge
import kotlin.time.Duration
import kotlin.time.Instant

/**
 * How the playback service's player is heard, for the playing game's hold and for what of its game has been heard
 * ([Heard]). Held ([holdSince] set), the game's score, clock, phase and Final are shown as the listener last heard them
 * ([HeldGame]), as they are not hearing it live:
 * - not playing (paused, buffering, reconnecting, failed): held from that moment;
 * - playing a stream with a live window: held behind its edge, released at it, by [LiveEdge] as Jump to live reads it;
 * - playing a radio stream: held while [stalled] is [BEHIND] or more, else live;
 * - another item, none, or a windowed stream ended: released. A radio stream started afresh is a new item to the
 *   player, so its new connection releases a hold however long it took; so does a connection the player opens again
 *   inside the item ([ListenEvent.Connecting]). A resume from buffered audio, or from audio still arriving on the same
 *   connection, keeps its stall, and so its hold.
 *
 * Live, a change still waits until its play has been heard: [earLag] after it arrived.
 */
data class Listening(
    /** The live item's game; null for anything else, which is never held. */
    val game: FeedKey? = null,
    /** Whether its stream has a live window, read by [edge]; else it is a radio stream, read by [stalled]. */
    val window: Boolean = false,
    /** Since when it has not been playing; null while it plays. */
    val notPlayingSince: Instant? = null,
    /**
     * Whether it has played since its connection began. Before that, not playing is the connection being made: a radio
     * stream sends what is live once it answers, so the wait leaves nothing unheard.
     */
    val played: Boolean = false,
    /** How long it was not playing after it first played, up to [notPlayingSince]: the audio it holds and has not played. */
    val stalled: Duration = Duration.ZERO,
    val edge: LiveEdge = LiveEdge.Unknown,
    val holdSince: Instant? = null,
    /**
     * How far the ear is behind the score feed: the newest audio not yet played, as last measured, and how much later
     * than the feed the station's audio comes. Null while not known: not yet measured since the item, a stop, a new
     * connection or a seek.
     */
    val earLag: Duration? = null,
)

/** What changes [Listening]. Each [at] is when it happened. */
sealed interface ListenEvent {
    /** Another item or none, not playing yet; also a radio stream connected afresh. [game] and [window] as [Listening] has them. */
    data class Item(val game: FeedKey?, val window: Boolean, val at: Instant) : ListenEvent

    data class Playing(val playing: Boolean, val at: Instant) : ListenEvent

    /** The live window's edge as Jump to live reads it (playback's liveEdge). */
    data class Edge(val edge: LiveEdge, val at: Instant) : ListenEvent

    /** The stream ended. With a live window that is its broadcast closing; a radio stream that ends is reconnected. */
    data class Ended(val at: Instant) : ListenEvent

    /**
     * The player opened the item's stream again, inside the item. A radio stream is opened from its start, which is
     * what is live, so what it plays next is as a fresh item's first play.
     */
    data class Connecting(val at: Instant) : ListenEvent

    /** How far the ear is behind the score feed, as [Listening.earLag] has it. No hold rule reads it. */
    data class EarLag(val lag: Duration?, val at: Instant) : ListenEvent
}

fun Listening.after(event: ListenEvent): Listening = when (event) {
    is ListenEvent.Item -> Listening(game = event.game, window = event.window, notPlayingSince = event.at).holding(event.at)
    is ListenEvent.Playing -> playingAfter(event)
    is ListenEvent.Edge -> copy(edge = event.edge).holding(event.at)
    is ListenEvent.Ended -> if (window) copy(game = null).holding(event.at) else this
    is ListenEvent.Connecting -> copy(played = false, stalled = Duration.ZERO, earLag = null).holding(event.at)
    is ListenEvent.EarLag -> copy(earLag = event.lag)
}

/** [this] after the player started or stopped playing: a stop that lasted adds to [Listening.stalled] once it plays again. */
private fun Listening.playingAfter(event: ListenEvent.Playing): Listening = if (event.playing) {
    val stop = if (played) (event.at - (notPlayingSince ?: event.at)) else Duration.ZERO
    copy(stalled = stalled + stop, notPlayingSince = null, played = true).holding(event.at)
} else {
    copy(notPlayingSince = notPlayingSince ?: event.at, earLag = null).holding(event.at)
}

/** Held from [at] if it should be and is not yet; released if it should not be. */
private fun Listening.holding(at: Instant): Listening {
    val hold = game != null && when {
        notPlayingSince != null -> true

        window -> when (edge) {
            LiveEdge.AtEdge -> false

            LiveEdge.Behind -> true

            // Not read yet: as it was.
            LiveEdge.Unknown -> holdSince != null
        }

        else -> stalled >= BEHIND
    }
    return copy(holdSince = if (hold) holdSince ?: at else null)
}
