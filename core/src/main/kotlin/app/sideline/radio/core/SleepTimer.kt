package app.sideline.radio.core

import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.scores.scoreOn
import app.sideline.radio.data.scores.toHold
import kotlin.time.Duration
import kotlin.time.Instant

/** What the listener can set the sleep timer to. */
sealed interface SleepChoice {
    /** Playback stops [length] after the choice, whether it plays or not in between. */
    data class After(val length: Duration) : SleepChoice

    /** At the end of the replay or episode loaded then. */
    data object EndOfItem : SleepChoice

    /** Once the listener has heard the end of the live game loaded then ([endingGame]). */
    data object EndOfGame : SleepChoice
}

/**
 * The sleep timer the media service runs: its [choice] and, for [SleepChoice.After] alone, when it stops playback,
 * [endsAt]. The end of a game is given no time: a countdown would tell that the game is over before it is heard.
 */
data class SleepTimer(val choice: SleepChoice, val endsAt: Instant?)

/**
 * The game [SleepChoice.EndOfGame] would wait for now: the loaded live item's, while the feed holds it and the listener
 * is not shown it as over. A listener behind live is shown it as it was ([CoreState.hold]), so that what is offered
 * never tells of a final they have not heard. Null for anything else, and with Scores off, as the feed is then not
 * followed.
 */
fun CoreState.endingGame(): FeedKey? {
    val item = playing.item?.takeIf { loaded -> loaded.isLive } ?: return null
    val key = item.feedKey?.takeIf { choices.switches?.scores == true } ?: return null
    return key.takeIf { board.toHold(key) != null && key.scoreOn(board, hold)?.state != ScoreState.Final }
}
