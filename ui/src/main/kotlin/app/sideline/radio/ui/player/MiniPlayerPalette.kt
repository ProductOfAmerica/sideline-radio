package app.sideline.radio.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.ui.components.washTone
import app.sideline.radio.ui.theme.Sideline

/** kit.css's .mini .sub .g: the on-air green lightened to read on a school's color. */
private val ON_AIR_ON_GROUND = Color(0xFF7DF0A6)

/** kit.css's .mini .sub: the ink at 78 percent, where that reads. */
private const val SECONDARY_ALPHA = 0.78f

// kit.js's solid(): a school's wash tone at half strength, lifted 12 of 255 off black.
private const val SOLID_SHARE = 0.5f
private const val SOLID_LIFT = 12f / 255f

/** Text on the bar, the on-air green's included, is at least this contrast against the ground everywhere along it. */
private const val MIN_CONTRAST = 4.5f

/** The steps along the bar's run at which a text's contrast is measured: one for each value of a color's channel. */
private const val RUN_STEPS = 255

/** The step the quiet ink's alpha is raised by, and a ground darkened by, until text reads. */
private const val STEP = 0.01f

/** What a contrast ratio adds to each luminance for viewing flare: https://www.w3.org/TR/WCAG21/#dfn-contrast-ratio */
private const val VIEWING_FLARE = 0.05f

private const val COLOR_TRANSITION_MS = 220

/** The mini player's ground, from its [start] at the left to its [end], and the inks that read on it. */
internal data class MiniPlayerPalette(val start: Color, val end: Color, val ink: Color, val secondary: Color, val onAir: Color) {
    /** The press shade that goes with [ink]: light where it is white, dark where a bright ground takes the dark ink. */
    val press: Color get() = if (ink == Sideline.colors.ink) Sideline.colors.press else Sideline.colors.pressOnButton
}

/**
 * The bar's palette for a game of [home]'s and [away]'s colors: a ground made of the two, or of the one known twice (a
 * show's or an episode's school), or the inner grey with neither. White ink where it reads from end to end, else the
 * dark where that does; where neither does, as with a navy beside a lime, the ground too bright for white is darkened.
 * The quiet line's ink is raised toward the full one as far as it takes to read, and the light on-air green stands where
 * it reads, else the ink.
 */
internal fun miniPlayerPalette(home: ArgbColor?, away: ArgbColor?): MiniPlayerPalette {
    val colors = Sideline.colors
    val first = miniGround(home ?: away)
    val last = miniGround(away ?: home)
    val own = listOf(colors.ink, colors.onButton).firstOrNull { ink -> readsAlong(text = ink, start = first, end = last) }
    val start = if (own == null) darkened(first) else first
    val end = if (own == null) darkened(last) else last
    val ink = own ?: colors.ink
    val onAir = if (readsAlong(text = ON_AIR_ON_GROUND, start = start, end = end)) ON_AIR_ON_GROUND else ink
    return MiniPlayerPalette(start = start, end = end, ink = ink, secondary = quiet(ink = ink, start = start, end = end), onAir = onAir)
}

/** kit.js's solid(): [color]'s wash tone ([washTone]) at half strength, lifted off black; the inner grey for none. */
internal fun miniGround(color: ArgbColor?): Color {
    if (color == null) return Sideline.colors.inner
    val tone = washTone(color)
    return Color(red = tone.red * SOLID_SHARE + SOLID_LIFT, green = tone.green * SOLID_SHARE + SOLID_LIFT, blue = tone.blue * SOLID_SHARE + SOLID_LIFT)
}

/** The WCAG contrast ratio of two colors, from 1 to 21. */
internal fun contrastRatio(first: Color, second: Color): Float {
    val firstLuminance = first.luminance()
    val secondLuminance = second.luminance()
    return (maxOf(firstLuminance, secondLuminance) + VIEWING_FLARE) / (minOf(firstLuminance, secondLuminance) + VIEWING_FLARE)
}

/** The mini player's colors, each fading to the palette's as that changes. The card's ground draws [start] and [end]. */
@Stable
internal data class MiniColors(val start: State<Color>, val end: State<Color>, val ink: State<Color>, val secondary: State<Color>, val onAir: State<Color>)

@Composable
internal fun rememberMiniColors(palette: MiniPlayerPalette): MiniColors {
    val start = animateColorAsState(palette.start, tween(COLOR_TRANSITION_MS), label = "miniPlayerStart")
    val end = animateColorAsState(palette.end, tween(COLOR_TRANSITION_MS), label = "miniPlayerEnd")
    val ink = animateColorAsState(palette.ink, tween(COLOR_TRANSITION_MS), label = "miniPlayerInk")
    val secondary = animateColorAsState(palette.secondary, tween(COLOR_TRANSITION_MS), label = "miniPlayerSecondary")
    val onAir = animateColorAsState(palette.onAir, tween(COLOR_TRANSITION_MS), label = "miniPlayerOnAir")
    return remember(start, end, ink, secondary, onAir) { MiniColors(start = start, end = end, ink = ink, secondary = secondary, onAir = onAir) }
}

/** Whether [text] reads on every point of the bar, whose gradient runs from [start] to [end] in sRGB values. */
private fun readsAlong(text: Color, start: Color, end: Color): Boolean = (0..RUN_STEPS).all { step ->
    val ground = end.copy(alpha = step / RUN_STEPS.toFloat()).compositeOver(start)
    contrastRatio(first = text.compositeOver(ground), second = ground) >= MIN_CONTRAST
}

/** [ink] at [SECONDARY_ALPHA], or as much nearer to full as it takes to read along the bar. */
private fun quiet(ink: Color, start: Color, end: Color): Color {
    var alpha = SECONDARY_ALPHA
    while (alpha < 1f && !readsAlong(text = ink.copy(alpha = alpha), start = start, end = end)) alpha += STEP
    return ink.copy(alpha = alpha.coerceAtMost(1f))
}

/** [ground], scaled toward black as far as it takes for the white at [SECONDARY_ALPHA] to read on it. */
private fun darkened(ground: Color): Color {
    val white = Sideline.colors.ink.copy(alpha = SECONDARY_ALPHA)
    var share = 1f
    var result = ground
    while (!readsAlong(white, start = result, end = result)) {
        share -= STEP
        result = Color(red = ground.red * share, green = ground.green * share, blue = ground.blue * share)
    }
    return result
}
