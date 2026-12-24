package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.schoolOf
import app.sideline.radio.ui.theme.Sideline
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * The ink of quiet text outside panels, such as a message where a list would be: `secondary` on the field, and
 * [app.sideline.radio.ui.theme.SidelineColors.mutedOnWash] on a screen that draws a wash.
 */
val LocalMutedInk = staticCompositionLocalOf { Sideline.colors.secondary }

/** What a page, and drive mode, paints behind the status bar: a reader of the wash its screen publishes, or null for the field. */
internal val LocalStatusStrip = staticCompositionLocalOf<MutableState<(() -> Wash)?>?> { null }

/** How far down a wash fades into the field, from the top of the screen. */
internal val WASH_HEIGHT = 420.dp

// kit.css's .wash: each side's color runs in from its edge along a line slightly down from level (100 and 260 degrees),
// gone 58 and 52 percent of the way across, and the whole fades into the field from 30 percent of its height down.
private const val LEFT_ANGLE_DEGREES = 100.0
private const val RIGHT_ANGLE_DEGREES = 260.0
private const val LEFT_REACH = 0.58f
private const val RIGHT_REACH = 0.52f
private const val FADE_FROM = 0.3f

// kit.js's wash(): the first side at 0.62 alpha, a second team at 0.44, and one school's own color again at 0.26.
private const val FIRST_SIDE = 0.62f
private const val SECOND_SIDE = 0.44f
private const val ONE_SCHOOL_SECOND_SIDE = 0.26f

/**
 * What the top of a screen is washed with: its subject's colors, fading down into the field. A screen draws it with
 * [wash] and puts it behind the status bar with [PublishStatusStrip].
 */
@Immutable
sealed interface Wash {
    /** No subject: the plain field. */
    data object None : Wash

    /**
     * [left] running in from the left edge and [right] from the right, each its color at that edge, over the field. A
     * wash split between two teams also holds their [teams]' tones, which an edge swells toward as its side scores
     * ([ScoreFlash]).
     */
    data class Edges(val left: Color, val right: Color, val teams: TeamTones? = null) : Wash
}

/** The two sides' school colors as a wash uses them ([washTone]). */
data class TeamTones(val home: Color, val away: Color)

/** One school's wash, from its [color]: the color from the left edge, and fainter from the right. Grey for none. */
fun schoolWash(color: ArgbColor?): Wash.Edges = washTone(color).let { tone -> Wash.Edges(left = edgeColor(tone, FIRST_SIDE), right = edgeColor(tone, ONE_SCHOOL_SECOND_SIDE)) }

/**
 * A game's wash from its two teams' colors: [home]'s from the left edge and [away]'s from the right. With only one
 * side's color known, that school's wash ([schoolWash]). Either way it holds both teams' tones, grey for a color not
 * known, so that each side's edge flashes as it scores.
 */
fun gameWash(home: ArgbColor?, away: ArgbColor?): Wash.Edges {
    val teams = TeamTones(home = washTone(home), away = washTone(away))
    return if (home == null || away == null) {
        schoolWash(home ?: away).copy(teams = teams)
    } else {
        Wash.Edges(left = edgeColor(teams.home, FIRST_SIDE), right = edgeColor(teams.away, SECOND_SIDE), teams = teams)
    }
}

/**
 * [row]'s wash: a game's split between its teams' colors ([gameWash]), a show's its school's ([schoolWash]). The row's
 * school is its home side. The away team's color is a crew's of the same name calling the game, else its school's in
 * [schoolColors] (by [app.sideline.radio.data.Side.schoolId]): a screen passes [LocalSchoolColors].
 */
fun matchupWash(row: Matchup, schoolColors: Map<Int, ArgbColor>): Wash.Edges {
    val away = row.away ?: return schoolWash(row.school?.color)
    val awayColor = row.schoolOf(away)?.color ?: away.schoolId?.let(schoolColors::get)
    return gameWash(home = row.school?.color, away = awayColor)
}

/**
 * The strongest color a wash of [teamColor] draws, at its left edge ([schoolWash]); the field for none. For a screen
 * that tints with a school's color rather than washing with it.
 */
internal fun washColor(teamColor: ArgbColor?): Color = if (teamColor == null) Sideline.colors.field else schoolWash(teamColor).left

/**
 * The wash [wash] reads, drawn behind what this is from its top, fading into [ground] (the field, or a sheet's own) by
 * [height] down: kit.js's wash(), whose height a sheet sets shorter. A screen draws it from the top of the screen, as the
 * page's strip draws the same behind the status bar ([PublishStatusStrip]). Read as it draws, so a change draws it again
 * without composing anew.
 */
fun Modifier.wash(height: Dp = WASH_HEIGHT, ground: Color = Sideline.colors.field, wash: () -> Wash): Modifier = drawBehind { drawWash(wash(), height, ground) }

/** Puts [wash] behind the status bar of the page this screen is on, so the list under the clock vanishes into it. */
@Composable
fun PublishStatusStrip(wash: () -> Wash) {
    val strip = LocalStatusStrip.current ?: return
    DisposableEffect(strip, wash) {
        strip.value = wash
        onDispose { strip.value = null }
    }
}

/**
 * The wash [strip] holds, or the field, again over a page behind the status bar: a list scrolled up under the
 * clock does not show through it. Drawn as the screen draws it, from the same top, so the two meet unseen. The player's
 * card is drawn over it, and sheets are windows of their own above that.
 */
internal fun Modifier.statusStrip(statusBar: WindowInsets, strip: MutableState<(() -> Wash)?>): Modifier = drawWithContent {
    drawContent()
    clipRect(bottom = statusBar.getTop(this).toFloat()) {
        drawRect(Sideline.colors.field)
        strip.value?.let { wash -> drawWash(wash(), WASH_HEIGHT, Sideline.colors.field) }
    }
}

/** [wash] from the top of this scope, fading into [ground] down to [height]. */
internal fun DrawScope.drawWash(wash: Wash, height: Dp, ground: Color) {
    // Whole pixels: the ground would cover only part of a last row that is not whole, and leave a line of the colors there.
    val area = Size(size.width, ceil(height.toPx()))
    when (wash) {
        Wash.None -> return

        // The left side over the right, as CSS draws its first background on top.
        is Wash.Edges -> {
            drawRect(edgeGradient(wash.right, RIGHT_ANGLE_DEGREES, RIGHT_REACH, area), size = area)
            drawRect(edgeGradient(wash.left, LEFT_ANGLE_DEGREES, LEFT_REACH, area), size = area)
        }
    }
    // The ground laid over the colors, more of it lower down: what masking them into the ground draws, with no layer.
    drawRect(Brush.verticalGradient(listOf(ground.copy(alpha = 0f), ground), startY = area.height * FADE_FROM, endY = area.height), size = area)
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
