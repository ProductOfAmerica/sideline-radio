package app.sideline.radio.data

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.HeldGame
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

// How a test makes rows from the API's items: through present, as every surface does.

/** This item's row at [now] in [zone] (UTC unless given, not the machine's) as [present] shows it with [board] and the playing game's [hold] (none unless given) and [scoresOn], finding its school's logo in [held]. */
fun ContentItem.rowAt(now: Instant, zone: TimeZone = TimeZone.UTC, held: List<ContentItem> = listOf(this), board: Board = Board(), scoresOn: Boolean = true, hold: HeldGame? = null): Matchup = present(facts(held), now, zone, board, scoresOn, hold)

/** These items' rows at [now], as [rowAt], each finding its school's logo in the whole list. */
fun List<ContentItem>.rowsAt(now: Instant, zone: TimeZone = TimeZone.UTC, board: Board = Board(), scoresOn: Boolean = true, hold: HeldGame? = null): List<Matchup> = map { item -> item.rowAt(now, zone, held = this, board, scoresOn, hold) }
