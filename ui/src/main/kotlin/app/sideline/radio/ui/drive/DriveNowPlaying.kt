package app.sideline.radio.ui.drive

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sideline.radio.core.Clock
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.RoundIndication
import app.sideline.radio.ui.components.ringed
import app.sideline.radio.ui.player.MainAction
import app.sideline.radio.ui.player.Transport
import app.sideline.radio.ui.player.isBehindLive
import app.sideline.radio.ui.player.isOnAir
import app.sideline.radio.ui.player.mainAction
import app.sideline.radio.ui.player.scoredStatusLine
import app.sideline.radio.ui.player.scoredTitle
import app.sideline.radio.ui.player.transport
import app.sideline.radio.ui.theme.Sideline

private val MAIN_SIZE = 136.dp
private val MAIN_ICON_SIZE = 50.dp
private val PILL_MIN_WIDTH = 132.dp
private val TITLE_SIZE = 28.5.sp
private val STATUS_SIZE = 22.sp

/**
 * The title and status in the player's words, and the player's controls for that status as the
 * player page offers them: try again after a failure, otherwise play or pause, with back 15 and
 * "Jump to live" for a stream that can be seeked. A score's time is written in the zone [clock] gives.
 */
@Composable
internal fun DriveNowPlaying(player: NowPlaying, clock: Clock, onMain: () -> Unit, onStop: () -> Unit, onSeekBack: () -> Unit, onGoToLive: () -> Unit) {
    if (player.id == null) {
        NothingPlaying()
        return
    }
    val colors = Sideline.colors
    Column(Modifier.fillMaxWidth().padding(top = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            player.scoredTitle().orEmpty(),
            style = Sideline.type.title.copy(color = colors.ink, fontSize = TITLE_SIZE, textAlign = TextAlign.Center),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 22.dp),
        )
        // A line tall even when empty, so the controls stay put as "Paused" comes and goes.
        BasicText(
            player.scoredStatusLine(clock.zone()).orEmpty(),
            style = Sideline.type.status.copy(
                color = if (player.isOnAir()) colors.onAir else LocalMutedInk.current,
                fontSize = STATUS_SIZE,
                textAlign = TextAlign.Center,
            ),
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 6.dp),
        )
        // The player page's transport, without its seek bar and forward 30: back 15 for a stream that can be
        // seeked and, on a live window behind its edge, "Jump to live".
        when (val action = player.mainAction()) {
            MainAction.Retry -> RetryControls(action, onMain, onStop)
            MainAction.Play, MainAction.Pause -> PlayPauseControls(action, player, onMain, onStop, onSeekBack, onGoToLive)
        }
    }
}

@Composable
private fun NothingPlaying() {
    BasicText(
        "Nothing playing",
        style = Sideline.type.title.copy(color = Sideline.colors.secondary, fontSize = TITLE_SIZE, textAlign = TextAlign.Center),
        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 26.dp),
    )
}

@Composable
private fun RetryControls(action: MainAction, onMain: () -> Unit, onStop: () -> Unit) {
    BigButton(action.label, onMain, Modifier.padding(top = 22.dp), main = true)
    Pill(onStop, Modifier.padding(top = 13.dp)) { PillLabel(Icons.Stop, "Stop") }
}

@Composable
private fun PlayPauseControls(action: MainAction, player: NowPlaying, onMain: () -> Unit, onStop: () -> Unit, onSeekBack: () -> Unit, onGoToLive: () -> Unit) {
    val colors = Sideline.colors
    val transport = player.transport()
    Box(
        Modifier
            .padding(top = 18.dp)
            .size(MAIN_SIZE)
            .background(colors.button, CircleShape)
            .clickable(interactionSource = null, indication = RoundIndication, role = Role.Button, onClick = onMain),
        contentAlignment = Alignment.Center,
    ) {
        Icon(action.icon, colors.onButton, Modifier.size(MAIN_ICON_SIZE), contentDescription = action.label)
    }
    Row(Modifier.padding(top = 13.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        when (transport) {
            Transport.Unseekable -> Unit
            is Transport.LiveWindow, is Transport.OnDemand -> Pill(onSeekBack) { BackFifteen() }
        }
        Pill(onStop) { PillLabel(Icons.Stop, "Stop") }
    }
    when (transport) {
        is Transport.LiveWindow -> if (player.isBehindLive()) BigButton("Jump to live", onGoToLive, Modifier.padding(top = 13.dp))
        Transport.Unseekable, is Transport.OnDemand -> Unit
    }
}

/** A round-ended button at least [TARGET] tall, on the panel colour with the hairline ring. */
@Composable
private fun Pill(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(
        modifier
            .heightIn(min = TARGET)
            .widthIn(min = PILL_MIN_WIDTH)
            .ringed(Sideline.colors.panel)
            .clickable(interactionSource = null, indication = RoundIndication, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

@Composable
private fun PillLabel(icon: ImageVector, text: String) {
    Icon(icon, Sideline.colors.ink, Modifier.size(20.dp))
    PillText(text)
}

@Composable
private fun PillText(text: String) {
    BasicText(text, style = Sideline.type.body.copy(color = Sideline.colors.ink, fontSize = TEXT_SIZE))
}

/** The back arrow with its seconds set inside it, as the player page draws it, then "Back 15". */
@Composable
private fun BackFifteen() {
    Box(contentAlignment = Alignment.Center) {
        Icon(Icons.SeekBack, Sideline.colors.ink, Modifier.size(30.dp))
        // Sized in dp so they scale with the arrow, not the font setting.
        BasicText(
            "15",
            style = Sideline.type.status.copy(color = Sideline.colors.ink, fontSize = with(LocalDensity.current) { 9.dp.toSp() }),
            modifier = Modifier.padding(top = 1.dp).clearAndSetSemantics {},
        )
    }
    PillText("Back 15")
}
