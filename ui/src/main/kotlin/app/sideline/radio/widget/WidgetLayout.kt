package app.sideline.radio.widget

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.action.actionStartService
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
import app.sideline.radio.lists.isRowOf
import app.sideline.radio.playIntent
import app.sideline.radio.ui.R

// The spec's widget (design/mockups/app/s3.js, "Home screen widget"; kit.css's .widget, .row, .pair and .ringplay),
// one CSS px to the dp. The panel, badge and button drawables carry its colours. A widget cannot use the app's
// typeface, so its text is in the system's, as the spec draws it.

private val HEADER_SIZE = 12.sp
private val HEADER = TextStyle(color = INK, fontSize = HEADER_SIZE, fontWeight = FontWeight.Bold)
private val MESSAGE = TextStyle(color = SECONDARY, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)

private val CORNER = 28.dp
private val SIDE = 18.dp

/** Above the header's line: the panel's 14 and the header's own 2. */
private val HEADER_TOP = 16.dp
private val HEADER_BOTTOM = 10.dp
private val PANEL_BOTTOM = 8.dp
private val MESSAGE_TOP = 6.dp
private val MESSAGE_BOTTOM = 12.dp

private val ROW_HEIGHT = 54.dp
private val ROW_PADDING = 8.dp
private val LOGO = 30.dp
private val LOGO_ART = 21.dp

/** How far the second badge of a pair lies over the first: 0.28 of a badge. */
private val LOGO_OVERLAP = 8.4.dp

/** The dark ring around the second badge, which widget_badge_over draws outside its badge. */
private val LOGO_EDGE = 2.dp
private val PAIR_WIDTH = LOGO * 2 - LOGO_OVERLAP + LOGO_EDGE

/** Where the names start from the row's padding: the art's 52 and the 12 after it. */
private val TEXT_START = 64.dp

/** Under the names. */
private val STATUS_TOP = 2.dp
private val BUTTON = 36.dp

/** Android's least touch target, which the pause button is tapped in: wider than the button, which keeps its place. */
private val TOUCH_TARGET = 48.dp
private val BUTTON_GAP = 12.dp

/** A line of text's height over its font size, with room to spare so a row is never cut. */
private const val LINE_SPACING = 1.35f
private const val MAX_CHILDREN = 10

// Row heights are worked out ahead, because a widget cannot measure its content to see how many rows fit. Text grows
// with the listener's font size.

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
            .background(ImageProvider(R.drawable.widget_panel))
            // Android 12 and later clip to this; the drawable draws the same corner for the others.
            .cornerRadius(CORNER)
            // The header, a message and the room under the rows open the app; a row's own tap comes first.
            .clickable(actionStartActivity(ComponentName(context, MAIN_ACTIVITY))),
    ) {
        Text(
            "TODAY",
            style = HEADER,
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(start = SIDE, end = SIDE, top = HEADER_TOP, bottom = HEADER_BOTTOM),
        )
        when (val content = draw.content) {
            WidgetContent.NothingSaved -> Message("No schedule saved. Tap to load today's games.")

            WidgetContent.OutOfDate -> Message("The saved schedule is out of date. Tap to update it.")

            WidgetContent.NothingOn -> Message("Nothing on today. Tap to open the app.")

            is WidgetContent.Rows -> {
                // None when the font is so large that not even one row fits the height.
                val visibleRowCount = ((LocalSize.current.height - metrics.header - PANEL_BOTTOM) / metrics.row).toInt().coerceAtLeast(0)
                SideEffect { onRows(visibleRowCount) }
                Rows(content.rows.take(visibleRowCount), draw, metrics)
            }
        }
    }
}

/** The heights that depend on the font size, in dp. */
private class Metrics(fontScale: Float) {
    /** The names over the status. */
    private val lines: Dp = ((NAMES_SIZE.value + STATUS_SIZE.value) * LINE_SPACING * fontScale).dp + STATUS_TOP

    /** At least the spec's height, and its two lines and the padding around them. */
    val row: Dp = max(ROW_HEIGHT, lines + ROW_PADDING * 2)

    /** Its line and the padding around it. */
    val header: Dp = (HEADER_SIZE.value * LINE_SPACING * fontScale).dp + HEADER_TOP + HEADER_BOTTOM
}

