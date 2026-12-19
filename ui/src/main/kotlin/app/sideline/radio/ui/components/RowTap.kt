package app.sideline.radio.ui.components

import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.playTapped
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.playableAt
import app.sideline.radio.rules.notStartedNotice

/** What a tap on a broadcast row does. [label] says it to a screen reader: "Double tap to see game details". */
enum class RowTap(val label: String) {
    /** Tunes in to what is on air (an open pregame too) or plays a replay. */
    Play("play"),

    /** The row's broadcast is the one loaded, playing or not. */
    OpenPlayer("open the player"),

    /** Opens the game's sheet, where its stars are: a game not started, finished or with no clock time. */
    GameDetails("see game details"),

    /** As [GameDetails], for a broadcast with no opponent. */
    ShowDetails("see show details"),
}

/**
 * What a tap on [row] does, [loadedId] being the broadcast the player has loaded: what can play now plays (or opens the
 * player when it is the one loaded), and any other game or show opens its sheet. Null for a replay with nothing to play.
 */
fun rowTap(row: Matchup, loadedId: String?): RowTap? = when (row.status) {
    is BroadcastStatus.Replay -> row.streamUrl?.let { listen(row, loadedId) }
    is BroadcastStatus.OnAir, is BroadcastStatus.Pregame -> if (row.streamUrl != null) listen(row, loadedId) else details(row)
    is BroadcastStatus.StartsAt, is BroadcastStatus.Final, is BroadcastStatus.Untimed -> details(row)
}

/** What a tap on a broadcast row does with the [RowTap] its row was drawn with. */
data class RowActions(val onTap: (Matchup, RowTap) -> Unit)

/**
 * Does this tap on [row]: plays it at the time [clock] gives, or [openPlayer], or [openSheet] (its game's or show's).
 */
fun RowTap.perform(row: Matchup, core: Core, notices: Notices, clock: Clock, openPlayer: () -> Unit, openSheet: () -> Unit) = when (this) {
    RowTap.Play -> tuneIn(row, core, notices, clock)
    RowTap.OpenPlayer -> openPlayer()
    RowTap.GameDetails, RowTap.ShowDetails -> openSheet()
}

/**
 * A first tap on [row] at the time and in the zone [clock] gives: plays it once its broadcast has opened (pregame too),
 * and otherwise says when it starts, as Live's hero does for a game still to start.
 */
fun tuneIn(row: Matchup, core: Core, notices: Notices, clock: Clock) {
    val now = clock.now()
    val playable = row.playableAt(now)
    if (playable != null) core.playTapped(playable) else notStartedNotice(row, now, clock.zone())?.let(notices::show)
}

private fun listen(row: Matchup, loadedId: String?): RowTap = if (row.isPlaying(loadedId)) RowTap.OpenPlayer else RowTap.Play

private fun details(row: Matchup): RowTap = if (row.away != null) RowTap.GameDetails else RowTap.ShowDetails
