package app.sideline.radio.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline

// kit.css's .sw: a 42 by 24 track, a 16 dp thumb 4 dp in, and a 1.5 dp ring while off.
private val TRACK_WIDTH = 42.dp
private val TRACK_HEIGHT = 24.dp
private val THUMB_INSET = 4.dp
private val OFF_RING = 1.5.dp

/**
 * An on and off switch with what it switches, as kit.css's .set row: [label] fills the start (see [SettingText]), the
 * switch sits at the end. The whole row takes the tap, felt as the toggle it turns ([toggleHaptic]), and reads to
 * accessibility services as one switch with its label and state.
 */
@Composable
fun SwitchRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, label: @Composable () -> Unit) {
    val feedback = LocalHapticFeedback.current
    val change = { on: Boolean ->
        feedback.performHapticFeedback(toggleHaptic(turnsOn = on))
        onCheckedChange(on)
    }
    Row(
        modifier
            .toggleable(value = checked, role = Role.Switch, onValueChange = change)
            .heightIn(min = 62.dp)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { label() }
        SwitchTrack(checked)
    }
}

/**
 * A setting's [title] over its quiet [line], kit.css's .set texts, for the start of a [SwitchRow] or another setting row.
 * A [dimmed] title is that of a row with nothing left to do.
 */
@Composable
fun SettingText(title: String, line: String?, modifier: Modifier = Modifier, dimmed: Boolean = false) {
    val type = Sideline.type
    Column(modifier) {
        BasicText(title, style = type.settingTitle.copy(color = if (dimmed) Sideline.colors.secondary else Sideline.colors.ink))
        line?.let { BasicText(it, style = type.settingLine.copy(color = Sideline.colors.secondary), modifier = Modifier.padding(top = 3.dp)) }
    }
}

/** kit.css's .sw: off, a ringed track with a grey thumb at the start; on, a white track with a dark thumb at the end. */
@Composable
private fun SwitchTrack(checked: Boolean) {
    val colors = Sideline.colors
    // One value moves the thumb and blends the colours, so they stay together.
    val on by animateFloatAsState(if (checked) 1f else 0f, animationSpec = tween(150), label = "switch")
    Box(
        Modifier.size(width = TRACK_WIDTH, height = TRACK_HEIGHT).drawBehind {
            val radius = CornerRadius(size.height / 2)
            drawRoundRect(colors.button.copy(alpha = on), cornerRadius = radius)
            if (on < 1f) {
                val ring = OFF_RING.toPx()
                drawRoundRect(
                    colors.switchOff.copy(alpha = colors.switchOff.alpha * (1 - on)),
                    topLeft = Offset(ring / 2, ring / 2),
                    size = size.copy(width = size.width - ring, height = size.height - ring),
                    cornerRadius = CornerRadius(radius.x - ring / 2),
                    style = Stroke(ring),
                )
            }
            val inset = THUMB_INSET.toPx()
            val thumb = size.height / 2 - inset
            val travel = size.width - 2 * (inset + thumb)
            drawCircle(lerp(colors.secondary, colors.onButton, on), thumb, Offset(inset + thumb + travel * on, size.height / 2))
        },
    )
}