/** What the widget says in place of rows. */
@Composable
private fun Message(text: String) {
    Text(text, style = MESSAGE, modifier = GlanceModifier.padding(start = SIDE, end = SIDE, top = MESSAGE_TOP, bottom = MESSAGE_BOTTOM))
}

@Composable
private fun Rows(rows: List<Matchup>, draw: WidgetDraw, metrics: Metrics) {
    // A widget's container shows ten children at most, so the rows go in groups of ten.
    Column(GlanceModifier.fillMaxWidth()) {
        rows.chunked(MAX_CHILDREN).forEach { chunk ->
            Column(GlanceModifier.fillMaxWidth()) {
                chunk.forEach { row -> GameRow(row, draw, metrics) }
            }
        }
    }
}

/**
 * One broadcast, flat on the panel: the badges, the names, the status, and a play button on a row that can be played
 * now, or a pause button on the row that is playing. A tap anywhere else on the row opens the app on the broadcast.
 */
@Composable
private fun GameRow(row: Matchup, draw: WidgetDraw, metrics: Metrics) {
    val context = LocalContext.current
    val playing = row.isRowOf(draw.playing)
    Row(
        GlanceModifier
            .fillMaxWidth()
            .height(metrics.row)
            .clickable(actionStartActivity(playIntent(context, row.id)))
            // The pause button's touch target reaches into the end padding, so the button lies where the spec has it.
            .padding(start = SIDE, end = if (playing) SIDE - (TOUCH_TARGET - BUTTON) / 2 else SIDE),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Badges(row, draw)
        Column(GlanceModifier.defaultWeight().padding(start = TEXT_START - PAIR_WIDTH)) {
            Names(if (draw.scores) row else row.withoutScores())
            Spacer(GlanceModifier.height(STATUS_TOP))
            Status(row, draw.zone, listening = playing)
        }
        when {
            playing -> {
                Spacer(GlanceModifier.width(BUTTON_GAP - (TOUCH_TARGET - BUTTON) / 2))
                Box(GlanceModifier.size(TOUCH_TARGET).clickable(actionStartService(pauseIntent(context))), contentAlignment = Alignment.Center) {
                    Image(ImageProvider(R.drawable.widget_pause), contentDescription = "Pause", modifier = GlanceModifier.size(BUTTON))
                }
            }

            // None on a broadcast not open yet: the app says when it starts.
            row.canPlayAt(draw.now) -> {
                Spacer(GlanceModifier.width(BUTTON_GAP))
                Image(ImageProvider(R.drawable.widget_play), contentDescription = "Play", modifier = GlanceModifier.size(BUTTON))
            }
        }
    }
}

/** The two teams' badges, the second over the first; a show's one, in the same width so names line up. */
@Composable
private fun Badges(row: Matchup, draw: WidgetDraw) {
    Box(GlanceModifier.width(PAIR_WIDTH).height(LOGO + LOGO_EDGE * 2)) {
        Box(GlanceModifier.padding(top = LOGO_EDGE)) { Badge(row.home.logoUrl, draw, over = false) }
        row.away?.let { away -> Box(GlanceModifier.padding(start = LOGO - LOGO_OVERLAP - LOGO_EDGE)) { Badge(away.logoUrl, draw, over = true) } }
    }
}

/**
 * White under a logo; the panel's colour in a faint ring with none on this device, as an empty white disc stands out.
 * One [over] another has a dark ring around it, outside the badge.
 */
@Composable
private fun Badge(url: String?, draw: WidgetDraw, over: Boolean) {
    val logo = url?.let(draw.logos::get)
    val ground = when {
        over && logo != null -> R.drawable.widget_badge_over
        over -> R.drawable.widget_badge_over_empty
        logo != null -> R.drawable.widget_badge
        else -> R.drawable.widget_badge_empty
    }
    val size = if (over) LOGO + LOGO_EDGE * 2 else LOGO
    Box(GlanceModifier.size(size).background(ImageProvider(ground)), contentAlignment = Alignment.Center) {
        logo?.let { bitmap ->
            Image(ImageProvider(bitmap), contentDescription = null, modifier = GlanceModifier.size(LOGO_ART), contentScale = ContentScale.Fit)
        }
    }
}
