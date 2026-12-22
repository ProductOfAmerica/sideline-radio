package app.sideline.radio.playback

import androidx.media3.common.Player
import androidx.media3.common.Timeline
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.StreamTrouble
import app.sideline.radio.rules.LiveEdge
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Tells the core what the service's player has loaded and how it plays ([CoreEvent.PlayerChanged]), whenever that reads
 * otherwise, for as long as the service runs; the screens, the notification and a car read it there. A broadcast's phase
 * and its game's score are the core's, which wakes as the phase changes ([app.sideline.radio.core.nowPlaying]). Whether
 * the item is live is a fact the core's listening state, [state], holds of it ([isLive]). A listener on the raw player,
 * as [HistoryWriter] is. Main thread only.
 */
internal class NowPlayingReporter(
    private val player: Player,
    private val artwork: ArtworkAddresses,
    private val state: StateFlow<CoreState>,
    private val post: (CoreEvent) -> Unit,
) : Player.Listener {

    private var reported = NowPlaying()

    /** The timestamp of the error [Reconnector] last gave up on as not on air, as [EXTRA_NOT_ON_AIR_ERROR] holds it. */
    private var notOnAirErrorAt: Duration? = null

    private var retrying: StreamTrouble? = null

    private var stopped: StoppedError? = null

    override fun onEvents(player: Player, events: Player.Events) = report()

    /** [Reconnector] gave up on the error of [timestamp] (the player error's own clock, [androidx.media3.common.PlaybackException.timestampMs]) because the broadcast is not on air. */
    fun notOnAir(timestamp: Duration) {
        notOnAirErrorAt = timestamp
        report()
    }

    /** What stands in the way of the stream being brought back changed to [trouble]. */
    fun retrying(trouble: StreamTrouble?) {
        retrying = trouble
        report()
    }

    /** [Reconnector] is giving up on the error [stopped] names, for the reason it gives. */
    fun stopped(stopped: StoppedError) {
        this.stopped = stopped
        report()
    }

    /** As the service ends: nothing is loaded any more. */
    fun release() = publish(NowPlaying())

    private fun report() {
        val read = player.nowPlaying(reported.liveEdge, notOnAirErrorAt, artwork, state.value)
        val errorAt = player.playerError?.timestampMs?.milliseconds
        publish(read.copy(trouble = troubleShown(read.status, retrying, stopped, errorAt)))
    }

    private fun publish(read: NowPlaying) {
        if (read == reported) return
        reported = read
        post(CoreEvent.PlayerChanged(read))
    }
}

/** Why [Reconnector] gave up on the player error of timestamp [errorAt] ([androidx.media3.common.PlaybackException.timestampMs]). */
internal data class StoppedError(val errorAt: Duration, val reason: StreamTrouble)

/**
 * The trouble a player in [status] is told with: [retrying]'s while it connects, and [stopped]'s once it has failed on
 * that same error, the player's now being of timestamp [errorAt]. Naming its error, a reason is never read against a
 * later one, so it is never cleared.
 */
internal fun troubleShown(status: NowPlaying.Status, retrying: StreamTrouble?, stopped: StoppedError?, errorAt: Duration?): StreamTrouble? = when (status) {
    NowPlaying.Status.Loading -> retrying

    NowPlaying.Status.Failed -> stopped?.takeIf { it.errorAt == errorAt }?.reason

    NowPlaying.Status.Idle,
    NowPlaying.Status.Playing,
    NowPlaying.Status.Pregame,
    NowPlaying.Status.Postgame,
    NowPlaying.Status.Paused,
    NowPlaying.Status.Ended,
    NowPlaying.Status.NotOnAir,
    NowPlaying.Status.NoLongerOnAir,
    -> null
}

/**
 * What this player has loaded and how it plays, by [ControllerSnapshot]'s rules. [liveEdgeBefore] is the last value
 * read ([liveEdge]); [notOnAirErrorAt] and [state] as [snapshot] takes them.
 */
internal fun Player.nowPlaying(liveEdgeBefore: LiveEdge, notOnAirErrorAt: Duration?, artwork: ArtworkAddresses, state: CoreState): NowPlaying {
    val item = currentMediaItem
    val loaded = item?.toPlayable(artwork)
    if (item == null || loaded == null) return NowPlaying()
    val window = currentTimeline.getWindow(currentMediaItemIndex, Timeline.Window())
    return NowPlaying(
        item = loaded,
        status = snapshot(notOnAirErrorAt, state).status(),
        duration = knownTime(duration)?.takeIf { isCurrentMediaItemSeekable },
        // A radio stream's live window has no length, so it reads Unknown: it is always joined at the edge.
        liveEdge = if (state.isLive(item) && window.isLive) {
            liveEdge(
                before = liveEdgeBefore,
                position = currentPosition.milliseconds,
                defaultPosition = knownTime(window.defaultPositionMs),
                windowLength = knownTime(window.durationMs),
            )
        } else {
            LiveEdge.Unknown
        },
        wantsAudio = playWhenReady,
    )
}
