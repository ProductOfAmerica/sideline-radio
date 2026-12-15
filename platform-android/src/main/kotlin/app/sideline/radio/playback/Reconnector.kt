@file:OptIn(UnstableApi::class)

package app.sideline.radio.playback

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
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
import app.sideline.radio.core.CoreState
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
import kotlin.time.Clock
import kotlin.time.Instant

/** HTTP's client errors, 4xx. */
private val HTTP_CLIENT_ERRORS = 400..499

// Everything else cannot get better by asking again: content the player cannot read or
// decode, a refused plain-HTTP address, or ten minutes of buffering with nothing arriving
// (the player's own stuck detection, reported as a timeout).
private val UNREADABLE = setOf(
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
)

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

private const val WAKE_MARGIN_MS = 5_000L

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
internal data class HandOver(val uri: String, val delayMs: Long)

/**
 * Tracks the last wait granted to ExoPlayer's loader alongside any wait handed over to [Reconnector],
 * so [reset] clears both together when the listener acts. Pure and free of Android types.
 */
internal class LoaderGrants {

    private var granted: Grant? = null
    private var handedOver: HandOver? = null

    /**
     * Records a [delayMs] retry granted for [uri] at [nowMs]. Returns the delay the loader should use,
     * or [C.TIME_UNSET] when a radio stream skipped its previous wait and [Reconnector] must wait instead.
     */
    @Synchronized
    fun onRetryGranted(uri: String, isRadioRoot: Boolean, nowMs: Long, delayMs: Long): Long {
        // Only a radio stream skips a wait, and only its own: HLS runs several loaders
        // at once, and one failing during another's wait has skipped nothing.
        val cutShort = isRadioRoot && granted?.let { it.uri == uri && nowMs - it.atMs < it.delayMs } == true
        return if (cutShort) {
            // A radio stream that got any audio through retries the moment its buffer is
            // empty, whatever wait is returned here (ProgressiveMediaPeriod.configureRetry).
            // A stream that plays a moment and drops, again and again, would be reconnected
            // with no pause. When the last wait was skipped like that, the reconnector does
            // the waiting. The other way round, when the buffer outlasts the wait, the retry
            // goes out later than the tracker judged it.
            granted = null
            handedOver = HandOver(uri, delayMs)
            C.TIME_UNSET
        } else {
            granted = Grant(uri, nowMs, delayMs)
            delayMs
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

    private data class Grant(val uri: String, val atMs: Long, val delayMs: Long)
}

/** What the two halves share. [state] is the core's, whose listening state holds the facts of the item loaded. */
internal class ReconnectBoard(context: Context, private val state: StateFlow<CoreState>) {

    val tracker = ReconnectTracker()
    val loaded = AtomicReference<LoadedItem?>(null)
    val grants = LoaderGrants()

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
        loaded.set(item?.let { media -> LoadedItem(uri, endsAt = facts?.endsAt, isLive = isLive, isRadio = media.isRadioStream(isLive)) })
        tracker.onItemSet(item?.let { media -> Pick(mediaId = media.mediaId, uri = uri, live = isLive) })
    }

    fun decide(cause: Throwable?): Decision = tracker.onDropped(nowMs = SystemClock.elapsedRealtime(), endsInMs = endsInMs(), failure = failureOf(cause))

    /** A wait [decide] granted earlier, starting only now. */
    fun decideLate(delayMs: Long): Decision = tracker.onWaitStarted(nowMs = SystemClock.elapsedRealtime(), endsInMs = endsInMs(), delayMs = delayMs)

    fun reset() {
        tracker.reset()
        grants.reset()
    }

    /** Time left until the broadcast's scheduled end, when the API gave one. */
    private fun endsInMs(): Long? = loaded.get()?.endsAt?.let { (it - Clock.System.now()).inWholeMilliseconds }

    private fun failureOf(cause: Throwable?): Failure {
        val causes = generateSequence(cause) { it.cause }
        // No network, no DNS answer, or a timeout: no server was reached, or none replied.
        val unreachable = connectivity.activeNetwork == null || causes.any { it is UnknownHostException || it is SocketTimeoutException }
        // The player keeps the data source's exception as the cause of its own. Its address is the
        // one asked for, before any redirect, so a JW Player 404 behind the redirect counts.
        val status = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        return when {
            unreachable -> Failure.Unreachable
            status != null && status.dataSpec.uri.toString() == loaded.get()?.uri -> Failure.HttpStatus(status.responseCode)
            else -> Failure.Other
        }
    }
}

internal class ReconnectLoadPolicy(private val board: ReconnectBoard) : DefaultLoadErrorHandlingPolicy() {

