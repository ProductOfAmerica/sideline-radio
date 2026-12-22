package app.sideline.radio.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import java.lang.reflect.Proxy

/**
 * A [Player] that keeps what the service's own listeners read and set of it, with no playback. Any other member fails
 * the test that reaches it.
 */
internal class FakePlayer {
    var item: MediaItem? = null
    var speed = 1f
    var volume = 1f
    var playWhenReady = true
    var playbackState = Player.STATE_READY

    /** How often it was paused. */
    var pauses = 0
        private set

    val player: Player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, arguments ->
        answer(method.name, arguments)
    } as Player

    /** Loads the item of [id], as a controller's set does: [listeners] hear of the transition. */
    fun load(id: String?, vararg listeners: Player.Listener) {
        item = id?.let { MediaItem.Builder().setMediaId(it).build() }
        listeners.forEach { it.onMediaItemTransition(item, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) }
    }

    private fun answer(name: String, arguments: Array<Any?>?): Any? = when (name) {
        "getCurrentMediaItem" -> item

        "getPlayWhenReady" -> playWhenReady

        "getPlaybackState" -> playbackState

        "getVolume" -> volume

        "setVolume" -> {
            volume = arguments?.single() as Float
            null
        }

        "pause" -> {
            playWhenReady = false
            pauses++
            null
        }

        "setPlaybackSpeed" -> {
            speed = arguments?.single() as Float
            null
        }

        "getCurrentTimeline" -> Timeline.EMPTY

        else -> error("FakePlayer has no $name")
    }
}
