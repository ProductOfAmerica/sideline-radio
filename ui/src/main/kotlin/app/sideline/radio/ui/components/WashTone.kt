package app.sideline.radio.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.schoolTone
import app.sideline.radio.ui.player.contrastRatio
import app.sideline.radio.ui.theme.Sideline

// A school color made into a wash's: lifted as kit.js's tone() lifts it, laid over the field, and capped for legibility.

private const val MAX_WASH_LUMINANCE = 0.10f

/** A scoring side's edge swells to its color nearly full. */
private const val PEAK_STRENGTH = 0.95f

/** What quiet text on a wash keeps at the peak of a flash: WCAG's contrast for text. */
private const val QUIET_CONTRAST = 4.5f

/** Halvings of the blend's range in [strongestBlend]'s search for the strongest legible one. */
private const val WASH_SEARCH_STEPS = 14

/** [color] as the wash uses it: see [schoolTone]. */
internal fun washTone(color: ArgbColor?): Color = Color(schoolTone(color).argb)

/**
 * [tone] laid over the field at [strength], as the mockup's rgba color over its field, then capped in luminance so white
 * ink (>= 7:1) and on-air green (>= 3:1) stay legible on it even for bright yellow, gold, sky-blue or orange schools.
 */
internal fun edgeColor(tone: Color, strength: Float): Color {
    val field = Sideline.colors.field
    val legible = strongestBlend(strength) { alpha -> over(ground = field, color = tone, alpha = alpha).luminance() <= MAX_WASH_LUMINANCE }
    return over(ground = field, color = tone, alpha = legible)
}

/**
 * A wash's edge [level] of the way from [rest] to its flash's peak: [tone] nearly full over the field, held where quiet
 * text would fall under [QUIET_CONTRAST] on what [surface] shows it of the edge, and never weaker than [rest].
 */
internal fun swollenEdge(rest: Color, tone: Color, surface: FlashSurface, level: Float): Color {
    val field = Sideline.colors.field
    val strength = strongestBlend(PEAK_STRENGTH) { alpha ->
        val behindText = over(ground = surface.ground, color = over(ground = field, color = tone, alpha = alpha), alpha = surface.quietShare)
        contrastRatio(first = Sideline.colors.mutedOnWash, second = behindText) >= QUIET_CONTRAST
    }
    val peak = over(ground = field, color = tone, alpha = strength)
    return if (peak.luminance() > rest.luminance()) over(ground = rest, color = peak, alpha = level) else rest
}

/**
 * [color] at [alpha] over [ground], blended as a screen blends a translucent color, in sRGB values. Compose's lerp
 * blends in Oklab, which browns a crimson.
 */
private fun over(ground: Color, color: Color, alpha: Float): Color = Color(
    red = ground.red + (color.red - ground.red) * alpha,
    green = ground.green + (color.green - ground.green) * alpha,
    blue = ground.blue + (color.blue - ground.blue) * alpha,
)

/** The strongest blend up to [strength] that [legible] takes: [strength] when it does, else found by halving. */
private fun strongestBlend(strength: Float, legible: (alpha: Float) -> Boolean): Float {
    if (legible(strength)) return strength
    var low = 0f
    var high = strength
    repeat(WASH_SEARCH_STEPS) {
        val mid = (low + high) * 0.5f
        if (legible(mid)) {
            low = mid
        } else {
            high = mid
        }
    }
    return low
}
