package app.sideline.radio.widget

import androidx.compose.runtime.Composable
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

// The row's text, in the colours of Live's rows.

internal val INK = ColorProvider(Sideline.colors.ink)
internal val SECONDARY = ColorProvider(Sideline.colors.secondary)
internal val ON_AIR = ColorProvider(Sideline.colors.onAir)

private val NAMES = TextStyle(color = INK, fontSize = Sideline.type.label.fontSize, fontWeight = FontWeight.Medium)
private val STATUS = TextStyle(color = INK, fontSize = Sideline.type.caption.fontSize, fontWeight = FontWeight.Medium)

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

/** In the words and colours of Live's rows, its times in [zone]. */
@Composable
internal fun Status(row: Matchup, zone: TimeZone) {
    when (val status = row.status) {
        is BroadcastStatus.OnAir -> OnAirStatus(row, zone)

        // Quiet, as on Live's rows.
        is BroadcastStatus.Final -> StatusText("Final", SECONDARY)

        is BroadcastStatus.StartsAt -> StatusText(startTime(shownStart(status), zone), INK)

        is BroadcastStatus.Pregame -> Row {
            StatusText(startTime(shownStart(status), zone), INK)
            StatusText(" Pregame", ON_AIR)
        }

        // Open or not, as on Live's rows.
        is BroadcastStatus.Untimed -> StatusText(untimedLabel(status.kind), INK)

        is BroadcastStatus.Replay -> error("The widget lists no replays: widgetContent leaves them out")
    }
}

/** With the feed's clock while the game is in play. No green beside a score only as of a past moment. */
@Composable
private fun OnAirStatus(row: Matchup, zone: TimeZone) {
    val state = row.gameScore?.state
    val clock = state?.let { checkNotNull(scoreClock(it, zone)) { "A final score on a row on air: the status table gives a final only to a final row" } }
    Row {
        StatusText("On air", if (withoutLiveMark(state)) SECONDARY else ON_AIR)
        clock?.let { StatusText(" · $it", SECONDARY) }
    }
}

@Composable
private fun StatusText(text: String, color: ColorProvider) {
    Text(text, style = STATUS.copy(color = color), maxLines = 1)
}
