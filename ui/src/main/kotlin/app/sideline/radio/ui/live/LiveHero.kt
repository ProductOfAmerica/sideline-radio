package app.sideline.radio.ui.live

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.ByStatus
import app.sideline.radio.data.Matchup

/** The team discs' size with room for them. */
private val TEAM_DISC = 52.dp
private val MIN_TEAM_DISC = 36.dp

// From the status bar to the first row's top, the discs aside: 321.8 dp at font scale 1 and 332.1 dp at 1.3,
// measured on the Galaxy A16 (2.8125 px per dp) on 2026-12-12 with a team starred and on air.
private val ABOVE_FIRST_ROW = 287.5.dp
private val ABOVE_FIRST_ROW_TEXT = 34.5.dp

/** How much of the first row shows under the hero. */
private val ROW_PEEK = 24.dp

// What Live's hero shows, decided apart from drawing it.

/**
 * Live's hero among [mine], the listener's teams' rows in Live's order: the first game on air, else the next
 * one today still to start. Null when neither has one: Live then has no hero and no wash.
 */
internal fun liveHero(mine: ByStatus): Matchup? = mine.onAir.firstOrNull(Matchup::isGame) ?: mine.later.firstOrNull(Matchup::isGame)

/**
 * The size of the team discs on Live's hero card, the part of Live's first viewport that gives way: [viewport] is
 * the height between the status bar and the bottom chrome, and the header, the day switch, the rest of the card,
 * the chips, My teams and the top of the first row are kept in it. Their text grows with [fontScale]. Never under
 * [MIN_TEAM_DISC], so a small screen scrolls to the lists instead.
 */
internal fun heroTeamDisc(viewport: Dp, fontScale: Float): Dp {
    val rest = ABOVE_FIRST_ROW + ABOVE_FIRST_ROW_TEXT * fontScale + ROW_PEEK
    return (viewport - rest).coerceIn(MIN_TEAM_DISC, TEAM_DISC)
}

// A show has no opponent to put on a matchup card.
private fun Matchup.isGame(): Boolean = away != null
