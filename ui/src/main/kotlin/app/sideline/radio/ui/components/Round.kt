package app.sideline.radio.ui.components

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.launch
import kotlin.math.ceil

// The round shapes the launch's first frame draws many of (a row's logo discs, the chips, the hero's pill) are
// drawn with fills only: no clipping layer, and one stroked kind, Buttons.kt's outline. The emulator compiles a
// GPU program for each kind of draw on every launch, and a stroked or clipped round shape is a kind of
// its own: Live's first frames compiled 12 against Tonight's 8, and 7 drawn this way (2026-12-06),
// each taking 3 to 860 ms by how busy the emulator's graphics were.

/**
 * [color], which must be opaque, in a stadium (a circle when the box is square), or with [corner] corners
 * when given, with the spec's 1 dp hairline ring: an outer fill in the ring's colour laid over [color], and
 * [color] inside it. The ring is as wide as a 1 dp border draws it, rounded up to whole pixels.
 */
fun Modifier.ringed(color: Color, corner: Dp? = null): Modifier = ringed({ color }, corner)

/** [ringed] in the [color] read as it is drawn, so that a change of it draws the shape again without composing anew. */
fun Modifier.ringed(color: () -> Color, corner: Dp? = null): Modifier = drawWithCache {
    val ring = ceil(1.dp.toPx())
    val radius = corner?.toPx() ?: (size.minDimension / 2)
    val outer = CornerRadius(radius)
    val inner = CornerRadius(radius - ring)
    onDrawBehind {
        val fill = color()
        drawRoundRect(Sideline.colors.hairline.compositeOver(fill), cornerRadius = outer)
        drawRoundRect(fill, topLeft = Offset(ring, ring), size = Size(size.width - 2 * ring, size.height - 2 * ring), cornerRadius = inner)
    }
}

/**
 * Foundation's default press feedback (DefaultDebugIndication: black at 30 percent while pressed, 10
 * percent while hovered or focused), drawn as the stadium or circle of a round button's box, which
 * otherwise takes clipping the button to a layer.
 */
object RoundIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = ShadeNode(interactionSource) { CornerRadius(size.minDimension / 2) }

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = System.identityHashCode(this)
}

/** A round or pill button's tap target, with [RoundIndication] for its press feedback. */
fun Modifier.roundClickable(onClick: () -> Unit): Modifier = clickable(interactionSource = null, indication = RoundIndication, role = Role.Button, onClick = onClick)

/** [RoundIndication] for a box with [corner] corners rather than round ends, such as a segment of [SegmentedControl]. */
class CornerIndication(private val corner: Dp) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = ShadeNode(interactionSource) { CornerRadius(corner.toPx()) }

    override fun equals(other: Any?): Boolean = other is CornerIndication && other.corner == corner

    override fun hashCode(): Int = corner.hashCode()
}

private class ShadeNode(
    private val interactionSource: InteractionSource,
    private val corner: ContentDrawScope.() -> CornerRadius,
) : Modifier.Node(),
    DrawModifierNode {
    private var pressed = 0
    private var hovered = 0
    private var focused = 0

    override fun onAttach() {
        coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> pressed++

                    is PressInteraction.Release, is PressInteraction.Cancel -> pressed--

                    is HoverInteraction.Enter -> hovered++

                    is HoverInteraction.Exit -> hovered--

                    is FocusInteraction.Focus -> focused++

                    is FocusInteraction.Unfocus -> focused--

                    // Drags and the rest draw nothing, as in the default.
                    else -> return@collect
                }
                invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val alpha = when {
            pressed > 0 -> 0.3f
            hovered > 0 || focused > 0 -> 0.1f
            else -> return
        }
        drawRoundRect(Color.Black.copy(alpha = alpha), cornerRadius = corner())
    }
}
