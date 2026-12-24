package app.sideline.radio.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.ui.components.CornerIndication
import app.sideline.radio.ui.components.DotLabel
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.TOUCH_TARGET
import app.sideline.radio.ui.theme.Sideline
import java.util.Locale
import kotlin.time.Duration

private val LinkIndication = CornerIndication(6.dp)

/** What a missing time reads as, before a stream's length is known. */
private const val NO_TIME = "--:--"

// kit.css's .timeline and .ends: the line 22 dp down, the times 10 dp under it. The seek track's touch area is
// TOUCH_TARGET tall around the line, so its top is the timeline's and the times are drawn up into it.
private val TIMES_INTO_TRACK = 12.dp

/** How far the speed takes presses above its own words, to the lower edge of the seek bar's thumb. A tap there meant for it would jump a replay by hours. */
private val SPEED_REACH = TOUCH_TARGET / 2 - TIMES_INTO_TRACK - THUMB_RADIUS

/**
 * kit.css's .timeline for what [player] plays: the seek bar with the time heard, the speed of [choices] and the length,
 * a live window's with how far behind live and the way back to it, or a line with no thumb for a stream that cannot be
 * seeked.
 */
@Composable
internal fun TimelineSlot(
    player: NowPlaying,
    position: Duration,
    choices: PlaybackChoices,
    onSeek: (Duration) -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onGoToLive: () -> Unit,
) {
    val onKey = { key: Key -> arrowSkip(key, player, back = onSeekBack, forward = onSeekForward) }
    // A scrub on the seek bar, while one is under way: the times read where it would land in place of the playhead.
    val scrub = remember { mutableStateOf<Scrub?>(null) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        when (val transport = player.transport()) {
            is Transport.OnDemand -> OnDemandTimeline(player, position, transport.duration, scrub, choices, onSeek, onKey)
            is Transport.LiveWindow -> LiveWindowTimeline(player, position, transport.duration, scrub, onSeek, onKey, onGoToLive)
            Transport.Unseekable -> UnseekableTimeline(player)
        }
    }
}

/** [time] as the player writes it: "1:02:03" from an hour on, else "2:03". */
internal fun formatTime(time: Duration): String = time.toComponents { hours, minutes, seconds, _ ->
    if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

@Composable
private fun OnDemandTimeline(player: NowPlaying, position: Duration, duration: Duration, scrub: MutableState<Scrub?>, choices: PlaybackChoices, onSeek: (Duration) -> Unit, onKey: (Key) -> (() -> Unit)?) {
    val times = timeStyle()
    SeekTrack(position, duration, player.id, live = false, scrub, onSeek, onKey)
    Ends {
        BasicText(formatTime(shownPosition(scrub.value?.target, position, duration)), style = times, modifier = Modifier.weight(1f))
        // The two times take the same room, so the speed stands in the middle.
        SpeedLabel(choices.speed, choices.onSpeed)
        BasicText(formatTime(duration), style = times.copy(textAlign = TextAlign.End), modifier = Modifier.weight(1f))
    }
}

/** The speed replays and episodes play at, which opens the choice of another. */
@Composable
private fun SpeedLabel(speed: Float, onClick: () -> Unit) {
    val spoken = "Playback speed ${speedText(speed).dropLast(1)} times"
    val presses = remember { MutableInteractionSource() }
    BasicText(
        speedText(speed),
        style = timeStyle().copy(color = Sideline.colors.ink, fontWeight = FontWeight.Bold),
        modifier = Modifier
            .pullUp(SPEED_REACH)
            // Pressed, only the words are shaded, not the reach above them.
            .clickable(presses, indication = null, role = Role.Button, onClickLabel = "Change", onClick = onClick)
            .semantics { contentDescription = spoken }
            .padding(top = SPEED_REACH)
            .indication(presses, LinkIndication)
            .padding(horizontal = 12.dp, vertical = 2.dp),
    )
}

/** A live window: how far behind live while it is, and "Jump to live" at the end, else the live mark. */
@Composable
private fun LiveWindowTimeline(player: NowPlaying, position: Duration, duration: Duration, scrub: MutableState<Scrub?>, onSeek: (Duration) -> Unit, onKey: (Key) -> (() -> Unit)?, onGoToLive: () -> Unit) {
    val colors = Sideline.colors
    val times = timeStyle()
    val clamped = shownPosition(scrub.value?.target, position, duration)
    val behind = player.isBehindLive()
    SeekTrack(position, duration, player.id, live = true, scrub, onSeek, onKey)
    Ends {
        val heard = if (behind && duration > clamped) "${formatTime(clamped)}  (-${formatTime(duration - clamped)})" else formatTime(clamped)
        BasicText(heard, style = times, modifier = Modifier.weight(1f))
        if (behind) {
            BasicText(
                "Jump to live",
                style = times.copy(color = colors.onAir, fontWeight = FontWeight.Bold, fontFeatureSettings = null),
                modifier = Modifier
                    .clickable(interactionSource = null, indication = LinkIndication, role = Role.Button, onClick = onGoToLive)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        } else {
            DotLabel("Live", if (player.isOnAir()) colors.onAir else LocalMutedInk.current, Sideline.type.state)
        }
    }
}

/** A line full for a live stream, which has no position to show, and empty for one whose length is not known yet. */
@Composable
private fun UnseekableTimeline(player: NowPlaying) {
    val times = timeStyle()
    StaticTrack(full = player.isLive)
    Ends {
        if (player.isLive) {
            // Without tabular figures: DM Sans has a tabular space too (space.tf), which spreads words apart.
            BasicText("Live radio stream", style = times.copy(fontFeatureSettings = null))
        } else {
            // On demand, buffering before the player has its length: never "Live".
            BasicText(NO_TIME, style = times, modifier = Modifier.weight(1f))
            BasicText(NO_TIME, style = times)
        }
    }
}

/** kit.css's .ends: the times under the line, drawn up into the seek track's touch area to sit where the mockup has them. */
@Composable
private fun Ends(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().pullUp(TIMES_INTO_TRACK), verticalAlignment = Alignment.CenterVertically, content = content)
}

/** The times under the seek bar, in the muted ink of text on the wash: figures of one width, so they do not shift as they count. */
@Composable
@ReadOnlyComposable
private fun timeStyle(): TextStyle = Sideline.type.small.copy(color = LocalMutedInk.current, fontFeatureSettings = "tnum")

/** Placed [by] higher than it would be, and taking that much less height. */
private fun Modifier.pullUp(by: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val shift = by.roundToPx()
    layout(width = placeable.width, height = (placeable.height - shift).coerceAtLeast(0)) { placeable.place(x = 0, y = -shift) }
}
