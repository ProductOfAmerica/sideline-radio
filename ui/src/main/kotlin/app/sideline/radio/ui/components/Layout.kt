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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline

/** What covers the bottom of a screen: the floating bar, or the system bar when there is none. The shell sets it. */
val LocalBottomChrome = compositionLocalOf { 0.dp }

/** The smallest size of a thing that is tapped, as the spec sets it. */
internal val TOUCH_TARGET = 48.dp

/** kit.css's .top, 56 dp, less the 16 dp of [screenPadding] above it. */
private val HEADER = 40.dp

/** Under a tab's title, so the title's centre is .top's, 30 dp under the status bar. */
private val HEADER_BELOW = 12.dp

/** The space over a [SectionLabel]: kit.css's .sec. */
private val SECTION_TOP = 26.dp

/** Under this a window is short: Android's compact height, which a phone sideways is. */
private val SHORT_WINDOW = 480.dp

/** From this a window holds two columns. */
private val TWO_COLUMNS = 600.dp

/**
 * What is beside the content: a navigation bar or a camera cutout at a side of the window. What is read or tapped keeps
 * clear of it; grounds, washes and scrims do not.
 */
internal val sideInsets: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)

/** Whether the window is too short to stack art over its controls, and wide enough to set them side by side. */
@Composable
internal fun shortAndWide(): Boolean {
    val window = LocalWindowInfo.current.containerDpSize
    return window.height < SHORT_WINDOW && window.width >= TWO_COLUMNS
}

/** The controls' width of the [space] they share with the art beside them: half, but never under [least], under which their buttons shrink. */
internal fun controlsBeside(space: Int, least: Int): Int = maxOf(space - space / 2, least)

/** Content padding for a scrolling screen: clear of the status bar, of [sideInsets] and of the floating bottom bar. */
@Composable
fun screenPadding(): PaddingValues {
    val sides = sideInsets.asPaddingValues()
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = sides.calculateStartPadding(direction),
        top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 16.dp,
        end = sides.calculateEndPadding(direction),
        bottom = LocalBottomChrome.current + 24.dp,
    )
}

/** A tab's title, with [action] (the settings button) at the right, centred on the title's line. */
@Composable
fun ScreenHeader(title: String, action: @Composable () -> Unit = {}) {
    Box(Modifier.fillMaxWidth().height(HEADER).padding(bottom = HEADER_BELOW)) {
        BasicText(
            title,
            style = Sideline.type.title.copy(color = Sideline.colors.ink),
            modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 20.dp).wrapContentHeight(unbounded = true).semantics { heading() },
        )
        // 7 and the button's own 13 put a 22 dp icon 20 dp from the edge, as kit.css's .top does.
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 7.dp).wrapContentHeight(unbounded = true)) { action() }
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
 * A list's label in small bold capitals: kit.css's .sec, [top] under what is above it. [starred] puts a small star before
 * it ("My teams"); [link] a quiet text button after it ("Edit"), which calls [onLink].
 */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, starred: Boolean = false, link: String? = null, onLink: () -> Unit = {}, top: Dp = SECTION_TOP) {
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        link?.let {
            BasicText(
                it.uppercase(),
                style = style.copy(color = colors.secondary),
                maxLines = 1,
                modifier = Modifier.padding(start = 12.dp).clickable(role = Role.Button, onClick = onLink),
            )
        }
    }
}
