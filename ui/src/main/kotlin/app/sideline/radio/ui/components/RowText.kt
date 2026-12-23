package app.sideline.radio.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.isShownAtFullStrength
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.shownStart
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.dayAndTime
import app.sideline.radio.rules.dayAndUntimed
import app.sideline.radio.rules.dayName
import app.sideline.radio.rules.replayDate
import app.sideline.radio.rules.scoreClock
import app.sideline.radio.rules.startTime
import app.sideline.radio.rules.untimedLabel
import app.sideline.radio.rules.withoutLiveMark
import app.sideline.radio.ui.theme.Sideline
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

private const val NO_BREAK_SPACE = '\u00A0'

/**
 * "Gonzaga v Yale", or "Gonzaga 87, Yale 45" with the trailing side dimmed, in [muted], once both have a score, the
 * feed's when it has one ([Matchup.gameScore]), all of it dimmed when that score is only as of a past moment; a
 * show's own title. With [unbreakable] sides, a line breaks only between the two: "Gonzaga 87," and "Yale 45";
 * without, between words too, but never between a side's last word and its score.
 */
fun rowNames(row: Matchup, unbreakable: Boolean = false, muted: Color = Sideline.colors.secondary): AnnotatedString {
    val shown = row.withFeedScore()
    val home = shown.home
    val away = shown.away
    val homeScore = home.score
    val awayScore = away?.score
    val asOf = row.gameScore?.state is ScoreState.AsOf
    fun side(name: String, score: String) = if (unbreakable) "$name $score".replace(oldChar = ' ', newChar = NO_BREAK_SPACE) else "$name$NO_BREAK_SPACE$score"
    return when {
        away == null -> AnnotatedString(row.title)

        homeScore == null || awayScore == null -> AnnotatedString("${home.name.orEmpty()} v ${away.name}")

        else -> {
            val colors = Sideline.colors
            buildAnnotatedString {
                withStyle(SpanStyle(color = if (!asOf && isShownAtFullStrength(side = home, other = away)) colors.ink else muted)) { append(side(home.name.orEmpty(), homeScore)) }
                withStyle(SpanStyle(color = muted)) { append(", ") }
                withStyle(SpanStyle(color = if (!asOf && isShownAtFullStrength(side = away, other = home)) colors.ink else muted)) { append(side(away.name.orEmpty(), awayScore)) }
            }
        }
    }
}

/** Whether [rowNames] writes this row's names with their scores. */
fun Matchup.isScored(): Boolean = withFeedScore().let { it.home.score != null && it.away?.score != null }

/** This row with the feed's score in its sides when it has one ([Matchup.gameScore]), as its row and its matchup show it. */
fun Matchup.withFeedScore(): Matchup = gameScore?.let { score -> copy(home = home.copy(score = score.home), away = away?.copy(score = score.away)) } ?: this

/**
 * A row's second line: for a game its sport, its tournament and whose call it is, so that what matters is cut last; a
 * show has none of its own, so its school, and blank when it names none.
 */
fun rowMeta(row: Matchup): String {
    val parts = if (row.away != null) listOfNotNull(row.genderedSport?.label, row.game?.tournament, row.crew) else listOfNotNull(row.home.name)
    return parts.joinToString(" · ")
}

/**
 * The second line of [row] in a list: [rowMeta], or for a replay its sport and tournament (a show's school) and the
 * day it was played, written from [today].
 */
fun rowLine(row: Matchup, today: ListenerDay): String = when (val status = row.status) {
    is BroadcastStatus.Replay -> {
        val what = if (row.away != null) listOfNotNull(row.genderedSport?.label, row.game?.tournament) else listOfNotNull(row.home.name)
        (what + replayDate(status.date, today.date, today.zone)).joinToString(" · ")
    }

    is BroadcastStatus.OnAir, is BroadcastStatus.Final, is BroadcastStatus.NotStarted, is BroadcastStatus.Untimed -> rowMeta(row)
}

/** What the right end of a broadcast row shows, as kit.js's when() draws it; a replay its play ring. */
sealed interface RowEnd {
    /** ON AIR, or LISTENING while it plays, grey when [held] (its score only as of a past moment), with the game [clock] under it. */
    data class OnAir(val listening: Boolean, val held: Boolean, val clock: String?) : RowEnd

    data object Final : RowEnd

    /** A start, [time] and its [marker] ("9:00" "pm"), the [day] over it in a list spanning days, PREGAME under it while its pregame is open. */
    data class Start(val day: String?, val time: String, val marker: String, val pregame: Boolean) : RowEnd

    /** A game with no clock time: [word] ("Time TBD", "All day"), the [day] over it in a list spanning days. */
    data class Untimed(val day: String?, val word: String) : RowEnd

