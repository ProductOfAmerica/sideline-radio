package app.sideline.radio.core

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.scores.FeedKey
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
    val line = heard.after(playing, playing?.let(board::toHold), now, listening.earLag.takeUnless { behind }, resultPosted = playing != null && resultPosted(playing))
    val next = line.hold(behind, unmeasured = listening.earLag == null)
    return if (line == heard && next == hold) this else copy(heard = line, hold = next)
}

/**
 * This state with the playing game's line remembering that its result has been shown ([app.sideline.radio.data.scores.Heard.resultShown]).
 * Made after every event, as a result arrives with a list, which makes no hold again.
 */
internal fun CoreState.withResultShown(): CoreState {
    val game = heard.key ?: return this
    val nothingNew = heard.resultShown || hold?.hidesResult == true
    return if (nothingNew || !resultPosted(game)) this else copy(heard = heard.copy(resultShown = true))
}

/** The next moment a change of the playing game is heard; null with none waiting, behind live, or the lag not known. */
internal fun CoreState.heardAt(): Instant? = listening.earLag?.takeIf { listening.holdSince == null }?.let(heard::nextAt)

/** Whether Varsity Network has the result of [game], as the broadcast of it that is loaded or was last picked has it. */
private fun CoreState.resultPosted(game: FeedKey): Boolean {
    val item = listOfNotNull(playing.item, picked?.item).firstOrNull { item -> item.feedKey == game } ?: return false
    return statusFactsOf(item).at(now, zone) is BroadcastStatus.Final
}
