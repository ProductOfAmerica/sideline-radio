package app.sideline.radio.playback

import androidx.media3.common.Player
import androidx.media3.common.Timeline
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.NowPlaying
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

    override fun onEvents(player: Player, events: Player.Events) = report()

    /** [Reconnector] gave up on the error of [timestamp] (the player error's own clock, [androidx.media3.common.PlaybackException.timestampMs]) because the broadcast is not on air. */
    fun notOnAir(timestamp: Duration) {
        notOnAirErrorAt = timestamp
        report()
    }

    /** As the service ends: nothing is loaded any more. */
    fun release() = publish(NowPlaying())

    private fun report() = publish(player.nowPlaying(reported.liveEdge, notOnAirErrorAt, artwork, state.value))

    private fun publish(read: NowPlaying) {
        if (read == reported) return
        reported = read
        post(CoreEvent.PlayerChanged(read))
    }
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
