package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Matchup
import app.sideline.radio.ui.theme.Sideline

/** One broadcast a [CrewSwitch] offers, named as [Matchup.crew] and [app.sideline.radio.data.Crew.label] name it. */
sealed interface CrewOption {
    val id: String
    val label: String?

    data class Choosable(override val id: String, override val label: String?) : CrewOption

    /** Cannot be chosen. [note], in a row's words, says when it starts while it has not opened. */
    data class Unavailable(override val id: String, override val label: String?, val note: String?) : CrewOption
}

/** The game sheet's switch: every crew of [row], its own first, each choosable, as kit.js's seg() sits under a hero. Choosing plays nothing. */
@Composable
fun CrewSwitch(row: Matchup, chosen: String, onChoose: (String) -> Unit) {
    val options = listOf(CrewOption.Choosable(id = row.id, label = row.crew)) + row.crews.map { CrewOption.Choosable(id = it.id, label = it.label) }
    CrewSwitch(options, chosen, onChoose, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
}

/**
 * The broadcasts of one game on kit.css's .seg track, [selected] on the lighter segment (none when it is null or not
 * among them). Each name is whole, on more lines where it must be: side by side while no word has to break, else one
 * over another.
 */
@Composable
fun CrewSwitch(options: List<CrewOption>, selected: String?, onChoose: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = Sideline.colors
    Layout(
        content = { options.forEach { option -> CrewSegment(option, on = option.id == selected, onChoose) } },
        modifier = modifier
            .fillMaxWidth()
            .drawBehind { drawRoundRect(colors.segment, cornerRadius = CornerRadius(SEGMENT_TRACK_CORNER.toPx())) }
            .padding(SEGMENT_INSET)
            .selectableGroup(),
    ) { segments, constraints ->
        val width = constraints.maxWidth
        val words = segments.map { segment -> segment.minIntrinsicWidth(Constraints.Infinity) }
        if (segmentsFit(words, width)) sideBySide(segments, width) else stacked(segments, width)
    }
}

/** Whether segments whose longest words are [words] wide stand side by side on a track [width] wide, a share each, with no word broken. */
internal fun segmentsFit(words: List<Int>, width: Int): Boolean = words.all { word -> word <= width / words.size }

/** [segments] across [width] in equal shares, all as tall as the tallest. */
private fun MeasureScope.sideBySide(segments: List<Measurable>, width: Int): MeasureResult {
    fun left(index: Int) = width * index / segments.size
    val height = segments.withIndex().maxOf { (index, segment) -> segment.minIntrinsicHeight(left(index + 1) - left(index)) }
    val placed = segments.mapIndexed { index, segment -> segment.measure(Constraints.fixed(left(index + 1) - left(index), height)) }
    return layout(width, height) { placed.forEachIndexed { index, segment -> segment.placeRelative(x = left(index), y = 0) } }
}

/** [segments] one over another, each [width] wide. */
private fun MeasureScope.stacked(segments: List<Measurable>, width: Int): MeasureResult {
    val placed = segments.map { segment -> segment.measure(Constraints(minWidth = width, maxWidth = width)) }
    return layout(width, placed.sumOf { segment -> segment.height }) {
        var top = 0
        placed.forEach { segment ->
            segment.placeRelative(x = 0, y = top)
            top += segment.height
        }
    }
}

@Composable
private fun CrewSegment(option: CrewOption, on: Boolean, onChoose: (String) -> Unit) {
    val colors = Sideline.colors
    val style = Sideline.type.choice.copy(textAlign = TextAlign.Center)
    val chosen = style.copy(color = colors.ink, fontWeight = FontWeight.Bold)
    Column(
        Modifier
            .heightIn(min = SEGMENT_HEIGHT)
            .then(if (on) Modifier.drawBehind { drawRoundRect(colors.segmentChosen, cornerRadius = CornerRadius(SEGMENT_CORNER.toPx())) } else Modifier)
            .selectable(
                selected = on,
                interactionSource = null,
                indication = SegmentIndication,
                enabled = when (option) {
                    is CrewOption.Choosable -> true
                    is CrewOption.Unavailable -> false
                },
                role = Role.RadioButton,
                onClick = { onChoose(option.id) },
            )
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            val name = option.label.orEmpty()
            // Unseen, it holds the chosen weight's room under every name, so that choosing never changes how the crews fit.
            BasicText(name, style = chosen.copy(color = Color.Transparent), modifier = Modifier.clearAndSetSemantics {})
            BasicText(name, style = if (on) chosen else style.copy(color = colors.mutedOnWash))
        }
        if (option is CrewOption.Unavailable) {
            option.note?.let { note ->
                BasicText(note, style = Sideline.type.caption.copy(color = colors.secondary, textAlign = TextAlign.Center))
            }
        }
    }
}
