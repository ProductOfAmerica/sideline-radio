package app.sideline.radio.core

import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.api.endOfLocalDay
import app.sideline.radio.data.changes
import app.sideline.radio.data.facts
import app.sideline.radio.data.nextStatusChange
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.Board
import app.sideline.radio.lists.LiveDay
import app.sideline.radio.lists.keptBy
import app.sideline.radio.lists.nextUpcomingPass
import app.sideline.radio.reminders.LEAD
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.map
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

// Shared so that its caches (Board.gamesOf) fill once, not once for each row.
private val NO_BOARD = Board()

/** [event] applied to what the surfaces list. */
internal fun CoreState.after(event: SurfaceEvent): CoreState = when (event) {
    is SurfaceEvent.Lists -> {
        val lists = event.listed
        if (lists == null) copy(listed = listed - event.surface, shown = shown - event.surface) else copy(listed = listed + (event.surface to lists))
    }

    is SurfaceEvent.Shown -> copy(shown = if (event.shown) shown + event.surface else shown - event.surface)

    // Only the time moves, by which a change of the playing game may now be heard: see also clocked and scored.
    SurfaceEvent.Woke -> withHold()
}

/**
 * [this] turn with the next change of what is shown and the rows followed worked out again, when what they are read
 * from may have changed since [before]: what the surfaces list or which are on screen, the catalog's lists, the zone,
 * or the time, at a [woke]; and the next change alone when the item loaded or the facts it was picked with change, whose
 * phase reads otherwise with time too ([playingChange]). The wake follows from it ([woken]).
 */
internal fun CoreTurn.clocked(before: CoreState, woke: Boolean): CoreTurn {
    val after = state
    val moved = woke || after.listed !== before.listed || after.shown !== before.shown || after.zone != before.zone || after.rowsMoved(before)
    val playerMoved = after.playing.item != before.playing.item || after.picked !== before.picked
    if (!moved && !playerMoved) return this
    val onScreen = after.shown.mapNotNull { surface -> after.listed[surface] }
    // A day starting where the listener is: the surfaces name days from today, as Upcoming's "Tomorrow", a start's
    // weekday or a replay's year.
    val newDay = endOfLocalDay(after.now, after.zone).takeIf { onScreen.isNotEmpty() }
    val changesAt = (onScreen.mapNotNull { listed -> listed.nextChange(after) } + listOfNotNull(newDay, after.playingChange())).minOrNull()
    val followed = if (moved) after.followed.copy(rows = onScreen.flatMap { listed -> listed.followed(after) }) else after.followed
    return CoreTurn(after.copy(changesAt = changesAt, followed = followed), steps)
}

/**
 * [this] turn with the one wake worked out again: the soonest of the next change of what a surface on screen or the
 * player shows ([CoreState.changesAt]), the next wait of the live scores to end ([Scores.dueAt]) and the next change of
 * the playing game to be heard ([heardAt]). A new wake is handed on as a [CoreStep.WakeAt], and at each [woke], so
 * that one always waits while any is to come.
 */
internal fun CoreTurn.woken(before: CoreState, woke: Boolean): CoreTurn {
    val wakeAt = listOfNotNull(state.changesAt, state.scores.dueAt(), state.heardAt()).minOrNull()
    val turn = if (wakeAt == state.wakeAt) this else CoreTurn(state.copy(wakeAt = wakeAt), steps)
    return if (woke || wakeAt != before.wakeAt) CoreTurn(turn.state, turn.steps + CoreStep.WakeAt(wakeAt)) else turn
}

/** What a list holds: nothing while it loads or after it failed with nothing to keep. */
internal fun Load<List<ContentItem>>.listed(): List<ContentItem> = when (this) {
    Load.Loading, is Load.Failed -> emptyList()
    is Load.Loaded -> value
}

/** Whether what the surfaces' rows are made from changed since [before]: the catalog's lists, the followed games, or the widget placed or removed. */
private fun CoreState.rowsMoved(before: CoreState): Boolean = catalog.today !== before.catalog.today || catalog.week !== before.catalog.week ||
    scoreCards.games !== before.scoreCards.games || widget.placed != before.widget.placed

/** The next moment after [state]'s time at which what the surface shows reads otherwise with nothing else changed: what the clock wakes for. */
private fun Listed.nextChange(state: CoreState): Instant? {
    val catalog = state.catalog
    val now = state.now
    return when (this) {
        is Listed.Own -> items.nextStatusChange(now)

        is Listed.Found -> listOfNotNull(items.nextStatusChange(now), catalog.todayListedChange(now)).minOrNull()

        is Listed.Widget -> listOfNotNull(state.widgetGames().nextStatusChange(now), catalog.todayListedChange(now)).minOrNull()

        is Listed.Cards -> state.cardsChange()

        Listed.Today -> catalog.today.load.listed().nextStatusChange(now)

        is Listed.Live -> {
            val week = catalog.week.load.map(Scheduled::items).listed()
            listOfNotNull((catalog.today.load.listed() + week).nextStatusChange(now), week.nextUpcomingPass(now)).minOrNull()
        }
    }
}

/** The rows whose live scores the surface wants at [state]'s time, as [present] makes them with no board. */
private fun Listed.followed(state: CoreState): List<Matchup> = when (this) {
    is Listed.Own -> if (wantsScores) items.unscored(state) else emptyList()

    is Listed.Found -> items.unscored(state)

    // With the widget removed, the game-time service may still run for the followed games.
    is Listed.Widget -> if (wantsScores && state.widget.placed != false) state.widgetGames().unscored(state) else emptyList()

    is Listed.Cards -> if (wantsScores) state.scoreCards.games.unscored(state) else emptyList()

    Listed.Today -> state.catalog.today.load.listed().unscored(state)

    is Listed.Live -> when (day) {
        LiveDay.Today -> state.catalog.today.load.listed().unscored(state).keptBy(todayChip)
        LiveDay.Upcoming -> state.catalog.week.load.map(Scheduled::items).listed().unscored(state).keptBy(weekChip)
    }
}

/** The next moment after the state's time at which a followed game's card reads otherwise by time alone: a change of its row, or [LEAD] before its start. */
private fun CoreState.cardsChange(): Instant? {
    val leads = scoreCards.games.mapNotNull { item -> item.game?.dateInfo?.startDateTime?.minus(LEAD) }.filter { lead -> lead > now }
    return (listOfNotNull(scoreCards.games.nextStatusChange(now)) + leads).minOrNull()
}

// The zone decides only the day of a game with no clock time, which the live scores never read.
private fun List<ContentItem>.unscored(state: CoreState): List<Matchup> = facts().map { facts -> present(facts, state.now, TimeZone.UTC, NO_BOARD, scoresOn = true) }

/**
 * The next moment after the state's time at which the loaded broadcast's phase reads otherwise with nothing else
 * changed: as for a row, from its status by Varsity Network alone ([changes]). Null when none will, or nothing is loaded.
 */
private fun CoreState.playingChange(): Instant? {
    val item = playing.item ?: return null
    return statusFactsOf(item).at(now, zone).changes().filter { it > now }.minOrNull()
}
