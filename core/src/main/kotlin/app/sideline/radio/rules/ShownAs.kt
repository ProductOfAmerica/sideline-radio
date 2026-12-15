package app.sideline.radio.rules

import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.HeldGame

/**
 * How the listener has rows shown: their teams, [starred], whether [scores] show, and the live scores' [board] with the
 * playing game's [hold], which decide their scores and statuses.
 */
data class ShownAs(val starred: Set<String>, val scores: Boolean, val board: Board, val hold: HeldGame? = null)

/**
 * The live scores as a surface outside the core reads them, as one value that changes as either does: the [board] and
 * the playing game's [hold], as the core holds them.
 */
data class ShownBoard(val board: Board = Board(), val hold: HeldGame? = null)
