package app.sideline.radio.playback

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.loadedFacts
import app.sideline.radio.data.scores.ListenEvent
import app.sideline.radio.rules.LiveEdge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/**
 * The playing game in the service: tells the [core] how the player is heard ([CoreEvent.Listened]), from which the core
 * holds the game while the listener is behind live ([app.sideline.radio.core.CoreState.hold]). While a game plays it
 * measures, in [scope], how far the ear is behind the newest audio ([EarLagMeter]), and adds how late that audio is
 * ([lateAudio]), so that the core shows each change of the game once it is heard. Its score is the core's
 * ([app.sideline.radio.core.nowPlaying]), and so are its topics, followed while the listener wants it heard
 * ([app.sideline.radio.core.Followed.playing]). The item's game and whether it is live are the facts the core's listening
 * state holds of it ([loadedFacts]). Each event carries the time [clock] gives. A listener on the raw player, as
 * [HistoryWriter] is. Main thread only, [scope]'s too.
 */
internal class PlayingGame(private val core: Core, private val clock: Clock, private val scope: CoroutineScope) : Player.Listener {

    /**
     * The player's loads. A radio stream whose load fails is opened again by the player itself, inside the item, from the
     * stream's start (ProgressiveMediaPeriod.configureRetry), and each attempt is a load started
     * (Loader.LoadTask.execute); a new item comes only once the player fails.
     */
    @OptIn(UnstableApi::class)
    val loads = object : AnalyticsListener {
        override fun onLoadStarted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData, retryCount: Int) {
            // A stream with a live window loads each segment so; its hold reads its edge instead.
            if (!hasLiveWindow) {
                hear(ListenEvent.Connecting(clock.now()))
                forgetLag()
            }
        }
    }

    // What the core's Listening was last told of the item: whether its stream has a live window, and its edge.
    private var hasLiveWindow = false
    private var edge = LiveEdge.Unknown

    /** Whether the item plays a game live: only then is the ear's lag measured. */
    private var hasGame = false
    private val meter = EarLagMeter()

    /** How much later than the score feed the item's newest audio is. */
    private var late = Duration.ZERO
    private var measuring: Job? = null

    /** What the core was last told of the ear's lag. */
    private var lagTold: Duration? = null

    // One pass over each batch, in this order: a new item resets, the lag is measured afresh, and the live edge is read
    // before playing starts or stops.
    override fun onEvents(player: Player, events: Player.Events) {
        val now = clock.now()
        if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
            val item = player.currentMediaItem
            val facts = item?.let { loaded -> core.state.value.loadedFacts(loaded.mediaId) }
            val game = facts?.takeIf { known -> known.isLive }?.feedKey
            hasLiveWindow = item != null && !item.isRadioStream(facts?.isLive == true)
            edge = LiveEdge.Unknown
            hasGame = game != null
            late = lateAudio(item?.localConfiguration?.uri?.host)
            hear(ListenEvent.Item(game, hasLiveWindow, now))
        }
        // Before the edge and playing, so that a hold they release does not go by a lag measured before a seek.
        if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_IS_PLAYING_CHANGED)) measureAfresh(player)
        if (hasLiveWindow) reportEdge(player, now)
        if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) hear(ListenEvent.Playing(player.isPlaying, now))
        if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) && player.playbackState == Player.STATE_ENDED) hear(ListenEvent.Ended(now))
    }

    /** As the service ends: the measuring stops, and the hold goes with it. */
    fun release() {
        measuring?.cancel()
        hear(ListenEvent.Item(game = null, window = false, clock.now()))
    }

    /** For a game: tells the core the lag is not known, and measures it from now on while the stream plays. */
    private fun measureAfresh(player: Player) {
        measuring?.cancel()
        forgetLag()
        if (!hasGame) return
        hear(ListenEvent.EarLag(null, clock.now()))
        if (player.isPlaying) measuring = scope.launch { measure(player) }
    }

    /** Until cancelled, samples [player] each [EAR_SAMPLE] and tells the core the lag as it changes. */
    private suspend fun measure(player: Player) {
        while (true) {
            delay(EAR_SAMPLE)
            val lag = meter.sample(clock.now(), player.unplayed(hasLiveWindow))?.plus(late)
            if (lag != null && lag != lagTold) {
                lagTold = lag
                hear(ListenEvent.EarLag(lag, clock.now()))
            }
        }
    }

    private fun forgetLag() {
        meter.reset()
        lagTold = null
    }

    /** Tells the core where the live edge is, when the item's stream has one and it changed since the last time. */
    private fun reportEdge(player: Player, now: Instant) {
        val live = player.currentTimeline.takeUnless(Timeline::isEmpty)?.getWindow(player.currentMediaItemIndex, Timeline.Window())
        if (live == null || !live.isLive) return
        val read = liveEdge(
            before = edge,
            position = player.currentPosition.milliseconds,
            defaultPosition = knownTime(live.defaultPositionMs),
            windowLength = knownTime(live.durationMs),
        )
        // Told only as it changes: the same edge again leaves Listening as it was.
        if (read == edge) return
        edge = read
        hear(ListenEvent.Edge(read, now))
    }

    private fun hear(event: ListenEvent) = core.post(CoreEvent.Listened(event))
}

/**
 * The audio the stream has offered and this player has not played: what it holds, or, where [window] says the stream
 * has a live window, what its playlist lists after the playhead if that is more, which counts what is yet to load.
 */
private fun Player.unplayed(window: Boolean): Duration {
    val listed = if (window) knownTime(duration)?.let { end -> end - currentPosition.milliseconds } else null
    return maxOf(totalBufferedDuration.milliseconds, listed ?: Duration.ZERO)
}
