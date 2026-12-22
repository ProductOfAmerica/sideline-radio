package app.sideline.radio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

// The few taps the hand feels, each as the platform's constant for what it means. A phone whose vibrator has no effect
// for one stays still: no buzz of the app's own stands in for it.

/** ToggleOn for a tap that turns something on (playback, a star), ToggleOff for one that turns it off. */
fun toggleHaptic(turnsOn: Boolean): HapticFeedbackType = if (turnsOn) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff

/**
 * What a tap on a Listen or Pause control is felt as: off while it is [playing], as it pauses, and on as it starts
 * playback. Null when, not [playable] yet, it says when it starts.
 */
fun listenHaptic(playing: Boolean, playable: Boolean = true): HapticFeedbackType? = when {
    playing -> toggleHaptic(turnsOn = false)
    !playable -> null
    else -> toggleHaptic(turnsOn = true)
}

/** What a row's tap is felt as: on when it plays ([RowTap.Play]), nothing when it opens the player or a sheet. */
fun tapHaptic(tap: RowTap?): HapticFeedbackType? = if (tap == RowTap.Play) toggleHaptic(turnsOn = true) else null

/** What choosing the crew [id] on the player is felt as: on, as it plays that crew; nothing for the one [loaded]. */
fun crewHaptic(id: String, loaded: String?): HapticFeedbackType? = if (id == loaded) null else toggleHaptic(turnsOn = true)

/** [onChoose] for the player's crews, with [crewHaptic] felt first. */
@Composable
fun hapticCrewChoice(loaded: String?, onChoose: (String) -> Unit): (String) -> Unit {
    val feedback = LocalHapticFeedback.current
    return { id ->
        crewHaptic(id, loaded)?.let(feedback::performHapticFeedback)
        onChoose(id)
    }
}

/** [onClick], with what [haptic] gives at the tap felt first; a null is felt as nothing. */
@Composable
fun hapticClick(haptic: () -> HapticFeedbackType?, onClick: () -> Unit): () -> Unit {
    val feedback = LocalHapticFeedback.current
    return {
        haptic()?.let(feedback::performHapticFeedback)
        onClick()
    }
}

/**
 * One SegmentTick as a side scores in [score] ([OnScored]), however many points or sides, while [watched] says the
 * listener is looking at it: the player's page's, for the game it plays.
 */
@Composable
internal fun ScoreTick(score: ShownScore?, watched: () -> Boolean) {
    val feedback = LocalHapticFeedback.current
    OnScored(score) { if (watched()) feedback.performHapticFeedback(HapticFeedbackType.SegmentTick) }
}
