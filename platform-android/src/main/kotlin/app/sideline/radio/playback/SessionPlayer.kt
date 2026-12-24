package app.sideline.radio.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import app.sideline.radio.core.CoreState
import app.sideline.radio.rules.PlayingScore
import app.sideline.radio.rules.detail
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.TimeZone
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

// The seeks a listener makes, as against the ones the player makes of itself.
private val LISTENER_SEEKS = setOf(Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)

/**
 * The skip a controller's [seekCommand] makes in its place on an item that is not radio: previous steps back and next
 * steps forward, but on a live item next still goes to the live edge. Null for a command that stands.
 */
internal fun skipFor(seekCommand: Int, isLive: Boolean): Int? = when (seekCommand) {
    Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> Player.COMMAND_SEEK_BACK
    Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> Player.COMMAND_SEEK_FORWARD.takeUnless { isLive }
    else -> null
}

/**
 * The player as controllers see it: the app's screens, the notification, a headset, a car.
 *
 * Four differences from the real one. A controller's previous and next step as the app's skips do ([skipFor]), except on a
 * radio stream, so that neither loses the listener's place. Every command tells [Reconnector] that the listener
 * acted, but for a change of speed, which calls off no pending restart. A live broadcast
 * offers no change of speed: it plays at 1x. A speed set on anything else is the listener's
 * choice, which [speedChosen] is told. And a radio stream (live, with nothing to rewind to) offers
 * no skips, and is always started on a new connection instead of from what an old one left behind:
 * - resuming after a pause would otherwise play out the stale buffer first;
 * - a source the far end once closed remembers a length, and the player stops again when
 *   playback passes it.
 *
 * Whether the item is live is a fact the core's listening state, [state], holds of it ([isLive]); so is the zone a
 * score's time is written in.
 */
@OptIn(UnstableApi::class)
internal class SessionPlayer(
    player: Player,
    private val reconnector: Reconnector,
    private val state: StateFlow<CoreState>,
    private val speedChosen: (Float) -> Unit,
) : ForwardingSimpleBasePlayer(player) {

    /**
     * Why an item is not heard: its line goes on the current metadata's second line, over the score's, while the item is
     * loaded; null takes it out. Set on the main thread only.
     */
    var trouble: TroubleCard? = null
        set(value) {
            field = value
            invalidateState()
        }

    /** The playing game's score and the item it is for, as [show] last gave it. */
    private var shown: ShownScore? = null

    override fun getState(): State {
        val item = player.currentMediaItem
        val own = super.getState().withoutError()
        val offered = if (item == null) own else own.buildUpon().setAvailableCommands(own.availableCommands.forItem(isLive = state.value.isLive(item), isRadio = isRadio(item))).build()
        // Only for the item it is for: a new item's first state comes before the service hears of it.
        val score = shown?.takeIf { it.mediaId == item?.mediaId }?.score
        val line = trouble?.takeIf { it.mediaId == item?.mediaId }?.line
        val text = cardText(score, line, state.value.zone) ?: return offered
        val card = offered.currentMetadata.buildUpon().setArtist(text.artist)
        text.title?.let(card::setTitle)
        val metadata = card.build()
        return offered.buildUpon().setPlaylist(offered.timeline, offered.currentTracks, metadata).build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        reconnector.listenerActed()
        if (playWhenReady) freshIfStale()
        return super.handleSetPlayWhenReady(playWhenReady)
    }

    override fun handlePrepare(): ListenableFuture<*> {
        reconnector.listenerActed()
        val idle = player.currentMediaItem?.takeIf { player.playbackState == STATE_IDLE }
        if (idle != null && isRadio(idle)) player.setMediaItem(idle)
        return super.handlePrepare()
    }

    override fun handleStop(): ListenableFuture<*> {
        reconnector.listenerActed()
        return super.handleStop()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val item = player.currentMediaItem
        val command = item?.takeUnless(::isRadio)?.let { skipFor(seekCommand, isLive = state.value.isLive(it)) } ?: seekCommand
        val restarts = command in LISTENER_SEEKS && reconnector.isWaiting
        if (command in LISTENER_SEEKS) reconnector.listenerActed()
        val sought = when {
            item != null && isRadio(item) && isCurrentItem(mediaItemIndex) -> {
                // For radio, the live edge is a new connection.
                player.setMediaItem(item)
                player.prepare()
                Futures.immediateVoidFuture()
            }

            command == COMMAND_SEEK_FORWARD && passesLiveEdge(isLive = item != null && state.value.isLive(item)) -> {
                player.seekToDefaultPosition()
                Futures.immediateVoidFuture()
            }

            else -> super.handleSeek(mediaItemIndex, positionMs, command)
        }
        // Bug fix: the listener acting called off the restart that was waited for, and a seek leaves a failed player idle.
        if (restarts) player.prepare()
        return sought
    }

    // No listenerActed: that would call off a replay's pending reconnect.
    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        speedChosen(playbackParameters.speed)
        return super.handleSetPlaybackParameters(playbackParameters)
    }

    /**
     * Puts [score] in the player's current metadata (not the item's) while its item plays, where the notification, the
     * lock screen and a car read it; null takes it out. Main thread only.
     */
    fun show(score: ShownScore?) {
        shown = score
        invalidateState()
    }

    private fun isRadio(item: MediaItem): Boolean = item.isRadioStream(state.value.isLive(item))

    // Controllers that address the current item by its index, as a car's queue does, mean the same thing.
    private fun isCurrentItem(mediaItemIndex: Int): Boolean = mediaItemIndex != C.INDEX_UNSET && mediaItemIndex == player.currentMediaItemIndex

    /** Whether a seek forward from here would pass the live edge of a live item. */
    private fun passesLiveEdge(isLive: Boolean): Boolean {
        val timeline = player.currentTimeline
        val defaultPosition = if (timeline.isEmpty) {
            null
        } else {
            knownTime(timeline.getWindow(player.currentMediaItemIndex, Timeline.Window()).defaultPositionMs)
        }
        return clampsLiveSeekForward(
            isLive = isLive,
            position = player.currentPosition.milliseconds,
            increment = player.seekForwardIncrement.milliseconds,
            defaultPosition = defaultPosition,
        )
    }

    /** A paused or ended radio stream holds only old audio, and a player that failed holds none. */
    private fun freshIfStale() {
        val item = player.currentMediaItem ?: return
        if (player.playbackState == STATE_IDLE) {
            // Controllers are not shown the failure ([withoutError]), so none prepares the player first. As Try again does.
            if (state.value.isLive(item)) player.seekToDefaultPosition()
            handlePrepare()
            return
        }
        val stale = player.playbackState == STATE_ENDED || (player.playbackState == STATE_READY && !player.playWhenReady)
        if (isRadio(item) && stale) {
            player.setMediaItem(item)
            player.prepare()
        }
    }
}

