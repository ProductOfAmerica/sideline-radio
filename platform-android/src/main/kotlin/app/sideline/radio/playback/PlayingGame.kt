package app.sideline.radio.playback

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import app.sideline.radio.core.Core
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.loadedFacts
import app.sideline.radio.data.scores.ListenEvent
import app.sideline.radio.rules.LiveEdge
import kotlin.time.Clock

/**
 * The playing game in the service: tells the [core] how the player is heard ([CoreEvent.Listened]), from which the core
 * holds the game while the listener is behind live ([app.sideline.radio.core.CoreState.hold]). Its score is the core's
 * ([app.sideline.radio.core.nowPlaying]), and so are its topics, followed while the listener wants it heard
 * ([app.sideline.radio.core.Followed.playing]). The item's game and whether it is live are the facts the core's listening
 * state holds of it ([loadedFacts]). A listener on the raw player, as [HistoryWriter] is. Main thread only.
 */
internal class PlayingGame(private val core: Core) : Player.Listener {

    /**
     * The player's loads. A radio stream whose load fails is opened again by the player itself, inside the item, from the
     * stream's start (ProgressiveMediaPeriod.configureRetry), and each attempt is a load started
     * (Loader.LoadTask.execute); a new item comes only once the player fails.
     */
    @OptIn(UnstableApi::class)
    val loads = object : AnalyticsListener {
        override fun onLoadStarted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData, retryCount: Int) {
            // A stream with a live window loads each segment so; its hold reads its edge instead.
            if (!window) hear(ListenEvent.Connecting(Clock.System.now()))
        }
    }

    // What the core's Listening was last told of the item: whether its stream has a live window, and its edge.
    private var window = false
    private var edge = LiveEdge.Unknown

    // One pass over each batch, in this order: a new item resets, the live edge is read before playing starts or stops.
    override fun onEvents(player: Player, events: Player.Events) {
        val now = Clock.System.now()
        if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
            val item = player.currentMediaItem
            val facts = item?.let { loaded -> core.state.value.loadedFacts(loaded.mediaId) }
            val game = facts?.takeIf { known -> known.isLive }?.feedKey
            window = item != null && !item.isRadioStream(facts?.isLive == true)
            edge = LiveEdge.Unknown
            hear(ListenEvent.Item(game, window, now))
        }
        if (window) {
            val live = player.currentTimeline.takeUnless(Timeline::isEmpty)?.getWindow(player.currentMediaItemIndex, Timeline.Window())
            if (live != null && live.isLive) {
                val read = liveEdge(before = edge, positionMs = player.currentPosition, defaultPositionMs = live.defaultPositionMs, durationMs = live.durationMs)
                // Told only as it changes: the same edge again leaves Listening as it was.
                if (read != edge) {
                    edge = read
                    hear(ListenEvent.Edge(read, now))
                }
            }
        }
        if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) hear(ListenEvent.Playing(player.isPlaying, now))
        if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) && player.playbackState == Player.STATE_ENDED) hear(ListenEvent.Ended(now))
    }

    /** As the service ends: the hold goes with it. */
    fun release() = hear(ListenEvent.Item(game = null, window = false, Clock.System.now()))

    private fun hear(event: ListenEvent) = core.post(CoreEvent.Listened(event))
}
