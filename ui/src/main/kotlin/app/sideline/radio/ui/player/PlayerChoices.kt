package app.sideline.radio.ui.player

import app.sideline.radio.ui.nav.OverPlayer
import kotlinx.serialization.Serializable

// The listener's choices of how the loaded item plays, each on a small sheet over the player.

/** The speeds replays and episodes can be played at. */
internal val PLAYBACK_SPEEDS = listOf(0.8f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** The speed sheet. */
@Serializable
data object PlaybackSpeedRoute : OverPlayer

/** What the player page shows of the listener's choices of how it plays, and what opens their sheets. */
data class PlaybackChoices(val speed: Float, val onSpeed: () -> Unit)

/** "1×", "1.25×". */
internal fun speedText(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"
