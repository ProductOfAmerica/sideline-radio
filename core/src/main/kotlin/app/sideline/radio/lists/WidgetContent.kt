package app.sideline.radio.lists

import app.sideline.radio.data.BroadcastFacts
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.changes
import app.sideline.radio.data.linkedAsRows
import app.sideline.radio.data.nextChangeAfter
import app.sideline.radio.data.playableAt
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.data.scores.SILENCE
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.matchIn
import app.sideline.radio.data.scores.topicsOf
import app.sideline.radio.data.todayRows
import app.sideline.radio.rules.ShownAs
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** What the home screen widget lists. */
sealed interface WidgetContent {
    /** The app has never saved a schedule. */
    data object NothingSaved : WidgetContent

    /** The saved schedule says nothing about what is still to come today. */
    data object OutOfDate : WidgetContent

    /** Today's schedule is saved, and it lists nothing on air, still to come or finished. */
    data object NothingOn : WidgetContent

    /** Never empty, in the order the widget shows them. */
    data class Rows(val rows: List<Matchup>) : WidgetContent
}

/** When the app's schedule was saved, in local days. */
enum class SavedOn { Never, Today, EarlierDay }

/**
 * The widget's selector: today's broadcasts as the core holds them, one row per linked game as Live lists them
 * ([linkedAsRows]) and as [present] shows them at [now] to the listener ([shownAs]), in Live's order: the starred
 * teams' first, then the rest, on air before later (pregame and no clock time among the later), each in start order,
 * the days being [zone]'s. Finished games come after all of those, the starred teams' first: a row that only gives a
 * final score gives way to any game still on air or to come, so the few rows that fit go to those.
 *
 * [saved] is the facts of today's list as a surface that does not ask for it has it (Catalog.todayListed), each held with
 * the others: null once the list is 12 hours old, and ending with the day it was fetched on, so a broadcast still to
 * come is always today's.
 */
fun widgetContent(saved: List<BroadcastFacts>?, savedOn: SavedOn, shownAs: ShownAs, now: Instant, zone: TimeZone): WidgetContent {
    val rows = saved?.let { todaysRows(it, shownAs, now, zone) }.orEmpty()
    if (rows.isNotEmpty()) return WidgetContent.Rows(rows)
    return when (savedOn) {
        SavedOn.Never -> WidgetContent.NothingSaved

        // Saved today but too old to be read back, or read back with nothing left.
        SavedOn.Today -> if (saved == null) WidgetContent.OutOfDate else WidgetContent.NothingOn

        // An earlier day's schedule says nothing about today's.
        SavedOn.EarlierDay -> WidgetContent.OutOfDate
    }
}

/**
 * Whether the widget's row offers play: its broadcast lists a stream and has opened. A tap on any
 * row opens the app on it all the same, which says when one not open yet starts.
 */
fun Matchup.canPlayAt(now: Instant): Boolean = playableAt(now) != null

/**
 * When a row of [content], made at [now], next reads otherwise ([changes]): a broadcast opening gains the
 * play button, and one ending takes its row away, as the saved schedule leaves out what has ended. Each
 * redraw sets the next. A moment already past is left out: a broadcast on air whose game the live score feed
 * has not started shows its start again (see statusFor). Null when no row changes with time.
 */
fun nextRedraw(content: WidgetContent, now: Instant): Instant? = when (content) {
    WidgetContent.NothingSaved, WidgetContent.OutOfDate, WidgetContent.NothingOn -> null
    is WidgetContent.Rows -> content.rows.nextChangeAfter(now)
}

/**
 * When the widget drawn at [drawnAt] with [content], made at [madeAt], is drawn again: at [nextRedraw], or [SILENCE]
 * after the draw when it shows a score in play as current, the longest the app itself shows one with nothing
 * heard, or as held ([ShownAs.hold]), which a killed process lets go of with no board change to say so. Each draw sets
 * it again, as each change of the board that draws nothing does (WidgetUpdates.start), so in a live process the
 * board's next change comes first (a hold beginning or ending is one); in a process killed since, this redraw shows
 * the score as of ([orKept]).
 */
