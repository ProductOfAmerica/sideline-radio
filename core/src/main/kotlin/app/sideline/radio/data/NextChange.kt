package app.sideline.radio.data

import app.sideline.radio.data.api.ContentItem
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

// A row's status is read off the clock when the row is made (present's now). A list that stays on screen, or a widget
// that stays on the home screen, makes its rows again when one would read otherwise: the core wakes for the surfaces
// (core-main/core/SurfaceReduce.kt), and the widget sets its own redraw (lists/WidgetContent.kt, nextRedraw).

/**
 * The moments a row with this status reads otherwise with nothing else changed, made at any time before them: its
 * broadcast opening ("1:00 pm" gains "Pregame" and can be played, or turns to "On air" when the game starts as it
 * opens), its game starting ("1:00 pm" and "Pregame" turn to "On air"), or a broadcast on air or final ending. None
 * when nothing about it changes with time. A row with a game start has two of these moments; made again at one, it
 * gives the next. A game with no clock time reads "Time TBD" or "All day" before its opening and after, so its opening
 * counts for being playable from then, and then its end.
 */
fun BroadcastStatus.changes(): List<Instant> = when (this) {
    is BroadcastStatus.StartsAt -> listOf(opens)

    // Its end can come first: the API ends some broadcasts a minute after they open (Bowling Green, 2026-12-05). Its
    // game's start still turns it to "On air" after that end.
    is BroadcastStatus.Pregame -> listOfNotNull(endsAt, shownStart(this))

    is BroadcastStatus.UntimedNotOpen -> listOf(opens)

    is BroadcastStatus.UntimedOpen -> listOfNotNull(endsAt)

    is BroadcastStatus.OnAir -> listOfNotNull(endsAt)

    is BroadcastStatus.Final -> listOfNotNull(endsAt)

    // A replay reads the same at any time.
    is BroadcastStatus.Replay -> emptyList()
}

/**
 * The soonest moment after [now] at which one of these rows, made at [now], reads otherwise. A moment
 * already past is left out: a list fetched from the server still holds broadcasts that have ended.
 * Null when none will.
 */
fun List<Matchup>.nextChangeAfter(now: Instant): Instant? = flatMap { row -> row.status.changes() }.filter { it > now }.minOrNull()

/**
 * As [nextChangeAfter] for these broadcasts' rows made at [now] with no board, read from their statuses alone, each of
 * their crews' included, as [present] reads those too: what the core wakes at for the surfaces on screen. The zone
 * decides only the day of a game with no clock time, never a moment.
 */
fun List<ContentItem>.nextStatusChange(now: Instant): Instant? = flatMap { item -> item.statusFactsWithCrews().flatMap { facts -> facts.at(now, TimeZone.UTC).changes() } }
    .filter { it > now }.minOrNull()
