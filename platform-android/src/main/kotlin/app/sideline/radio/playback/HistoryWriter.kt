package app.sideline.radio.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.sideline.radio.core.Clock
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.loadedFacts
import app.sideline.radio.data.ItemPhase
import app.sideline.radio.data.ListeningHistory
import app.sideline.radio.data.PhaseEvent
import app.sideline.radio.data.PlayerSnapshot
import app.sideline.radio.data.after
import app.sideline.radio.data.listenedFrom
import app.sideline.radio.data.liveHeard
import app.sideline.radio.data.seekPlaysAgain
import app.sideline.radio.rules.Playable
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val TICK = 15.seconds

/**
 * Keeps [history]: where the listener is in each replay and episode, and the live broadcast played since. Here in the service, which
 * outlives the activity: the activity lets go of its controller when it stops. What the card draws
 * of an item ([Playable.description]), and whether it is live, are the facts the core's listening
 * state, [state], holds of it ([loadedFacts]): its play intent's. So nothing is fetched here, and
 * the catalog is not asked. An item no play intent put there has none, so it is not recorded.
 *
 * It writes every [TICK] while an item plays, and when it stops playing (a pause included), is
 * sought, ends, is replaced, and when the app's task is removed or the service ends. Whether a
 * moment gives an entry is [listenedFrom]'s to decide, at the time [clock] gives, and whether a live one is kept
 * [liveHeard]'s. Main thread only.
 */
internal class HistoryWriter(private val player: Player, private val history: ListeningHistory, private val state: StateFlow<CoreState>, private val clock: Clock) : Player.Listener {

    /** What the player has, as this follows it: null when it has nothing. */
    private var followed: Followed? = null

    private val handler = Handler(Looper.getMainLooper())

    private val tick: Runnable = object : Runnable {
        override fun run() {
            write()
            handler.postDelayed(this, TICK.inWholeMilliseconds)
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        followed = mediaItem?.let { item ->
            val facts = state.value.loadedFacts(item.mediaId)
            Followed(item.mediaId, facts, ItemPhase.Opening, seekable = false, length = null)
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        val event = when (playbackState) {
            Player.STATE_READY -> PhaseEvent.Ready
            Player.STATE_ENDED -> PhaseEvent.Ended
            else -> null
        }
        if (event != null) followed = followed?.run { copy(phase = phase.after(event)) }
        // A stop too: it leaves the player idle where the listener was.
        write()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        handler.removeCallbacks(tick)
        if (isPlaying) handler.postDelayed(tick, TICK.inWholeMilliseconds) else write()
    }

    // The listener played it again, so it is back in Continue listening. Removing it while it plays leaves this as it was.
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        val id = followed?.id ?: return
        if (playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) history.putBack(id)
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        when (reason) {
            Player.DISCONTINUITY_REASON_SEEK, Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT -> {
                // As in onPlayWhenReadyChanged, which is not called for this.
                followed?.takeIf { seekPlaysAgain(it.phase, player.playWhenReady) }?.let { history.putBack(it.id) }
                followed = followed?.run { copy(phase = phase.after(PhaseEvent.Sought)) }
                write()
            }

            // The item is being replaced, and the player already reads the next one: this one's last
            // position comes with the event. onMediaItemTransition follows.
            Player.DISCONTINUITY_REASON_REMOVE -> followed?.let { record(it, oldPosition.positionMs.milliseconds) }

            else -> Unit
        }
    }

    fun taskRemoved() = write()

    /** As the service ends: the last write, before its player is released. */
    fun release() {
        write()
        handler.removeCallbacks(tick)
    }

    private fun write() {
        val current = followed ?: return
        // What the player says now is about this item. Kept for when it is replaced.
        val read = current.copy(seekable = player.isCurrentMediaItemSeekable, length = knownTime(player.duration))
        followed = read
        record(read, player.currentPosition.milliseconds)
    }

    private fun record(item: Followed, position: Duration) {
        listenedFrom(item.snapshot(position), clock.now())?.let(history::record)
        liveHeard(item.facts, item.phase)?.let(history::record)
    }

    private fun Followed.snapshot(position: Duration) = PlayerSnapshot(id, facts?.isLive == true, facts?.description, seekable, position, length, phase)

    /** The item the player has, and what the player alone does not say of it. */
    private data class Followed(
        val id: String,
        /** As its play intent gave them: null for an item played with none. */
        val facts: Playable?,
        val phase: ItemPhase,
        /** As last read from the player while it had this item. */
        val seekable: Boolean,
        val length: Duration?,
    )
}
