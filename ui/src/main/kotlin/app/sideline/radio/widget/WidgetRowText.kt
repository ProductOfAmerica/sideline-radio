package app.sideline.radio.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxWidth
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.isShownAtFullStrength
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.shownStart
import app.sideline.radio.rules.scoreClock
import app.sideline.radio.rules.startTime
import app.sideline.radio.rules.untimedLabel
import app.sideline.radio.rules.withoutLiveMark
import app.sideline.radio.ui.components.withFeedScore
import app.sideline.radio.ui.theme.Sideline
import kotlinx.datetime.TimeZone

// The row's text, in the spec's sizes (kit.css's .title and .sub, and .widget .sub .g) and the app's colours.

internal val INK = ColorProvider(Sideline.colors.ink)
internal val SECONDARY = ColorProvider(Sideline.colors.secondary)
internal val ON_AIR = ColorProvider(Sideline.colors.onAir)

/** The names' size; the row's height is worked out from it. */
internal val NAMES_SIZE = 14.5.sp

/** The status's size; the row's height is worked out from it. */
internal val STATUS_SIZE = 12.sp

private val NAMES = TextStyle(color = INK, fontSize = NAMES_SIZE, fontWeight = FontWeight.Bold)
private val STATUS = TextStyle(color = SECONDARY, fontSize = STATUS_SIZE, fontWeight = FontWeight.Normal)

/** The green words of a status: on air, listening and pregame. */
private val MARK = STATUS.copy(color = ON_AIR, fontWeight = FontWeight.Bold)

/**
 * As Live's rowNames: "Gonzaga v Yale", or "Gonzaga 87, Yale 45" with the trailing side dimmed once
 * both have a score, the feed's when it has one, all of it dimmed when that score is only as of a past
 * moment; a show's own title. A widget's text takes one colour, so each side is its own.
 */
@Composable
internal fun Names(row: Matchup) {
    val withScore = row.withFeedScore()
    val home = withScore.home
    val away = withScore.away
    val homeScore = home.score
    val awayScore = away?.score
    val asOf = row.gameScore?.state is ScoreState.AsOf
    when {
        away == null -> Text(row.title, style = NAMES, maxLines = 1)

        homeScore == null || awayScore == null -> Text("${home.name.orEmpty()} v ${away.name}", style = NAMES, maxLines = 1)

        else -> Row(GlanceModifier.fillMaxWidth()) {
            Text("${home.name.orEmpty()} $homeScore", style = NAMES.copy(color = if (!asOf && isShownAtFullStrength(side = home, other = away)) INK else SECONDARY), maxLines = 1)
            Text(", ", style = NAMES.copy(color = SECONDARY), maxLines = 1)
            Text("${away.name} $awayScore", style = NAMES.copy(color = if (!asOf && isShownAtFullStrength(side = away, other = home)) INK else SECONDARY), maxLines = 1, modifier = GlanceModifier.defaultWeight())
        }
    }
}

/** In the words of Live's rows, its times in [zone]: "Listening" in place of "On air" on the row [listening] to. */
@Composable
internal fun Status(row: Matchup, zone: TimeZone, listening: Boolean) {
    when (val status = row.status) {
        is BroadcastStatus.OnAir -> OnAirStatus(row, zone, listening)

        is BroadcastStatus.Final -> StatusText("Final", STATUS)

        is BroadcastStatus.StartsAt -> StatusText(startTime(shownStart(status), zone), STATUS)

        is BroadcastStatus.Pregame -> Row {
            StatusText(startTime(shownStart(status), zone), STATUS)
            StatusText(" Pregame", MARK)
        }

        // Open or not, listened to or not, as on Live's rows: nobody knows whether its game has started.
        is BroadcastStatus.Untimed -> StatusText(untimedLabel(status.kind), STATUS)

        is BroadcastStatus.Replay -> error("The widget lists no replays: widgetContent leaves them out")
    }
}

/** With the feed's clock while the game is in play. No green beside a score only as of a past moment. */
@Composable
private fun OnAirStatus(row: Matchup, zone: TimeZone, listening: Boolean) {
    val state = row.gameScore?.state
    val clock = state?.let { checkNotNull(scoreClock(it, zone)) { "A final score on a row on air: the status table gives a final only to a final row" } }
    Row {
        StatusText(if (listening) "Listening" else "On air", if (withoutLiveMark(state)) MARK.copy(color = SECONDARY) else MARK)
        clock?.let { StatusText(" · $it", STATUS) }
    }
}

@Composable
private fun StatusText(text: String, style: TextStyle) {
    Text(text, style = style, maxLines = 1)
}
