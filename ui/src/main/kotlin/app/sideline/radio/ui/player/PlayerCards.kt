package app.sideline.radio.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.CardIndication
import app.sideline.radio.ui.components.CardShape
import app.sideline.radio.ui.components.ControlShape
import app.sideline.radio.ui.components.CornerIndication
import app.sideline.radio.ui.components.CrewOption
import app.sideline.radio.ui.components.CrewSwitch
import app.sideline.radio.ui.components.Hairline
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.RetryCard
import app.sideline.radio.ui.components.TOUCH_TARGET
import app.sideline.radio.ui.theme.Sideline

/**
 * Fallback crew picker below the transport row:
 * - 2 crews (at least one unavailable with a `"Starts at..."` note): 2-up [CrewSwitch] inside a panel card.
 * - 3+ crews (e.g. home, away, and Spanish feeds): stacked selectable rows so long labels + start notes never clip.
 */
@Composable
internal fun OverflowCrewCard(
    options: List<CrewOption>,
    selected: String?,
    onChoose: (String) -> Unit,
) {
    if (options.size <= 2) {
        PairedCrewCard(options, selected, onChoose)
    } else {
        CrewList(options, selected, onChoose)
    }
}

/**
 * Peeking bottom "About the show" card for podcast episodes: nothing while the show lookup is in flight,
 * a Spotify-style show card once loaded, and the failure reason with "Try again" if the lookup failed.
 */
@Composable
internal fun ShowCard(show: Load<PodcastShow>, onShow: (String) -> Unit, onRetry: () -> Unit) {
    when (show) {
        Load.Loading -> Unit
        is Load.Loaded -> LoadedShowCard(show.value, onShow)
        is Load.Failed -> RetryCard(show.reason, onRetry, Modifier.padding(top = 12.dp))
    }
}

/** "All 211 episodes", or "All episodes" when the API gives no count. */
internal fun PodcastShow.episodesText(): String = episodeCount?.let { "All $it episodes" } ?: "All episodes"

/** The show card's line: the show's school, or its title when it has none, then [episodesText]. */
internal fun PodcastShow.cardSummary(): String = listOfNotNull(school ?: title, episodesText()).joinToString(" · ")

@Composable
private fun PairedCrewCard(options: List<CrewOption>, selected: String?, onChoose: (String) -> Unit) {
    val colors = Sideline.colors
    Box(
        Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .clip(CardShape)
            .background(colors.panel)
            .padding(6.dp),
    ) {
        CrewSwitch(options, selected = selected, onChoose = onChoose, track = colors.field)
    }
}

@Composable
private fun CrewList(options: List<CrewOption>, selected: String?, onChoose: (String) -> Unit) {
    val colors = Sideline.colors
    Column(
        Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .clip(CardShape)
            .background(colors.panel)
            .selectableGroup(),
    ) {
        BasicText(
            "Broadcast crews",
            style = Sideline.type.status.copy(color = colors.ink),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp).semantics { heading() },
        )
        options.forEach { option ->
            Hairline()
            CrewRow(option, on = option.id == selected, onChoose = onChoose)
        }
    }
}

@Composable
private fun CrewRow(option: CrewOption, on: Boolean, onChoose: (String) -> Unit) {
    val colors = Sideline.colors
    val enabled = option is CrewOption.Choosable
    val labelColor = if (enabled || on) colors.ink else colors.secondary
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = TOUCH_TARGET)
            .selectable(
                selected = on,
                interactionSource = null,
                // A row of the card: square, its last one's corners rounded by the card's clip.
                indication = CornerIndication(0.dp),
                enabled = enabled,
                role = Role.RadioButton,
                onClick = { onChoose(option.id) },
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(
                option.label.orEmpty(),
                style = Sideline.type.label.copy(color = labelColor),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            CrewNote(option)
        }
        if (on) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(colors.segmentOn)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            ) {
                BasicText("Listening", style = Sideline.type.caption.copy(color = colors.onSegmentOn))
            }
        }
    }
}

/** When an unavailable crew's broadcast opens, in a row's words, under its name; nothing for a crew that can be chosen. */
@Composable
private fun CrewNote(option: CrewOption) {
    val note = (option as? CrewOption.Unavailable)?.note ?: return
    BasicText(
        note,
        style = Sideline.type.caption.copy(color = Sideline.colors.secondary),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 1.dp),
    )
}

@Composable
private fun LoadedShowCard(value: PodcastShow, onShow: (String) -> Unit) {
    val colors = Sideline.colors
    val episodesText = value.episodesText()
    val summary = value.cardSummary()
    Column(
        Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .clip(CardShape)
            .background(colors.panel)
            .clickable(interactionSource = null, indication = CardIndication, role = Role.Button, onClick = { onShow(value.id) }),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    "About the show",
                    style = Sideline.type.status.copy(color = colors.ink),
                    modifier = Modifier.semantics { heading() },
                )
                BasicText(
                    summary,
                    style = Sideline.type.caption.copy(color = colors.secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Icon(Icons.ChevronRight, colors.secondary, Modifier.size(16.dp))
        }
        Hairline()
        Row(
            Modifier
                .padding(8.dp)
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(ControlShape)
                .background(colors.inner)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(episodesText, style = Sideline.type.label.copy(color = colors.ink))
            Spacer(Modifier.width(4.dp))
            Icon(Icons.ChevronRight, colors.secondary, Modifier.size(16.dp))
        }
    }
}
