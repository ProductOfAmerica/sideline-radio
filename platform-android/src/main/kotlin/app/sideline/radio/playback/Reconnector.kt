@file:OptIn(UnstableApi::class)

package app.sideline.radio.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import app.sideline.radio.core.Clock
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.StreamTrouble
import app.sideline.radio.core.loadedFacts
import app.sideline.radio.playback.ReconnectTracker.Decision
import app.sideline.radio.playback.ReconnectTracker.Failure
import app.sideline.radio.playback.ReconnectTracker.Listening
import app.sideline.radio.playback.ReconnectTracker.Pick
import app.sideline.radio.rules.invalidTransition
import kotlinx.coroutines.flow.StateFlow
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** HTTP's client errors, 4xx. */
private val HTTP_CLIENT_ERRORS = 400..499

/** Content the player cannot read, which a fresh start may heal on a live item only ([mayHealOnRestart]). */
private val UNREADABLE = setOf(
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
)

// Everything else cannot get better by asking again: content the player cannot read or
// decode (but for UNREADABLE on a live item), a refused plain-HTTP address, or ten minutes of
// buffering with nothing arriving (the player's own stuck detection, reported as a timeout).
private val MAY_HEAL = setOf(
    PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
)

private val WAKE_MARGIN = 5.seconds

// Bringing a failing stream back happens in two places.
//
// ReconnectLoadPolicy, inside the player: a failed load is tried again in place, so the player
// stays buffering, keeps its wake lock and the service stays in the foreground. This is the
// normal path.
//
// Reconnector, on the main thread: whatever ends playback (an error that cannot be retried in
// place, or a radio stream the far end closed) is started again from scratch after a wait.
//
// Both ask the same ReconnectTracker, which holds the owner's limits.

/**
 * What both halves know of the loaded item: its address, and the facts of it the core's listening state held as it
 * was loaded ([ReconnectBoard.itemSet]). The load policy, on the playback thread, reads it, and must not touch the player.
 */
internal data class LoadedItem(val uri: String?, val endsAt: Instant?, val isLive: Boolean, val isRadio: Boolean)

/** A wait for the stream at [uri], passed from the load policy to the reconnector. */
internal data class HandOver(val uri: String, val delay: Duration)

/**
 * Tracks the last wait granted to ExoPlayer's loader alongside any wait handed over to [Reconnector],
 * so [reset] clears both together when the listener acts. Pure and free of Android types.
 */
internal class LoaderGrants {

    private var granted: Grant? = null
    private var handedOver: HandOver? = null

    /**
     * Records a [delay] retry granted for [uri] at [now]. Returns the delay the loader should use,
     * or null when a radio stream skipped its previous wait and [Reconnector] must wait instead.
     */
    @Synchronized
    fun onRetryGranted(uri: String, isRadioRoot: Boolean, now: ComparableTimeMark, delay: Duration): Duration? {
        // Only a radio stream skips a wait, and only its own: HLS runs several loaders
        // at once, and one failing during another's wait has skipped nothing.
        val cutShort = isRadioRoot && granted?.let { it.uri == uri && now - it.at < it.delay } == true
        return if (cutShort) {
            // A radio stream that got any audio through retries the moment its buffer is
            // empty, whatever wait is returned here (ProgressiveMediaPeriod.configureRetry).
            // A stream that plays a moment and drops, again and again, would be reconnected
            // with no pause. When the last wait was skipped like that, the reconnector does
            // the waiting. The other way round, when the buffer outlasts the wait, the retry
            // goes out later than the tracker judged it.
            granted = null
            handedOver = HandOver(uri, delay)
            null
        } else {
            granted = Grant(uri, now, delay)
            delay
        }
    }

    /** Takes the handed-over wait when it was meant for [itemUri], clearing any stale handover either way. */
    @Synchronized
    fun takeHandOver(itemUri: String?): HandOver? {
        val taken = handedOver
        handedOver = null
        return taken?.takeIf { it.uri == itemUri }
    }

    /** Clears both the remembered loader grant and any pending handover when the listener acts. */
    @Synchronized
    fun reset() {
        granted = null
        handedOver = null
    }

    private data class Grant(val uri: String, val at: ComparableTimeMark, val delay: Duration)
}

/**
 * What the two halves share. [state] is the core's, whose listening state holds the facts of the item loaded; the time
 * left until an item's end is read by [clock]. Each moment it tells its tracker of is read from [ElapsedRealtime] here.
 */
internal class ReconnectBoard(context: Context, private val state: StateFlow<CoreState>, private val clock: Clock) {

