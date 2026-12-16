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
import app.sideline.radio.MAIN_ACTIVITY
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.withoutScores
import app.sideline.radio.lists.WidgetContent
import app.sideline.radio.lists.canPlayAt
import app.sideline.radio.playIntent
import app.sideline.radio.ui.R
import app.sideline.radio.ui.components.BADGE
import app.sideline.radio.ui.components.BADGE_OVERLAP
import app.sideline.radio.ui.components.CARD_CORNER
import app.sideline.radio.ui.components.TOUCH_TARGET
import app.sideline.radio.ui.theme.Sideline

// The app's dark look (ui/theme/Theme.kt); the panel, badge and play button drawables carry its
// colours too. A widget cannot use the app's typeface, so its text is in the system's, at the sizes
// and weights of the app's styles.

private val HAIRLINE = Sideline.colors.hairline

private val LABEL = TextStyle(color = SECONDARY, fontSize = Sideline.type.label.fontSize, fontWeight = FontWeight.Medium)
private val BODY = TextStyle(color = INK, fontSize = Sideline.type.body.fontSize, fontWeight = FontWeight.Medium)

// Live's badge sizes (BADGE and BADGE_OVERLAP, from ui/components/RowArt.kt) and its play button, TOUCH_TARGET.
private val BADGE_LOGO = 18.dp
private val HAIRLINE_HEIGHT = 1.dp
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

/** [draw] at the size the launcher asks for, telling [onRows] how many rows it showed. */
@Composable
internal fun Widget(draw: WidgetDraw, onRows: (Int) -> Unit) {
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
        when (val content = draw.content) {
            WidgetContent.NothingSaved -> Line("No schedule saved")

            WidgetContent.OutOfDate -> Line("Saved schedule out of date")

            WidgetContent.NothingOn -> Line("Nothing on today")

            is WidgetContent.Rows -> {
                // None when the font is so large that not even one row fits the height.
                val visibleRowCount = ((LocalSize.current.height - metrics.header) / metrics.row).toInt().coerceAtLeast(0)
                SideEffect { onRows(visibleRowCount) }
                Rows(content.rows.take(visibleRowCount), draw, metrics)
            }
        }
    }
}

/** The heights that depend on the font size, in dp. */
private class Metrics(fontScale: Float) {
    /** The names over the status. */
    private val lines: Dp = ((Sideline.type.label.fontSize.value + Sideline.type.caption.fontSize.value) * LINE_SPACING * fontScale).dp

    /** Its two lines or the play button, whichever is taller, the padding around them and the hairline above. */
    val row: Dp = max(TOUCH_TARGET, lines) + ROW_PADDING * 2 + HAIRLINE_HEIGHT

    /** Its line, the padding around it and the hairline under it. */
    val header: Dp = (Sideline.type.label.fontSize.value * LINE_SPACING * fontScale).dp + HEADER_PADDING * 2 + HAIRLINE_HEIGHT
}

@Composable
private fun Line(text: String) {
    Text(text, style = BODY.copy(color = SECONDARY), modifier = GlanceModifier.padding(horizontal = HEADER_SIDE, vertical = 8.dp))
}

/** Under the header and between rows, from edge to edge. */
@Composable
private fun Hairline() {
    Box(GlanceModifier.fillMaxWidth().height(HAIRLINE_HEIGHT).background(HAIRLINE)) {}
}

@Composable
private fun Rows(rows: List<Matchup>, draw: WidgetDraw, metrics: Metrics) {
    // A widget's container shows ten children at most, so the rows go in groups of ten.
    Column(GlanceModifier.fillMaxWidth()) {
        rows.chunked(MAX_CHILDREN).forEachIndexed { group, chunk ->
            Column(GlanceModifier.fillMaxWidth()) {
                chunk.forEachIndexed { index, row -> GameRow(row, first = group == 0 && index == 0, draw, metrics) }
            }
        }
    }
}

/**
 * Live's compact row, as the widget draws it: the badges, the names, the status, and a play button
 * on a row that can be played now. A tap anywhere on the row opens the app on the broadcast.
 */
@Composable
private fun GameRow(row: Matchup, first: Boolean, draw: WidgetDraw, metrics: Metrics) {
    val context = LocalContext.current
    Column(GlanceModifier.fillMaxWidth().clickable(actionStartActivity(playIntent(context, row.id)))) {
        // The header's own line is above the first.
        if (!first) Hairline()
        Row(
            GlanceModifier.fillMaxWidth().height(metrics.row - HAIRLINE_HEIGHT).padding(start = 13.dp, end = 6.dp, top = ROW_PADDING, bottom = ROW_PADDING),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Badges(row, draw)
            Column(GlanceModifier.defaultWeight().padding(start = 9.dp)) {
                Names(if (draw.scores) row else row.withoutScores())
                Status(row, draw.zone)
            }
            // None on a broadcast not open yet: the app says when it starts.
            if (row.canPlayAt(draw.now)) {
                Spacer(GlanceModifier.width(9.dp))
                Image(ImageProvider(R.drawable.widget_play), contentDescription = "Play", modifier = GlanceModifier.size(TOUCH_TARGET))
            }
        }
    }
}

/** The two teams' badges, the away team's over the home team's; a show's one, in the same width so names line up. */
@Composable
private fun Badges(row: Matchup, draw: WidgetDraw) {
    Box(GlanceModifier.width(BADGE * 2 - BADGE_OVERLAP)) {
        Badge(row.home.logoUrl, draw)
        row.away?.let { away -> Box(GlanceModifier.padding(start = BADGE - BADGE_OVERLAP)) { Badge(away.logoUrl, draw) } }
    }
}

/** White under a logo, as Live's rows draw one; dark with none on this device, as an empty white disc stands out. */
@Composable
private fun Badge(url: String?, draw: WidgetDraw) {
    val logo = url?.let(draw.logos::get)
    Box(GlanceModifier.size(BADGE).background(ImageProvider(if (logo == null) R.drawable.widget_badge_empty else R.drawable.widget_badge)), contentAlignment = Alignment.Center) {
        logo?.let { bitmap ->
            Image(ImageProvider(bitmap), contentDescription = null, modifier = GlanceModifier.size(BADGE_LOGO), contentScale = ContentScale.Fit)
        }
    }
}
