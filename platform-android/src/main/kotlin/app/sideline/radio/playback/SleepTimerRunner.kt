package app.sideline.radio.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import app.sideline.radio.core.Clock
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.SleepChoice
import app.sideline.radio.core.SleepTimer
import app.sideline.radio.core.endingGame
import app.sideline.radio.core.loadedFacts
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.scores.scoreOn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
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
 * The end of a game is waited for by the feed's own state in [state], not by the playing game's hold, which freezes the
 * game while the listener is behind live: from when the feed first has it over, the timer goes on for how far behind
 * live the listener then is ([behindLive]) and [GAME_TAIL]. A seek or a pause forgets the measured lag until it is
 * measured again; meanwhile the last one measured stands, moved as far as what the player itself shows has moved.
 *
 * Its waits follow uptime, which stops in deep sleep. While audio plays or buffers the player's wake lock keeps the CPU
 * up; paused, a wait may end late, finds the end passed and only clears.
 */
internal class SleepTimerRunner(
    private val player: Player,
    private val state: StateFlow<CoreState>,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val post: (CoreEvent) -> Unit,
    private val time: TimeSource.WithComparableMarks = ElapsedRealtime,
) : Player.Listener {

    private var armed: Armed? = null
    private var ticking: Job? = null

    // Stop and an unload take the timer with them; the same item set again, as a reconnect does, leaves it.
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val timer = armed ?: return
        if (mediaItem == null) return clear()
        if (mediaItem.mediaId == timer.mediaId) return
        val next = state.value.loadedFacts(mediaItem.mediaId)?.takeIf { it.isLive }?.feedKey
        if (keepsAcross(timer.choice, state.value.board, waited = timer.game, next = next)) armed = timer.copy(mediaId = mediaItem.mediaId, unshown = null) else clear()
    }

    // Never a pause of what was just started: an end that passed while nothing played is off. A radio stream started
    // again joins live, with nothing of the pause to catch up on: within the tail of a game that is over it gets the whole
    // of it once more.
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        val timer = armed ?: return
        if (!playWhenReady) return
        val radioSinceOver = timer.overSince?.takeUnless { state.value.listening.window }?.elapsedNow()
        val passed = if (radioSinceOver == null) remaining(timer)?.let { it <= Duration.ZERO } == true else radioSinceOver >= GAME_TAIL + (timer.unshown ?: Duration.ZERO)
        if (passed) {
            clear()
        } else if (radioSinceOver != null) {
            armed = timer.copy(overSince = time.markNow())
        }
    }

    // The item ends by itself, so nothing fades. Paused, so that a seek back does not start it by itself.
    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED && armed?.choice == SleepChoice.EndOfItem) expire()
    }

    /** Sets the timer to [choice] in place of the one running; null switches it off. A choice that does not apply to what is loaded changes nothing. */
    fun set(choice: SleepChoice?) {
        if (choice == null) return clear()
        val item = player.currentMediaItem ?: return
        val game = state.value.endingGame()
        if (!applies(choice, isLive = state.value.isLive(item), ended = player.playbackState == Player.STATE_ENDED, game = game)) return
        ticking?.cancel()
        armed = Armed(choice, item.mediaId, setAt = time.markNow(), game = game.takeIf { choice == SleepChoice.EndOfGame })
        volume(FULL_VOLUME)
        post(CoreEvent.SleepTimerChanged(SleepTimer(choice, endsAt = (choice as? SleepChoice.After)?.let { clock.now() + it.length })))
        ticking = scope.launch {
            while (true) {
                // The wait comes first: on Main.immediate a step would otherwise run before [ticking] is set.
                val left = armed?.let(::remaining)
                delay(if (left != null && left < FADE) FADE_TICK else TICK)
                step()
            }
        }
    }

    /** As the service ends: the timer goes with it. */
    fun release() = clear()

    private fun step() {
        var timer = armed ?: return
        if (timer.choice == SleepChoice.EndOfGame) {
            // With Scores off nothing follows the game.
            if (state.value.choices.switches?.scores != true) return clear()
            if (timer.overSince == null && timer.game?.scoreOn(state.value.board)?.state == ScoreState.Final) timer = timer.copy(overSince = time.markNow())
            state.value.listening.earLag?.let { measured -> timer = timer.copy(unshown = measured - shownBehind()) }
            armed = timer
        }
        val left = remaining(timer)
        if (left != null && left <= Duration.ZERO) expire() else volume(left?.let(::fadeVolume) ?: FULL_VOLUME)
    }

    /** The time until [timer] pauses; null while that is not known: the end of the item, or of a game not over yet. */
    private fun remaining(timer: Armed): Duration? = when (val choice = timer.choice) {
        is SleepChoice.After -> choice.length - timer.setAt.elapsedNow()

        SleepChoice.EndOfItem -> null

        SleepChoice.EndOfGame -> timer.overSince?.let { over ->
            val behind = state.value.listening.earLag ?: (shownBehind() + (timer.unshown ?: Duration.ZERO)).coerceAtLeast(Duration.ZERO)
            behind + GAME_TAIL - over.elapsedNow()
        }
    }

    /** How far behind live the player itself shows the listener to be, with no measured lag. */
    private fun shownBehind(): Duration {
        val timeline = player.currentTimeline
        val window = timeline.takeUnless(Timeline::isEmpty)?.getWindow(player.currentMediaItemIndex, Timeline.Window())
        val defaultPosition = window?.let { knownTime(it.defaultPositionMs) }
        return behindLive(state.value.listening.copy(earLag = null), player.currentPosition.milliseconds, defaultPosition, clock.now())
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

    /**
     * The timer running: its [choice], made at [setAt], while the item [mediaId] is loaded. For the end of a game, the
     * [game] it waits for, [overSince], when the feed first had it over, and [unshown], how much further behind the ear
     * was last measured than the player showed.
     */
    private data class Armed(
        val choice: SleepChoice,
        val mediaId: String,
        val setAt: ComparableTimeMark,
        val game: FeedKey?,
        val overSince: ComparableTimeMark? = null,
        val unshown: Duration? = null,
    )
}
