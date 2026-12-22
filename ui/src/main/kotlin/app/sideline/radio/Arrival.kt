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
 * What a tap on a followed game's card, for [shownGame], or on the media card, with [openPlayer], shows; null for a tap
 * that names nothing. Neither starts audio.
 */
fun CoreState.arrivalFor(shownGame: String?, openPlayer: Boolean): Arrival? = when {
    shownGame != null -> if (loadedFor(shownGame) != null) Arrival.Player else Arrival.Game(shownGame, notice = null)
    openPlayer && nowPlaying(this).id != null -> Arrival.Player
    else -> null
}
