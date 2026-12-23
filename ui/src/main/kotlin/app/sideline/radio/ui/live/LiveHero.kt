package app.sideline.radio.ui.live

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.ByStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.ui.components.shortAndWide
import app.sideline.radio.ui.components.wideWindow

/** The team discs' size with room for them: kit.js draws Live's hero at 70. */
private val TEAM_DISC = 70.dp
private val MIN_TEAM_DISC = 36.dp

/** The discs of a hero on one line, in a short, wide window. */
private val LINE_DISC = 58.dp

/** The discs' size in a tall, wide window, which has room to draw them larger. */
private val WIDE_TEAM_DISC = 88.dp

// From the status bar to the first row's top, the discs aside, computed from kit.css's metrics rather than measured on
// a device: the header 56; the day switch 8 + 45.5; the hero's padding 30 + 12, the gap under the discs 10, over the
// context 14 and the pill's 16 + 46; the chips' 22 + 35.5; the label over the first row 26 + 6.
private val ABOVE_FIRST_ROW = 327.dp

// The lines among them that grow with the font: a team's name 18, the context 16.25 and the label 15.6.
private val ABOVE_FIRST_ROW_TEXT = 49.85.dp

/** How much of the first row shows under the hero. */
private val ROW_PEEK = 24.dp

// What Live's hero shows, decided apart from drawing it.

/** How Live's hero is laid out. */
internal enum class HeroShape {
    /** A narrow window: the teams and score across it, the pill under them. */
    Full,

    /** A wide, tall window: the same, kept to a width, in the middle. */
    Centred,

    /** A short, wide window: the teams and score on one line, the pill at its end. */
    Line,
}

/** The hero's shape in this window. */
@Composable
internal fun heroShape(): HeroShape = when {
    shortAndWide() -> HeroShape.Line
    wideWindow() -> HeroShape.Centred
    else -> HeroShape.Full
}

/** The size of the hero's team discs in this shape, in a [viewport] with text scaled by [fontScale] ([heroTeamDisc]). */
internal fun HeroShape.teamDisc(viewport: Dp, fontScale: Float): Dp = when (this) {
    HeroShape.Full -> heroTeamDisc(viewport, fontScale)
    HeroShape.Centred -> heroTeamDisc(viewport, fontScale, largest = WIDE_TEAM_DISC)
    HeroShape.Line -> LINE_DISC
}

/**
 * Live's hero among [mine], the listener's teams' rows in Live's order: the first game on air, else the next
 * one today still to start. Null when neither has one: Live then has no hero and no wash.
 */
internal fun liveHero(mine: ByStatus): Matchup? = mine.onAir.firstOrNull(Matchup::isGame) ?: mine.later.firstOrNull(Matchup::isGame)

/**
 * The size of the team discs on Live's hero, the part of Live's first viewport that gives way: [viewport] is
 * the height between the status bar and the bottom chrome, and the header, the day switch, the rest of the hero,
 * the chips, My teams and the top of the first row are kept in it. Their text grows with [fontScale]. Never under
 * [MIN_TEAM_DISC], so a small screen scrolls to the lists instead, nor over [largest].
 */
internal fun heroTeamDisc(viewport: Dp, fontScale: Float, largest: Dp = TEAM_DISC): Dp {
    val rest = ABOVE_FIRST_ROW + ABOVE_FIRST_ROW_TEXT * fontScale + ROW_PEEK
    return (viewport - rest).coerceIn(MIN_TEAM_DISC, largest)
}

// A show has no opponent to put in a matchup.
private fun Matchup.isGame(): Boolean = away != null
