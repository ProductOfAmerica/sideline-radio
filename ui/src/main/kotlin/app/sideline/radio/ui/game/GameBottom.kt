package app.sideline.radio.ui.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Crew
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.playableAt
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.notStartedNotice
import app.sideline.radio.ui.components.CardShape
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalSheetNoticeLift
import app.sideline.radio.ui.components.roundClickable
import app.sideline.radio.ui.theme.Sideline
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** What the bottom of a game's sheet offers for the broadcast its crew switch has chosen (spec frames 12 and 13). */
sealed interface GameBottom {
    /** "Listen · Georgia crew", which plays [playable]. [crew] is null for a crew with no name ([Crew.label]). */
    data class Listen(val crew: String?, val playable: Playable) : GameBottom

    /** Not open yet: [line] says when it starts, in the words a tap on its row shows, until [opens]. */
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

/** [bottom] kept at the bottom of the sheet, above the system bar, with the sheet's notice line above it. */
@Composable
internal fun PinnedBottom(bottom: GameBottom, onListen: (GameBottom.Listen) -> Unit) {
    val lift = LocalSheetNoticeLift.current
    val density = LocalDensity.current
    DisposableEffect(lift) { onDispose { lift?.value = 0.dp } }
    val pinned = Modifier
        .padding(bottom = LocalBottomChrome.current)
        .onSizeChanged { size -> lift?.value = with(density) { size.height.toDp() } }
        .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 16.dp)
    when (bottom) {
        is GameBottom.Listen -> ListenButton(bottom, onListen, pinned)
        is GameBottom.NotOpen -> StartsLine(bottom.line, pinned)
        GameBottom.NoStream -> Unit
    }
}

/** What its button says: "Listen · Georgia crew", or "Listen" alone for a crew with no name. */
internal fun GameBottom.Listen.label(): String = listOfNotNull("Listen", crew).joinToString(" · ")

/** The tap line of a row with [status], in [zone], or nothing once [opens] has passed with no stream to play. */
private fun Matchup.notOpen(status: BroadcastStatus, opens: Instant, now: Instant, zone: TimeZone): GameBottom = notStartedNotice(copy(status = status), now, zone)?.let { GameBottom.NotOpen(it, opens) } ?: GameBottom.NoStream

/** The sheet's one primary action: a white pill across its width, as the player's play disc is white. */
@Composable
private fun ListenButton(listen: GameBottom.Listen, onListen: (GameBottom.Listen) -> Unit, modifier: Modifier) {
    val colors = Sideline.colors
    Row(
        modifier
            .fillMaxWidth()
            .height(50.dp)
            .background(colors.button, CircleShape)
            .roundClickable(onClick = { onListen(listen) })
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Play, colors.onButton, Modifier.size(14.dp))
        Spacer(Modifier.width(8.dp))
        BasicText(listen.label(), style = Sideline.type.status.copy(color = colors.onButton), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** In Listen's place while the broadcast has not opened, as frame 13 draws it. */
@Composable
private fun StartsLine(line: String, modifier: Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .background(Sideline.colors.panel, CardShape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(line, style = Sideline.type.label.copy(color = Sideline.colors.ink, textAlign = TextAlign.Center))
    }
}
