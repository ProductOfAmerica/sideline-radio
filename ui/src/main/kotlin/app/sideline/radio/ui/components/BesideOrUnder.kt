package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** The widest an end can be and stay beside whatever it leaves: a ring, a star, a chevron. */
private val CONTROL = 56.dp

/** The room texts need beside an end, in sizes of their type: under this their lines are a few letters each. */
private const val ROOM_IN_TEXT_SIZES = 8

/** What stands between texts and an end under them. */
private val UNDER_GAP = 6.dp

/**
 * Whether what is at the end of a row goes under its texts: it is [end] pixels wide, more than a [control], and would
 * leave them [room], less than the [needed] for them to read well.
 */
internal fun goesUnder(end: Int, control: Int, room: Int, needed: Int): Boolean = end > control && room < needed

/**
 * [content], a row's texts, with [end] beside them, [gap] apart, both centred on the row's height. Where [end] would leave
 * the texts too little room, under eight sizes of [textSize] or under their longest word, it goes under them, at their
 * [under] side.
 */
@Composable
internal fun BesideOrUnder(
    textSize: TextUnit,
    gap: Dp,
    under: Alignment.Horizontal,
    modifier: Modifier = Modifier,
    end: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Layout(contents = listOf({ Column(content = content) }, end), modifier) { (texts, ends), constraints ->
        val width = constraints.maxWidth
        val column = texts.single()
        val after = ends.map { part -> part.measure(Constraints(maxWidth = width)) }
        val endWidth = after.sumOf { part -> part.width }
        val endHeight = after.maxOfOrNull { part -> part.height } ?: 0
        val room = (width - endWidth - if (endWidth > 0) gap.roundToPx() else 0).coerceAtLeast(0)
        val needed = maxOf(column.minIntrinsicWidth(Constraints.Infinity), (textSize.toPx() * ROOM_IN_TEXT_SIZES).roundToInt())
        val below = goesUnder(end = endWidth, control = CONTROL.roundToPx(), room = room, needed = needed)
        val placed = column.measure(Constraints.fixedWidth(if (below) width else room))
        val height = if (below) placed.height + UNDER_GAP.roundToPx() + endHeight else maxOf(placed.height, endHeight)
        layout(width, height.coerceAtLeast(constraints.minHeight)) {
            if (below) {
                placed.place(x = 0, y = 0)
                row(after, left = under.align(size = endWidth, space = width, layoutDirection = layoutDirection), top = placed.height + UNDER_GAP.roundToPx())
            } else {
                val tall = height.coerceAtLeast(constraints.minHeight)
                placed.place(x = 0, y = (tall - placed.height) / 2)
                row(after, left = width - endWidth, top = (tall - endHeight) / 2)
            }
        }
    }
}

/** Places [parts] side by side from [left], each centred on the height of the tallest, from [top] down. */
private fun Placeable.PlacementScope.row(parts: List<Placeable>, left: Int, top: Int) {
    val tallest = parts.maxOfOrNull { part -> part.height } ?: 0
    var next = left
    parts.forEach { part ->
        part.place(x = next, y = top + (tallest - part.height) / 2)
        next += part.width
    }
}
