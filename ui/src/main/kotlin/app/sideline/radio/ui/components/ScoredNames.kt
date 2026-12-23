package app.sideline.radio.ui.components

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints

/**
 * A game's names with its scores, on as many lines as they take: with each side whole on its line ([whole]) where the
 * longer side fits the width, and else [broken] between its words, each score kept with its side's last word. A screen
 * reader hears [whole].
 */
@Composable
internal fun ScoredNames(whole: AnnotatedString, broken: AnnotatedString, style: TextStyle) {
    val autoSize = wholeWords(style)
    Layout(
        content = {
            BasicText(whole, style = style, modifier = Modifier.clearAndSetSemantics {})
            BasicText(broken, style = style, modifier = Modifier.clearAndSetSemantics {}, autoSize = autoSize)
        },
        modifier = Modifier.semantics { text = whole },
        measurePolicy = SidesWholeWhereTheyFit,
    )
}

/** Measures and places the first of two texts where its longest unbreakable run fits, and else the second. */
private object SidesWholeWhereTheyFit : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val (whole, broken) = measurables
        val shown = if (whole.minIntrinsicWidth(Constraints.Infinity) <= constraints.maxWidth) whole else broken
        val placed = shown.measure(constraints)
        return layout(placed.width, placed.height) { placed.place(x = 0, y = 0) }
    }

    // The least width is the broken text's, which is what a narrow row is given.
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = measurables.last().minIntrinsicWidth(height)
}
