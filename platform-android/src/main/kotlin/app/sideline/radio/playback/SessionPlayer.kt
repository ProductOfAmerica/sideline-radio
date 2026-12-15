package app.sideline.radio.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import app.sideline.radio.core.CoreState
import app.sideline.radio.rules.PlayingScore
import app.sideline.radio.rules.detail
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.StateFlow

/**
 * The player as controllers see it: the app's screens, the notification, a headset, a car.
 *
 * Two differences from the real one. Every command tells [Reconnector] that the listener
 * acted. And a radio stream (live, with nothing to rewind to) is always started on a new
 * connection instead of from what an old one left behind:
 * - resuming after a pause would otherwise play out the stale buffer first;
 * - a source the far end once closed remembers a length, and the player stops again when
 *   playback passes it.
 *
 * Whether the item is live is a fact the core's listening state, [state], holds of it ([isLive]).
 */
@OptIn(UnstableApi::class)
internal class SessionPlayer(player: Player, private val reconnector: Reconnector, private val state: StateFlow<CoreState>) : ForwardingSimpleBasePlayer(player) {

    /** The playing game's score and the item it is for, as [show] last gave it. */
    private var score: Pair<String, PlayingScore>? = null

    override fun getState(): State {
        val state = super.getState()
        // Only for the item it is for: a new item's first state comes before the service hears of it.
        val shown = score?.takeIf { (mediaId, _) -> mediaId == player.currentMediaItem?.mediaId }?.second ?: return state
        val metadata = state.currentMetadata.buildUpon()
            .setTitle(shown.title)
            .setArtist(shown.detail)
            .build()
        return state.buildUpon().setPlaylist(state.timeline, state.currentTracks, metadata).build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        reconnector.listenerActed()
        if (playWhenReady) freshIfStale()
        return super.handleSetPlayWhenReady(playWhenReady)
    }

    override fun handlePrepare(): ListenableFuture<*> {
        reconnector.listenerActed()
        val item = player.currentMediaItem
        if (item != null && isRadio(item) && player.playbackState == STATE_IDLE) player.setMediaItem(item)
        return super.handlePrepare()
    }

    override fun handleStop(): ListenableFuture<*> {
        reconnector.listenerActed()
        return super.handleStop()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (seekCommand == COMMAND_SEEK_BACK || seekCommand == COMMAND_SEEK_FORWARD || seekCommand == COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) {
            reconnector.listenerActed()
        }
        val item = player.currentMediaItem
        return when {
            item != null && isRadio(item) && isCurrentItem(mediaItemIndex) -> {
                // For radio, the live edge is a new connection.
                player.setMediaItem(item)
                player.prepare()
                Futures.immediateVoidFuture()
            }

            seekCommand == COMMAND_SEEK_FORWARD && passesLiveEdge(isLive = item != null && state.value.isLive(item)) -> {
                player.seekToDefaultPosition()
                Futures.immediateVoidFuture()
            }

            else -> super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        }
    }

    /**
     * Puts [score] of the item [mediaId] in the player's current metadata (not the item's), where the notification, the
     * lock screen and a car read it; null takes it out. Main thread only.
     */
    fun show(mediaId: String?, score: PlayingScore?) {
        this.score = mediaId?.let { id -> score?.let { shown -> id to shown } }
        invalidateState()
    }

    private fun isRadio(item: MediaItem): Boolean = item.isRadioStream(state.value.isLive(item))

    // Controllers that address the current item by its index, as a car's queue does, mean the same thing.
    private fun isCurrentItem(mediaItemIndex: Int): Boolean = mediaItemIndex != C.INDEX_UNSET && mediaItemIndex == player.currentMediaItemIndex

    /** Whether a seek forward from here would pass the live edge of a live item. */
    private fun passesLiveEdge(isLive: Boolean): Boolean {
        val timeline = player.currentTimeline
        val defaultPositionMs = if (timeline.isEmpty) {
            C.TIME_UNSET
        } else {
            timeline.getWindow(player.currentMediaItemIndex, Timeline.Window()).defaultPositionMs
        }
        return clampsLiveSeekForward(isLive = isLive, positionMs = player.currentPosition, incrementMs = player.seekForwardIncrement, defaultPositionMs = defaultPositionMs)
    }

    /** A paused or ended radio stream holds only old audio. */
    private fun freshIfStale() {
        val item = player.currentMediaItem ?: return
        val stale = player.playbackState == STATE_ENDED || (player.playbackState == STATE_READY && !player.playWhenReady)
        if (isRadio(item) && stale) {
            player.setMediaItem(item)
            player.prepare()
        }
    }
}

/**
 * Whether stepping forward by [incrementMs] from [positionMs] on a live window reaches or passes its
 * [defaultPositionMs] (Media3's target live offset), so that a forward step lands cleanly on the live
 * edge rather than seeking into unbuffered segments ahead of it.
 */
internal fun clampsLiveSeekForward(
    isLive: Boolean,
    positionMs: Long,
    incrementMs: Long,
    defaultPositionMs: Long,
): Boolean = isLive && defaultPositionMs != C.TIME_UNSET && positionMs + incrementMs >= defaultPositionMs
