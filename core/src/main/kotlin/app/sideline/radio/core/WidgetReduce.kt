package app.sideline.radio.core

import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.data.scores.Phase
import app.sideline.radio.lists.WidgetContent
import app.sideline.radio.lists.drawnAgainAt
import app.sideline.radio.lists.keptFor
import app.sideline.radio.lists.nextGameTime
import app.sideline.radio.lists.orKept
import app.sideline.radio.lists.playingRows
import app.sideline.radio.lists.redraws
import app.sideline.radio.time.hasPassed
import app.sideline.radio.time.truncatedTo
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private val REMOVED = listOf(WidgetStep.RedrawAt(null, exact = false), WidgetStep.GameTimeAt(null), WidgetStep.StopGameTime)

/** [event] recorded in the widget's plan. What it leads to is worked out after, in [widgeted]. */
internal fun CoreState.after(event: WidgetEvent): CoreState = when (event) {
    is WidgetEvent.Placed -> copy(widget = widget.copy(placed = event.placed, fits = event.fits))

    is WidgetEvent.Asked -> copy(widget = widget.copy(placed = true, fits = event.fits, asked = true))

    // Never made less: see WidgetPlan.rows.
    is WidgetEvent.Showed -> if (event.rows > widget.rows) copy(widget = widget.copy(rows = event.rows)) else this

    // The games kept stay, as on the device, for a widget placed again.
    WidgetEvent.Removed -> copy(widget = widget.copy(placed = false, drawn = null, asked = false, redrawAt = null, gameTimeAt = null))
}

/**
 * [this] turn with the widget's plan worked out again from [before], once a widget is placed and what its rows are made
 * from is read in ([widgetShown]), with whether alarms may be exact. It is worked out when what the rows are made from
 * changed (the stars, the switches, today's list, the board, the zone, or the rows a layout showed) or what plays did
 * ([NowPlaying.listeningId]), and in any case as the process starts, when alarms may have become exact, and when the
 * widget is drawn anew ([WidgetEvent.Asked]). Then:
 *
 * - The widget is drawn again ([WidgetStep.Draw]) when a row it shows reads otherwise or is marked as playing otherwise
 *   ([playingRows]), or before its first draw in this process; a change of a game in no row it shows, or of what plays
 *   to or from a broadcast in none, draws nothing. Asked, it is drawn anew already. A process started after the redraw
 *   kept in the snapshot was due draws it at once, as that redraw's alarm is replaced.
 * - Its next redraw ([drawnAgainAt]) and the game-time service's start at a starred team's next game ([nextGameTime], only
 *   with exact alarms and scores on) are handed on when they change, and every time in the turns that must hand them on.
 * - The games of the rows that fit are kept, as they change in a score, a phase or a minute; for a process started again,
 *   with the snapshot ([written]).
 *
 * Removing the last widget cancels both alarms and stops the game-time service.
 */
internal fun CoreTurn.widgeted(before: CoreState, event: CoreEvent): CoreTurn = if (event == WidgetEvent.Removed) {
    CoreTurn(state, steps + REMOVED)
} else {
    state.widgetWorkedOut(before, event)?.let { (next, handed) -> CoreTurn(next, steps + handed) } ?: this
}

/**
 * What a change of the games the widget keeps must reach to write the snapshot: each topic's games by uid and phase,
 * and its time to the minute. A score alone waits for the next write, as the board's scores do ([persisted]), so that a
 * busy evening does not write the whole document at each basket; what is written then pairs each score with its time.
 */
internal fun Map<String, LastSeen>.written(): Map<String, Pair<Instant, List<Pair<String, Phase>>>> = mapValues { (_, last) -> last.at.truncatedTo(1.minutes) to last.events.map { event -> event.uid to event.phase } }

