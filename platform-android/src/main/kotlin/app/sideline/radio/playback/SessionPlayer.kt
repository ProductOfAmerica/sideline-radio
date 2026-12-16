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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

// The seeks a listener makes, as against the ones the player makes of itself.
private val LISTENER_SEEKS = setOf(Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)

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
 * Whether the item is live is a fact the core's listening state, [state], holds of it ([isLive]); so is the zone a
 * score's time is written in.
 */
@OptIn(UnstableApi::class)
internal class SessionPlayer(player: Player, private val reconnector: Reconnector, private val state: StateFlow<CoreState>) : ForwardingSimpleBasePlayer(player) {

    /** The playing game's score and the item it is for, as [show] last gave it. */
    private var shown: ShownScore? = null

    override fun getState(): State {
        val forwarded = super.getState()
        // Only for the item it is for: a new item's first state comes before the service hears of it.
        val score = shown?.takeIf { it.mediaId == player.currentMediaItem?.mediaId }?.score ?: return forwarded
        val metadata = forwarded.currentMetadata.buildUpon()
            .setTitle(score.title)
            .setArtist(score.detail(state.value.zone))
            .build()
        return forwarded.buildUpon().setPlaylist(forwarded.timeline, forwarded.currentTracks, metadata).build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        reconnector.listenerActed()
        if (playWhenReady) freshIfStale()
        return super.handleSetPlayWhenReady(playWhenReady)
    }

    override fun handlePrepare(): ListenableFuture<*> {
        reconnector.listenerActed()
        val item = player.currentMediaItem
        if (item != null && isIdleRadio(item)) player.setMediaItem(item)
        return super.handlePrepare()
    }

    override fun handleStop(): ListenableFuture<*> {
        reconnector.listenerActed()
        return super.handleStop()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (seekCommand in LISTENER_SEEKS) reconnector.listenerActed()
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
     * Puts [score] in the player's current metadata (not the item's) while its item plays, where the notification, the
     * lock screen and a car read it; null takes it out. Main thread only.
     */
    fun show(score: ShownScore?) {
        shown = score
        invalidateState()
    }

    private fun isIdleRadio(item: MediaItem): Boolean = isRadio(item) && player.playbackState == STATE_IDLE

    private fun isRadio(item: MediaItem): Boolean = item.isRadioStream(state.value.isLive(item))

    // Controllers that address the current item by its index, as a car's queue does, mean the same thing.
    private fun isCurrentItem(mediaItemIndex: Int): Boolean = mediaItemIndex != C.INDEX_UNSET && mediaItemIndex == player.currentMediaItemIndex

    /** Whether a seek forward from here would pass the live edge of a live item. */
    private fun passesLiveEdge(isLive: Boolean): Boolean {
        val timeline = player.currentTimeline
        val defaultPosition = if (timeline.isEmpty) {
            null
        } else {
            knownTime(timeline.getWindow(player.currentMediaItemIndex, Timeline.Window()).defaultPositionMs)
        }
        return clampsLiveSeekForward(
            isLive = isLive,
            position = player.currentPosition.milliseconds,
            increment = player.seekForwardIncrement.milliseconds,
            defaultPosition = defaultPosition,
        )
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

/** The [score] of the game the item [mediaId] plays live, as [SessionPlayer.show] takes it. */
internal data class ShownScore(val mediaId: String, val score: PlayingScore)

/**
 * Whether stepping forward by [increment] from [position] on a live window reaches or passes its
 * [defaultPosition] (Media3's target live offset; null when Media3 does not know it), so that a forward
 * step lands cleanly on the live edge rather than seeking into unbuffered segments ahead of it.
 */
internal fun clampsLiveSeekForward(
    isLive: Boolean,
    position: Duration,
    increment: Duration,
    defaultPosition: Duration?,
): Boolean = isLive && defaultPosition != null && position + increment >= defaultPosition