    // The tracker's clock is the limit, not a count.
    override fun getMinimumLoadableRetryCount(dataType: Int): Int = Int.MAX_VALUE

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long = if (super.getRetryDelayMsFor(loadErrorInfo) == C.TIME_UNSET) C.TIME_UNSET else retryDelayMs(loadErrorInfo)

    /** For an error the default policy would retry. */
    private fun retryDelayMs(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val status = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        // A playlist or segment reached through a signed redirect does not come back by
        // asking for it again. Failing here makes the player start over from the item's URL.
        val uri = loadErrorInfo.loadEventInfo.dataSpec.uri.toString()
        val item = board.loaded.get()
        val derived = uri != item?.uri
        if (status != null && status in HTTP_CLIENT_ERRORS && derived) return C.TIME_UNSET

        return when (val decision = board.decide(loadErrorInfo.exception)) {
            Decision.GiveUp, Decision.NotOnAir -> C.TIME_UNSET

            is Decision.Retry -> board.grants.onRetryGranted(
                uri = uri,
                isRadioRoot = item?.isRadio == true && !derived,
                nowMs = SystemClock.elapsedRealtime(),
                delayMs = decision.delayMs,
            )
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

    /** An error surfaced while `playWhenReady` is true on a loaded item, judged as [decision] (null when unhealable). */
    data class PlayerFailed(val isLive: Boolean, val playlistStuck: Boolean, val decision: Decision?) : ReconnectEvent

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

    /** Cancel any scheduled restart, acquire the wake lock for [delayMs] plus margin, and post the restart after [delayMs]. */
    data class ScheduleRestart(val delayMs: Long) : ReconnectStep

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
    /** Tells the controllers that the player's error ended playback because the broadcast is not on air yet. */
    private val reportNotOnAir: (PlaybackException) -> Unit,
) : Player.Listener {

    /** True between the end of playback and the fresh start that answers it, while the player sits idle. */
    val isWaiting: Boolean get() = phase is ReconnectPhase.Waiting

    private var phase: ReconnectPhase = ReconnectPhase.Watching
    private val handler = Handler(Looper.getMainLooper())

    // An idle player holds no wake lock, so the wait before a fresh start needs its own.
    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sideline:reconnect")
        .apply { setReferenceCounted(false) }

    private val restart: Runnable = Runnable {
        on(ReconnectEvent.RestartDue(canRestart = player.currentMediaItem != null && player.playWhenReady, isRadio = board.loaded.get()?.isRadio == true))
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
        val isLive = board.loaded.get()?.isLive == true
        // A live server may answer with something that is not audio while its encoder is away.
        val decision = if (!mayHealOnRestart(error.errorCode, isLive)) {
            null
        } else {
            // Only a wait meant for this item. It is judged again: the error surfaces only once the
            // buffer has played out, later than the failure the wait was granted at.
            val handedOver = board.grants.takeHandOver(item.localConfiguration?.uri?.toString())
            if (handedOver == null) board.decide(error) else board.decideLate(handedOver.delayMs)
        }
        val stuck = generateSequence<Throwable>(error) { it.cause }.any { it is HlsPlaylistTracker.PlaylistStuckException }
        on(ReconnectEvent.PlayerFailed(isLive = isLive, playlistStuck = stuck, decision = decision), error)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState != Player.STATE_ENDED || player.currentMediaItem == null || !player.playWhenReady) return
        // A station going off air closes its stream cleanly, which the player reports as the end.
        // An HLS broadcast that ends says so in its playlist: that one is over.
        if (board.loaded.get()?.isRadio != true) return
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
        board.tracker.onListeningChanged(listening, SystemClock.elapsedRealtime())
    }

    /** The one place [phase] changes hands, carrying out the step [ReconnectPhase.after] chose. */
    private fun on(event: ReconnectEvent, error: PlaybackException? = null) {
        val turn = phase.after(event)
        // Stored before any player call: setMediaItem and pause re-enter this listener synchronously.
        phase = turn.phase
        when (val step = turn.step) {
            ReconnectStep.None -> Unit

            is ReconnectStep.StandDown -> {
                clearTimerAndWakeLock()
                if (step.resetBoard) board.reset()
            }

            is ReconnectStep.ScheduleRestart -> {
                handler.removeCallbacks(restart)
                wakeLock.acquire(step.delayMs + WAKE_MARGIN_MS)
                handler.postDelayed(restart, step.delayMs)
            }

            is ReconnectStep.GiveUp -> {
                clearTimerAndWakeLock()
                // Stops asking for audio. The error, or the ended state, stays on the player for the screens to show.
                player.pause()
                if (step.notOnAir && error != null) reportNotOnAir(error)
            }

            is ReconnectStep.BeginRestart -> {
                val item = player.currentMediaItem
                when (step.rejoin) {
                    Rejoin.FreshRadioItem -> if (item != null) player.setMediaItem(item)
                    Rejoin.LiveEdge -> player.seekToDefaultPosition()
                    Rejoin.InPlace -> Unit
                }
                player.prepare()
                on(ReconnectEvent.RestartDispatched)
            }

            ReconnectStep.HoldWakeMargin -> wakeLock.acquire(WAKE_MARGIN_MS)
        }
    }

    private fun clearTimerAndWakeLock() {
        handler.removeCallbacks(restart)
        if (wakeLock.isHeld) wakeLock.release()
    }
}

private fun afterFailure(event: ReconnectEvent.PlayerFailed): ReconnectTurn = when (val decision = event.decision) {
    null, Decision.GiveUp -> ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.GiveUp(notOnAir = false))