/** The [score] of the game the item [mediaId] plays live, as [SessionPlayer.show] takes it. */
internal data class ShownScore(val mediaId: String, val score: PlayingScore)

/** The [line] with which the media card says why the item [mediaId] is not heard, as [SessionPlayer.trouble] takes it. */
internal data class TroubleCard(val mediaId: String, val line: String)

/** What goes over the media card's [title], null leaving the item's own, and over its second line, [artist]. */
internal data class CardText(val title: String?, val artist: String)

/**
 * The card's text with the playing game's [score] and the line saying what the [trouble] is, which takes the score's
 * second line and leaves its title; null while there is neither. A score's time is written in [zone].
 */
internal fun cardText(score: PlayingScore?, trouble: String?, zone: TimeZone): CardText? {
    val artist = trouble ?: score?.detail(zone)
    return artist?.let { CardText(title = score?.title, artist = it) }
}

/**
 * Whether stepping forward by [increment] from [position] on a live window reaches or passes its
 * [defaultPosition] (Media3's target live offset; null when Media3 does not know it), so that a forward
 * step lands cleanly on the live edge rather than seeking into unbuffered segments ahead of it.
 */
internal fun clampsLiveSeekForward(
    isLive: Boolean,
    position: Duration,
    increment: Duration,
    defaultPosition: Duration?,
): Boolean = isLive && defaultPosition != null && position + increment >= defaultPosition

/** Of these, a player's own, the commands that suit an item that [isLive] or not, and [isRadio] or not. */
@OptIn(UnstableApi::class)
private fun Player.Commands.forItem(isLive: Boolean, isRadio: Boolean): Player.Commands {
    val commands = buildUpon()
    if (isLive) {
        // Out of the commands, so that no controller, a car's and a headset's included, can speed a broadcast.
        commands.remove(Player.COMMAND_SET_SPEED_AND_PITCH)
        // The player can take a radio stream for one with a length, and would then let a controller skip in it. Until the
        // stream answers it also takes it for one that is not live, and offers previous: the card's button came and went.
        if (isRadio) commands.removeAll(Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SEEK_TO_PREVIOUS)
    } else if (contains(Player.COMMAND_SEEK_FORWARD)) {
        // A single item has no next, and Media3 drops a headset's next unless it is offered.
        commands.add(Player.COMMAND_SEEK_TO_NEXT)
    }
    return commands.build()
}

/**
 * This, with a failure shown as what it leaves the listener with: a stream being tried again as buffering, one that is not
 * as paused. One UI takes the card of a session in error off the lock screen, and its Play button with it.
 */
@OptIn(UnstableApi::class)
private fun SimpleBasePlayer.State.withoutError(): SimpleBasePlayer.State {
    if (playerError == null || timeline.isEmpty) return this
    return buildUpon().setPlayerError(null).setPlaybackState(if (playWhenReady) Player.STATE_BUFFERING else Player.STATE_READY).build()
}
