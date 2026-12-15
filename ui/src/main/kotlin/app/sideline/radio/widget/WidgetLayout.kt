package app.sideline.radio.widget

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.sideline.radio.MAIN_ACTIVITY
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.leads
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.shownStart
import app.sideline.radio.data.withoutScores
import app.sideline.radio.lists.WidgetContent
import app.sideline.radio.lists.canPlayAt
import app.sideline.radio.playIntent
import app.sideline.radio.rules.startTime
import app.sideline.radio.rules.untimedLabel
import app.sideline.radio.rules.withoutLiveMark
import app.sideline.radio.ui.R
import app.sideline.radio.ui.components.CARD_CORNER
import app.sideline.radio.ui.theme.Sideline

// The app's dark look (ui/theme/Theme.kt); the panel, badge and play button drawables carry its
// colours too. A widget cannot use the app's typeface, so its text is in the system's, at the sizes
// and weights of the app's styles.

private val HAIRLINE = Sideline.colors.hairline
private val INK = ColorProvider(Sideline.colors.ink)
private val SECONDARY = ColorProvider(Sideline.colors.secondary)
private val ON_AIR = ColorProvider(Sideline.colors.onAir)

private val LABEL = TextStyle(color = SECONDARY, fontSize = Sideline.type.label.fontSize, fontWeight = FontWeight.Medium)
private val NAMES = LABEL.copy(color = INK)
private val STATUS = TextStyle(color = INK, fontSize = Sideline.type.caption.fontSize, fontWeight = FontWeight.Medium)
private val BODY = TextStyle(color = INK, fontSize = Sideline.type.body.fontSize, fontWeight = FontWeight.Medium)

// Live's badge sizes (ui/components/RowArt.kt), and its 48 dp play button.
private val BADGE = 24.dp
private val BADGE_LOGO = 18.dp
private val BADGE_OVERLAP = 6.dp
private val PLAY = 48.dp
private val ROW_PADDING = 4.dp
private val HEADER_PADDING = 11.dp
private val HEADER_SIDE = 15.dp

/** A line of text's height over its font size, with room to spare so a row is never cut. */
private const val LINE_SPACING = 1.35f
private const val MAX_CHILDREN = 10

// Layout, as the spec's frame 19 draws it. Row heights are worked out ahead, because a widget
// cannot measure its content to see how many rows fit. Text grows with the listener's font size.

/** The most rows any widget could show: as many as fit the screen's height. */
fun mostRows(context: Context): Int {
    val metrics = Metrics(context.resources.configuration.fontScale)
    val screen = context.resources.displayMetrics.run { (heightPixels / density).dp }
    return (screen / metrics.row).toInt()
}

/** [shown] at the size the launcher asks for, telling [onRows] how many rows it showed. */
@Composable
internal fun Widget(shown: Shown, onRows: (Int) -> Unit) {
    val context = LocalContext.current
    val metrics = Metrics(context.resources.configuration.fontScale)
    Column(
        GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            // The panel with its hairline edge.
            .background(ImageProvider(R.drawable.widget_panel))
            // Android 12 and later clip to this; the drawable draws the same corner for the edge.
            .cornerRadius(CARD_CORNER),
    ) {
        Text(
            "Tonight",
            style = LABEL,
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(horizontal = HEADER_SIDE, vertical = HEADER_PADDING)
                .clickable(actionStartActivity(ComponentName(context, MAIN_ACTIVITY))),
        )
        Hairline()
        when (val content = shown.content) {
            WidgetContent.NothingSaved -> Line("No schedule saved")

            WidgetContent.OutOfDate -> Line("Saved schedule out of date")

            WidgetContent.NothingOn -> Line("Nothing on today")

            is WidgetContent.Rows -> {
                // None when the font is so large that not even one row fits the height.
                val fitting = ((LocalSize.current.height - metrics.header) / metrics.row).toInt().coerceAtLeast(0)
                SideEffect { onRows(fitting) }
                Rows(content.rows.take(fitting), shown, metrics)
            }
        }
    }
}

/** The heights that depend on the font size, in dp. */
private class Metrics(fontScale: Float) {
    /** The names over the status. */
    private val lines: Dp = ((Sideline.type.label.fontSize.value + Sideline.type.caption.fontSize.value) * LINE_SPACING * fontScale).dp

    /** Its two lines or the play button, whichever is taller, the padding around them and the hairline above. */
    val row: Dp = max(PLAY, lines) + ROW_PADDING * 2 + 1.dp

    /** Its line, the padding around it and the hairline under it. */
    val header: Dp = (Sideline.type.label.fontSize.value * LINE_SPACING * fontScale).dp + HEADER_PADDING * 2 + 1.dp
}

@Composable
private fun Line(text: String) {
    Text(text, style = BODY.copy(color = SECONDARY), modifier = GlanceModifier.padding(horizontal = HEADER_SIDE, vertical = 8.dp))
}

/** Under the header and between rows, from edge to edge. */
@Composable
private fun Hairline() {
    Box(GlanceModifier.fillMaxWidth().height(1.dp).background(HAIRLINE)) {}
}

@Composable
private fun Rows(rows: List<Matchup>, shown: Shown, metrics: Metrics) {
    // A widget's container shows ten children at most, so the rows go in groups of ten.
    Column(GlanceModifier.fillMaxWidth()) {
        rows.chunked(MAX_CHILDREN).forEachIndexed { group, chunk ->
            Column(GlanceModifier.fillMaxWidth()) {
                chunk.forEachIndexed { index, row -> GameRow(row, first = group == 0 && index == 0, shown, metrics) }
            }
        }
    }
}

