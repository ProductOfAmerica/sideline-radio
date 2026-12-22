package app.sideline.radio.ui.player

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

// What the card's way from the mini player (progress 0) to the window (1) looks like at each point of it, in pixels.

/** The share of the way by which the mini player's own parts are gone. */
private const val MINI_GONE_AT = 0.25f

/** The share of the way from which the page comes in. */
private const val PAGE_FROM = 0.5f

/**
 * The card's outline at [progress] in a [window]: at 0 the mini player, [mini] tall on the [bar] and [inset] from each
 * side; at 1 the whole window. Its bottom edge is the bar's top as the bar slides away.
 */
internal fun cardBounds(progress: Float, window: Size, bar: Float, mini: Float, inset: Float): Rect = Rect(
    left = inset * (1 - progress),
    top = (window.height - bar - mini) * (1 - progress),
    right = window.width - inset * (1 - progress),
    bottom = window.height - bar * (1 - progress),
)

/** The mini player's text, button, ring and shadow. */
internal fun miniAlpha(progress: Float): Float = (1f - progress / MINI_GONE_AT).coerceIn(0f, 1f)

internal fun pageAlpha(progress: Float): Float = ((progress - PAGE_FROM) / (1f - PAGE_FROM)).coerceIn(0f, 1f)

/**
 * How far down the page is drawn at [progress]: so that the hero's art, at [heroCentreY] when open, sits on the mini
 * player's, whose centre at rest is [miniCentreY], but never below the card's [top]; by all of [top] while either is
 * unknown.
 */
internal fun pageShift(progress: Float, miniCentreY: Float?, heroCentreY: Float?, top: Float): Float {
    val most = top.coerceAtLeast(0f)
    if (miniCentreY == null || heroCentreY == null) return most
    return ((1 - progress) * (miniCentreY - heroCentreY)).coerceIn(0f, most)
}

/** The card's outline: [rect] anywhere in the card's full-size layer, with corners of [radius]. */
internal data class CardShape(private val rect: Rect, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
}
