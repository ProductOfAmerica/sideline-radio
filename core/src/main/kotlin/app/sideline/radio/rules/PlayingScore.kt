package app.sideline.radio.rules

import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.ScoreState
import kotlinx.datetime.TimeZone

/** The playing game as the session shows it: [title] with the score, as the rows write it ("Iowa 54, Liberty 50"), and the score's [state]. */
data class PlayingScore(val title: String, val state: ScoreState)

/** [score] of this game, its names as its row writes them. */
fun FeedKey.playingScore(score: GameScore): PlayingScore = PlayingScore(title = "${home.orEmpty()} ${score.home}, $away ${score.away}", state = score.state)

/** The line under [PlayingScore.title]: the clock, current or held ("9:55 - 2nd"), "as of 1:42 pm" in [zone], or "Final". */
fun PlayingScore.detail(zone: TimeZone): String = scoreClock(state, zone) ?: "Final"
