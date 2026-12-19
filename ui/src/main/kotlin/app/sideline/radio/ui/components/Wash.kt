package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.ui.theme.Sideline
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The ink of quiet text outside panels, such as a message where a list would be: `secondary` on the field, and
 * [app.sideline.radio.ui.theme.SidelineColors.mutedOnWash] on a screen that draws a wash.
 */
val LocalMutedInk = staticCompositionLocalOf { Sideline.colors.secondary }

/** What the shell paints behind the status bar: a reader of the wash the screen in front publishes, or null for the field. */
internal val LocalStatusStrip = staticCompositionLocalOf<MutableState<(() -> Wash)?>?> { null }

/** How far down a wash fades into the field, from the top of the screen. */
private val WASH_HEIGHT = 420.dp
private const val WASH_STRENGTH = 0.46f
private const val MAX_WASH_LUMINANCE = 0.055f

/** Halvings of the blend's range in [washColor]'s search for the strongest legible one. */
private const val WASH_SEARCH_STEPS = 14

// kit.css's .wash: each side's color runs in from its edge along a line slightly down from level (100 and 260 degrees),
// gone 58 and 52 percent of the way across, and the whole fades into the field from 30 percent of its height down.
private const val LEFT_ANGLE_DEGREES = 100.0
private const val RIGHT_ANGLE_DEGREES = 260.0
private const val LEFT_REACH = 0.58f
private const val RIGHT_REACH = 0.52f
private const val FADE_FROM = 0.3f

/** The away side's strength against the home side's: kit.js draws them at 0.44 and 0.62 alpha. */
private const val AWAY_SHARE = 0.44f / 0.62f

/** A school or a side with no color, beside one with a color: the mockup's neutral grey, rgb(150, 150, 156). */
private val NO_COLOR = ArgbColor(0xFF96969C.toInt())

/**
 * What the top of a screen is washed with: its subject's colors, fading down into the field. A screen draws it with
 * [wash] and puts it behind the status bar with [PublishStatusStrip].
 */
@Immutable
sealed interface Wash {
    /** No subject, or a subject with no color: the plain field. */
    data object None : Wash

    /** One school: its color across the whole top. */
    data class Fill(val color: Color) : Wash

    /** Two teams: the home team's color from the left edge and the away team's from the right. */
    data class Split(val left: Color, val right: Color) : Wash
}

/** One school's wash, from its [color]: none for none, and for one too dark to wash with ([washColor]). */
fun schoolWash(color: ArgbColor?): Wash = washColor(color).let { top -> if (top == Sideline.colors.field) Wash.None else Wash.Fill(top) }

/**
 * A game's wash from its two teams' colors, [home] and [away]: split between them, a side with no color (or one too dark
 * to wash with) in a neutral grey. None when neither side has one.
 */
fun gameWash(home: ArgbColor?, away: ArgbColor?): Wash {
    val field = Sideline.colors.field
    val left = washColor(home)
    val right = washColor(away)
    if (left == field && right == field) return Wash.None
    val grey = washColor(NO_COLOR)
    return Wash.Split(left = left.takeIf { it != field } ?: grey, right = lerp(field, right.takeIf { it != field } ?: grey, AWAY_SHARE))
}

/**
 * [row]'s wash: a game's split between its teams' colors ([gameWash]), a show's its school's ([schoolWash]). The row's
 * school is its home side; the away team's color is known only from a crew of the same name calling the game.
 */
fun matchupWash(row: Matchup): Wash {
    val away = row.away ?: return schoolWash(row.school?.color)
    val awayColor = row.crews.firstOrNull { crew -> crew.school?.name == away.name }?.school?.color
    return gameWash(row.school?.color, awayColor)
}

/**
 * The strongest color of a wash, blended from [teamColor] into `Sideline.colors.field` and clamped in luminance so both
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

/**
 * The wash [wash] reads, drawn behind what this is from its top, which is the top of the screen: the shell draws the
 * same behind the status bar ([PublishStatusStrip]). Read as it draws, so a change draws it again without composing anew.
 */
fun Modifier.wash(wash: () -> Wash): Modifier = drawBehind { drawWash(wash()) }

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

/** Puts [wash] behind the status bar while this screen is resumed, so the list under the clock vanishes into it. */
@Composable
fun PublishStatusStrip(wash: () -> Wash) {
    val strip = LocalStatusStrip.current ?: return
    LifecycleResumeEffect(strip, wash) {
        strip.value = wash
        // Another screen may have published its own since: only this one's is taken down.
        onPauseOrDispose { if (strip.value === wash) strip.value = null }
    }
}

/** Puts [top], a wash's one color, behind the status bar while this screen is resumed. */
// Both overloads take a lambda, which the JVM sees as one type.
@JvmName("PublishStatusStripTop")
@Composable
internal fun PublishStatusStrip(top: () -> Color) {
    val field = Sideline.colors.field
    // Remembered, so a recomposition does not publish it again: PublishStatusStrip takes down only the one it put up.
    val wash: () -> Wash = remember(top, field) { { top().let { color -> if (color == field) Wash.None else Wash.Fill(color) } } }
    PublishStatusStrip(wash)
}

/**
 * The wash [strip] holds, or the field, again over the screens behind the status bar: a list scrolled up under the
 * clock does not show through it. Drawn as the screen draws it, from the same top, so the two meet unseen. Sheets are
 * windows of their own, above this one.
 */
internal fun Modifier.statusStrip(statusBar: WindowInsets, strip: MutableState<(() -> Wash)?>): Modifier = drawWithContent {
    drawContent()
    clipRect(bottom = statusBar.getTop(this).toFloat()) {
        drawRect(Sideline.colors.field)
        strip.value?.let { wash -> drawWash(wash()) }
    }
}

/** [wash] from the top of this scope, fading into the field down to [WASH_HEIGHT]. */
private fun DrawScope.drawWash(wash: Wash) {
    val field = Sideline.colors.field
    val height = WASH_HEIGHT.toPx()
    val area = Size(size.width, height)
    when (wash) {
        Wash.None -> return

        is Wash.Fill -> drawRect(wash.color, size = area)

        is Wash.Split -> {
            drawRect(edgeGradient(wash.left, LEFT_ANGLE_DEGREES, LEFT_REACH, area), size = area)
            drawRect(edgeGradient(wash.right, RIGHT_ANGLE_DEGREES, RIGHT_REACH, area), size = area)
        }
    }
    // The field laid over the colors, more of it lower down: what masking them into the field draws, with no layer.
    drawRect(Brush.verticalGradient(listOf(field.copy(alpha = 0f), field), startY = height * FADE_FROM, endY = height), size = area)
}

/**
 * [color] going clear along a CSS linear-gradient line at [degrees] across [area], gone at [reach] of its length. Two
 * stops, the clear one at the end, so each side's gradient is the same kind of draw as the fade's.
 */
private fun edgeGradient(color: Color, degrees: Double, reach: Float, area: Size): Brush {
    // See https://www.w3.org/TR/css-images-3/#linear-gradient-syntax for the gradient line's length and direction.
    val radians = Math.toRadians(degrees)
    val direction = Offset(sin(radians).toFloat(), -cos(radians).toFloat())
    val length = abs(area.width * direction.x) + abs(area.height * direction.y)
    val start = area.center - direction * (length / 2)
    return Brush.linearGradient(listOf(color, color.copy(alpha = 0f)), start = start, end = start + direction * (length * reach))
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
