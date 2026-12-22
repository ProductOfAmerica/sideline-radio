package app.sideline.radio.playback

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import app.sideline.radio.core.CoreState
import kotlinx.coroutines.flow.StateFlow

/** In place of previous and next. */
@OptIn(UnstableApi::class)
private val SKIPS = listOf(
    CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10)
        .setPlayerCommand(Player.COMMAND_SEEK_BACK)
        .setDisplayName("Back 10 seconds")
        .setSlots(CommandButton.SLOT_BACK)
        .build(),
    CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_10)
        .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
        .setDisplayName("Forward 10 seconds")
        .setSlots(CommandButton.SLOT_FORWARD)
        .build(),
)

/**
 * Keeps the outer buttons of [session]'s notification, which the lock screen shows too, those of the item that plays
 * ([skipButtons]): Media3 takes a button off only for what a controller may do, not for what an item can.
 */
@OptIn(UnstableApi::class)
internal class SkipButtons(private val session: MediaSession, private val state: StateFlow<CoreState>) : Player.Listener {
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val notification = session.mediaNotificationControllerInfo ?: return
        session.setMediaButtonPreferences(notification, state.value.skipButtons(mediaItem))
    }
}

/** The app's own 10 s skips for [item], or none for a radio stream, which has nothing to skip in and keeps Media3's buttons. */
@OptIn(UnstableApi::class)
internal fun CoreState.skipButtons(item: MediaItem?): List<CommandButton> = SKIPS.takeUnless { item != null && item.isRadioStream(isLive(item)) }.orEmpty()