    /** A replay's play ring, in its pause form while [playing] can be paused. */
    data class Replay(val playing: Boolean) : RowEnd
}

/**
 * The end of [row]'s line in a list, [listening] when it is heard now, [pausable] when it can be paused (a replay's ring
 * shows pause), [withDay] in a list spanning days, its days and times written from [today]. The words and rules are the
 * status line's ([rowStatus]), drawn in their own places.
 */
fun rowEnd(row: Matchup, listening: Boolean, pausable: Boolean, withDay: Boolean, today: ListenerDay): RowEnd = when (val status = row.status) {
    is BroadcastStatus.OnAir -> RowEnd.OnAir(listening, held = withoutLiveMark(row.gameScore?.state), clock = row.gameScore?.let { score -> scoreClock(score.state, today.zone) })

    // Kept while its postgame is listened to, as a pregame row keeps its start.
    is BroadcastStatus.Final -> RowEnd.Final

    is BroadcastStatus.NotStarted -> start(shownStart(status), pregame = status is BroadcastStatus.Pregame, day = if (withDay) dayName(day = shownStart(status).toLocalDateTime(today.zone).date, today = today.date) else null, zone = today.zone)

    // Open or not, listened to or not: nobody knows whether its game has started.
    is BroadcastStatus.Untimed -> RowEnd.Untimed(day = if (withDay) dayName(day = status.day, today = today.date) else null, word = untimedLabel(status.kind))

    is BroadcastStatus.Replay -> RowEnd.Replay(playing = pausable)
}

/** The status line, in the words and colours of the rows before the redesign, its days and times written from [today]. The game sheet's. */
fun rowStatus(row: Matchup, listening: Boolean, withDay: Boolean, today: ListenerDay): AnnotatedString {
    val colors = Sideline.colors
    fun plain(text: String, color: Color) = AnnotatedString(text, SpanStyle(color = color))
    return when (val status = row.status) {
        is BroadcastStatus.OnAir -> onAirStatus(row, listening, today.zone)

        // Quiet, and kept while its postgame is listened to, as a pregame row keeps its start.
        is BroadcastStatus.Final -> plain("Final", colors.secondary)

        is BroadcastStatus.StartsAt -> plain(startText(status, withDay, today), colors.ink)

        is BroadcastStatus.Pregame -> pregameStatus(status, withDay, today)

        // Open or not, listened to or not: nobody knows whether its game has started.
        is BroadcastStatus.Untimed -> plain(if (withDay) dayAndUntimed(status, today.date) else untimedLabel(status.kind), colors.ink)

        // Green stays for what is on air now.
        is BroadcastStatus.Replay -> plain(if (listening) "Listening" else replayDate(status.date, today.date, today.zone), colors.ink)
    }
}

/** "9:00 pm" at [time] in [zone] as a [RowEnd.Start], its marker apart, as the end of a row draws it smaller. */
private fun start(time: Instant, pregame: Boolean, day: String?, zone: TimeZone): RowEnd.Start {
    val written = startTime(time, zone)
    return RowEnd.Start(day = day, time = written.substringBeforeLast(' '), marker = written.substringAfterLast(' '), pregame = pregame)
}

private fun startText(status: BroadcastStatus.NotStarted, withDay: Boolean, today: ListenerDay): String = if (withDay) dayAndTime(shownStart(status), today.date, today.zone) else startTime(shownStart(status), today.zone)

/** With the feed's score state while the game is in play. No green beside a score only as of a past moment. */
private fun onAirStatus(row: Matchup, listening: Boolean, zone: TimeZone): AnnotatedString {
    val colors = Sideline.colors
    return buildAnnotatedString {
        withStyle(SpanStyle(color = if (withoutLiveMark(row.gameScore?.state)) colors.secondary else colors.onAir)) { append(if (listening) "Listening" else "On air") }
        row.gameScore?.let { score -> append(scoreAfter(score.state, zone, colors.secondary)) }
    }
}

/** The owner's rule: the game's start stays on the row until the game starts, listened to or not. */
private fun pregameStatus(status: BroadcastStatus.Pregame, withDay: Boolean, today: ListenerDay): AnnotatedString = buildAnnotatedString {
    append(startText(status, withDay, today))
    withStyle(SpanStyle(color = Sideline.colors.onAir)) { append(" Pregame") }
}

/** [scoreClock] in [zone] after the status: [dimmed] unless current. */
private fun scoreAfter(state: ScoreState, zone: TimeZone, dimmed: Color): AnnotatedString {
    val clock = checkNotNull(scoreClock(state, zone)) { "A final score on a row on air: the status table gives a final only to a final row" }
    return AnnotatedString(" · $clock", SpanStyle(color = if (state is ScoreState.Current) Color.Unspecified else dimmed))
}
