package app.sideline.radio.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val FADE_MILLIS = 180

/** How much of the press shade a hover or a focus holds: enough for a keyboard to show where it is, less than a press. */
private const val HELD_SHARE = 2f / 3f

/**
 * How strongly a press shade shows. It comes in at once and fades out over [FADE_MILLIS]: in a scrolling list a quick
 * tap's press and release arrive together, and with no fade it would never be seen. With the system's animations off
 * it holds for that long instead, then goes at once.
 */
internal class PressShade {
    /** From 0, none, to 1. Read where it is drawn, so a fade draws each frame without composing anew. */
    var strength by mutableFloatStateOf(0f)
        private set

    /** Whether a keyboard's or a switch's focus is on it, which a ring says. Read where it is drawn. */
    var focused by mutableStateOf(false)
        private set

    private var held = emptySet<Interaction>()
    private var fade: Job? = null

    /** Takes in [interaction], fading in [scope], which needs a frame clock. */
    fun take(interaction: Interaction, scope: CoroutineScope) {
        val next = held.after(interaction)
        if (next == held) return
        held = next
        focused = next.any { it is FocusInteraction.Focus }
        val target = next.shadeStrength()
        fade?.cancel()
        // Rising is set here and now, so that a release right behind its press starts its fade from all of it.
        if (target >= strength) {
            strength = target
            return
        }
        fade = scope.launch { fadeTo(target) }
    }

    /** Shows nothing, as before anything touched it. */
    fun clear() {
        fade?.cancel()
        focused = false
        held = emptySet()
        strength = 0f
    }

    private suspend fun fadeTo(target: Float) {
        // At a scale of 0 an animation's first frame is already its end, which would draw no press at all.
        if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) {
            delay(FADE_MILLIS.toLong())
            strength = target
        } else {
            animate(initialValue = strength, targetValue = target, animationSpec = tween(FADE_MILLIS)) { value, _ -> strength = value }
        }
    }
}

/**
 * The presses, hovers and focuses still on after [interaction]. They are held one by one rather than counted, so a
 * release whose press was never seen takes nothing away.
 */
private fun Set<Interaction>.after(interaction: Interaction): Set<Interaction> = when (interaction) {
    is PressInteraction.Press, is HoverInteraction.Enter, is FocusInteraction.Focus -> this + interaction

    is PressInteraction.Release -> this - interaction.press

    is PressInteraction.Cancel -> this - interaction.press

    is HoverInteraction.Exit -> this - interaction.enter

    is FocusInteraction.Unfocus -> this - interaction.focus

    // A drag and the rest draw nothing.
    else -> this
}

private fun Set<Interaction>.shadeStrength(): Float = when {
    any { it is PressInteraction.Press } -> 1f
    isNotEmpty() -> HELD_SHARE
    else -> 0f
}
