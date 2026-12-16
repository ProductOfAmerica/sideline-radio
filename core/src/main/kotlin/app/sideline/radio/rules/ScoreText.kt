package app.sideline.radio.rules

import app.sideline.radio.data.scores.ScoreState
import kotlinx.datetime.TimeZone

/** Whether a game on air with a score in [state] goes without the on-air green: its score only as of a past moment, or held behind live. */
fun withoutLiveMark(state: ScoreState?): Boolean = state is ScoreState.AsOf || state is ScoreState.Held

/**
 * The feed's clock ("9:55 - 1st"), current or held; with no clock, the moment it was last current, in [zone] ("as of 1:42 pm");
 * null for a final, which a status says. The rows', the hero's and the session's.
 */
fun scoreClock(state: ScoreState, zone: TimeZone): String? = when (state) {
    is ScoreState.Current -> state.detail
    is ScoreState.Held -> state.detail
    is ScoreState.AsOf -> "as of ${startTime(state.at, zone)}"
    ScoreState.Final -> null
}
