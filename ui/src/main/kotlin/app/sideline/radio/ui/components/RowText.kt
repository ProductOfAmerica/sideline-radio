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
import app.sideline.radio.rules.replayDate
import app.sideline.radio.rules.scoreClock
import app.sideline.radio.rules.startTime
import app.sideline.radio.rules.untimedLabel
import app.sideline.radio.rules.withoutLiveMark
import app.sideline.radio.ui.theme.Sideline
import kotlinx.datetime.TimeZone

/**
 * "Gonzaga v Yale", or "Gonzaga 87, Yale 45" with the trailing side dimmed once both have a score, the
 * feed's when it has one ([Matchup.gameScore]), all of it dimmed when that score is only as of a past moment; a
 * show's own title.
 */
fun rowNames(row: Matchup): AnnotatedString {
    val shown = row.withFeedScore()
    val home = shown.home
    val away = shown.away
    val homeScore = home.score
    val awayScore = away?.score
    val asOf = row.gameScore?.state is ScoreState.AsOf
    return when {
        away == null -> AnnotatedString(row.title)

        homeScore == null || awayScore == null -> AnnotatedString("${home.name.orEmpty()} v ${away.name}")

        else -> {
            val colors = Sideline.colors
            buildAnnotatedString {
                withStyle(SpanStyle(color = if (!asOf && isShownAtFullStrength(side = home, other = away)) colors.ink else colors.secondary)) { append("${home.name.orEmpty()} $homeScore") }
                withStyle(SpanStyle(color = colors.secondary)) { append(", ") }
                withStyle(SpanStyle(color = if (!asOf && isShownAtFullStrength(side = away, other = home)) colors.ink else colors.secondary)) { append("${away.name} $awayScore") }
            }
        }
    }
}

/** This row with the feed's score in its sides when it has one ([Matchup.gameScore]), as its row and its matchup card show it. */
fun Matchup.withFeedScore(): Matchup = gameScore?.let { score -> copy(home = home.copy(score = score.home), away = away?.copy(score = score.away)) } ?: this

/** The status line, in the words and colours of the rows before the redesign, its days and times written from [today]. Also the game sheet's. */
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
