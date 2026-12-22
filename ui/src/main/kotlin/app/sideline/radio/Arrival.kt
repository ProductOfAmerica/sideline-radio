package app.sideline.radio

import app.sideline.radio.core.CoreState
import app.sideline.radio.core.nowPlaying

/**
 * What a tap from outside the app asks the shell to show. MainActivity sends [Tapped] as the tap arrives, then what it
 * named, which for a broadcast still being looked up comes later.
 */
sealed interface Arrival {
    /** Something was tapped: where the listener is now is what the rest is judged against. */
    data object Tapped : Arrival

    /** The player: what was tapped is loaded. */
    data object Player : Arrival

    /** The sheet of the game [contentUid]. [notice] is said instead when it may not open over where the listener is now; null says nothing. */
    data class Game(val contentUid: String, val notice: String?) : Arrival
}

/**
 * What a tap on the media card or the pinned score, with [openPlayer], shows; null for a tap that names nothing. It
 * starts no audio.
 */
fun CoreState.arrivalFor(openPlayer: Boolean): Arrival? = Arrival.Player.takeIf { openPlayer && nowPlaying(this).id != null }
