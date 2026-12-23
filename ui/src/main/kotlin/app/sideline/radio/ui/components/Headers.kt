package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline

/** kit.css's .top, 56 dp, less the 16 dp of [screenPadding] above it. */
private val HEADER = 40.dp

/** Under a tab's title, so the title's centre is .top's, 30 dp under the status bar. */
private val HEADER_BELOW = 12.dp

/** A wide window's title line, centred 30 dp under the status bar as a phone's title is, its control beside it. */
private val HEADER_LINE = 52.dp

/** The widest a segmented control stands on a wide window's title line. */
private val BESIDE_WIDEST = 280.dp

/**
 * A tab's header as a list's item: [title] with [action] at its end, and in a [wide] window [beside] on its line too, at
 * most [besideWidest]. A narrow window draws [beside] in an item of its own ([besideItem]), which a wide one leaves empty,
 * so that every item keeps its place as the window turns.
 */
fun LazyListScope.headerItem(
    title: String,
    wide: Boolean,
    action: @Composable () -> Unit,
    beside: @Composable (Modifier) -> Unit,
    besideWidest: Dp = BESIDE_WIDEST,
) {
    item(key = "header", contentType = "header") {
        val onLine: (@Composable () -> Unit)? = if (wide) ({ beside(Modifier) }) else null
        ScreenHeader(title, action, besideWidest, onLine)
    }
}

/** [beside] under a narrow window's title, placed by [modifier]; empty in a [wide] one, whose header holds it. */
fun LazyListScope.besideItem(key: String, contentType: String, wide: Boolean, beside: @Composable (Modifier) -> Unit, modifier: Modifier) {
    item(key = key, contentType = contentType) { if (!wide) beside(modifier) }
}

/**
 * A tab's title, with [action] (the settings button) at the right, centred on the title's line. A wide window's line
 * also holds [beside], what a narrow one has under it (a segmented control or the search field), at most [besideWidest].
 */
@Composable
fun ScreenHeader(title: String, action: @Composable () -> Unit = {}, besideWidest: Dp = BESIDE_WIDEST, beside: (@Composable () -> Unit)? = null) {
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
