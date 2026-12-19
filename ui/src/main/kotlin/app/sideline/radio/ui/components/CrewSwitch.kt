package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

/** The broadcasts of one game side by side on kit.css's .seg track, [selected] on the lighter segment (none when it is null or not among them). */
@Composable
fun CrewSwitch(options: List<CrewOption>, selected: String?, onChoose: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = Sideline.colors
    Row(
        modifier
            .fillMaxWidth()
            .drawBehind { drawRoundRect(colors.segment, cornerRadius = CornerRadius(SEGMENT_TRACK_CORNER.toPx())) }
            .padding(SEGMENT_INSET)
            .selectableGroup(),
    ) {
        options.forEach { option -> CrewSegment(option, on = option.id == selected, onChoose) }
    }
}

@Composable
private fun RowScope.CrewSegment(option: CrewOption, on: Boolean, onChoose: (String) -> Unit) {
    val colors = Sideline.colors
    val style = Sideline.type.choice
    Column(
        Modifier
            .weight(1f)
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
        BasicText(
            option.label.orEmpty(),
            style = if (on) style.copy(color = colors.ink, fontWeight = FontWeight.Bold) else style.copy(color = colors.mutedOnWash),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (option is CrewOption.Unavailable) {
            option.note?.let { note ->
                BasicText(note, style = Sideline.type.caption.copy(color = colors.secondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
