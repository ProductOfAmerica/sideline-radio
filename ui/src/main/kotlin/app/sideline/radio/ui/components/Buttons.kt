package app.sideline.radio.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import app.sideline.radio.ui.theme.Sideline

// kit.css's controls: white is the primary action or the chosen state, everything else is an outline.

/** How wide an outline's ring is: kit.css's inset 1 px box-shadow. */
private val OUTLINE = 1.dp

/** The ring of a ring play button while its item plays. */
private val PLAYING_RING = 1.5.dp

/** Above and below a button's label. Under half of what the smallest button's height leaves around one line. */
private val LABEL_ROOM = 7.dp

private val RING_PLAY = 36.dp
private val RING_PLAY_ICON = 15.dp

/** The on-air green's ring around an outline button that takes the listener to live: kit.css's .ghost.go. */
private const val ON_AIR_RING_ALPHA = 0.55f

/** kit.css's .disc svg: the icon at 44 percent of the disc. */
private const val DISC_ICON_SHARE = 0.44f

/** Drive mode's big pill's text against a pill's: 20 px to 14.5. */
private const val BIG_PILL_TEXT = 20f / 14.5f

/** Drive mode's big outline's text against a pill's: 18 px to 14.5. */
private const val BIG_OUTLINE_TEXT = 18f / 14.5f

/**
 * A ring of [width] in [color] just inside this box's edge, a stadium (a circle when the box is square), or with
 * [corner] corners when given. Every outline in the app is drawn by this one modifier: a stroked shape is a kind of
 * draw of its own (see Round.kt), and an outline on a wash cannot be drawn with fills, as nothing under it is one color.
 */
fun Modifier.outline(color: Color = Sideline.colors.ring, width: Dp = OUTLINE, corner: Dp? = null): Modifier = drawBehind {
    val stroke = width.toPx()
    val inset = stroke / 2
    val radius = (corner?.toPx() ?: (size.minDimension / 2)) - inset
    drawRoundRect(color, topLeft = Offset(inset, inset), size = Size(size.width - stroke, size.height - stroke), cornerRadius = CornerRadius(radius), style = Stroke(stroke))
}

/** An outline button's size: kit.css's .ghost.sm, .ghost and .ghost.big. */
enum class OutlineSize(internal val height: Dp, internal val padding: Dp) {
    /** Beside a line of text: "Try again", "Clear filter", "Find teams". */
    Small(32.dp, 14.dp),
    Regular(40.dp, 18.dp),

    /** Drive mode's, at arm's length. */
    Big(64.dp, 20.dp),
}

/** What an outline button's ring and label are drawn in. */
enum class OutlineInk {
    Plain,

    /** On-air green, for the way back to live. */
    OnAir,
}

/**
 * A button that is not a screen's primary action: [text] in a ring, with an [icon] before or [trailingIcon] after it
 * (an external link's arrow), [wide] across all of its parent. One not [enabled] is dimmed. Smaller than a finger, it
 * is still tapped anywhere in the 48 dp around it: Compose widens a small tap target to the system's minimum.
 */
