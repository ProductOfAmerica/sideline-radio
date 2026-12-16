package app.sideline.radio.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.PrimaryDisc
import app.sideline.radio.ui.components.TOUCH_TARGET
import app.sideline.radio.ui.components.roundClickable
import app.sideline.radio.ui.theme.Sideline

/** The size of each slot in the transport row, so the buttons stay put whether or not a slot holds one. */
private val TRANSPORT_SLOT = TOUCH_TARGET

/** The share of the on-air colour a live pill is tinted with. */
private const val LIVE_TINT_ALPHA = 0.16f

/** The share of the on-air colour a live pill is outlined with. */
private const val LIVE_OUTLINE_ALPHA = 0.5f

@Composable
internal fun TransportRow(
    player: NowPlaying,
    action: MainAction,
    jumpToLive: Boolean,
    onSeekBack: () -> Unit,
    onPlayPause: () -> Unit,
    onRetry: () -> Unit,
    onSeekForward: () -> Unit,
    onGoToLive: () -> Unit,
    onStop: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OuterLeftTransportSlot(
            isLive = player.isLive,
            onAir = player.isOnAir(),
            behindLive = jumpToLive,
            onGoToLive = onGoToLive,
        )
        // Nothing to skip on a stream that cannot be seeked (a radio stream, or one whose length is not known yet): the
        // slots stay empty, as drive mode leaves out its back 15, rather than holding buttons that do nothing.
        val seekable = player.transport() != Transport.Unseekable
        if (seekable) {
            SkipButton(
                arrow = Icons.SeekBack,
                seconds = "15",
                description = "Back 15 seconds",
                enabled = player.canSeekBack(),
                onClick = onSeekBack,
            )
        } else {
            Spacer(Modifier.size(TRANSPORT_SLOT))
        }
        MainButton(
            action = action,
            onClick = if (action == MainAction.Retry) onRetry else onPlayPause,
        )
        if (seekable) {
            SkipButton(
                arrow = Icons.SeekForward,
                seconds = "30",
                description = "Forward 30 seconds",
                enabled = player.canSeekForward(),
                onClick = onSeekForward,
            )
        } else {
            Spacer(Modifier.size(TRANSPORT_SLOT))
        }
        StopIconButton(onStop)
    }
}

/** A pill of the on-air colour, tinted and outlined in it: where the player offers the live edge. */
internal fun Modifier.liveOutline(onAir: Color): Modifier = this
    .clip(CircleShape)
    .background(onAir.copy(alpha = LIVE_TINT_ALPHA))
    .border(1.dp, onAir.copy(alpha = LIVE_OUTLINE_ALPHA), CircleShape)

@Composable
private fun OuterLeftTransportSlot(
    isLive: Boolean,
    onAir: Boolean,
    behindLive: Boolean,
    onGoToLive: () -> Unit,
) {
    val colors = Sideline.colors
    when {
        !isLive -> Spacer(Modifier.size(TRANSPORT_SLOT))

        behindLive -> LiveBadgeButton(onGoToLive)

        else -> Box(Modifier.size(TRANSPORT_SLOT), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(if (onAir) colors.onAir else colors.track, CircleShape),
            )
        }
    }
}

/** The "LIVE" badge in the transport row's outer left slot, which jumps back to the live edge. */
@Composable
private fun LiveBadgeButton(onGoToLive: () -> Unit) {
    val onAir = Sideline.colors.onAir
    Box(
        Modifier
            .size(TRANSPORT_SLOT)
            .roundClickable(onGoToLive)
            .semantics { contentDescription = "Jump to live" },
        contentAlignment = Alignment.Center,
    ) {
        BasicText("LIVE", style = Sideline.type.caption.copy(color = onAir), modifier = Modifier.liveOutline(onAir).padding(horizontal = 7.dp, vertical = 3.dp))
    }
}

@Composable
private fun MainButton(action: MainAction, onClick: () -> Unit) {
    val icon = if (action == MainAction.Retry) Icons.Retry else action.icon
    PrimaryDisc(icon, action.label, onClick)
}

@Composable
private fun SkipButton(
    arrow: ImageVector,
    seconds: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = Sideline.colors
    val tint = if (enabled) colors.ink else colors.ink.copy(alpha = 0.26f)
    Box(
        Modifier
            .size(TRANSPORT_SLOT)
            .then(if (enabled) Modifier.roundClickable(onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(arrow, tint, Modifier.size(26.dp), contentDescription = if (enabled) description else null)
        // Sized in dp so the seconds stay inside the arrow regardless of system font scale.
        BasicText(
            seconds,
            style = Sideline.type.status.copy(color = tint, fontSize = with(LocalDensity.current) { 7.dp.toSp() }),
            modifier = Modifier.padding(top = 1.dp).clearAndSetSemantics {},
        )
    }
}

@Composable
private fun StopIconButton(onStop: () -> Unit) {
    Box(
        Modifier.size(TRANSPORT_SLOT).roundClickable(onStop),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Stop, Sideline.colors.ink, Modifier.size(17.dp), contentDescription = "Stop")
    }
}
