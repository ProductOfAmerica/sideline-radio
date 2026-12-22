package app.sideline.radio.ui.game

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.FollowOffer
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Crew
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.playableAt
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.notStartedNotice
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.PillSize
import app.sideline.radio.ui.components.PrimaryPill
import app.sideline.radio.ui.components.hapticClick
import app.sideline.radio.ui.components.listenHaptic
import app.sideline.radio.ui.follow.FollowButton
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** What the bottom of a game's sheet offers for the broadcast its crew switch has chosen. */
sealed interface GameBottom {
    /** "Listen · Georgia crew", which plays [playable]. [crew] is null for a crew with no name ([Crew.label]). */
    data class Listen(val crew: String?, val playable: Playable) : GameBottom

    /**
     * Not open yet: [line] says when it starts, in the words a tap on its row shows, until [opens]. The sheet draws no
     * pill for it, and says [line] for a crew only ([crewStartsLine]): its hero says when the row's own broadcast starts.
     */
    data class NotOpen(val line: String, val opens: Instant) : GameBottom

    /** Open, but the API lists no stream for it: nothing to play, and nothing a row would say either. */
    data object NoStream : GameBottom
}

/** [GameBottom] at [now] in [zone] for [crew], one of [Matchup.crews], or for this row's own broadcast when it is null. */
fun Matchup.bottomFor(crew: Crew?, now: Instant, zone: TimeZone): GameBottom {
    val status = crew?.status ?: status
    val label = if (crew == null) this.crew else crew.label
    val playable = if (crew == null) playableAt(now) else playableAt(crew, now)
    val listen = playable?.let { GameBottom.Listen(label, it) }
    return when (status) {
        // Open, so it plays as a tap on its row would, whatever its game is doing: on air, before it,
        // with no clock time, over (a postgame show, or nothing), or a replay.
        is BroadcastStatus.OnAir, is BroadcastStatus.Pregame, is BroadcastStatus.UntimedOpen, is BroadcastStatus.Final, is BroadcastStatus.Replay ->
            listen ?: GameBottom.NoStream

        // Listed before its window opened: it plays once that has opened.
        is BroadcastStatus.StartsAt -> listen ?: notOpen(status, status.opens, now, zone)

        is BroadcastStatus.UntimedNotOpen -> listen ?: notOpen(status, status.opens, now, zone)
    }
}

/**
 * What the sheet keeps at its bottom, above the system bar: the [follow] control when there is one, and under it a white
 * pill for Listen, [GameBottom.Listen] saying Pause while its broadcast is [playing]. A Listen for the broadcast already
 * [loaded] opens the player. A broadcast not open yet or with no stream has no pill: the hero, or for a crew
 * [crewStartsLine], says when it starts.
 */
@Composable
internal fun PinnedBottom(
    bottom: GameBottom,
    follow: FollowOffer?,
    playing: Boolean,
    loaded: Boolean,
    onListen: (GameBottom.Listen) -> Unit,
    onPause: () -> Unit,
    onFollow: (FollowOffer) -> Unit,
) {
    val listen = bottom as? GameBottom.Listen
    if (listen == null && follow == null) return
    val pinned = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = LocalBottomChrome.current + 16.dp)
    Column(pinned, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        follow?.let { offer -> FollowButton(offer, onFollow) }
        listen?.let { ListenPill(it, playing, loaded, onListen, onPause) }
    }
}

/**
 * What the sheet says under its crew switch when [crew], the one chosen, has not opened: when it starts. Null for the row's
 * own broadcast (a null [crew]), whose start the hero already says, and for a crew that can play or lists no stream.
 */
internal fun GameBottom.crewStartsLine(crew: Crew?): String? = (this as? GameBottom.NotOpen)?.line?.takeIf { crew != null }

/** What its pill says: "Listen · Georgia crew", or "Listen" alone for a crew with no name; "Pause" for the same when [playing]. */
internal fun GameBottom.Listen.label(playing: Boolean = false): String = listOfNotNull(if (playing) "Pause" else "Listen", crew).joinToString(" · ")

@Composable
private fun ListenPill(listen: GameBottom.Listen, playing: Boolean, loaded: Boolean, onListen: (GameBottom.Listen) -> Unit, onPause: () -> Unit) {
    PrimaryPill(
        text = listen.label(playing),
        onClick = hapticClick({ listenHaptic(playing, loaded) }, if (playing) onPause else ({ onListen(listen) })),
        icon = if (playing) Icons.Pause else Icons.Play,
        size = PillSize.Tall,
        wide = true,
    )
}

/** The tap line of a row with [status], in [zone], or nothing once [opens] has passed with no stream to play. */
private fun Matchup.notOpen(status: BroadcastStatus, opens: Instant, now: Instant, zone: TimeZone): GameBottom = notStartedNotice(copy(status = status), now, zone)?.let { GameBottom.NotOpen(it, opens) } ?: GameBottom.NoStream