fun drawnAgainAt(content: WidgetContent, madeAt: Instant, drawnAt: Instant): Instant? {
    val live = content is WidgetContent.Rows && content.rows.any { row -> row.gameScore?.state.let { state -> state is ScoreState.Current || state is ScoreState.Held } }
    return listOfNotNull(nextRedraw(content, madeAt), (drawnAt + SILENCE).takeIf { live }).minOrNull()
}

/**
 * Whether the widget, showing the first [rowCount] rows of [drawn], must be drawn again to show [next]: one of those rows
 * reads otherwise, moved, or gave its place to another, or the widget says something else in their place. A change of
 * a game in no row, or in a row below them, draws nothing. A row is compared whole, a little more than its layout
 * draws: its crews' statuses and an as-of score's seconds are not drawn.
 */
fun redraws(drawn: WidgetContent, next: WidgetContent, rowCount: Int): Boolean = drawn.shown(rowCount) != next.shown(rowCount)

/**
 * The games of [rows] as this board holds them, by topic, for a process started again to draw until the feed has
 * them again ([orKept]); a current topic's as at [now]. Without each game's clock, which an as-of score does not
 * show, so that the games change only with a score or a phase.
 */
fun Board.keptFor(rows: List<Matchup>, now: Instant): Map<String, LastSeen> = rows.mapNotNull(Matchup::feedKey)
    .flatMap { key ->
        topicsOf(key.sport).mapNotNull { topic ->
            val at = when (val state = topics[topic]) {
                is TopicState.Current -> now
                is TopicState.Stale -> state.last.at
                TopicState.Waiting, is TopicState.Missing, null -> return@mapNotNull null
            }
            key.matchIn(gamesOn(topic))?.let { match -> Triple(topic, match.event.copy(shortDetail = ""), at) }
        }
    }
    .groupBy { (topic, _, _) -> topic }
    .mapValues { (_, games) -> LastSeen(games.map { (_, event, _) -> event }.distinctBy { event -> event.uid }, at = games.first().third) }

/** This board with [kept] ([keptFor]'s, maybe of a process since killed) standing as stale for each topic the board holds no games of. */
fun Board.orKept(kept: Map<String, LastSeen>): Board = copy(
    topics = kept.mapValues { (_, last) -> TopicState.Stale(last) } + topics.filterValues { state -> state is TopicState.Current || state is TopicState.Stale },
)

/**
 * When the game-time service starts with the app closed: the next start after [now] of a game of a [starred] team
 * among the widget's [rows]. Null with none.
 */
fun List<Matchup>.nextGameTime(starred: Set<String>, now: Instant): Instant? = filter { row -> row.sourceUids.any(starred::contains) }
    .mapNotNull { row -> row.feedKey?.start?.takeIf { start -> start > now } }.minOrNull()

private fun WidgetContent.shown(rowCount: Int): Any = when (this) {
    WidgetContent.NothingSaved, WidgetContent.OutOfDate, WidgetContent.NothingOn -> this
    is WidgetContent.Rows -> rows.take(rowCount)
}

/** The rows of [widgetContent] made from [saved], in the order it gives: none when [saved] lists nothing that shows. */
private fun todaysRows(saved: List<BroadcastFacts>, shownAs: ShownAs, now: Instant, zone: TimeZone): List<Matchup> {
    val starred = shownAs.starred
    // todayRows also sets replays apart; today's list holds live broadcasts only.
    val made = saved.map { facts -> present(facts, now, zone, shownAs.board, shownAs.scores, shownAs.hold) }
    val (mine, others) = made.linkedAsRows(starred).todayRows(starred, zone)
    return mine.onAir + mine.later + others.onAir + others.later + mine.finished + others.finished
}
