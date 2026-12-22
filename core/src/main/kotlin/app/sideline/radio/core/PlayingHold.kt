package app.sideline.radio.core

import app.sideline.radio.data.scores.after
import app.sideline.radio.data.scores.hold
import app.sideline.radio.data.scores.nextAt
import app.sideline.radio.data.scores.toHold
import kotlin.time.Instant

/**
 * This state with the playing game's line ([CoreState.heard]) and what its rows show in place of the board's
 * ([CoreState.hold]) made again, now that [CoreState.listening], the board or the time may have changed.
 */
internal fun CoreState.withHold(): CoreState {
    val playing = listening.game
    val behind = listening.holdSince != null
    val line = heard.after(playing, playing?.let(board::toHold), now, listening.earLag.takeUnless { behind })
    val next = line.hold(behind, unmeasured = listening.earLag == null)
    return if (line == heard && next == hold) this else copy(heard = line, hold = next)
}

/** The next moment a change of the playing game is heard; null with none waiting, behind live, or the lag not known. */
internal fun CoreState.heardAt(): Instant? = listening.earLag?.takeIf { listening.holdSince == null }?.let(heard::nextAt)
