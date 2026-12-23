package app.sideline.radio.ui.drive

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.components.OutlineButton
import app.sideline.radio.ui.components.OutlineSize

/** The least width of a button alone, and of each of two where the screen is wide enough to choose. */
private val BUTTON_MIN_WIDTH = 150.dp

/** Between the two buttons, so that a thumb aimed at one does not land on the other. */
private val BUTTON_GAP = 24.dp

/** The width the two buttons have side by side at their least. */
internal val DUO_WIDTH = BUTTON_MIN_WIDTH * 2 + BUTTON_GAP

/**
 * Drive mode's two buttons under the disc, [BUTTON_GAP] apart: side by side in equal halves, or one over the other
 * where a label does not fit its half, as at large text. A button alone stands in the middle.
 */
@Composable
internal fun Duo(modifier: Modifier = Modifier, buttons: @Composable () -> Unit) {
    Layout(buttons, modifier.fillMaxWidth()) { measurables, constraints ->
        val width = constraints.maxWidth
        val gap = BUTTON_GAP.roundToPx()
        val labels = measurables.map { button -> button.maxIntrinsicWidth(Constraints.Infinity) }
        when {
            measurables.size == 1 -> alone(measurables.single(), width)
            fitsBeside(labels, width, gap) -> beside(measurables, width, gap)
            else -> oneOverAnother(measurables, width, gap)
        }
    }
}

/** Whether two buttons [labels] wide fit side by side, [gap] apart, in equal halves of [width]. */
internal fun fitsBeside(labels: List<Int>, width: Int, gap: Int): Boolean = labels.all { label -> label <= (width - gap) / 2 }

/** One of a [Duo]'s buttons: [text] after its [icon]. */
@Composable
internal fun DuoButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlineButton(text, onClick, modifier, size = OutlineSize.Big, icon = icon)
}

private fun MeasureScope.alone(button: Measurable, width: Int): MeasureResult {
    val placed = button.measure(Constraints(minWidth = BUTTON_MIN_WIDTH.roundToPx(), maxWidth = width))
    return layout(width, placed.height) { placed.placeRelative(x = (width - placed.width) / 2, y = 0) }
}

private fun MeasureScope.beside(buttons: List<Measurable>, width: Int, gap: Int): MeasureResult {
    val half = (width - gap) / 2
    val placed = buttons.map { button -> button.measure(Constraints(minWidth = half, maxWidth = half)) }
    return layout(width, placed.maxOf { button -> button.height }) { placed.forEachIndexed { index, button -> button.placeRelative(x = index * (width - half), y = 0) } }
}

private fun MeasureScope.oneOverAnother(buttons: List<Measurable>, width: Int, gap: Int): MeasureResult {
    val placed = buttons.map { button -> button.measure(Constraints(minWidth = width, maxWidth = width)) }
    return layout(width, placed.sumOf { button -> button.height } + gap * (placed.size - 1)) {
        var top = 0
        placed.forEach { button ->
            button.placeRelative(x = 0, y = top)
            top += button.height + gap
        }
    }
}
