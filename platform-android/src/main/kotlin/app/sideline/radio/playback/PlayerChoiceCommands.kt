package app.sideline.radio.playback

import android.os.Bundle
import androidx.media3.session.SessionCommand
import app.sideline.radio.core.SleepChoice

// The listener's choices about how the loaded item plays, and a voice request. Extensions, as pause() is one.

// A custom command of the media session, which only this app's own controllers are offered.
internal val PLAY_FROM_SEARCH = SessionCommand("app.sideline.radio.PLAY_FROM_SEARCH", Bundle.EMPTY)

private const val QUERY = "query"

/** The words of a [PLAY_FROM_SEARCH] command's [args], or null for a request with none. */
internal fun queryOf(args: Bundle): String? = args.getString(QUERY)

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
 * With nothing found, what is loaded stays as it is. Dropped while the activity is stopped.
 */
fun PlayerConnection.playFromSearch(query: String?) = connection.command { controller ->
    // Bug fix: prepare() and play() queued behind the item here started the old one when nothing was found.
    controller.sendCustomCommand(PLAY_FROM_SEARCH, Bundle().apply { putString(QUERY, query) })
}
