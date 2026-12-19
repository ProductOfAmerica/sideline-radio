package app.sideline.radio.core

import app.sideline.radio.data.facts
import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.lists.SavedOn
import app.sideline.radio.lists.WidgetContent
import app.sideline.radio.lists.isRowOf
import app.sideline.radio.lists.keptFor
import app.sideline.radio.lists.orKept
import app.sideline.radio.lists.widgetContent
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * The home screen widget as the core plans it ([CoreState.widget]): what it was last told to draw, when it is drawn
 * again, the games it last drew, and when the game-time service starts. Changed only by [reduce]; carried out through
 * [WidgetStep]s. Which placed widget shows how many rows, and the logos, are the Glance adapter's.
 */
data class WidgetPlan(
    /** Whether a widget is on the home screen, as the platform last said; null until told. */
    val placed: Boolean? = null,
    /** The most rows any widget could show on this device: those whose games are [kept]. */
    val fits: Int = 0,
    /**
     * The most rows a layout of a placed widget showed in this process, never made less: a change of a game in none of
     * them draws nothing. A widget made smaller still counts the rows it showed, which only draws it more often.
     */
    val rows: Int = 0,
    /** What the widget was last told to draw in this process; null before. */
    val drawn: WidgetDrawn? = null,
    /** A draw asked for ([WidgetEvent.Asked]) before its rows could be made: they are made at the first turn they can be. */
    val asked: Boolean = false,
    /** When the widget is drawn again, as last handed on ([WidgetStep.RedrawAt]) or read in with the snapshot; null for never. */
    val redrawAt: Instant? = null,
    /** When the game-time service starts, as last handed on ([WidgetStep.GameTimeAt]); null for never. */
    val gameTimeAt: Instant? = null,
    /**
     * The games of the rows that fit, as the widget last drew them, by topic and without each game's clock ([keptFor]):
     * what it shows as of for a topic the board holds none of ([orKept]), in a process started again too. Kept in the
     * snapshot ([KeptWidget.drawn]), and replaced only when a score, a phase or the minute of a topic's time changes.
     */
    val kept: Map<String, LastSeen> = emptyMap(),
)

/**
 * One draw of the widget: [content] as made at [at], with scores shown or not ([scores]), and the broadcast [playing]
 * then as the pause controls read it ([NowPlaying.pausableId]), whose row it marks ([isRowOf]); null while nothing plays.
 */
data class WidgetDrawn(val content: WidgetContent, val at: Instant, val scores: Boolean, val playing: String?)

/** What changes the widget's plan, besides the stars, the switches, today's list, the board, what plays and whether alarms may be exact. */
sealed interface WidgetEvent : CoreEvent {
    /** As the process starts: whether a widget is on the home screen, and the most rows one could show on this device ([fits]). */
    data class Placed(val placed: Boolean, val fits: Int) : WidgetEvent

    /**
     * The widget is drawn anew, its rows made at this time: asked for by the system (its period, a widget placed, the
     * phone started), by the alarm of [WidgetStep.RedrawAt], or by a session of it starting. [fits] as for [Placed].
     */
    data class Asked(val fits: Int) : WidgetEvent

    /** A layout of a placed widget showed [rows] rows. */
    data class Showed(val rows: Int) : WidgetEvent

    /** The last widget was removed from the home screen. */
    data object Removed : WidgetEvent
}

/** What the widget's plan hands the device. None reaches the network, so none needs a host. */
sealed interface WidgetStep : CoreStep {
    /** Draw every placed widget again from [WidgetPlan.drawn], starting a session of each that has none running. */
    data object Draw : WidgetStep

    /**
     * Draw the widget again at [at], in place of any time set before, or at none when null: on time when [exact], else
     * within the shortest window the device keeps to. Never waking the phone: a time that falls while it sleeps waits.
     */
    data class RedrawAt(val at: Instant?, val exact: Boolean) : WidgetStep

    /**
     * Start the game-time service at [at] with an exact alarm, in place of any set before; at none when null. Only an
     * exact alarm may start it with the app closed, so none is handed on while alarms may not be exact.
     */
    data class GameTimeAt(val at: Instant?) : WidgetStep

    /** Stop the game-time service, if it runs. */
    data object StopGameTime : WidgetStep
}

/**
 * When today's list was last answered: as the catalog holds it, or, for a copy kept too long to stand in, as kept on
 * this device. Null when it never was.
 */
val CoreState.todayAnsweredAt: Instant?
    get() = catalog.today.asOf ?: snapshot?.today?.savedAt

/**
 * The widget's selector: today's list as a surface that does not ask for it has it ([todayListed]), dated by
 * [todayAnsweredAt], at the state's time and in its zone, with the board standing in, for a topic it holds no games of,
 * by those the widget last drew ([WidgetPlan.kept]), maybe in a process since killed. It never asks the server. Null
 * until the stores and the snapshot are read.
 */
fun widgetShown(state: CoreState): WidgetContent? {
    val shownAs = state.shownAs?.takeIf { state.snapshot != null } ?: return null
    val now = state.now
    val zone = state.zone
    val savedOn = when (state.todayAnsweredAt?.toLocalDateTime(zone)?.date) {
        null -> SavedOn.Never
        now.toLocalDateTime(zone).date -> SavedOn.Today
        else -> SavedOn.EarlierDay
    }
    return widgetContent(state.catalog.todayListed(now)?.facts(), savedOn, shownAs.copy(board = shownAs.board.orKept(state.widget.kept)), now, zone)
}
