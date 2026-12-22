package app.sideline.radio.data.scores

import kotlin.time.Duration
import kotlin.time.Instant

/** A [game] as the board came to have it [at], not yet heard. */
data class Unheard(val game: HeldGame, val at: Instant)

/**
 * The playing game as far as its listener has heard it: [shown], the newest the audio has caught up with; [unheard],
 * what the board has had since, oldest first; and [key], whose game these are. A change is heard once the audio that
 * was newest when it arrived has played. What the board had as the game began to play was on screen already, so it is
 * [shown] at once, as is the first the board ever has: nothing shown is taken back.
 */
data class Heard(val key: FeedKey? = null, val shown: HeldGame? = null, val unheard: List<Unheard> = emptyList())

/**
 * This at [now]: [playing] the key of the game played (null for none), [board] that game as the board has it (null
 * while its topics hold none), and the audio that arrived [earLag] ago now heard. With [earLag] null nothing more is.
 */
fun Heard.after(playing: FeedKey?, board: HeldGame?, now: Instant, earLag: Duration?): Heard {
    if (playing == null) return Heard()
    // Another crew's broadcast of the same game has another key, and keeps what was heard.
    val same = playing == key || (board != null && board.event.uid == shown?.event?.uid)
    if (!same || shown == null) return Heard(playing, shown = board)
    val newest = unheard.lastOrNull()?.game ?: shown
    val all = if (board == null || board == newest) unheard else unheard + Unheard(board, now)
    val count = if (earLag == null) 0 else all.indexOfLast { change -> change.at + earLag <= now } + 1
    return Heard(playing, shown = all.getOrNull(count - 1)?.game ?: shown, unheard = all.drop(count))
}

/**
 * What the rows of the game show in place of the board's: null while the board's is what was heard. [behind] live, or
 * with a change waiting while the lag is [unmeasured], it reads as held.
 */
internal fun Heard.hold(behind: Boolean, unmeasured: Boolean): HeldGame? {
    val game = shown ?: return null
    return when {
        behind -> game
        unheard.isEmpty() -> null
        else -> game.copy(behind = unmeasured)
    }
}

/** When the oldest unheard change is heard by an ear [earLag] behind; null with none. */
internal fun Heard.nextAt(earLag: Duration): Instant? = unheard.firstOrNull()?.at?.plus(earLag)
