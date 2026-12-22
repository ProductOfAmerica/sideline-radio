package app.sideline.radio.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.rules.BEHIND
import app.sideline.radio.rules.LiveEdge
import app.sideline.radio.rules.Playable
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Session extra set by [Reconnector]: the timestamp of the player error that ended playback
 * because the broadcast is not on air yet ([androidx.media3.common.PlaybackException.timestampMs]).
 * Naming its error, it can never be read against a later one, so it is never cleared.
 */
internal const val EXTRA_NOT_ON_AIR_ERROR = "app.sideline.radio.NOT_ON_AIR_ERROR"

private val AT_EDGE = 3.seconds

/**
 * What [MediaController] reports that decides [NowPlaying.Status], which the main button and
 * [PlayerConnection.togglePlayPause] both follow, kept free of Android types so the two cannot disagree.
 * A broadcast's phase is not the player's: the core gives it ([app.sideline.radio.core.nowPlaying]),
 * and it never changes what the main button offers.
 */
data class ControllerSnapshot(
    val hasItem: Boolean,
    val hasError: Boolean = false,
    /** Whether the current error matches [EXTRA_NOT_ON_AIR_ERROR] from [Reconnector]. */
    val notOnAirError: Boolean = false,
    val playWhenReady: Boolean = false,
    val playbackState: Int = Player.STATE_IDLE,
    val isPlaying: Boolean = false,
    /** Held back by transient audio focus loss, such as a phone call. */
    val suppressed: Boolean = false,
    val isRadioStream: Boolean = false,
    /**
     * A broadcast or radio stream heard as it happens, which a fresh start joins at its live edge: a fact the core's
     * listening state holds of the item ([isLive]).
     */
    val isLiveBroadcast: Boolean = false,
    /**
     * Paused, and not by [Reconnector] giving up: by the listener, the sleep timer or the system. An error or a closed radio
     * stream it was still answering then reads as a pause. Only the service can tell, and only [status] reads it.
     */
    val pausedByListener: Boolean = false,
)

sealed interface ToggleStep {
    data object Pause : ToggleStep

    /** The fresh start [PlayerConnection.retry] makes, which Play on a player that holds an error makes too. */
    data class Restart(val seekToDefault: Boolean) : ToggleStep

    data class Play(val prepare: Boolean, val seekToDefault: Boolean) : ToggleStep
}

/** A fresh start: a live broadcast rejoins at its live edge, anything else where it stopped. */
fun ControllerSnapshot.restartStep(): ToggleStep.Restart = ToggleStep.Restart(seekToDefault = isLiveBroadcast)

fun ControllerSnapshot.status(): NowPlaying.Status = when {
    !hasItem -> NowPlaying.Status.Idle

    // Until the service gives up or the listener pauses, an error, or a radio stream that ended,
    // is being answered with a fresh start. During a phone call that start still comes, but the
    // listener hears nothing until the call ends, so it reads as paused.
    hasError -> errorStatus()

    playbackState == Player.STATE_IDLE -> NowPlaying.Status.Idle

    playbackState == Player.STATE_ENDED -> endedStatus()

    isPlaying -> NowPlaying.Status.Playing

    playWhenReady && !suppressed && playbackState == Player.STATE_BUFFERING -> NowPlaying.Status.Loading

    else -> NowPlaying.Status.Paused
}

/**
 * What [PlayerConnection.togglePlayPause] carries out: a pause where the status the button was drawn
 * from, [shown], [NowPlaying.Status.offersPause]. Otherwise a start or resume, prepared as this snapshot needs.
 */
fun ControllerSnapshot.toggleStep(shown: NowPlaying.Status): ToggleStep = when {
    shown.offersPause() -> ToggleStep.Pause

    // Play over an error makes the fresh start Try again makes.
    hasError -> restartStep()

    else -> ToggleStep.Play(
        prepare = hasItem && playbackState == Player.STATE_IDLE,
        seekToDefault = hasItem && playbackState == Player.STATE_ENDED,
    )
}

/**
 * Where the playhead [position] is against a live window's edge, taken as its [defaultPosition]:
 * where Media3 joins the window, its target offset back from the newest audio. [defaultPosition]
 * and the window's length, [windowLength], are null when Media3 does not know them. [before] is
 * the last value read.
 *
 * How far the playhead trails the default position jumps by up to a segment from one read to the
 * next (the window moves a segment at a time and the default position snaps to a segment start,
 * see HlsMediaSource.getLiveWindowDefaultStartPositionUs), and a jump to it loses a second or two
 * while audio loads. So past [BEHIND], or half the window's end-to-default distance when that is
 * longer (long segments), counts as behind; under [AT_EDGE] counts as at the edge; in between
 * the last value stands, so a steady lag does not flip.
 *
 * Not Player.currentLiveOffset against the target offset: the first needs EXT-X-PROGRAM-DATE-TIME,
 * which JW's playlists are not known to carry, and the second is set from the first playlist
 * only, so it is short when that playlist was (a broadcast just begun).
 */
