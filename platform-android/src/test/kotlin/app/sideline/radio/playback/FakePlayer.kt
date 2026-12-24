package app.sideline.radio.playback

import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import java.lang.reflect.Proxy
import kotlin.time.Duration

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
    var position = Duration.ZERO
    var timeline: Timeline = Timeline.EMPTY
    var audio: AudioAttributes = AudioAttributes.DEFAULT
        private set

    /** How often its audio attributes were set. */
    var audioSets = 0
        private set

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

        "getAudioAttributes" -> audio

        "setAudioAttributes" -> {
            audio = arguments?.first() as AudioAttributes
            audioSets++
            null
        }

        "getCurrentTimeline" -> timeline

        "getCurrentPosition" -> position.inWholeMilliseconds

        "getCurrentMediaItemIndex" -> 0

        else -> error("FakePlayer has no $name")
    }
}

/** A live window of one item whose live edge, where the player joins it, is [defaultPosition]. */
internal class LiveWindow(private val defaultPosition: Duration) : Timeline() {
    override fun getWindowCount(): Int = 1

    override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window = window.apply { defaultPositionUs = defaultPosition.inWholeMicroseconds }

    override fun getPeriodCount(): Int = 1

    override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period = period

    override fun getIndexOfPeriod(uid: Any): Int = 0

    override fun getUidOfPeriod(periodIndex: Int): Any = periodIndex
}
