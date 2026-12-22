package app.sideline.radio.playback

import app.sideline.radio.core.SleepChoice
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.Listening
import app.sideline.radio.data.scores.toHold
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** How long before its end the sleep timer fades the sound out. */
internal val FADE = 20.seconds

/**
 * How long past how far behind live the listener is the timer goes on once the feed has a game over, for the broadcast's
 * own delay behind the feed.
 */
internal val GAME_TAIL = 60.seconds

/** The volume [remaining] before the timer's end: full until [FADE] is left, then falling as the square of what is left of it. */
internal fun fadeVolume(remaining: Duration): Float {
    val share = (remaining / FADE).coerceIn(0.0, 1.0)
    return (share * share).toFloat()
}

/**
 * How far behind the live broadcast the listener is at [now]: how far the ear is behind the newest audio, as measured
 * ([Listening.earLag]). While that is not known, in a live window how far [position] trails [defaultPosition], where the
 * player joins it; on a radio stream the audio it holds and has not played, as [listening] counts it, with the stall
 * under way while it has played and now does not.
 */
internal fun behindLive(listening: Listening, position: Duration, defaultPosition: Duration?, now: Instant): Duration {
    listening.earLag?.let { measured -> return measured }
    if (listening.window) return ((defaultPosition ?: position) - position).coerceAtLeast(Duration.ZERO)
    val stoppedAt = listening.notPlayingSince?.takeIf { listening.played }
    return listening.stalled + (stoppedAt?.let { now - it } ?: Duration.ZERO)
}

/**
 * Whether [choice] applies to the loaded item, live or not ([isLive]) and played to its end or not ([ended]), with the
 * game whose end can be waited for now, [game] ([app.sideline.radio.core.endingGame]).
 */
internal fun applies(choice: SleepChoice, isLive: Boolean, ended: Boolean, game: FeedKey?): Boolean = when (choice) {
    is SleepChoice.After -> true
    SleepChoice.EndOfItem -> !isLive && !ended
    SleepChoice.EndOfGame -> game != null
}

/**
 * Whether a timer of [choice] goes on once another item is loaded, a live one of the game [next] or any other (null), the
 * timer having waited for the game [waited]: the end of a game stays with another crew of it.
 */
internal fun keepsAcross(choice: SleepChoice, board: Board, waited: FeedKey?, next: FeedKey?): Boolean = when (choice) {
    is SleepChoice.After -> true
    SleepChoice.EndOfItem -> false
    SleepChoice.EndOfGame -> waited != null && next != null && board.sameGame(first = waited, second = next)
}

/** Whether both keys name one game: a crew's key has the teams the other way round, so the feed's event decides. */
private fun Board.sameGame(first: FeedKey, second: FeedKey): Boolean = first == second || toHold(first)?.event?.uid?.let { uid -> uid == toHold(second)?.event?.uid } == true