internal fun liveEdge(before: LiveEdge, position: Duration, defaultPosition: Duration?, windowLength: Duration?): LiveEdge {
    if (defaultPosition == null || windowLength == null) return LiveEdge.Unknown
    val trailing = defaultPosition - position
    return when {
        trailing > maxOf(BEHIND, (windowLength - defaultPosition) / 2) -> LiveEdge.Behind

        trailing < AT_EDGE -> LiveEdge.AtEdge

        else -> when (before) {
            LiveEdge.Behind -> LiveEdge.Behind
            LiveEdge.AtEdge, LiveEdge.Unknown -> LiveEdge.AtEdge
        }
    }
}

/**
 * The screens' link to [PlaybackService], for its commands; none of them touch Media3 directly. What
 * is playing they read from the core ([app.sideline.radio.core.nowPlaying]), which [NowPlayingReporter]
 * tells from the service. All calls are on the main thread.
 *
 * The activity connects in onStart and releases in onStop, so the service is free to stop when
 * nothing is playing and the app is off screen. A command that starts audio on what is loaded
 * (resuming, Try again, Jump to live) calls [startedAudio], so that a play intent under way yields to
 * it; Pause, Stop, seeks and the listener's choices of speed and sleep timer ([setSpeed], [setSleepTimer]) do not, so
 * the item asked for still starts.
 * Whether the loaded item is live, which decides where a fresh start joins it, is a fact the core's listening state,
 * [state], holds of it.
 */
class PlayerConnection(context: Context, private val artwork: ArtworkAddresses, private val state: StateFlow<CoreState>, startedAudio: () -> Unit) {

    /** Not part of what the core holds because it changes constantly; poll it while a progress bar is on screen. Null while no controller is connected. */
    val position: Duration?
        get() = connection.position

    // The link is this class's own part and takes the Context the root gave it; no other code builds one.
    @Suppress("ConstructionOutsideRoot")
    internal val connection = Connection(context, startedAudio)

    fun connect() = connection.on(LinkEvent.Connect)

    fun release() = connection.on(LinkEvent.Release)

    /** Loads [item] and plays it: the core's player step for a play intent ([app.sideline.radio.core.CoreStep.Play]), which is that intent's start. */
    fun play(item: Playable) = connection.command { controller ->
        controller.setMediaItem(item.toMediaItem(artwork))
        controller.prepare()
        controller.play()
    }

    /**
     * Pauses or plays as the main button drawn from [shown] offered, which is what the listener chose,
     * and counts it the same way. The player can have moved on: the player's card keeps drawing an item
     * Stop unloaded while it slides away, and a command waits for the controller to connect. So the
     * controller, when it runs the step, decides only how to play.
     */
    fun togglePlayPause(shown: NowPlaying.Status) {
        connection.command(startsAudio = !shown.offersPause()) { controller ->
            when (val step = controller.snapshot().toggleStep(shown)) {
                ToggleStep.Pause -> controller.pause()

                is ToggleStep.Restart -> controller.restart(step)

                is ToggleStep.Play -> {
                    if (step.prepare) controller.prepare()
                    if (step.seekToDefault) controller.seekToDefaultPosition()
                    controller.play()
                }
            }
        }
    }

    fun seekTo(position: Duration) = connection.command { it.seekTo(position.inWholeMilliseconds) }

    /** Steps by the amounts [PlaybackService] sets: [SEEK_BACK] back, [SEEK_FORWARD] forward. */
    fun seekBack() = connection.command { it.seekBack() }

    fun seekForward() = connection.command { it.seekForward() }

    fun goToLive() = connection.command(startsAudio = true) { controller ->
        controller.seekToDefaultPosition()
        if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
        controller.play()
    }

    /**
     * Starts the current item from scratch, after [NowPlaying.Status.Failed], [NowPlaying.Status.NotOnAir],
     * [NowPlaying.Status.NoLongerOnAir] or a live [NowPlaying.Status.Ended].
     */
    fun retry() = connection.command(startsAudio = true) { controller -> controller.restart(controller.snapshot().restartStep()) }

    /** Ends playback and unloads the item, which also removes the notification. */
    fun stop() = connection.command { controller ->
        controller.stop()
        controller.clearMediaItems()
    }

    private fun MediaController.snapshot(): ControllerSnapshot = snapshot(notOnAirErrorAt, state.value)

    /** The link to [PlaybackService]'s session, which tells [startedAudio] of each command that starts audio. */
    internal class Connection(private val context: Context, private val startedAudio: () -> Unit) {
        val position: Duration?
            get() = when (val current = link) {
                Link.Released, Link.Lost -> null
                is Link.Open -> current.controller.takeIf { it.isDone && !it.isCancelled }?.get()?.currentPosition?.milliseconds
            }

