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

    private var givenUp: GivenUp? = null

    override fun onEvents(player: Player, events: Player.Events) = report()

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        // Asked to play again: a later pause is the listener's.
        if (playWhenReady) givenUp = null
    }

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

    /** [Reconnector] is about to pause the player for good, as [givenUp] tells. */
    fun gaveUp(givenUp: GivenUp) {
        this.givenUp = givenUp
        report()
    }

    /** As the service ends: nothing is loaded any more. */
    fun release() = publish(NowPlaying())

    private fun report() {
        val errorAt = player.playerError?.timestampMs?.milliseconds
        val gaveUpOnThis = givenUp?.takeIf { it.errorAt == errorAt }
        val read = player.nowPlaying(reported.liveEdge, notOnAirErrorAt, gaveUp = gaveUpOnThis != null, artwork, state.value)
        publish(read.copy(trouble = troubleShown(read.status, retrying, gaveUpOnThis)))
    }

    private fun publish(read: NowPlaying) {
        if (read == reported) return
        reported = read
        post(CoreEvent.PlayerChanged(read))
    }
}

/**
 * That [Reconnector] gave up: on the player error of timestamp [errorAt] ([androidx.media3.common.PlaybackException.timestampMs]),
 * or with null on a radio stream that closed. [reason] is why, where the connection or the station is to blame.
 */
internal data class GivenUp(val errorAt: Duration?, val reason: StreamTrouble?)

/**
 * The trouble a player in [status] is told with: [retrying]'s while it connects, and [givenUp]'s once it has failed,
 * which the caller gives only for the error the player holds now. So a reason is never read against a later error.
 */
internal fun troubleShown(status: NowPlaying.Status, retrying: StreamTrouble?, givenUp: GivenUp?): StreamTrouble? = when (status) {
    NowPlaying.Status.Loading -> retrying

    NowPlaying.Status.Failed -> givenUp?.reason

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
 * read ([liveEdge]); [notOnAirErrorAt] and [state] as [snapshot] takes them. [gaveUp] says whether [Reconnector] gave up on
 * what the player holds, without which a pause is not its own.
 */
internal fun Player.nowPlaying(liveEdgeBefore: LiveEdge, notOnAirErrorAt: Duration?, gaveUp: Boolean, artwork: ArtworkAddresses, state: CoreState): NowPlaying {
    val item = currentMediaItem
    val loaded = item?.toPlayable(artwork)
    if (item == null || loaded == null) return NowPlaying()
    val window = currentTimeline.getWindow(currentMediaItemIndex, Timeline.Window())
    val snapshot = snapshot(notOnAirErrorAt, state).copy(pausedByListener = !playWhenReady && !gaveUp)
    return NowPlaying(
        item = loaded,
        status = snapshot.status(),
        isRadioStream = snapshot.isRadioStream,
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
