package app.sideline.radio.playback

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskRemovedTest {

    @Test
    fun `swiping away on the phone stops playback whether playing, buffering, reconnecting, or paused`() {
        assertFalse(
            keepOnTaskRemoved(
                autoConnected = false,
                isPlaybackOngoing = true,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                isReconnecting = false,
            ),
        )
        assertFalse(
            keepOnTaskRemoved(
                autoConnected = false,
                isPlaybackOngoing = true,
                playWhenReady = true,
                playbackState = Player.STATE_BUFFERING,
                isReconnecting = false,
            ),
        )
        assertFalse(
            keepOnTaskRemoved(
                autoConnected = false,
                isPlaybackOngoing = true,
                playWhenReady = true,
                playbackState = Player.STATE_IDLE,
                isReconnecting = true,
            ),
        )
        assertFalse(
            keepOnTaskRemoved(
                autoConnected = false,
                isPlaybackOngoing = true,
                playWhenReady = false,
                playbackState = Player.STATE_READY,
                isReconnecting = false,
            ),
        )
    }

    @Test
    fun `android auto keeps running while playing, buffering, or reconnecting`() {
        assertTrue(
            keepOnTaskRemoved(
                autoConnected = true,
                isPlaybackOngoing = true,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                isReconnecting = false,
            ),
        )
        assertTrue(
            keepOnTaskRemoved(
                autoConnected = true,
                isPlaybackOngoing = true,
                playWhenReady = true,
                playbackState = Player.STATE_BUFFERING,
                isReconnecting = false,
            ),
        )
        assertTrue(
            keepOnTaskRemoved(
                autoConnected = true,
                isPlaybackOngoing = true,
                playWhenReady = true,
                playbackState = Player.STATE_IDLE,
                isReconnecting = true,
            ),
        )
    }

    @Test
    fun `android auto stops when paused, ended, idle without reconnect, or not ongoing`() {
        assertFalse(
            keepOnTaskRemoved(
                autoConnected = true,
                isPlaybackOngoing = true,
                playWhenReady = false,
                playbackState = Player.STATE_READY,
                isReconnecting = false,
            ),
        )
        assertFalse(
            keepOnTaskRemoved(
                autoConnected = true,
                isPlaybackOngoing = true,
                playWhenReady = true,
                playbackState = Player.STATE_ENDED,
                isReconnecting = false,
            ),
        )
        assertFalse(
            keepOnTaskRemoved(
                autoConnected = true,
                isPlaybackOngoing = true,
                playWhenReady = true,
                playbackState = Player.STATE_IDLE,
                isReconnecting = false,
            ),
        )
        assertFalse(
            keepOnTaskRemoved(
                autoConnected = true,
                isPlaybackOngoing = false,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                isReconnecting = false,
            ),
        )
    }
}
