package app.sideline.radio.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.sideline.radio.core.Clock
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.SleepChoice
import app.sideline.radio.core.SleepTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** How often a running timer looks at the time left, and how often once it fades. */
private val TICK = 1.seconds
private val FADE_TICK = 200.milliseconds

private const val FULL_VOLUME = 1f

/**
 * The service's sleep timer on [player], as [set] gives it: fades the last [FADE], pauses, and tells the core what runs
 * ([CoreEvent.SleepTimerChanged]). Counts time since boot, deep sleep included. A listener on the raw player. Main
 * thread only.
 *
 * Its waits follow uptime, which stops in deep sleep. While audio plays or buffers the player's wake lock keeps the CPU
 * up; paused, a wait may end late, finds the end passed and only clears.
 */
internal class SleepTimerRunner(
    private val player: Player,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val post: (CoreEvent) -> Unit,
    private val time: TimeSource.WithComparableMarks = ElapsedRealtime,
) : Player.Listener {

    private var armed: Armed? = null
    private var ticking: Job? = null

    // Stop, and an unload from the notification.
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (mediaItem == null) clear()
    }

    // The end passed while nothing played: off, and never a pause of what was just started.
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        val timer = armed ?: return
        if (playWhenReady && remaining(timer) <= Duration.ZERO) clear()
    }

    /** Sets the timer to [choice] in place of the one running; null switches it off. With nothing loaded a choice changes nothing. */
    fun set(choice: SleepChoice?) {
        if (choice == null) return clear()
        if (player.currentMediaItem == null) return
        ticking?.cancel()
        val timer = Armed(choice, setAt = time.markNow())
        armed = timer
        volume(FULL_VOLUME)
        val endsAt = when (choice) {
            is SleepChoice.After -> clock.now() + choice.length
        }
        post(CoreEvent.SleepTimerChanged(SleepTimer(choice, endsAt)))
        ticking = scope.launch {
            while (true) {
                // The wait comes first: on Main.immediate a step would otherwise run before [ticking] is set.
                delay(if (remaining(timer) < FADE) FADE_TICK else TICK)
                step()
            }
        }
    }

    /** As the service ends: the timer goes with it. */
    fun release() = clear()

    private fun step() {
        val timer = armed ?: return
        val left = remaining(timer)
        if (left <= Duration.ZERO) expire() else volume(fadeVolume(left))
    }

    private fun remaining(timer: Armed): Duration = when (val choice = timer.choice) {
        is SleepChoice.After -> choice.length - timer.setAt.elapsedNow()
    }

    // The pause and the volume reach the playback thread in this order, so the volume returns with nothing playing.
    private fun expire() {
        if (player.playWhenReady) player.pause()
        clear()
    }

    private fun clear() {
        if (armed == null) return
        armed = null
        ticking?.cancel()
        volume(FULL_VOLUME)
        post(CoreEvent.SleepTimerChanged(timer = null))
    }

    private fun volume(level: Float) {
        if (player.volume != level) player.volume = level
    }

    /** The timer running: its [choice], made at [setAt]. */
    private data class Armed(val choice: SleepChoice, val setAt: ComparableTimeMark)
}
