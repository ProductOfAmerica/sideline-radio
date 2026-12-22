package app.sideline.radio.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.sideline.radio.core.CoreState
import kotlinx.coroutines.flow.StateFlow

/** A live broadcast's speed, and a replay's or an episode's until the listener chooses one. */
private const val NORMAL_SPEED = 1f

/**
 * Plays [player]'s replays and episodes at the speed last [choose]n and a live broadcast at 1x, as the core's listening
 * state, [state], has it ([isLive]): set as each item is loaded, before any of it plays, as both calls reach the
 * playback thread in order. A listener on the raw player. Main thread only.
 */
internal class PlaybackSpeed(private val player: Player, private val state: StateFlow<CoreState>) : Player.Listener {
    private var chosen = NORMAL_SPEED

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        mediaItem?.let(::apply)
    }

    /** Plays replays and episodes at [speed] from now on, the loaded one included. */
    fun choose(speed: Float) {
        chosen = speed
        player.currentMediaItem?.let(::apply)
    }

    private fun apply(item: MediaItem) = player.setPlaybackSpeed(if (state.value.isLive(item)) NORMAL_SPEED else chosen)
}