    /** What stands in the way while a failed stream is being brought back, and over once a part of it arrives. */
    val troubles = StreamTroubleLog()

    /** The item [itemSet] last gave, read from any thread: null when there is none. */
    val loaded: LoadedItem? get() = loadedItem.get()

    private val tracker = ReconnectTracker()
    private val loadedItem = AtomicReference<LoadedItem?>(null)
    private val grants = LoaderGrants()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    /**
     * [item] is the player's now, or nothing is. Its scheduled end and whether it is live are the facts the core's
     * listening state holds of it ([loadedFacts]), never the catalog's: its media item carries only its id, address and
     * display text. An item no play intent put there has none, so it is judged as an on-demand item with no end.
     * Main thread.
     */
    fun itemSet(item: MediaItem?) {
        val facts = item?.let { media -> state.value.loadedFacts(media.mediaId) }
        val isLive = facts?.isLive == true
        val uri = item?.localConfiguration?.uri?.toString()
        loadedItem.set(item?.let { media -> LoadedItem(uri, endsAt = facts?.endsAt, isLive = isLive, isRadio = media.isRadioStream(isLive)) })
        tracker.onItemSet(item?.let { media -> Pick(mediaId = media.mediaId, uri = uri, live = isLive) })
        troubles.itemSet(item?.mediaId)
    }

    /** What to do about a failed load or an ended radio stream, [cause] its error, if any. */
    fun decide(cause: Throwable?): Decision {
        val now = ElapsedRealtime.markNow()
        troubles.failed(offline = connectivity.isOffline(cause), now = now)
        return tracker.onDropped(now = now, endsIn = endsIn(), failure = failureOf(cause))
    }

    /** Why playback stops for good on [error] ([stoppedBy]). */
    fun stopReason(error: PlaybackException): StreamTrouble? = stoppedBy(error.errorCode, offline = connectivity.isOffline(error), isLive = loaded?.isLive == true)

    /** What to do about [error], which stopped [item] while the listener wanted audio. [isLive] as [loaded] has it. */
    fun decisionFor(error: PlaybackException, item: MediaItem, isLive: Boolean): Decision {
        // A live server may answer with something that is not audio while its encoder is away.
        if (!mayHealOnRestart(error.errorCode, isLive)) return Decision.GiveUp
        // Only a wait meant for this item. It is judged again: the error surfaces only once the
        // buffer has played out, later than the failure the wait was granted at.
        val handedOver = grants.takeHandOver(item.localConfiguration?.uri?.toString())
        return if (handedOver == null) decide(error) else decideLate(handedOver.delay)
    }

    /** What the listener gets is now [listening]. */
    fun listeningChanged(listening: Listening) {
        val now = ElapsedRealtime.markNow()
        tracker.onListeningChanged(listening, now)
        when (listening) {
            Listening.Playing -> troubles.playing()
            Listening.Waiting -> troubles.waiting(now)
            Listening.Paused -> Unit
        }
    }

    /** Records a [delay] retry for [uri] granted now ([LoaderGrants.onRetryGranted]): the wait the loader takes, or null when the reconnector waits instead. */
    fun retryGranted(uri: String, isRadioRoot: Boolean, delay: Duration): Duration? = grants.onRetryGranted(uri, isRadioRoot, now = ElapsedRealtime.markNow(), delay = delay)

    fun reset() {
        tracker.reset()
        grants.reset()
        troubles.clear()
    }

    /** A wait [decide] granted earlier, starting only now. */
    private fun decideLate(delay: Duration): Decision = tracker.onWaitStarted(now = ElapsedRealtime.markNow(), endsIn = endsIn(), delay = delay)

    /** Time left until the broadcast's scheduled end, when the API gave one. */
    private fun endsIn(): Duration? = loaded?.endsAt?.let { it - clock.now() }

    private fun failureOf(cause: Throwable?): Failure {
        val causes = generateSequence(cause) { it.cause }
        // No network, no DNS answer, or a timeout: no server was reached, or none replied.
        val unreachable = connectivity.activeNetwork == null || causes.any { it is UnknownHostException || it is SocketTimeoutException }
        // The player keeps the data source's exception as the cause of its own. Its address is the
        // one asked for, before any redirect, so a JW Player 404 behind the redirect counts.
        val status = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        return when {
            unreachable -> Failure.Unreachable
            status != null && status.dataSpec.uri.toString() == loaded?.uri -> Failure.HttpStatus(status.responseCode)
            else -> Failure.Other
        }
    }
}