/**
 * Live's compact row, as the widget draws it: the badges, the names, the status, and a play button
 * on a row that can be played now. A tap anywhere on the row opens the app on the broadcast.
 */
@Composable
private fun GameRow(row: Matchup, first: Boolean, shown: Shown, metrics: Metrics) {
    val context = LocalContext.current
    Column(GlanceModifier.fillMaxWidth().clickable(actionStartActivity(playIntent(context, row.id)))) {
        // The header's own line is above the first.
        if (!first) Hairline()
        Row(
            GlanceModifier.fillMaxWidth().height(metrics.row - 1.dp).padding(start = 13.dp, end = 6.dp, top = ROW_PADDING, bottom = ROW_PADDING),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Badges(row, shown)
            Column(GlanceModifier.defaultWeight().padding(start = 9.dp)) {
                Names(if (shown.scores) row else row.withoutScores())
                Status(row)
            }
            // None on a broadcast not open yet: the app says when it starts.
            if (row.canPlayAt(shown.now)) {
                Spacer(GlanceModifier.width(9.dp))
                Image(ImageProvider(R.drawable.widget_play), contentDescription = "Play", modifier = GlanceModifier.size(PLAY))
            }
        }
    }
}

/** The two teams' badges, the away team's over the home team's; a show's one, in the same width so names line up. */
@Composable
private fun Badges(row: Matchup, shown: Shown) {
    Box(GlanceModifier.width(BADGE * 2 - BADGE_OVERLAP)) {
        Badge(row.home.logoUrl, shown)
        row.away?.let { away -> Box(GlanceModifier.padding(start = BADGE - BADGE_OVERLAP)) { Badge(away.logoUrl, shown) } }
    }
}

/** White under a logo, as Live's rows draw one; dark with none on this device, as an empty white disc stands out. */
@Composable
private fun Badge(url: String?, shown: Shown) {
    val logo = url?.let(shown.logos::get)
    Box(GlanceModifier.size(BADGE).background(ImageProvider(if (logo == null) R.drawable.widget_badge_empty else R.drawable.widget_badge)), contentAlignment = Alignment.Center) {
        logo?.let { bitmap ->
            Image(ImageProvider(bitmap), contentDescription = null, modifier = GlanceModifier.size(BADGE_LOGO), contentScale = ContentScale.Fit)
        }
    }
}

/**
 * As Live's rowNames: "Gonzaga v Yale", or "Gonzaga 87, Yale 45" with the trailing side dimmed once
 * both have a score, the feed's when it has one, all of it dimmed when that score is only as of a past
 * moment; a show's own title. A widget's text takes one colour, so each side is its own.
 */
@Composable
private fun Names(row: Matchup) {
    val live = row.gameScore
    val home = live?.let { row.home.copy(score = it.home) } ?: row.home
    val away = live?.let { score -> row.away?.copy(score = score.away) } ?: row.away
    val homeScore = home.score
    val awayScore = away?.score
    val asOf = live?.state is ScoreState.AsOf
    when {
        away == null -> Text(row.title, style = NAMES, maxLines = 1)

        homeScore == null || awayScore == null -> Text("${home.name} v ${away.name}", style = NAMES, maxLines = 1)

        else -> Row(GlanceModifier.fillMaxWidth()) {
            Text("${home.name} $homeScore", style = NAMES.copy(color = if (!asOf && leads(side = home, other = away)) INK else SECONDARY), maxLines = 1)
            Text(", ", style = NAMES.copy(color = SECONDARY), maxLines = 1)
            Text("${away.name} $awayScore", style = NAMES.copy(color = if (!asOf && leads(side = away, other = home)) INK else SECONDARY), maxLines = 1, modifier = GlanceModifier.defaultWeight())
        }
    }
}

/** In the words and colours of Live's rows. */
@Composable
private fun Status(row: Matchup) {
    when (val status = row.status) {
        // With the feed's clock while the game is in play. No green beside a score only as of a past moment.
        is BroadcastStatus.OnAir -> Row {
            val score = row.gameScore
            StatusText("On air", if (withoutLiveMark(score?.state)) SECONDARY else ON_AIR)
            when (val state = score?.state) {
                is ScoreState.Current -> StatusText(" · ${state.detail}", SECONDARY)
                is ScoreState.Held -> StatusText(" · ${state.detail}", SECONDARY)
                is ScoreState.AsOf -> StatusText(" · as of ${startTime(state.at)}", SECONDARY)
                ScoreState.Final -> error("A final score on a row on air: the status table gives a final only to a final row")
                null -> Unit
            }
        }

        // Quiet, as on Live's rows.
        is BroadcastStatus.Final -> StatusText("Final", SECONDARY)

        is BroadcastStatus.StartsAt -> StatusText(startTime(shownStart(status)), INK)

        is BroadcastStatus.Pregame -> Row {
            StatusText(startTime(shownStart(status)), INK)
            StatusText(" Pregame", ON_AIR)
        }

        // Open or not, as on Live's rows.
        is BroadcastStatus.Untimed -> StatusText(untimedLabel(status.kind), INK)

        is BroadcastStatus.Replay -> error("The widget lists no replays: widgetContent leaves them out")
    }
}

@Composable
private fun StatusText(text: String, color: ColorProvider) {
    Text(text, style = STATUS.copy(color = color), maxLines = 1)
}