@Composable
fun OutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: OutlineSize = OutlineSize.Regular,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    wide: Boolean = false,
    ink: OutlineInk = OutlineInk.Plain,
    enabled: Boolean = true,
) {
    val colors = Sideline.colors
    val (ring, label) = when (ink) {
        OutlineInk.Plain -> colors.ring to colors.ink
        OutlineInk.OnAir -> colors.onAir.copy(alpha = ON_AIR_RING_ALPHA) to colors.onAir
    }
    val big = size == OutlineSize.Big
    val iconSize = if (big) 24.dp else 15.dp
    // Drive mode's icons are as bright as its text, for a glance from the road.
    val iconTint = if (big) label else colors.secondary
    Row(
        modifier
            .then(if (wide) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = size.height)
            .outline(ring)
            .clickable(enabled = enabled, interactionSource = null, indication = RoundIndication, role = Role.Button, onClick = onClick)
            .padding(horizontal = size.padding)
            .labelRoom(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { Icon(it, iconTint, Modifier.size(iconSize)) }
        val style = outlineStyle(size, ink).copy(color = if (enabled) label else colors.secondary, textAlign = TextAlign.Center)
        // Weighted, so that the icons are measured first and a long label leaves them their room.
        BasicText(text, modifier = Modifier.weight(1f, fill = false), style = style, maxLines = lines(1), autoSize = wholeWords(style))
        trailingIcon?.let { Icon(it, iconTint, Modifier.size(iconSize)) }
    }
}

/** A primary pill's size: kit.css's .pill, the game sheet's pinned .cta .pill, and drive mode's .pill.big. */
enum class PillSize(internal val height: Dp) {
    Regular(46.dp),
    Tall(50.dp),
    Big(72.dp),
}

/**
 * A screen's primary action as a white pill: [text], after an [icon] when given ("Listen" with play), [wide] across all
 * of its parent. [clickLabel] says what a tap does, for screen readers.
 */
@Composable
fun PrimaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    size: PillSize = PillSize.Regular,
    wide: Boolean = false,
    clickLabel: String? = null,
) {
    val colors = Sideline.colors
    val big = size == PillSize.Big
    val style = Sideline.type.pill.let { if (big) it.copy(fontSize = it.fontSize * BIG_PILL_TEXT) else it }.copy(color = colors.onButton)
    Row(
        modifier
            .then(if (wide) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = size.height)
            .drawBehind { drawRoundRect(colors.button, cornerRadius = CornerRadius(this.size.minDimension / 2)) }
            .keptFocus()
            .clickable(interactionSource = null, indication = RoundOnButtonIndication, role = Role.Button, onClickLabel = clickLabel, onClick = onClick)
            // kit.css's .pill: 20 before an icon and 26 after the text, or 24 each side with no icon.
            .padding(start = if (icon != null) 20.dp else 24.dp, end = if (icon != null) 26.dp else 24.dp)
            .labelRoom(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { Icon(it, colors.onButton, Modifier.size(if (big) 26.dp else 20.dp)) }
        val centred = style.copy(textAlign = TextAlign.Center)
        BasicText(text, style = centred, maxLines = lines(1), autoSize = wholeWords(centred))
    }
}

/** A screen's one primary action as a white disc of [size] around [icon]: the player's play button, the team page's. */
@Composable
fun PrimaryDisc(icon: ImageVector, description: String, onClick: () -> Unit, size: Dp = 56.dp) {
    val colors = Sideline.colors
    Box(
        Modifier
            .size(size)
            .drawBehind { drawRoundRect(colors.button, cornerRadius = CornerRadius(this.size.minDimension / 2)) }
            .clickable(interactionSource = null, indication = RoundOnButtonIndication, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, colors.onButton, Modifier.size(size * DISC_ICON_SHARE), contentDescription = description)
    }
}

/** [icon], [size] and plain in [tint], in a 48 dp tap target: kit.css's header icons, as the settings sliders. */
@Composable
fun IconButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 22.dp, tint: Color = Sideline.colors.ink) {
    Box(modifier.size(TOUCH_TARGET).roundClickable(onClick), contentAlignment = Alignment.Center) {
        Icon(icon, tint, Modifier.size(size), contentDescription = description)
    }
}

/**
 * The ring play button at the end of a row that plays at once (a replay, an episode), drawn only: the row's tap is its.
 * While its item [playing], pause in an on-air green ring, as wherever that item's row appears.
 */
@Composable
fun RingPlay(playing: Boolean, modifier: Modifier = Modifier) {
    val colors = Sideline.colors
    Box(
        modifier
            .size(RING_PLAY)
            .outline(if (playing) colors.onAir else colors.ring, if (playing) PLAYING_RING else OUTLINE),
        contentAlignment = Alignment.Center,
    ) {
        if (playing) {
            Icon(Icons.Pause, colors.onAir, Modifier.size(RING_PLAY_ICON))
        } else {
            // kit.css nudges the triangle 1 dp right, so it looks centred.
            Icon(Icons.Play, colors.ink, Modifier.padding(start = 1.dp).size(RING_PLAY_ICON))
        }
    }
}

/**
 * [RingPlay] as a button of its own, for a row whose tap does something else: [onClick] plays its item, or pauses it
 * while it [playing].
 */
@Composable
fun RingPlayButton(playing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val toggle = hapticClick({ toggleHaptic(turnsOn = !playing) }, onClick)
    RingPlay(playing, modifier.roundClickable(toggle).semantics { contentDescription = if (playing) "Pause" else "Play" })
}

/** A [RingPlay]-sized ring with a cross, which takes its row's item out of a list, said to screen readers as [description]. */
@Composable
fun RingRemoveButton(description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Sideline.colors
    val remove = hapticClick({ toggleHaptic(turnsOn = false) }, onClick)
    Box(modifier.roundClickable(remove).size(RING_PLAY).outline(colors.ring, OUTLINE), contentAlignment = Alignment.Center) {
        Icon(Icons.Close, colors.ink, Modifier.size(RING_PLAY_ICON), contentDescription = description)
    }
}

/**
 * Keeps [LABEL_ROOM] above and below a button's content, so that a label wrapped at larger text does not reach its shape's
 * edges. None where the caller fixes the height, all of which a large label needs.
 */
private fun Modifier.labelRoom(): Modifier = layout { measurable, constraints ->
    val room = if (constraints.hasFixedHeight) 0 else LABEL_ROOM.roundToPx()
    val placeable = measurable.measure(constraints.offset(vertical = -2 * room))
    layout(width = placeable.width, height = constraints.constrainHeight(placeable.height + 2 * room)) { placeable.place(x = 0, y = room) }
}

private fun outlineStyle(size: OutlineSize, ink: OutlineInk): TextStyle {
    val type = Sideline.type
    val style = when (size) {
        OutlineSize.Small -> type.smallButton
        OutlineSize.Regular -> type.button
        OutlineSize.Big -> type.pill.copy(fontSize = type.pill.fontSize * BIG_OUTLINE_TEXT)
    }
    return if (ink == OutlineInk.OnAir) style.copy(fontWeight = FontWeight.Bold) else style
}