internal class ReconnectLoadPolicy(private val board: ReconnectBoard) : DefaultLoadErrorHandlingPolicy() {

    // The tracker's clock is the limit, not a count.
    override fun getMinimumLoadableRetryCount(dataType: Int): Int = Int.MAX_VALUE

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val delay = if (super.getRetryDelayMsFor(loadErrorInfo) == C.TIME_UNSET) null else retryDelay(loadErrorInfo)
        // Media3's C.TIME_UNSET fails the load.
        return delay?.inWholeMilliseconds ?: C.TIME_UNSET
    }

    /** For an error the default policy would retry: the wait before it is tried again in place, or null to fail the load. */
    private fun retryDelay(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Duration? {
        val status = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        // A playlist or segment reached through a signed redirect does not come back by
        // asking for it again. Failing here makes the player start over from the item's URL.
        val uri = loadErrorInfo.loadEventInfo.dataSpec.uri.toString()
        val item = board.loaded
        val derived = uri != item?.uri
        if (derived && status in HTTP_CLIENT_ERRORS) return null

        return when (val decision = board.decide(loadErrorInfo.exception)) {
            Decision.GiveUp, Decision.NotOnAir -> null
            is Decision.Retry -> board.retryGranted(uri = uri, isRadioRoot = item?.isRadio == true && !derived, delay = decision.delay)
        }
    }
}

/** Where [Reconnector] stands between a failure (or closed radio stream) and the fresh start that answers it. */
internal sealed interface ReconnectPhase {
    /** Nothing pending: the player is playing, loading, paused or has given up. */
    data object Watching : ReconnectPhase

    /** Playback has stopped and a fresh start is due. [rejoinLive] says whether it starts at the live edge. */
    data class Waiting(val rejoinLive: Boolean) : ReconnectPhase

    /** [Reconnector] is restarting the item. The item change it causes is not the listener's doing. */
    data object Restarting : ReconnectPhase
}

/** How a due restart positions the item before `prepare()`. */
internal enum class Rejoin {
    /** A radio stream gets a fresh source so it forgets any closed stream's length. */
    FreshRadioItem,

    /** An HLS live window seeks back to its live edge. */
    LiveEdge,

    /** On-demand items and stuck HLS playlists resume where they stopped. */
    InPlace,
}

internal sealed interface ReconnectEvent {
    /** A controller issued a command, or `playWhenReady` changed. */
    data object ListenerActed : ReconnectEvent

    /** The service is tearing down. */
    data object Released : ReconnectEvent

    /** `onMediaItemTransition` fired on the player. */
    data object MediaItemTransitioned : ReconnectEvent

    /** An error surfaced while `playWhenReady` is true on a loaded item, judged as [decision]: GiveUp when a fresh start cannot heal it. */
    data class PlayerFailed(val isLive: Boolean, val playlistStuck: Boolean, val decision: Decision) : ReconnectEvent

    /** A radio stream reached `STATE_ENDED` while `playWhenReady` is true, judged as [decision]. */
    data class RadioEnded(val decision: Decision) : ReconnectEvent

    /** The scheduled restart runnable fired. */
    data class RestartDue(val canRestart: Boolean, val isRadio: Boolean) : ReconnectEvent

    /** `prepare()` was called to complete [ReconnectPhase.Restarting]. */
    data object RestartDispatched : ReconnectEvent
}

internal sealed interface ReconnectStep {
    data object None : ReconnectStep

    /** Cancel any scheduled restart and release the reconnect wake lock; reset the outage board when [resetBoard] is true. */
    data class StandDown(val resetBoard: Boolean) : ReconnectStep

    /** Cancel any scheduled restart, acquire the wake lock for [delay] plus margin, and post the restart after [delay]. */
    data class ScheduleRestart(val delay: Duration) : ReconnectStep

    /** Cancel any scheduled restart, release the wake lock, and pause the player (reporting not-on-air when [notOnAir] is true). */
    data class GiveUp(val notOnAir: Boolean) : ReconnectStep

    /** Position the player according to [rejoin] and call `prepare()`, then send [ReconnectEvent.RestartDispatched]. */
    data class BeginRestart(val rejoin: Rejoin) : ReconnectStep

    /** Hold the reconnect wake lock across the brief gap until ExoPlayer acquires its own after `prepare()`. */
    data object HoldWakeMargin : ReconnectStep
}

internal data class ReconnectTurn(val phase: ReconnectPhase, val step: ReconnectStep)