        private var link: Link = Link.Released

        /**
         * Runs [block] now, or once the connection is up. Dropped while the activity is stopped.
         * A command that [startsAudio] tells [startedAudio] at the call, not when [block] runs, so a tap
         * that comes after it is still the newer. A dropped one tells nothing.
         */
        fun command(startsAudio: Boolean = false, block: (MediaController) -> Unit) {
            on(LinkEvent.Command)
            when (val current = link) {
                Link.Released -> Unit

                // A connection that failed throws here: that is a broken manifest, not a state to handle.
                is Link.Open -> {
                    if (startsAudio) startedAudio()
                    current.controller.whenConnected(block)
                }

                Link.Lost -> error("A command reopens a lost link, so it cannot still be Lost")
            }
        }

        /** The one place the link changes. [ControllerLink.after] decides; this carries it out. */
        fun on(event: LinkEvent) {
            val before = link
            val after = when (before.kind.after(event)) {
                ControllerLink.Released -> Link.Released
                ControllerLink.Lost -> Link.Lost
                ControllerLink.Open -> before as? Link.Open ?: Link.Open(newController())
            }
            // Stored before anything else runs: releasing a controller reports back as Disconnected.
            link = after
            if (before is Link.Open && after == Link.Released) MediaController.releaseFuture(before.controller)
        }

        private fun newController(): ListenableFuture<MediaController> {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            return MediaController.Builder(context, token)
                .setConnectionHints(Bundle().apply { putBoolean(FROM_APP_SCREEN, true) })
                .setListener(object : MediaController.Listener {
                    override fun onDisconnected(controller: MediaController) = on(LinkEvent.Disconnected)
                })
                .buildAsync()
        }

        private fun ListenableFuture<MediaController>.whenConnected(block: (MediaController) -> Unit) {
            addListener({ if (!isCancelled) block(get()) }, ContextCompat.getMainExecutor(context))
        }
    }

    /** [ControllerLink] plus what each state holds: only an open link has a controller. */
    private sealed interface Link {
        val kind: ControllerLink

        data object Released : Link {
            override val kind = ControllerLink.Released
        }

        data class Open(val controller: ListenableFuture<MediaController>) : Link {
            override val kind get() = ControllerLink.Open
        }

        data object Lost : Link {
            override val kind = ControllerLink.Lost
        }
    }
}

/**
 * Pauses what is playing, for a pause control (a ring, a pill, a disc): a toggle drawn from a status that offers pause
 * always pauses ([toggleStep]), where one drawn from the status now would play if playback paused or ended after the
 * control was drawn. Pausing what is not playing changes nothing.
 */
fun PlayerConnection.pause() = togglePlayPause(NowPlaying.Status.Playing)

/**
 * What decides this player's status, [notOnAirErrorAt] being the timestamp [Reconnector] gave up on as not on air, if any,
 * and [state] the core's, whose listening state holds whether the item is live ([isLive]).
 */
internal fun Player.snapshot(notOnAirErrorAt: Duration?, state: CoreState): ControllerSnapshot {
    val item = currentMediaItem ?: return ControllerSnapshot(hasItem = false)
    val isLive = state.isLive(item)
    val error = playerError
    return ControllerSnapshot(
        hasItem = true,
        hasError = error != null,
        notOnAirError = error != null && notOnAirErrorAt == error.timestampMs.milliseconds,
        playWhenReady = playWhenReady,
        playbackState = playbackState,
        isPlaying = isPlaying,
        suppressed = playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE,
        isRadioStream = item.isRadioStream(isLive),
        isLiveBroadcast = isLive,
    )
}

private fun ControllerSnapshot.errorStatus(): NowPlaying.Status = when {
    playWhenReady && !suppressed -> NowPlaying.Status.Loading
    playWhenReady || pausedByListener -> NowPlaying.Status.Paused
    notOnAirError -> NowPlaying.Status.NotOnAir
    else -> NowPlaying.Status.Failed
}

private fun ControllerSnapshot.endedStatus(): NowPlaying.Status = when {
    pausedByListener && isRadioStream -> NowPlaying.Status.Paused
    !playWhenReady || !isRadioStream -> NowPlaying.Status.Ended
    suppressed -> NowPlaying.Status.Paused
    else -> NowPlaying.Status.Loading
}

/** [EXTRA_NOT_ON_AIR_ERROR], or null while the session has none. */
private val MediaController.notOnAirErrorAt: Duration?
    get() = sessionExtras.takeIf { it.containsKey(EXTRA_NOT_ON_AIR_ERROR) }?.getLong(EXTRA_NOT_ON_AIR_ERROR)?.milliseconds

private fun MediaController.restart(step: ToggleStep.Restart) {
    // prepare() only acts on an idle player.
    stop()
    if (step.seekToDefault) seekToDefaultPosition()
    prepare()
    play()
}
