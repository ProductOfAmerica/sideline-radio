package app.sideline.radio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline

/** What covers the bottom of a screen: the floating bar, or the system bar when there is none. The shell sets it. */
val LocalBottomChrome = compositionLocalOf { 0.dp }

/** The smallest size of a thing that is tapped, as the spec sets it. */
internal val TOUCH_TARGET = 48.dp

private val PANEL_RADIUS: Dp = CARD_CORNER
private val PANEL_SINGLE = RoundedCornerShape(PANEL_RADIUS)
private val PANEL_TOP = RoundedCornerShape(topStart = PANEL_RADIUS, topEnd = PANEL_RADIUS)
private val PANEL_BOTTOM = RoundedCornerShape(bottomStart = PANEL_RADIUS, bottomEnd = PANEL_RADIUS)

/** Content padding for a scrolling screen: clear of the status bar and of the floating bottom bar. */
@Composable
fun screenPadding(): PaddingValues = PaddingValues(
    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 16.dp,
    bottom = LocalBottomChrome.current + 24.dp,
)

/**
 * A screen's title with one quiet line under it. [action] sits at the right, centred on the title's
 * line. It may be taller than the line without making the header taller.
 */
@Composable
fun ScreenHeader(title: String, action: @Composable () -> Unit = {}, subtitle: @Composable () -> Unit = {}) {
    Column {
        Box(Modifier.fillMaxWidth()) {
            BasicText(title, style = Sideline.type.title.copy(color = Sideline.colors.ink), modifier = Modifier.padding(horizontal = 20.dp))
            Box(Modifier.matchParentSize().padding(end = 8.dp).wrapContentHeight(Alignment.CenterVertically, unbounded = true), contentAlignment = Alignment.CenterEnd) { action() }
        }
        Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 5.dp)) { subtitle() }
    }
}

/** The quiet line under a screen title, green with a dot when it is about something on air. */
@Composable
fun StatusLine(text: String, live: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (live) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(Sideline.colors.onAir))
            Spacer(Modifier.width(6.dp))
        }
        BasicText(text, style = Sideline.type.label.copy(color = if (live) Sideline.colors.onAir else LocalMutedInk.current))
    }
}

/** Square show or episode artwork, on an inner-card square until it loads or when there is none. */
@Composable
fun Artwork(url: String?, size: Dp, corner: Dp) {
    ListImage(url, size, size, Modifier.size(size).clip(RoundedCornerShape(corner)).background(Sideline.colors.inner), crop = true)
}

/** The way back from a page opened on top of a tab, for its top left. */
@Composable
fun BackButton(onClick: () -> Unit) {
    RoundButton(Icons.ChevronLeft, "Back", onClick)
}

/** The spec's round panel button around an icon, as the settings button: back, and the player's close and drive mode. */
@Composable
fun RoundButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.size(TOUCH_TARGET).ringed(Sideline.colors.panel).roundClickable(onClick), contentAlignment = Alignment.Center) {
        Icon(icon, Sideline.colors.ink, Modifier.size(18.dp), contentDescription = description)
    }
}

/** A divider across the whole width, as the spec draws a sheet's: between a panel's parts, and over the player's dock. */
@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Sideline.colors.hairline))
}

/** The small grey label above a panel. */
@Composable
fun SectionLabel(text: String) {
    BasicText(
        text,
        style = Sideline.type.label.copy(color = LocalMutedInk.current),
        modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 8.dp),
    )
}

/**
 * Rows sharing one rounded panel, divided by hairlines. Each row is its own lazy item, so a long
 * list stays cheap. [key] must be unique in the whole list, not only in this panel.
 */
fun <T> LazyListScope.panelRows(
    rows: List<T>,
    key: (T) -> Any,
    contentType: (T) -> Any = { "panel-row" },
    row: @Composable (T) -> Unit,
) {
    itemsIndexed(rows, key = { _, item -> key(item) }, contentType = { _, item -> contentType(item) }) { index, item ->
        val shape = when {
            rows.size == 1 -> PANEL_SINGLE
            index == 0 -> PANEL_TOP
            index == rows.lastIndex -> PANEL_BOTTOM
            else -> RectangleShape
        }
        val modifier = if (shape === RectangleShape) {
            Modifier.padding(horizontal = 12.dp).background(Sideline.colors.panel)
        } else {
            Modifier.padding(horizontal = 12.dp).clip(shape).background(Sideline.colors.panel)
        }
        Column(modifier) {
            if (index > 0) Hairline(Modifier.padding(horizontal = 12.dp))
            row(item)
        }
    }
}
