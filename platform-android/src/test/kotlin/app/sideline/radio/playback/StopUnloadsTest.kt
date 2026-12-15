package app.sideline.radio.playback

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StopUnloadsTest {

    @Test
    fun `a stop from the notification or a stop key unloads the item, as the app's own Stop does`() {
        // The notification's Stop and a media stop key: Media3 sends the stop alone.
        assertTrue(unloadsAfter(setOf(Player.COMMAND_STOP)::contains))
        // The app's Stop unloads the item itself in the same interaction.
        assertTrue(unloadsAfter(setOf(Player.COMMAND_STOP, Player.COMMAND_CHANGE_MEDIA_ITEMS)::contains))
    }

    @Test
    fun `try again stops and prepares in one interaction and keeps its item`() {
        assertFalse(unloadsAfter(setOf(Player.COMMAND_STOP, Player.COMMAND_PREPARE, Player.COMMAND_PLAY_PAUSE)::contains))
        assertFalse(unloadsAfter(setOf(Player.COMMAND_STOP, Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_PREPARE, Player.COMMAND_PLAY_PAUSE)::contains))
    }

    @Test
    fun `anything without a stop leaves the item loaded`() {
        assertFalse(unloadsAfter(setOf(Player.COMMAND_PLAY_PAUSE)::contains))
        assertFalse(unloadsAfter(setOf(Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_PREPARE, Player.COMMAND_PLAY_PAUSE)::contains))
        assertFalse(unloadsAfter(emptySet<Int>()::contains))
    }
}