/** Whether [errorCode] on a live or on-demand item can heal on a fresh start. */
internal fun mayHealOnRestart(errorCode: Int, isLive: Boolean): Boolean = errorCode in MAY_HEAL || (isLive && errorCode in UNREADABLE)

/** The one place [ReconnectPhase] changes, together with the timer, wake-lock and player step that go with it. */
internal fun ReconnectPhase.after(event: ReconnectEvent): ReconnectTurn = when (event) {
    ReconnectEvent.ListenerActed -> ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.StandDown(resetBoard = true))

    ReconnectEvent.Released -> ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.StandDown(resetBoard = false))

    ReconnectEvent.MediaItemTransitioned -> when (this) {
        ReconnectPhase.Restarting -> ReconnectTurn(ReconnectPhase.Restarting, ReconnectStep.None)
        ReconnectPhase.Watching, is ReconnectPhase.Waiting -> ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.StandDown(resetBoard = true))
    }

    is ReconnectEvent.PlayerFailed -> afterFailure(event)

    is ReconnectEvent.RadioEnded -> afterRadioEnded(event)

    is ReconnectEvent.RestartDue -> afterRestartDue(event)

    ReconnectEvent.RestartDispatched -> when (this) {
        ReconnectPhase.Restarting -> ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.HoldWakeMargin)
        ReconnectPhase.Watching, is ReconnectPhase.Waiting -> invalidTransition(this, event)
    }
}

internal class Reconnector(
    context: Context,
    private val player: Player,
    private val board: ReconnectBoard,
    /** Playback is being given up on the player's error, because the broadcast is not on air yet when notOnAir. */
    private val givingUp: (error: PlaybackException, notOnAir: Boolean) -> Unit,
) : Player.Listener {

    /** True between the end of playback and the fresh start that answers it, while the player sits idle. */
    val isWaiting: Boolean get() = phase is ReconnectPhase.Waiting

    private var phase: ReconnectPhase = ReconnectPhase.Watching

    // The wait is this class's own part and takes the Context the service gave it; no other code builds one.
    @Suppress("ConstructionOutsideRoot")
    private val wait = RestartWait(context) {
        on(ReconnectEvent.RestartDue(canRestart = player.currentMediaItem != null && player.playWhenReady, isRadio = board.loaded?.isRadio == true))
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) = reportListening()

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        // Also when the system pauses playback: headphones pulled, or another app took over.
        listenerActed()
        reportListening()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        board.itemSet(mediaItem)
        on(ReconnectEvent.MediaItemTransitioned)
    }

    override fun onPlayerError(error: PlaybackException) {
        val item = player.currentMediaItem
        if (item == null || !player.playWhenReady) return
        val isLive = board.loaded?.isLive == true
        val decision = board.decisionFor(error, item, isLive)
        val stuck = generateSequence<Throwable>(error) { it.cause }.any { it is HlsPlaylistTracker.PlaylistStuckException }
        on(ReconnectEvent.PlayerFailed(isLive = isLive, playlistStuck = stuck, decision = decision), error)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState != Player.STATE_ENDED) return
        if (player.currentMediaItem == null || !player.playWhenReady) return
        // A station going off air closes its stream cleanly, which the player reports as the end.
        // An HLS broadcast that ends says so in its playlist: that one is over.
        if (board.loaded?.isRadio != true) return
        on(ReconnectEvent.RadioEnded(board.decide(cause = null)))
    }

    /** A controller issued a command: any pending restart is off, and what fails next is a new outage. */
    fun listenerActed() = on(ReconnectEvent.ListenerActed)

    fun release() = on(ReconnectEvent.Released)

    private fun reportListening() {
        val listening = when {
            player.isPlaying -> Listening.Playing
            player.playWhenReady -> Listening.Waiting
            else -> Listening.Paused
        }
        board.listeningChanged(listening)
    }

    /** The one place [phase] changes hands, carrying out the step [ReconnectPhase.after] chose. */
    private fun on(event: ReconnectEvent, error: PlaybackException? = null) {
        val turn = phase.after(event)
        // Stored before any player call: setMediaItem and pause re-enter this listener synchronously.
        phase = turn.phase
        when (val step = turn.step) {
            ReconnectStep.None -> Unit

            is ReconnectStep.StandDown -> {
                wait.cancel()
                if (step.resetBoard) board.reset()
            }

            is ReconnectStep.ScheduleRestart -> wait.schedule(step.delay)

            is ReconnectStep.GiveUp -> giveUp(notOnAir = step.notOnAir, error = error)

            is ReconnectStep.BeginRestart -> beginRestart(step.rejoin)

            ReconnectStep.HoldWakeMargin -> wait.holdMargin()
        }
    }

    /** Stops asking for audio. The error, or the ended state, stays on the player for the screens to show. */
    private fun giveUp(notOnAir: Boolean, error: PlaybackException?) {
        wait.cancel()
        // Said before the pause, so that the screens never read the failure without its reason.
        if (error != null) givingUp(error, notOnAir)
        player.pause()
    }

    /** Positions the item as [rejoin] says and prepares it, then tells [on] the restart has gone out. */
    private fun beginRestart(rejoin: Rejoin) {
        val item = player.currentMediaItem
        when (rejoin) {
            Rejoin.FreshRadioItem -> if (item != null) player.setMediaItem(item)
            Rejoin.LiveEdge -> player.seekToDefaultPosition()
            Rejoin.InPlace -> Unit
        }
        player.prepare()
        on(ReconnectEvent.RestartDispatched)
    }
}

