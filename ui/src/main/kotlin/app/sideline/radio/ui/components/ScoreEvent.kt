package app.sideline.radio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.scores.ScoreState

// A score as an event: who scored between one score a screen showed and the next.

/** The frames a screen coming back takes to show what changed while it was away, which is then no event. */
private const val CATCH_UP_FRAMES = 2

/** The score a screen shows of the game [game]: the feed's two numbers, and how far they can be trusted. */
internal data class ShownScore(val game: String, val home: String, val away: String, val state: ScoreState)

/** The feed's score as this row shows it; null when it shows none of the feed's. */
internal fun Matchup.shownScore(): ShownScore? = gameScore?.let { score -> ShownScore(game = id, home = score.home, away = score.away, state = score.state) }

/** The sides that scored between one score shown and the next, at least one of them. */
internal data class Scored(val home: Boolean, val away: Boolean)

/**
 * Who scored as a screen went from showing [before] to [after]; null for nobody. A side has scored when the same game's
 * score goes from one [ScoreState.Current] to another and its number went up. So none of these is an event: the first
 * score shown, another game's, a listener catching up from a held score, a correction downwards, a final, a score as of
 * a past moment, or a number that is not one.
 */
internal fun scored(before: ShownScore?, after: ShownScore?): Scored? {
    if (before == null || after == null) return null
    if (before.game != after.game) return null
    if (before.state !is ScoreState.Current || after.state !is ScoreState.Current) return null
    val home = wentUp(from = before.home, to = after.home)
    val away = wentUp(from = before.away, to = after.away)
    return if (home || away) Scored(home, away) else null
}

/**
 * Calls [onScore] each time a side scores in [score] ([scored]) while this screen is on screen. What a screen shows as it
 * comes on screen, however long it was away, is the first score shown.
 */
@Composable
internal fun OnScored(score: ShownScore?, onScore: (Scored) -> Unit) {
    val shown by rememberUpdatedState(score)
    val act by rememberUpdatedState(onScore)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            repeat(CATCH_UP_FRAMES) { withFrameNanos {} }
            var before: ShownScore? = null
            snapshotFlow { shown }.collect { after ->
                scored(before, after)?.let { sides -> act(sides) }
                before = after
            }
        }
    }
}

private fun wentUp(from: String, to: String): Boolean {
    val before = from.toIntOrNull() ?: return false
    val after = to.toIntOrNull() ?: return false
    return after > before
}
