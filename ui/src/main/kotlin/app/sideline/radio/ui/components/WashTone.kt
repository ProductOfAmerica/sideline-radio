package app.sideline.radio.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.ui.theme.Sideline
import kotlin.math.abs

// A school color made into a wash's: lifted as kit.js's tone() lifts it, laid over the field, and capped for legibility.

private const val MAX_WASH_LUMINANCE = 0.10f

/** Halvings of the blend's range in [edgeColor]'s search for the strongest legible one. */
private const val WASH_SEARCH_STEPS = 14

// kit.js's tone(): below these a school color is too grey or too dark to name a hue, and washes in the neutral grey.
private const val MIN_SATURATION = 0.15f
private const val MIN_LIGHTNESS = 0.04f

// kit.js's tone(): the saturation and lightness a school color is lifted into, so navy reads as blue.
private const val TONE_SATURATION = 0.55f
private const val TONE_LIGHTEST = 0.5f
private const val TONE_DARKEST = 0.36f
private const val DEGREES_PER_SIXTH = 60f
private const val SIXTHS = 6f
private const val GREEN_SIXTH = 2f
private const val BLUE_SIXTH = 4f

/** A school with no color, or a colorless one: the mockup's neutral grey, rgb(150, 150, 156). */
private val NEUTRAL = Color(0xFF96969C)

/**
 * A school color as the wash uses it, after kit.js's tone(): lifted to a saturation of at least 0.55 and a lightness
 * between 0.36 and 0.5, so navy reads as blue; the neutral grey for none, and for a grey, black or near-black school.
 */
internal fun washTone(color: ArgbColor?): Color {
    if (color == null) return NEUTRAL
    val rgb = Color(color.argb)
    val red = rgb.red
    val green = rgb.green
    val blue = rgb.blue
    val max = maxOf(red, green, blue)
    val min = minOf(red, green, blue)
    val spread = max - min
    val lightness = (max + min) / 2
    val saturation = if (spread == 0f) 0f else spread / (1 - abs(2 * lightness - 1))
    if (saturation < MIN_SATURATION || lightness < MIN_LIGHTNESS) return NEUTRAL
    val sixth = when (max) {
        red -> ((green - blue) / spread + SIXTHS) % SIXTHS
        green -> (blue - red) / spread + GREEN_SIXTH
        else -> (red - green) / spread + BLUE_SIXTH
    }
    // A fully saturated color can come out a float's rounding past 1, which hsl() refuses.
    return Color.hsl(hue = sixth * DEGREES_PER_SIXTH, saturation = saturation.coerceIn(TONE_SATURATION, 1f), lightness = lightness.coerceIn(TONE_DARKEST, TONE_LIGHTEST))
}

/**
 * [tone] laid over the field at [strength], as the mockup's rgba color over its field, then capped in luminance so white
 * ink (>= 7:1) and on-air green (>= 3:1) stay legible on it even for bright yellow, gold, sky-blue or orange schools.
 */
internal fun edgeColor(tone: Color, strength: Float): Color {
    val field = Sideline.colors.field
    val initial = over(ground = field, color = tone, alpha = strength)
    return if (initial.luminance() <= MAX_WASH_LUMINANCE) initial else over(ground = field, color = tone, alpha = legibleBlend(field, tone, strength))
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

/** The strongest blend of [base] into [field], below [strength], light enough for white ink. */
private fun legibleBlend(field: Color, base: Color, strength: Float): Float {
    var low = 0f
    var high = strength
    repeat(WASH_SEARCH_STEPS) {
        val mid = (low + high) * 0.5f
        if (over(ground = field, color = base, alpha = mid).luminance() <= MAX_WASH_LUMINANCE) {
            low = mid
        } else {
            high = mid
        }
    }
    return low
}
