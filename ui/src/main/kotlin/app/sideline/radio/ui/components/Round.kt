package app.sideline.radio.ui.components

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.launch

// The round shapes the launch's first frame draws many of (a row's logo discs, the chips, the hero's pill) are
// drawn with fills only: no clipping layer, and one stroked kind, Buttons.kt's outline. The emulator compiles a
// GPU program for each kind of draw on every launch, and a stroked or clipped round shape is a kind of
// its own: Live's first frames compiled 12 against Tonight's 8, and 7 drawn this way (2026-12-06),
// each taking 3 to 860 ms by how busy the emulator's graphics were.

/**
 * The press shade of a rectangle, which the shell provides as Foundation's LocalIndication, so every plain clickable
 * has it. Foundation's own, black at 30 percent, barely shows on the field.
 */
val SquareIndication = CornerIndication(corner = 0.dp)

/** The press shade of a round button's box: a stadium, or a circle when it is square. */
val RoundIndication = CornerIndication(corner = null)

/** [RoundIndication] on white: a primary pill or disc, a chosen chip. */
val RoundOnButtonIndication = CornerIndication(corner = null, shade = Sideline.colors.pressOnButton)

/** A round or pill button's tap target, with [RoundIndication] for its press feedback. */
fun Modifier.roundClickable(onClick: () -> Unit): Modifier = clickable(interactionSource = null, indication = RoundIndication, role = Role.Button, onClick = onClick)

/**
 * The press shade of a box with [corner] corners, or round ends when null: [shade] over it while it is pressed, hovered
 * or focused, as strongly as [PressShade] says. It is drawn as a shape, which takes no clipping the box to a layer.
 */
data class CornerIndication(private val corner: Dp?, private val shade: Color = Sideline.colors.press) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = ShadeNode(interactionSource, corner, shade)
}

private class ShadeNode(
    private val interactionSource: InteractionSource,
    private val corner: Dp?,
    private val shade: Color,
) : Modifier.Node(),
    DrawModifierNode {
    private val press = PressShade()

    override fun onAttach() {
        coroutineScope.launch { interactionSource.interactions.collect { interaction -> press.take(interaction, scope = this) } }
    }

    // A lazy list reuses its nodes: a shade cut off mid-fade must not show on the next item.
    override fun onDetach() = press.clear()

    override fun ContentDrawScope.draw() {
        drawContent()
        val strength = press.strength
        if (strength == 0f) return
        drawRoundRect(shade, cornerRadius = CornerRadius(corner?.toPx() ?: (size.minDimension / 2)), alpha = strength)
    }
}
