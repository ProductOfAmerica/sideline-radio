package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.ui.theme.Sideline

/**
 * The ink of quiet text outside panels, such as a section's label: `secondary` on the field, and
 * [app.sideline.radio.ui.theme.SidelineColors.mutedOnWash] on a screen that draws a wash.
 */
val LocalMutedInk = staticCompositionLocalOf { Sideline.colors.secondary }

/** What the shell paints behind the status bar: a reader of the color the screen in front publishes, or null for the field. */
internal val LocalStatusStrip = staticCompositionLocalOf<MutableState<(() -> Color)?>?> { null }

/** How far down a wash fades into the field. */
private val WASH_HEIGHT = 420.dp
private const val WASH_STRENGTH = 0.46f
private const val MAX_WASH_LUMINANCE = 0.055f

/** Halvings of the blend's range in [washColor]'s search for the strongest legible one. */
private const val WASH_SEARCH_STEPS = 14

// The wash: a screen with a hero subject is drawn on its subject's color, faded into the field.

/**
 * The top color of a wash, blended from [teamColor] into `Sideline.colors.field` and clamped in luminance so both
 * white ink (>= 7:1) and on-air green (>= 4.5:1) remain legible even for bright yellow, gold, sky-blue, orange, or
 * green schools. The field itself for none, and for a color whose blend is darker than the field (black, near black):
 * that wash would darken the top into a lighter field, the wash turned upside down.
 */
internal fun washColor(teamColor: ArgbColor?): Color {
    val field = Sideline.colors.field
    if (teamColor == null) return field
    val base = Color(teamColor.argb).copy(alpha = 1f)
    val initial = lerp(field, base, WASH_STRENGTH)
    return when {
        initial.luminance() < field.luminance() -> field
        initial.luminance() <= MAX_WASH_LUMINANCE -> initial
        else -> lerp(field, base, legibleBlend(field, base))
    }
}

/** [top] fading from the top of what this is drawn behind into [field]. Nothing while [top] is the field. Read as it draws. */
internal fun Modifier.wash(top: () -> Color, field: Color): Modifier = drawBehind {
    val color = top()
    if (color != field) {
        val endY = WASH_HEIGHT.toPx().coerceAtMost(size.height)
        drawRect(
            brush = Brush.verticalGradient(listOf(color, field), startY = 0f, endY = endY),
            size = size.copy(height = endY),
        )
    }
}

/** Puts [top], a wash's top color, behind the status bar while this screen is resumed, so the list under the clock vanishes into it. */
@Composable
internal fun PublishStatusStrip(top: () -> Color) {
    val strip = LocalStatusStrip.current ?: return
    LifecycleResumeEffect(strip, top) {
        strip.value = top
        // Another screen may have published its own since: only this one's is taken down.
        onPauseOrDispose { if (strip.value === top) strip.value = null }
    }
}

/**
 * The color [strip] holds, or the field, again over the screens behind the status bar: a list scrolled
 * up under the clock does not show through it. Sheets are windows of their own, above this one.
 */
internal fun Modifier.statusStrip(statusBar: WindowInsets, strip: MutableState<(() -> Color)?>): Modifier = drawWithContent {
    drawContent()
    clipRect(bottom = statusBar.getTop(this).toFloat()) { drawRect(strip.value?.invoke() ?: Sideline.colors.field) }
}

/** The strongest blend of [base] into [field], below [WASH_STRENGTH], light enough for white ink. */
private fun legibleBlend(field: Color, base: Color): Float {
    var low = 0f
    var high = WASH_STRENGTH
    repeat(WASH_SEARCH_STEPS) {
        val mid = (low + high) * 0.5f
        if (lerp(field, base, mid).luminance() <= MAX_WASH_LUMINANCE) {
            low = mid
        } else {
            high = mid
        }
    }
    return low
}
