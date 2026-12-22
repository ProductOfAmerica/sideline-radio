package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.facts
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.keepsGameTime

// The game-time service: a host that follows the widget's games and the followed games with the app closed ([Host.GameTime]).

// Shared so that its caches (Board.gamesOf) fill once, not once for each row.
private val NO_BOARD = Board()

/**
 * The game-time service's selector: whether it runs on at [state]'s time, the scores switch on and either a widget not
 * removed with [keepsGameTime] over the rows of the games that [surface] lists ([Listed.Widget]), or a followed game
 * needing it ([scoreCardsRun]). Null until the switches and the snapshot are read and the widget's games listed.
 */
fun gameTimeRuns(state: CoreState, surface: Int): Boolean? {
    val switches = state.choices.switches?.takeIf { state.snapshot != null }
    val listed = state.listed[surface] as? Listed.Widget
    if (switches == null || listed == null) return null
    return switches.scores && ((state.widget.placed != false && state.keepsGameTime()) || scoreCardsRun(state))
}

/**
 * Whether the game-time service would run now: the scores switch on, and either a widget placed with [keepsGameTime] over
 * its rows, or a followed game needing it ([scoreCardsRun]). Asked by the app on screen, which may start it.
 */
fun gameTimeDue(state: CoreState): Boolean = state.choices.switches?.scores == true && ((state.widget.placed == true && state.keepsGameTime()) || scoreCardsRun(state))

/** The widget's games: today's list as the widget lists it ([widgetShown]). */
internal fun CoreState.widgetGames(): List<ContentItem> = catalog.todayListed(now).orEmpty()

/** [keepsGameTime] over the rows of the widget's games at the state's time, with its board and hold: as the live scores' demand reads them, made with no board. */
private fun CoreState.keepsGameTime(): Boolean = widgetGames().facts().map { facts -> present(facts, now, zone, NO_BOARD, scoresOn = true) }.keepsGameTime(board, now, hold)
