package app.sideline.radio.ui.player

import app.sideline.radio.core.SleepChoice
import app.sideline.radio.core.SleepTimer
import app.sideline.radio.ui.nav.OverPlayer
import kotlinx.serialization.Serializable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

// The listener's choices of how the loaded item plays, each on a small sheet over the player.

/** The speeds replays and episodes can be played at. */
internal val PLAYBACK_SPEEDS = listOf(0.8f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** How long the sleep timer can be set to run. */
internal val SLEEP_LENGTHS = listOf(5.minutes, 10.minutes, 15.minutes, 30.minutes, 45.minutes, 1.hours)

/** The speed sheet. */
@Serializable
data object PlaybackSpeedRoute : OverPlayer

/** The sleep timer's sheet. */
@Serializable
data object SleepTimerRoute : OverPlayer

/** What the player page shows of the listener's choices of how it plays, and what opens their sheets. */
data class PlaybackChoices(val speed: Float, val sleep: SleepShown, val onSpeed: () -> Unit, val onSleepTimer: () -> Unit)

/** "1×", "1.25×". */
internal fun speedText(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"

/** A sleep timer's choice as its sheet writes it: "Off", "5 min", "1 hour". */
internal fun sleepLabel(choice: SleepChoice?): String = when (choice) {
    null -> "Off"
    is SleepChoice.After -> if (choice.length < 1.hours) "${choice.length.inWholeMinutes} min" else spokenTime(choice.length, withSeconds = false)
}

/** What the sleep timer's sheet says of the [timer] that runs, with [left] until it stops playback; null while none does. */
internal fun sleepLine(timer: SleepTimer?, left: Duration?): String? = when (timer?.choice) {
    null -> null
    is SleepChoice.After -> left?.let { "Stops in ${spokenLeft(it)}" }
}
