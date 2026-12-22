package app.sideline.radio.data.scores

import kotlin.time.Duration
import kotlin.time.Instant

/** A [game] as the board came to have it [at], not yet heard. */
data class Unheard(val game: HeldGame, val at: Instant)

/**
 * The playing game as far as its listener has heard it: [shown], the newest the audio has caught up with; [unheard],
 * what the board has had since, oldest first; and [key], whose game these are. A change is heard once the ear has caught
 * up with when it arrived ([Listening.earLag]). What the board had as the game began to play was on screen already, so it
 * is [shown] at once, as is the first the board ever has: nothing shown is taken back. [resultShown] once the listener
 * has been shown Varsity Network's result of the game, which no hold hides from then on.
 */
data class Heard(val key: FeedKey? = null, val shown: HeldGame? = null, val unheard: List<Unheard> = emptyList(), val resultShown: Boolean = false)

/**
 * This at [now]: [playing] the key of the game played (null for none), [board] that game as the board has it (null
 * while its topics hold none), and what arrived [earLag] ago now heard. With [earLag] null nothing more is.
 * [resultPosted] says whether Varsity Network has the game's result: one it has as the game begins to play was on screen
 * already.
 */
fun Heard.after(playing: FeedKey?, board: HeldGame?, now: Instant, earLag: Duration?, resultPosted: Boolean): Heard {
    if (playing == null) return Heard()
    // Another crew's broadcast of the same game has another key, and keeps what was heard.
    val same = playing == key || (board != null && board.event.uid == shown?.event?.uid)
    if (!same) return Heard(playing, shown = board, resultShown = resultPosted)
    if (shown == null) return copy(key = playing, shown = board)
    val newest = unheard.lastOrNull()?.game ?: shown
    val all = if (board == null || board == newest) unheard else unheard + Unheard(board, now)
    val count = if (earLag == null) 0 else all.indexOfLast { change -> change.at + earLag <= now } + 1
    return copy(key = playing, shown = all.getOrNull(count - 1)?.game ?: shown, unheard = all.drop(count))
}

/**
 * What the rows of the game show in place of the board's: null while the board's is what was heard. [behind] live, or
 * with a change waiting while the lag is [unmeasured], it reads as held. It hides a posted result not yet shown while
 * [behind] or while a final waits to be heard, so that the result does not tell of an end still to come.
 */
internal fun Heard.hold(behind: Boolean, unmeasured: Boolean): HeldGame? {
    val game = shown ?: return null
    val held = when {
        behind -> game
        unheard.isEmpty() -> null
        else -> game.copy(behind = unmeasured)
    }
    return held?.copy(hidesResult = !resultShown && (behind || finalWaits()))
}

/** When the oldest unheard change is heard by an ear [earLag] behind; null with none. */
internal fun Heard.nextAt(earLag: Duration): Instant? = unheard.firstOrNull()?.at?.plus(earLag)

/** Whether the game has ended on the board, unheard. */
private fun Heard.finalWaits(): Boolean = shown?.event?.phase != Phase.Post && unheard.any { change -> change.game.event.phase == Phase.Post }
