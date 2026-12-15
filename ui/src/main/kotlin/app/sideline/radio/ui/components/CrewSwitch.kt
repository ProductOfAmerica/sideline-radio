package app.sideline.radio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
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

/**
 * The game sheet's switch (spec frame 12): every crew of [row], its own first, each choosable. Choosing plays
 * nothing. As the frame draws it, in a panel on a field-coloured track: a panel-coloured track alone would
 * barely show on the sheet.
 */
@Composable
fun CrewSwitch(row: Matchup, chosen: String, onChoose: (String) -> Unit) {
    val options = listOf(CrewOption.Choosable(id = row.id, label = row.crew)) + row.crews.map { CrewOption.Choosable(id = it.id, label = it.label) }
    Box(Modifier.padding(bottom = 10.dp).fillMaxWidth().clip(CardShape).background(Sideline.colors.panel).padding(6.dp)) {
        CrewSwitch(options, chosen, onChoose, track = Sideline.colors.field)
    }
}

/** The broadcasts of one game side by side on [track], [selected] marked (none when it is null or not among them). */
@Composable
fun CrewSwitch(options: List<CrewOption>, selected: String?, onChoose: (String) -> Unit, track: Color, modifier: Modifier = Modifier) {
    val colors = Sideline.colors
    Row(
        modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(track)
            .padding(3.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { option ->
            val on = option.id == selected
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(ControlShape)
                    .background(if (on) colors.segmentOn else Color.Transparent)
                    .selectable(
                        selected = on,
                        interactionSource = null,
                        indication = ControlIndication,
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
                    style = Sideline.type.label.copy(color = if (on) colors.onSegmentOn else colors.secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                when (option) {
                    is CrewOption.Choosable -> Unit

                    is CrewOption.Unavailable -> option.note?.let { note ->
                        BasicText(
                            note,
                            style = Sideline.type.caption.copy(color = if (on) colors.onSegmentOn else colors.secondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
