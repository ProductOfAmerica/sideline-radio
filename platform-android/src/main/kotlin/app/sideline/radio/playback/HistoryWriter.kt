package app.sideline.radio.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.loadedFacts
import app.sideline.radio.data.ItemPhase
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.ListeningHistory
import app.sideline.radio.data.PhaseEvent
import app.sideline.radio.data.PlayerSnapshot
import app.sideline.radio.data.after
import app.sideline.radio.data.listenedFrom
import app.sideline.radio.rules.Playable
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Clock

private const val TICK_MS = 15_000L

/**
 * Keeps [history]: where the listener is in each replay and episode. Here in the service, which
 * outlives the activity: the activity lets go of its controller when it stops. What the card draws
 * of an item ([Playable.description]), and whether it is live, are the facts the core's listening
 * state, [state], holds of it ([loadedFacts]): its play intent's. So nothing is fetched here, and
 * the catalog is not asked. An item no play intent put there has none, so it is not recorded.
 *
 * It writes every [TICK_MS] while an item plays, and when it stops playing (a pause included), is
 * sought, ends, is replaced, and when the app's task is removed or the service ends. Whether a
 * moment gives an entry is [listenedFrom]'s to decide. Main thread only.
 */
internal class HistoryWriter(private val player: Player, private val history: ListeningHistory, private val state: StateFlow<CoreState>) : Player.Listener {

    /** What the player has, as this follows it: null when it has nothing. */
    private var followed: Followed? = null

    private val handler = Handler(Looper.getMainLooper())

    private val tick: Runnable = object : Runnable {
        override fun run() {
            write()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        followed = mediaItem?.let { item ->
            val facts = state.value.loadedFacts(item.mediaId)
            Followed(item.mediaId, facts?.isLive == true, facts?.description, ItemPhase.Opening, seekable = false, lengthMs = null)
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        val event = when (playbackState) {
            Player.STATE_READY -> PhaseEvent.Ready
            Player.STATE_ENDED -> PhaseEvent.Ended
            else -> null
        }
        event?.let { followed = followed?.run { copy(phase = phase.after(it)) } }
        // A stop too: it leaves the player idle where the listener was.
        write()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        handler.removeCallbacks(tick)
        if (isPlaying) handler.postDelayed(tick, TICK_MS) else write()
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        when (reason) {
            Player.DISCONTINUITY_REASON_SEEK, Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT -> {
                followed = followed?.run { copy(phase = phase.after(PhaseEvent.Sought)) }
                write()
            }

            // The item is being replaced, and the player already reads the next one: this one's last
            // position comes with the event. onMediaItemTransition follows.
            Player.DISCONTINUITY_REASON_REMOVE -> followed?.let { record(it.snapshot(oldPosition.positionMs)) }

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
        val read = current.copy(seekable = player.isCurrentMediaItemSeekable, lengthMs = player.duration.takeIf { it != C.TIME_UNSET })
        followed = read
        record(read.snapshot(player.currentPosition))
    }

    private fun record(snapshot: PlayerSnapshot) {
        listenedFrom(snapshot, Clock.System.now())?.let(history::record)
    }

    private fun Followed.snapshot(positionMs: Long) = PlayerSnapshot(id, isLive, item, seekable, positionMs, lengthMs, phase)

    /** The item the player has, and what the player alone does not say of it. */
    private data class Followed(
        val id: String,
        val isLive: Boolean,
        /** As its play intent gave it: null for a live broadcast or an item played with none. */
        val item: ListenedItem?,
        val phase: ItemPhase,
        /** As last read from the player while it had this item. */
        val seekable: Boolean,
        val lengthMs: Long?,
    )
}
