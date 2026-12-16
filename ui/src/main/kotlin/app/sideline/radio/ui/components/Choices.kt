package app.sideline.radio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Chip
import app.sideline.radio.ui.theme.Sideline

private val SEGMENT_COUNTS = 2..3
private val SEGMENT_INSET = 3.dp

// The spec's choice controls (its .p-segment, .p-chip and .touch-pill-btn), drawn with fills only, as
// Round.kt explains: they are on Live's first frame.

/** Two or three [options] side by side, [selected] on a lighter segment: Live's Today and Upcoming. */
@Composable
fun <T> SegmentedControl(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    require(options.size in SEGMENT_COUNTS) { "A segmented control offers two or three options, not ${options.size}" }
    val colors = Sideline.colors
    Row(
        modifier
            .fillMaxWidth()
            .background(colors.segment, ControlShape)
            .padding(SEGMENT_INSET)
            .selectableGroup(),
    ) {
        options.forEach { option -> Segment(label(option), on = option == selected, onClick = { onSelect(option) }) }
    }
}

/**
 * "All" and then [chips], scrolling sideways, with [selected] (null for All) in white. A list shows
 * what the chosen chip keeps; see [ChipFilterLine].
 */
@Composable
fun ChipRow(chips: List<Chip>, selected: Chip?, onSelect: (Chip?) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(
        modifier.selectableGroup(),
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "all", contentType = "chip") { FilterChip("All", selected == null) { onSelect(null) } }
        items(chips, key = ::chipKey, contentType = { "chip" }) { chip -> FilterChip(chip.label, chip == selected) { onSelect(chip) } }
    }
}

/** "Showing Men's basketball", under a [ChipRow] whose chip [chip] is chosen, and the way back to All. */
@Composable
fun ChipFilterLine(chip: Chip, onClear: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            "Showing ${chip.label}",
            style = Sideline.type.label.copy(color = LocalMutedInk.current),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        PillButton("Clear filter", onClear)
    }
}

/**
 * A text button on a ringed pill, as the spec draws Edit and Clear filter. A pill that sits on a panel
 * is filled with the inner card colour, as the reset notice's Dismiss. One not [enabled] is dimmed, as an
 * unchoosable crew is.
 */
@Composable
fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, fill: Color = Sideline.colors.panel, enabled: Boolean = true) {
    Box(
        modifier
            .height(TOUCH_TARGET)
            .ringed(fill)
            .clickable(enabled = enabled, interactionSource = null, indication = RoundIndication, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Sideline.type.label.copy(color = if (enabled) Sideline.colors.ink else Sideline.colors.secondary), maxLines = 1)
    }
}

@Composable
private fun FilterChip(text: String, on: Boolean, onClick: () -> Unit) {
    val colors = Sideline.colors
    Box(
        Modifier
            .height(TOUCH_TARGET)
            .background(if (on) colors.segmentOn else colors.panel, CircleShape)
            .selectable(selected = on, interactionSource = null, indication = RoundIndication, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Sideline.type.label.copy(color = if (on) colors.onSegmentOn else colors.ink), maxLines = 1)
    }
}

// A lazy list keeps its keys in a Bundle, so a chip is keyed by a string. A sport's and a
// conference's API keys can be the same word.
private fun chipKey(chip: Chip): String = when (chip) {
    is Chip.SportChip -> "sport-${chip.sport.key}"
    is Chip.ConferenceChip -> "conference-${chip.conference.key}"
}

@Composable
private fun RowScope.Segment(text: String, on: Boolean, onClick: () -> Unit) {
    val colors = Sideline.colors
    Box(
        Modifier
            .weight(1f)
            .height(TOUCH_TARGET)
            .then(if (on) Modifier.background(colors.inner, ControlShape) else Modifier)
            .selectable(selected = on, interactionSource = null, indication = ControlIndication, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Sideline.type.label.copy(color = if (on) colors.ink else colors.secondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
