package app.sideline.radio.rules

import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.ScoreState
import kotlinx.datetime.TimeZone

/**
 * The playing game as the session shows it: [title] with the score, as the rows write it ("Iowa 54, Liberty 50"), the
 * score's [state], and the two numbers the title gives, in its order.
 */
data class PlayingScore(val title: String, val state: ScoreState, val homeScore: String, val awayScore: String)

/** [score] of this game, its names as its row writes them. */
fun FeedKey.playingScore(score: GameScore): PlayingScore = PlayingScore(
    title = "${home.orEmpty()} ${score.home}, $away ${score.away}",
    state = score.state,
    homeScore = score.home,
    awayScore = score.away,
)

/** The line under [PlayingScore.title]: the clock, current or held ("9:55 - 2nd"), "as of 1:42 pm" in [zone], or "Final". */
fun PlayingScore.detail(zone: TimeZone): String = scoreClock(state, zone) ?: "Final"
