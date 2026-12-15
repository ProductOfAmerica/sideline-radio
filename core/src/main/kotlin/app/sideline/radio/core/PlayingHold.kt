package app.sideline.radio.core

import app.sideline.radio.data.scores.Listening
import app.sideline.radio.data.scores.toHold

/**
 * This state with the playing game's [CoreState.hold] made again, now that [CoreState.listening] or the board may have
 * changed from [before]: a hold that begins, for a new game or from a new moment, freezes the game as the board's topics
 * have it now; a hold that goes on keeps what it froze, or freezes the game once the topics first have it; and none
 * is kept once the listener is no longer behind.
 */
internal fun CoreState.withHold(before: Listening): CoreState {
    val game = listening.game?.takeIf { listening.holdSince != null }
    val began = listening.holdSince != before.holdSince || listening.game != before.game
    val next = game?.let { held -> hold.takeUnless { began } ?: board.toHold(held) }
    return if (next == hold) this else copy(hold = next)
}
