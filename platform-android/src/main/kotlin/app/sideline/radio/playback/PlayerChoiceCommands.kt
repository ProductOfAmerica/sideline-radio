package app.sideline.radio.playback

import androidx.media3.common.MediaItem
import app.sideline.radio.core.SleepChoice

// The listener's choices about how the loaded item plays. Extensions, as pause() is one.

/**
 * Plays replays and episodes at [speed], the loaded one and those after it: the service keeps the choice
 * ([app.sideline.radio.data.Settings.playbackSpeed]). Ignored while a live broadcast is loaded, which plays at 1x,
 * and dropped while the activity is stopped.
 */
fun PlayerConnection.setSpeed(speed: Float) = connection.command { controller -> controller.setPlaybackSpeed(speed) }

/**
 * Sets the service's sleep timer to [choice] in place of the one running; null switches it off. With nothing loaded a
 * choice changes nothing. The service tells the core what runs ([app.sideline.radio.core.CoreState.sleepTimer]).
 * Dropped while the activity is stopped.
 */
fun PlayerConnection.setSleepTimer(choice: SleepChoice?) = connection.command { controller -> controller.sendCustomCommand(SET_SLEEP_TIMER, choice.toArgs()) }

/**
 * Plays what the words [query] name, or what was played last with none, as the session answers a car's voice request.
 * Dropped while the activity is stopped.
 */
fun PlayerConnection.playFromSearch(query: String?) = connection.command { controller ->
    controller.setMediaItem(MediaItem.Builder().setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery(query).build()).build())
    controller.prepare()
    controller.play()
}
