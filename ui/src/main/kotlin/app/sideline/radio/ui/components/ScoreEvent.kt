package app.sideline.radio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.scores.ScoreState
import kotlinx.coroutines.awaitCancellation

// A score as an event: what between one score a screen showed and the next was a play just heard, and who scored in it.

/** The frames a screen coming back takes to show what changed while it was away, which is then no event. */
private const val CATCH_UP_FRAMES = 2

/** The score a screen shows of the game [game]: the feed's two numbers, and how far they can be trusted. */
internal data class ShownScore(val game: String, val home: String, val away: String, val state: ScoreState)

/** The feed's score as this row shows it; null when it shows none of the feed's. */
internal fun Matchup.shownScore(): ShownScore? = gameScore?.let { score -> ShownScore(game = id, home = score.home, away = score.away, state = score.state) }

/** The sides that scored between one score shown and the next, at least one of them. */
internal data class Scored(val home: Boolean, val away: Boolean)

/**
 * Whether going from [before] to [after] on a screen is the game as just heard: the same game's score, from one
 * [ScoreState.Current] to another. So none of these is: the first score shown, another game's, a listener catching up
 * from a held score, a final, or a score as of a past moment.
 */
internal fun justHeard(before: ShownScore?, after: ShownScore?): Boolean {
    if (before == null || after == null) return false
    val current = before.state is ScoreState.Current && after.state is ScoreState.Current
    return current && before.game == after.game
}

/**
 * Who scored as a screen went from showing [before] to [after]; null for nobody. A side has scored when its number went
 * up in a change [justHeard]: not by a correction downwards, nor by a number that is not one.
 */
internal fun scored(before: ShownScore?, after: ShownScore?): Scored? {
    if (before == null || after == null) return null
    if (!justHeard(before, after)) return null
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
    val watched = rememberWatched()
    LaunchedEffect(watched) {
        var before: ShownScore? = null
        snapshotFlow { shown.takeIf { watched.value } }.collect { after ->
            scored(before, after)?.let { sides -> act(sides) }
            before = after
        }
    }
}

/**
 * Whether [score] took the place of the one shown before it here as a play [justHeard], while this screen was on screen:
 * [OnScored]'s rule, answered as this composes, for what must know before it first draws the new numbers.
 */
@Composable
internal fun isJustHeard(score: ShownScore?): Boolean {
    val watched = rememberWatched()
    val last = remember { LastScore(score) }
    val heard = remember(score) { watched.value && justHeard(before = last.score, after = score) }
    SideEffect { last.score = score }
    return heard
}

/** The score shown last. Not state: writing it composes nothing. */
private data class LastScore(var score: ShownScore?)

/**
 * Whether this screen is on screen and has shown what changed while it was away, so that a change from here on happens
 * in front of the listener.
 */
@Composable
private fun rememberWatched(): State<Boolean> {
    val watched = remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            repeat(CATCH_UP_FRAMES) { withFrameNanos {} }
            watched.value = true
            try {
                awaitCancellation()
            } finally {
                watched.value = false
            }
        }
    }
    return watched
}

private fun wentUp(from: String, to: String): Boolean {
    val before = from.toIntOrNull() ?: return false
    val after = to.toIntOrNull() ?: return false
    return after > before
}
