@file:OptIn(UnstableApi::class)

package app.sideline.radio.playback

import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import app.sideline.radio.core.CoreState
import kotlinx.coroutines.flow.StateFlow

/** setAudioAttributes' handleAudioFocus argument, named here since a Java method takes no named arguments. */
internal const val HANDLE_AUDIO_FOCUS = true

// While another app speaks for a moment, ExoPlayer ducks music and pauses speech (Media3 AudioFocusManager.willPauseWhenDucked).

/** Turned down while another app speaks. */
internal val DUCKED_AUDIO: AudioAttributes = mediaAudio(C.AUDIO_CONTENT_TYPE_MUSIC)

/** Paused while another app speaks, and resumed after it. */
private val PAUSED_AUDIO: AudioAttributes = mediaAudio(C.AUDIO_CONTENT_TYPE_SPEECH)

/**
 * Chooses what [player]'s loaded item does while another app speaks for a moment, as a navigation prompt does. A podcast
 * or a replay pauses. A live broadcast, as the core's listening state, [state], has it ([isLive]), is turned down: paused,
 * it would fall further behind live at every prompt. With a screen reader on everything is turned down: a pause renames
 * the play button, which a screen reader on it reads out, which would pause again, without end. A listener on the raw
 * player. Main thread only.
 */
internal class UnderOtherVoices(private val player: Player, private val state: StateFlow<CoreState>) : Player.Listener {
    private var screenReaderOn = false

    // New attributes rebuild a playing audio track, which is a gap. There is none here: the player releases the old item's
    // track before these attributes reach it, and builds the new one only once the new stream answers. That holds for one
    // item at a time, as the service plays: an automatic move to a queued next item would arrive here with that item's
    // audio already in the track.
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        mediaItem?.let(::apply)
    }

    /** Takes in whether a screen reader is [on], for the loaded item too, which has a short gap if it plays. */
    fun screenReader(on: Boolean) {
        screenReaderOn = on
        player.currentMediaItem?.let(::apply)
    }

    private fun apply(item: MediaItem) {
        val wanted = if (screenReaderOn || state.value.isLive(item)) DUCKED_AUDIO else PAUSED_AUDIO
        // Even unchanged attributes make the player check its audio focus again.
        if (player.audioAttributes != wanted) player.setAudioAttributes(wanted, HANDLE_AUDIO_FOCUS)
    }
}

private fun mediaAudio(contentType: Int): AudioAttributes = AudioAttributes.Builder()
    .setUsage(C.USAGE_MEDIA)
    .setContentType(contentType)
    .build()