    Decision.NotOnAir -> ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.GiveUp(notOnAir = true))

    // A playlist that stopped growing is rejoined where it stopped. From the live edge it
    // would play its last seconds again on every attempt.
    is Decision.Retry -> ReconnectTurn(
        ReconnectPhase.Waiting(rejoinLive = event.isLive && !event.playlistStuck),
        ReconnectStep.ScheduleRestart(decision.delayMs),
    )
}

private fun afterRadioEnded(event: ReconnectEvent.RadioEnded): ReconnectTurn = when (val decision = event.decision) {
    is Decision.Retry -> ReconnectTurn(ReconnectPhase.Waiting(rejoinLive = true), ReconnectStep.ScheduleRestart(decision.delayMs))

    // Only an earlier HTTP answer gives NotOnAir, and an ended stream has no error for the screens to explain.
    Decision.GiveUp, Decision.NotOnAir -> ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.GiveUp(notOnAir = false))
}

private fun ReconnectPhase.afterRestartDue(event: ReconnectEvent.RestartDue): ReconnectTurn = when (this) {
    is ReconnectPhase.Waiting -> if (!event.canRestart) {
        ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.StandDown(resetBoard = false))
    } else {
        val rejoin = when {
            rejoinLive && event.isRadio -> Rejoin.FreshRadioItem
            rejoinLive -> Rejoin.LiveEdge
            else -> Rejoin.InPlace
        }
        ReconnectTurn(ReconnectPhase.Restarting, ReconnectStep.BeginRestart(rejoin))
    }

    ReconnectPhase.Watching, ReconnectPhase.Restarting -> ReconnectTurn(this, ReconnectStep.None)
}
