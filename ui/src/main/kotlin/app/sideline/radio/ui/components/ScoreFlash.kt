package app.sideline.radio.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

/** A scoring side's edge swells this fast, and falls back this slowly. */
private val SWELL = tween<Float>(durationMillis = 120)
private val FALL = tween<Float>(durationMillis = 900)

/**
 * Where a flashing wash lies, which holds its peak so that quiet text stays readable: the [ground] under it, and how much
 * of its edge color it gives the quiet text standing nearest that edge ([quietShare]).
 */
internal enum class FlashSurface(val ground: Color, val quietShare: Float) {
    /** Live and the player, not scrolled: a line under the teams' names, 20 dp in and 233 dp or more down their 420 dp wash. */
    Screen(ground = Sideline.colors.field, quietShare = 0.5f),

    /** The game sheet: the same line 134 dp down its 340 dp wash, where more of the color reaches. */
    Sheet(ground = Sideline.colors.sheet, quietShare = 0.72f),
}

/** The swell of a split wash's two edges as their sides score ([swell]), read as the wash is drawn ([over]). */
@Stable
internal class ScoreFlash(private val surface: FlashSurface) {
    private val home = Animatable(0f)
    private val away = Animatable(0f)

    /** Swells the edges of the sides that [scored], each from where it is, and returns once they have fallen back. */
    suspend fun swell(scored: Scored) {
        // With animations off nothing flashes: a swell and fall that take no time would still show as a blink.
        if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return
        coroutineScope {
            if (scored.home) launch { home.swellAndFall() }
            if (scored.away) launch { away.swellAndFall() }
        }
    }

    /** [wash] as it is now: a split wash's edges on their way to or from their peaks, any other as it is. */
    fun over(wash: Wash): Wash {
        if (wash !is Wash.Edges || wash.teams == null) return wash
        val left = home.value
        val right = away.value
        if (left == 0f && right == 0f) return wash
        return wash.copy(
            left = swollenEdge(rest = wash.left, tone = wash.teams.home, surface = surface, level = left),
            right = swollenEdge(rest = wash.right, tone = wash.teams.away, surface = surface, level = right),
        )
    }
}

/**
 * The flash of [score]'s wash on [surface]: the edge of each side that scores swells while this screen is on screen. Each
 * game has its own.
 */
@Composable
internal fun rememberScoreFlash(score: ShownScore?, surface: FlashSurface): ScoreFlash {
    val flash = remember(score?.game, surface) { ScoreFlash(surface) }
    val scope = rememberCoroutineScope()
    OnScored(score) { scored -> scope.launch { flash.swell(scored) } }
    return flash
}

private suspend fun Animatable<Float, AnimationVector1D>.swellAndFall() {
    animateTo(1f, SWELL)
    animateTo(0f, FALL)
}
