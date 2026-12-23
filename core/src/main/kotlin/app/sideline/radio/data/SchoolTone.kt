package app.sideline.radio.data

import app.sideline.radio.data.api.ArgbColor
import kotlin.math.abs
import kotlin.math.roundToInt

// kit.js's tone(): below these a school color is too grey or too dark to name a hue, and reads as the neutral grey.
private const val MIN_SATURATION = 0.15f
private const val MIN_LIGHTNESS = 0.04f

// kit.js's tone(): the saturation and lightness a school color is lifted into, so navy reads as blue.
private const val TONE_SATURATION = 0.55f
private const val TONE_LIGHTEST = 0.5f
private const val TONE_DARKEST = 0.36f

private const val CHANNEL_MAX = 255f
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val OPAQUE_ALPHA = 0xFF000000.toInt()
private const val DEGREES_PER_SIXTH = 60f
private const val SIXTHS = 6f
private const val GREEN_SIXTH = 2f
private const val BLUE_SIXTH = 4f

// The HSL to RGB formula's constants. See https://en.wikipedia.org/wiki/HSL_and_HSV#HSL_to_RGB_alternative
private const val HUE_STEPS = 12f
private const val DEGREES_PER_STEP = 30f
private const val RED_STEP = 0f
private const val GREEN_STEP = 8f
private const val BLUE_STEP = 4f
private const val RAMP_UP = 3f
private const val RAMP_DOWN = 9f

/** A school with no color, or a colorless one: the mockup's neutral grey, rgb(150, 150, 156). */
private val NEUTRAL = ArgbColor(0xFF96969C.toInt())

/**
 * A school color as a wash and a game's picture tone it, after kit.js's tone(): lifted to a saturation of at least 0.55
 * and a lightness between 0.36 and 0.5, so navy reads as blue; the neutral grey for none, and for a grey, black or
 * near-black school. Opaque.
 */
fun schoolTone(color: ArgbColor?): ArgbColor {
    if (color == null) return NEUTRAL
    val red = channel(color, RED_SHIFT)
    val green = channel(color, GREEN_SHIFT)
    val blue = channel(color, shift = 0)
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
    // A fully saturated color can come out a float's rounding past 1.
    return hsl(hue = sixth * DEGREES_PER_SIXTH, saturation = saturation.coerceIn(TONE_SATURATION, 1f), lightness = lightness.coerceIn(TONE_DARKEST, TONE_LIGHTEST))
}

private fun channel(color: ArgbColor, shift: Int): Float = (color.argb ushr shift and CHANNEL_MAX.toInt()) / CHANNEL_MAX

private fun hsl(hue: Float, saturation: Float, lightness: Float): ArgbColor {
    fun level(step: Float): Int {
        val place = (step + hue / DEGREES_PER_STEP) % HUE_STEPS
        val value = lightness - saturation * minOf(lightness, 1f - lightness) * maxOf(-1f, minOf(place - RAMP_UP, RAMP_DOWN - place, 1f))
        return (value * CHANNEL_MAX).roundToInt()
    }
    return ArgbColor(OPAQUE_ALPHA or (level(RED_STEP) shl RED_SHIFT) or (level(GREEN_STEP) shl GREEN_SHIFT) or level(BLUE_STEP))
}
