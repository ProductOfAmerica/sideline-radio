package app.sideline.radio.ui.components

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
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Chip
import app.sideline.radio.ui.theme.Sideline

private val SEGMENT_COUNTS = 2..3
private val TRACK_CORNER = 14.dp
private val SEGMENT_CORNER = 11.dp
private val SEGMENT_INSET = 4.dp

/** kit.css's .seg span: 10 dp over and under a 17.55 dp line. */
private val SEGMENT_HEIGHT = 37.5.dp

/** kit.css's .chips span: 9 dp over and under a 17.55 dp line. */
private val CHIP_HEIGHT = 35.5.dp

// kit.css's choice controls (.seg, .chips, .showing): the chosen one filled, the rest an outline or nothing.

/** Two or three [options] side by side on a faint track, [selected] on a lighter segment: Live's Today and Upcoming. */
@Composable
fun <T> SegmentedControl(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    require(options.size in SEGMENT_COUNTS) { "A segmented control offers two or three options, not ${options.size}" }
    val colors = Sideline.colors
    Row(
        modifier
            .fillMaxWidth()
            .drawBehind { drawRoundRect(colors.segment, cornerRadius = CornerRadius(TRACK_CORNER.toPx())) }
            .padding(SEGMENT_INSET)
            .selectableGroup(),
    ) {
        options.forEach { option -> Segment(label(option), on = option == selected, onClick = { onSelect(option) }) }
    }
}

/**
 * "All" and then [chips], scrolling sideways, with [selected] (null for All) the one filled. A list shows what the chosen
 * chip keeps; see [ChipFilterLine].
 */
@Composable
fun ChipRow(chips: List<Chip>, selected: Chip?, onSelect: (Chip?) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(
        modifier.selectableGroup(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all", contentType = "chip") { FilterChip("All", selected == null) { onSelect(null) } }
        items(chips, key = ::chipKey, contentType = { "chip" }) { chip -> FilterChip(chip.label, chip == selected) { onSelect(chip) } }
    }
}

/** "Showing Football", under a [ChipRow] whose chip [chip] is chosen, and an outline "Clear filter" back to All. */
@Composable
fun ChipFilterLine(chip: Chip, onClear: () -> Unit, modifier: Modifier = Modifier) {
    QuietActionLine("Showing ${chip.label}", "Clear filter", onClear, modifier)
}

/** A quiet line of [text] and, at its end, a small outline [action] that calls [onAction]: kit.css's .showing. */
@Composable
fun QuietActionLine(text: String, action: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            text,
            style = Sideline.type.notice.copy(color = Sideline.colors.mutedOnWash, fontWeight = FontWeight.Medium),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        OutlineButton(action, onAction, size = OutlineSize.Small)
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
            .height(CHIP_HEIGHT)
            .then(if (on) Modifier.drawBehind { drawRoundRect(colors.segmentOn, cornerRadius = CornerRadius(size.minDimension / 2)) } else Modifier.outline())
            .selectable(selected = on, interactionSource = null, indication = RoundIndication, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        val style = Sideline.type.choice
        BasicText(text, style = if (on) style.copy(color = colors.onSegmentOn, fontWeight = FontWeight.Bold) else style.copy(color = colors.ink), maxLines = 1)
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
            .height(SEGMENT_HEIGHT)
            .then(if (on) Modifier.drawBehind { drawRoundRect(colors.segmentChosen, cornerRadius = CornerRadius(SEGMENT_CORNER.toPx())) } else Modifier)
            .selectable(selected = on, interactionSource = null, indication = SegmentIndication, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        val style = Sideline.type.choice
        BasicText(
            text,
            style = if (on) style.copy(color = colors.ink, fontWeight = FontWeight.Bold) else style.copy(color = colors.mutedOnWash),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val SegmentIndication = CornerIndication(SEGMENT_CORNER)