/** The state and steps [widgeted] works out from [before], or null when the plan is not worked out in this turn. */
private fun CoreState.widgetWorkedOut(before: CoreState, event: CoreEvent): Pair<CoreState, List<WidgetStep>>? {
    if (!plansWidget()) return null
    val first = !before.plansWidget()
    val forced = first || widget.asked || event is WidgetEvent.Placed || event is ReminderEvent.ExactAlarms
    // Read at every turn rather than from what changed in it: the time alone takes a broadcast out of its pregame. With
    // nothing loaded, nowPlaying returns at once.
    val playing = nowPlaying(this).listeningId
    val moved = widgetReadsMoved(before) || playing != nowPlaying(before).listeningId
    // Made only then: most turns, a socket's among them, change nothing the widget reads.
    val content = takeIf { forced || moved }?.let(::widgetShown) ?: return null
    return workedOut(content, playing, first, forced, moved)
}

private fun CoreState.workedOut(content: WidgetContent, playing: String?, first: Boolean, forced: Boolean, moved: Boolean): Pair<CoreState, List<WidgetStep>> {
    val plan = widget
    val scores = choices.switches?.scores == true
    // Asked in this turn or before its rows could be made, Glance draws it anew. In the turn the plan is first worked
    // out in, what is on the home screen stays until a change, unless its redraw was due.
    val redrawDue = plan.redrawAt.hasPassed(now)
    val draws = when {
        plan.asked -> false
        first -> redrawDue
        else -> moved && plan.drawn.readsOtherwise(content, playing, scores, plan.rows)
    }
    val rows = (content as? WidgetContent.Rows)?.rows.orEmpty()
    val redrawAt = drawnAgainAt(content, madeAt = now, drawnAt = now)
    val gameTimeAt = rows.nextGameTime(choices.stars.orEmpty(), now).takeIf { reminders.exact == true && scores }
    val kept = board.orKept(plan.kept).keptFor(rows.take(plan.fits), now)
    val next = plan.copy(
        drawn = if (plan.asked || draws) WidgetDrawn(content, now, scores, playing) else plan.drawn,
        asked = false,
        redrawAt = redrawAt,
        gameTimeAt = gameTimeAt,
        // Not at every draw: a game's clock is not kept, and a topic's time only to the minute, as an as-of row shows it.
        kept = if (kept.toMinute() == plan.kept.toMinute()) plan.kept else kept,
    )
    val handed = listOfNotNull(
        WidgetStep.Draw.takeIf { draws },
        WidgetStep.RedrawAt(redrawAt, exact = reminders.exact == true).takeIf { forced || redrawAt != plan.redrawAt },
        WidgetStep.GameTimeAt(gameTimeAt).takeIf { forced || gameTimeAt != plan.gameTimeAt },
    )
    return copy(widget = next) to handed
}

/**
 * Whether [content], with [playing], reads otherwise than this draw in one of its first [rows] rows, marks another of them
 * as playing, or shows scores otherwise; true with none drawn.
 */
private fun WidgetDrawn?.readsOtherwise(content: WidgetContent, playing: String?, scores: Boolean, rows: Int): Boolean = this == null ||
    this.scores != scores ||
    redraws(drawn = this.content, next = content, rowCount = rows) ||
    playingRows(this.content, this.playing, rows) != playingRows(content, playing, rows)

/** Whether the widget's plan can be worked out at this state: a widget placed, and its rows and the alarms' exactness read in. */
private fun CoreState.plansWidget(): Boolean = widget.placed == true && reminders.exact != null && shownAs != null && snapshot != null

/** Whether what the widget's rows are made from changed since [before]. The time alone does not count: the redraw's alarm asks for it. */
private fun CoreState.widgetReadsMoved(before: CoreState): Boolean = board !== before.board || hold != before.hold || choices !== before.choices ||
    catalog.today !== before.catalog.today || snapshot?.today !== before.snapshot?.today || zone != before.zone || widget.rows != before.widget.rows

/** Each topic's [LastSeen.at] to the minute, as an as-of row shows it (startTime). */
private fun Map<String, LastSeen>.toMinute(): Map<String, LastSeen> = mapValues { (_, last) -> last.copy(at = last.at.truncatedTo(1.minutes)) }
