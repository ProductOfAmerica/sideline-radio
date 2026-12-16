package app.sideline.radio.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.ui.components.ControlShape
import app.sideline.radio.ui.components.CornerIndication
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.theme.Sideline
import java.util.Locale
import kotlin.time.Duration

private val LinkIndication = CornerIndication(6.dp)

@Composable
internal fun TimelineSlot(
    player: NowPlaying,
    action: MainAction,
    position: Duration,
    onSeek: (Duration) -> Unit,
    onGoToLive: () -> Unit,
) {
    // Where a drag on the seek bar would land, while one is under way: the times read it in place of the playhead.
    val drag = remember { mutableStateOf<Float?>(null) }
    Box(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        TimelineBody(player, action, position, drag, onSeek, onGoToLive)
    }
}

/** Why [player] stopped, when [action] is to try again; else the timeline its transport has. */
@Composable
private fun TimelineBody(
    player: NowPlaying,
    action: MainAction,
    position: Duration,
    drag: MutableState<Float?>,
    onSeek: (Duration) -> Unit,
    onGoToLive: () -> Unit,
) {
    if (action == MainAction.Retry) {
        RetryMessage(player)
        return
    }
    when (val transport = player.transport()) {
        is Transport.OnDemand -> OnDemandTimeline(position, transport.duration, drag, onSeek)
        is Transport.LiveWindow -> LiveWindowTimeline(player, position, transport.duration, drag, onSeek, onGoToLive)
        Transport.Unseekable -> UnseekableTimeline(player)
    }
}

@Composable
private fun RetryMessage(player: NowPlaying) {
    val colors = Sideline.colors
    val message = player.explanation() ?: player.statusLine() ?: MainAction.Retry.label
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .heightIn(min = 48.dp)
            .clip(ControlShape)
            .background(colors.panel)
            .border(1.dp, colors.hairline, ControlShape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            message,
            style = Sideline.type.label.copy(color = colors.secondary, textAlign = TextAlign.Center),
        )
    }
}

@Composable
private fun OnDemandTimeline(position: Duration, duration: Duration, drag: MutableState<Float?>, onSeek: (Duration) -> Unit) {
    val times = timeStyle()
    Column(Modifier.fillMaxWidth()) {
        SeekTrack(position, duration, drag, onSeek)
        Row(Modifier.fillMaxWidth()) {
            BasicText(formatTime(shownPosition(drag.value, position, duration)), style = times, modifier = Modifier.weight(1f))
            BasicText(formatTime(duration), style = times)
        }
    }
}

@Composable
private fun LiveWindowTimeline(player: NowPlaying, position: Duration, duration: Duration, drag: MutableState<Float?>, onSeek: (Duration) -> Unit, onGoToLive: () -> Unit) {
    val colors = Sideline.colors
    val times = timeStyle()
    val clamped = shownPosition(drag.value, position, duration)
    val behind = player.isBehindLive()
    Column(Modifier.fillMaxWidth()) {
        SeekTrack(position, duration, drag, onSeek)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val leftLabel = if (behind && duration > clamped) {
                "${formatTime(clamped)} (-${formatTime(duration - clamped)})"
            } else {
                formatTime(clamped)
            }
            BasicText(leftLabel, style = times, modifier = Modifier.weight(1f))
            if (behind) {
                BasicText(
                    "Jump to live",
                    style = Sideline.type.caption.copy(color = colors.ink),
                    modifier = Modifier
                        .clickable(interactionSource = null, indication = LinkIndication, role = Role.Button, onClick = onGoToLive)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            } else {
                LiveEdgeLabel(onAir = player.isOnAir())
            }
        }
    }
}

@Composable
private fun UnseekableTimeline(player: NowPlaying) {
    val times = timeStyle()
    Column(Modifier.fillMaxWidth()) {
        StaticHorizonTrack(isLive = player.isLive, onAir = player.isOnAir())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (player.isLive) {
                BasicText("Live radio stream", style = times, modifier = Modifier.weight(1f))
                LiveEdgeLabel(onAir = player.isOnAir())
            } else {
                // On-demand buffering before ExoPlayer parses duration: neutral placeholder, never "LIVE".
                BasicText("--:--", style = times, modifier = Modifier.weight(1f))
                BasicText("--:--", style = times)
            }
        }
    }
}

/** The times under the seek bar, in the muted ink of text on the wash: figures of one width, so they do not shift as they count. */
@Composable
@ReadOnlyComposable
private fun timeStyle(): TextStyle = Sideline.type.caption.copy(color = LocalMutedInk.current, fontFeatureSettings = "tnum")

@Composable
private fun LiveEdgeLabel(onAir: Boolean) {
    val colors = Sideline.colors
    val tint = if (onAir) colors.onAir else LocalMutedInk.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(6.dp).background(tint, CircleShape))
        BasicText("LIVE", style = Sideline.type.caption.copy(color = tint))
    }
}

private fun formatTime(time: Duration): String = time.toComponents { hours, minutes, seconds, _ ->
    if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}
