package app.sideline.radio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline
import coil3.compose.AsyncImagePainter

/** What covers the bottom of a screen: the floating bar, or the system bar when there is none. The shell sets it. */
val LocalBottomChrome = compositionLocalOf { 0.dp }

/** The width of the tabs' rail at the start of the content, none over a sheet or the player. The shell sets it. */
val LocalRail = compositionLocalOf { 0.dp }

/** The smallest size of a thing that is tapped, as the spec sets it. */
internal val TOUCH_TARGET = 48.dp

/** kit.css's .top, 56 dp, less the 16 dp of [screenPadding] above it. */
private val HEADER = 40.dp

/** Under a tab's title, so the title's centre is .top's, 30 dp under the status bar. */
private val HEADER_BELOW = 12.dp

/** The space over a [SectionLabel]: kit.css's .sec. */
private val SECTION_TOP = 26.dp

/** The space over a [SectionLabel] where the window is short. */
private val SHORT_SECTION_TOP = 12.dp

/** A wide window's title line, centred 30 dp under the status bar as a phone's title is, its control beside it. */
private val HEADER_LINE = 52.dp

/** Over a wide window's title line, under the status bar. */
private val HEADER_LINE_TOP = 4.dp

/**
 * What is beside the content: a navigation bar or a camera cutout at a side of the window. What is read or tapped keeps
 * clear of it; grounds, washes and scrims do not.
 */
internal val sideInsets: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)

/**
 * Content padding for a scrolling screen: clear of the status bar, of [sideInsets], of the tabs' rail and of the floating
 * bottom bar. A wide window has no bar: its list ends above what floats there ([endsAboveChrome]). Content that would be
 * wider than [widest] is kept that wide, in the middle of what is left.
 */
@Composable
fun screenPadding(widest: Dp = Dp.Infinity): PaddingValues {
    val sides = sideInsets.asPaddingValues()
    val direction = LocalLayoutDirection.current
    val start = sides.calculateStartPadding(direction) + LocalRail.current
    val end = sides.calculateEndPadding(direction)
    val spare = ((windowWidth() - start - end - widest) / 2).coerceAtLeast(0.dp)
    val wide = wideWindow()
    return PaddingValues(
        start = start + spare,
        top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + if (wide) HEADER_LINE_TOP else 16.dp,
        end = end + spare,
        bottom = if (wide) 24.dp else LocalBottomChrome.current + 24.dp,
    )
}

/**
 * For a scrolling screen's list in a wide window, where nothing has a ground of its own at the bottom: it ends above
 * what floats there, so no row shows under the mini player, while the screen's wash still runs down behind.
 */
@Composable
internal fun Modifier.endsAboveChrome(): Modifier = if (wideWindow()) padding(bottom = LocalBottomChrome.current) else this

/**
 * A tab's title, with [action] (the settings button) at the right, centred on the title's line. A wide window's line
 * also holds [beside], what a narrow one has under it (a segmented control or the search field), at most [besideWidest].
 */
@Composable
fun ScreenHeader(title: String, action: @Composable () -> Unit = {}, besideWidest: Dp = 280.dp, beside: (@Composable () -> Unit)? = null) {
    if (beside != null) {
        HeaderLine(title, action, beside, besideWidest)
        return
    }
    Box(Modifier.fillMaxWidth().height(HEADER).padding(bottom = HEADER_BELOW)) {
        BasicText(
            title,
            style = Sideline.type.title.copy(color = Sideline.colors.ink),
            modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 20.dp).wrapContentHeight(unbounded = true).semantics { heading() }.refreshAction(),
        )
        // 7 and the button's own 13 put a 22 dp icon 20 dp from the edge, as kit.css's .top does.
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 7.dp).wrapContentHeight(unbounded = true)) { action() }
    }
}

@Composable
private fun HeaderLine(title: String, action: @Composable () -> Unit, beside: @Composable () -> Unit, besideWidest: Dp) {
    // Wider with larger text, so that the words in it keep their room.
    val widest = besideWidest * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Row(Modifier.fillMaxWidth().heightIn(min = HEADER_LINE), verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            title,
            style = Sideline.type.title.copy(color = Sideline.colors.ink),
            modifier = Modifier.padding(start = 20.dp, end = 22.dp).semantics { heading() }.refreshAction(),
        )
        Box(Modifier.weight(1f)) { Box(Modifier.widthIn(max = widest)) { beside() } }
        Box(Modifier.padding(start = 12.dp, end = 7.dp)) { action() }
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

/**
 * Square show or episode artwork, on an inner-card square until it loads; with none, or none that loads, the quiet
 * headphones mark ([NoArtwork]).
 */
@Composable
fun Artwork(url: String?, size: Dp, corner: Dp) {
    var missing by remember(url) { mutableStateOf(url == null) }
    if (missing) {
        NoArtwork(size, corner = corner)
        return
    }
    val square = Modifier.size(size).clip(RoundedCornerShape(corner)).background(Sideline.colors.inner)
    ListImage(url, size, size, square, crop = true, onState = { state -> missing = state is AsyncImagePainter.State.Error })
}

/** The way back from a page opened on top of a tab, for its top left: kit.js's backTop() chevron, plain at 24 dp. */
@Composable
fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(Icons.ChevronLeft, "Back", onClick, modifier, size = 24.dp)
}

/** [content] measured always and placed only while [shown], which is read as this places: not placed, it is not drawn, hit, focused or read out. */
@Composable
internal fun PlacedWhile(shown: () -> Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val placeables = measurables.map { measurable -> measurable.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val width = placeables.fold(constraints.minWidth) { widest, placeable -> maxOf(widest, placeable.width) }
        val height = placeables.fold(constraints.minHeight) { tallest, placeable -> maxOf(tallest, placeable.height) }
        layout(width, height) {
            if (shown()) placeables.forEach { placeable -> placeable.place(x = 0, y = 0) }
        }
    }
}

/** A divider across the whole width: between two details ([KeyValueRow]), a panel's parts, and over the player's dock. */
@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Sideline.colors.hairline))
}

/**
 * A list's label in small bold capitals: kit.css's .sec, [top] under what is above it, less in a short window. [starred] puts a small star before
 * it ("My teams"); [link] a quiet text button after it ("Edit"), which calls [onLink].
 */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, starred: Boolean = false, link: String? = null, onLink: () -> Unit = {}, top: Dp = sectionTop()) {
    val colors = Sideline.colors
    val style = Sideline.type.section
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = top, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (starred) {
            Icon(Icons.Star, colors.ink, Modifier.size(13.dp))
            Spacer(Modifier.width(7.dp))
        }
        BasicText(
            text.uppercase(),
            style = style.copy(color = colors.ink),
            maxLines = if (largeText()) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() }.refreshAction(),
        )
        link?.let {
            BasicText(
                it.uppercase(),
                style = style.copy(color = LocalMutedInk.current),
                maxLines = 1,
                modifier = Modifier.padding(start = 12.dp).clickable(role = Role.Button, onClick = onLink),
            )
        }
    }
}

@Composable
private fun sectionTop(): Dp = if (shortAndWide()) SHORT_SECTION_TOP else SECTION_TOP
