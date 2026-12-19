package app.sideline.radio.ui.teams

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.ByStatus
import app.sideline.radio.data.Matchup

// What a team page's header offers, decided apart from drawing it.

/**
 * The broadcast the header offers to play, the row a tap on its disc stands for: the first on air, else the
 * first open before its game; null when none can play now.
 */
internal fun featuredRow(lists: ByStatus): Matchup? = (lists.onAir + lists.later).firstOrNull { row -> row.streamUrl != null && row.status.playsNow() }

/** The line under the featured game's teams: its sport, then whose call it is, as the mockup writes it. */
internal fun featuredContext(row: Matchup): String = listOfNotNull(row.genderedSport?.label, row.crew).joinToString(" · ")

private fun BroadcastStatus.playsNow(): Boolean = when (this) {
    is BroadcastStatus.OnAir, is BroadcastStatus.Pregame, is BroadcastStatus.UntimedOpen -> true
    is BroadcastStatus.StartsAt, is BroadcastStatus.UntimedNotOpen, is BroadcastStatus.Final, is BroadcastStatus.Replay -> false
}
