package app.sideline.radio.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline

private val TRACK_WIDTH = 42.dp
private val TRACK_HEIGHT = 24.dp
private val THUMB_INSET = 3.dp

/**
 * An on and off switch with what it switches: [label] fills the start, the switch sits at the end.
 * The whole row takes the tap and reads to accessibility services as one switch with its label and state.
 */
@Composable
fun SwitchRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, label: @Composable () -> Unit) {
    Row(
        modifier
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(end = 16.dp)) { label() }
        SwitchTrack(checked)
    }
}

/** The spec's .p-switch: a pill in the track colour, a lighter grey when on, with a white thumb. */
@Composable
private fun SwitchTrack(checked: Boolean) {
    val colors = Sideline.colors
    // One value moves the thumb and blends the colour, so the two stay together.
    val thumbProgress by animateFloatAsState(if (checked) 1f else 0f, animationSpec = tween(150), label = "switch")
    Box(
        Modifier.size(width = TRACK_WIDTH, height = TRACK_HEIGHT).drawBehind {
            val radius = size.height / 2
            drawRoundRect(lerp(colors.track, colors.switchOn, thumbProgress), cornerRadius = CornerRadius(radius))
            drawCircle(colors.ink, radius - THUMB_INSET.toPx(), Offset(radius + (size.width - 2 * radius) * thumbProgress, radius))
        },
    )
}