/** The wait before a fresh start: [onDue] runs on the main thread when it is over. */
private class RestartWait(context: Context, onDue: () -> Unit) {

    private val handler = Handler(Looper.getMainLooper())
    private val due = Runnable(onDue)

    // An idle player holds no wake lock, so the wait before a fresh start needs its own.
    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sideline:reconnect")
        .apply { setReferenceCounted(false) }

    /** Waits [delay] in place of any wait under way, awake until [WAKE_MARGIN] after it. */
    fun schedule(delay: Duration) {
        handler.removeCallbacks(due)
        wakeLock.acquire((delay + WAKE_MARGIN).inWholeMilliseconds)
        handler.postDelayed(due, delay.inWholeMilliseconds)
    }

    /** Stays awake [WAKE_MARGIN] more, across the gap until the player takes its own wake lock after `prepare()`. */
    fun holdMargin() = wakeLock.acquire(WAKE_MARGIN.inWholeMilliseconds)

    /** Calls off any wait under way, and lets the device sleep. */
    fun cancel() {
        handler.removeCallbacks(due)
        if (wakeLock.isHeld) wakeLock.release()
    }
}

private fun afterFailure(event: ReconnectEvent.PlayerFailed): ReconnectTurn = when (val decision = event.decision) {
    Decision.GiveUp -> ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.GiveUp(notOnAir = false))

    Decision.NotOnAir -> ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.GiveUp(notOnAir = true))

    // A playlist that stopped growing is rejoined where it stopped. From the live edge it
    // would play its last seconds again on every attempt.
    is Decision.Retry -> ReconnectTurn(
        ReconnectPhase.Waiting(rejoinLive = event.isLive && !event.playlistStuck),
        ReconnectStep.ScheduleRestart(decision.delay),
    )
}

private fun afterRadioEnded(event: ReconnectEvent.RadioEnded): ReconnectTurn = when (val decision = event.decision) {
    is Decision.Retry -> ReconnectTurn(ReconnectPhase.Waiting(rejoinLive = true), ReconnectStep.ScheduleRestart(decision.delay))

    // Only an earlier HTTP answer gives NotOnAir, and an ended stream has no error for the screens to explain.
    Decision.GiveUp, Decision.NotOnAir -> ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.GiveUp(notOnAir = false))
}

private fun ReconnectPhase.afterRestartDue(event: ReconnectEvent.RestartDue): ReconnectTurn = when (this) {
    is ReconnectPhase.Waiting -> if (!event.canRestart) {
        ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.StandDown(resetBoard = false))
    } else {
        ReconnectTurn(ReconnectPhase.Restarting, ReconnectStep.BeginRestart(rejoinFor(rejoinLive = rejoinLive, isRadio = event.isRadio)))
    }

    ReconnectPhase.Watching, ReconnectPhase.Restarting -> ReconnectTurn(this, ReconnectStep.None)
}

/** How a restart positions the item: from the live edge when [rejoinLive], on a fresh source when that is a radio stream ([isRadio]). */
private fun rejoinFor(rejoinLive: Boolean, isRadio: Boolean): Rejoin = when {
    rejoinLive && isRadio -> Rejoin.FreshRadioItem
    rejoinLive -> Rejoin.LiveEdge
    else -> Rejoin.InPlace
}

/** No network, one Android has not found the internet on, or a name it could not look up as [cause] tells it. */
private fun ConnectivityManager.isOffline(cause: Throwable?): Boolean {
    val network = activeNetwork ?: return true
    val online = getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    return !online || generateSequence(cause) { it.cause }.any { it is UnknownHostException }
}
