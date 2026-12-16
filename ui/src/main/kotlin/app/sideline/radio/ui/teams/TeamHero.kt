package app.sideline.radio.ui.teams

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.ByStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.rules.withoutLiveMark
import app.sideline.radio.ui.components.HeroBadge

/** The logo disc's size with room for it. */
internal val LOGO_DISC = 96.dp
private val MIN_LOGO_DISC = 56.dp

private val LIST_TOP_PADDING = 16.dp
private val TOP_BAR = 48.dp
private val GAP_ABOVE_LOGO = 12.dp
private val ACTIONS_GAP = 16.dp
private val ACTIONS_DISC = 60.dp
private val CHIPS_GAP = 10.dp
private val CHIPS_ROW = 48.dp

/** What the hero's first viewport holds apart from the logo disc, the matchup card and the lists: the list's top padding, the top bar, the gap above the logo, the actions row (its gap and a disc) and the chips (a gap and a row). */
private val HERO_CHROME = LIST_TOP_PADDING + TOP_BAR + GAP_ABOVE_LOGO + ACTIONS_GAP + ACTIONS_DISC + CHIPS_GAP + CHIPS_ROW

private val CARD_GAP_ABOVE = 16.dp
private val CARD_PADDING = 32.dp
private val CARD_BADGE = 6.dp
private val CARD_TEAM_DISCS = 64.dp
private val CARD_GAP_UNDER_DISCS = 10.dp
private val CARD_SPACING = 26.dp

/**
 * The matchup card's parts of a fixed size: the gap above it, its padding, its badge's, its team discs, the gap
 * under them and its spacing. With [CARD_TEXT], 185 dp; the card and its gap measured
 * 183 dp on the Galaxy A16 at font scale 1 (a screenshot of 2026-12-12).
 */
private val CARD_CHROME = CARD_GAP_ABOVE + CARD_PADDING + CARD_BADGE + CARD_TEAM_DISCS + CARD_GAP_UNDER_DISCS + CARD_SPACING

/** The matchup card's context line and team names, which grow with the font. */
private val CARD_TEXT = 31.dp

/** A section's label and the top of its first row. */
private val LIST_PEEK = 64.dp

// What a team page's hero shows, decided apart from drawing it.

/**
 * The broadcast the hero offers to play, the row a tap on its disc stands for: the first on air, else the
 * first open before its game; null when none can play now.
 */
internal fun featuredRow(lists: ByStatus): Matchup? = (lists.onAir + lists.later).firstOrNull { row -> row.streamUrl != null && row.status.playsNow() }

/**
 * The matchup card's badge for [row], as its row says it: green while on air or in its pregame, but not beside a score
 * held behind live or only as of a past moment ([withoutLiveMark]); none while its start is unknown.
 */
internal fun heroBadge(row: Matchup): HeroBadge? = when (row.status) {
    is BroadcastStatus.OnAir -> HeroBadge("LIVE", onAir = !withoutLiveMark(row.gameScore?.state))
    is BroadcastStatus.Pregame -> HeroBadge("PREGAME", onAir = true)
    is BroadcastStatus.UntimedOpen, is BroadcastStatus.UntimedNotOpen, is BroadcastStatus.StartsAt, is BroadcastStatus.Final, is BroadcastStatus.Replay -> null
}

/**
 * The size of the hero's logo disc, the part of a team page's first viewport that gives way: [viewport] is the
 * height between the status bar and the bottom chrome, and the rest of the hero, the matchup card when there is
 * one and the top of the lists are kept in it. Their text grows with [fontScale]. Never under [MIN_LOGO_DISC], so a
 * small screen scrolls to the lists instead.
 */
internal fun heroLogoDisc(viewport: Dp, fontScale: Float, hasCard: Boolean): Dp {
    val card = if (hasCard) CARD_CHROME + CARD_TEXT * fontScale else 0.dp
    val rest = HERO_CHROME + card + LIST_PEEK * fontScale
    return (viewport - rest).coerceIn(MIN_LOGO_DISC, LOGO_DISC)
}

private fun BroadcastStatus.playsNow(): Boolean = when (this) {
    is BroadcastStatus.OnAir, is BroadcastStatus.Pregame, is BroadcastStatus.UntimedOpen -> true
    is BroadcastStatus.StartsAt, is BroadcastStatus.UntimedNotOpen, is BroadcastStatus.Final, is BroadcastStatus.Replay -> false
}
