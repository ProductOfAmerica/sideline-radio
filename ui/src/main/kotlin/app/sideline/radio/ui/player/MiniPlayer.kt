package app.sideline.radio.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.playback.PlayerConnection
import app.sideline.radio.ui.components.CornerIndication
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.RoundIndication
import app.sideline.radio.ui.components.TOUCH_TARGET
import app.sideline.radio.ui.theme.Sideline
import coil3.compose.AsyncImage

private val CORNER = 16.dp
private val BarIndication = CornerIndication(CORNER)
private const val COLOR_TRANSITION_MS = 220
private const val MIN_ON_AIR_CONTRAST = 4.5f

/** What a contrast ratio adds to each luminance for viewing flare: https://www.w3.org/TR/WCAG21/#dfn-contrast-ratio */
private const val VIEWING_FLARE = 0.05f

/**
 * The bar above the tabs while something is loaded. It reads what is playing itself, from [core], so
 * the shell around it does not recompose whenever playback changes. Its button acts through [connection]. A score's
 * time is written in the zone [clock] gives.
 */
@Composable
fun MiniPlayer(core: Core, clock: Clock, connection: PlayerConnection, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val player by core.collectPlaying()
    when (player.status) {
        Status.Idle -> Unit

        Status.Loading, Status.Playing, Status.Pregame, Status.Postgame, Status.Paused, Status.Ended, Status.Failed, Status.NotOnAir, Status.NoLongerOnAir ->
            MiniPlayerBar(player, clock, onOpen, onMainAction = { connection.perform(player) }, modifier)
    }
}

/** Colors for [MiniPlayerBar], adapted for contrast against a team's primary color or the default panel. */
internal data class MiniPlayerPalette(
    val background: Color,
    val ink: Color,
    val secondary: Color,
    val onAir: Color,
    val button: Color,
    val artworkBacking: Color,
)

internal fun miniPlayerPalette(teamColor: ArgbColor?): MiniPlayerPalette {
    val colors = Sideline.colors
    if (teamColor == null) {
        return MiniPlayerPalette(
            background = colors.panel,
            ink = colors.ink,
            secondary = colors.secondary,
            onAir = colors.onAir,
            button = colors.inner,
            artworkBacking = Color.Transparent,
        )
    }
    val background = Color(teamColor.argb).copy(alpha = 1f)
    val lightBackground = contrastRatio(first = colors.onButton, second = background) > contrastRatio(first = colors.ink, second = background)
    val ink = if (lightBackground) colors.onButton else colors.ink
    val secondary = ink.copy(alpha = if (lightBackground) 0.72f else 0.76f)
    val onAir = if (contrastRatio(first = colors.onAir, second = background) >= MIN_ON_AIR_CONTRAST) colors.onAir else ink
    val button = ink.copy(alpha = if (lightBackground) 0.12f else 0.16f)
    val artworkBacking = when {
        lightBackground -> Color.Black.copy(alpha = 0.12f)
        background.luminance() < 0.04f -> Color.White.copy(alpha = 0.14f)
        else -> Color.Black.copy(alpha = 0.24f)
    }
    return MiniPlayerPalette(
        background = background,
        ink = ink,
        secondary = secondary,
        onAir = onAir,
        button = button,
        artworkBacking = artworkBacking,
    )
}

internal fun contrastRatio(first: Color, second: Color): Float {
    val firstLuminance = first.luminance()
    val secondLuminance = second.luminance()
    return (maxOf(firstLuminance, secondLuminance) + VIEWING_FLARE) / (minOf(firstLuminance, secondLuminance) + VIEWING_FLARE)
}

/** Borderless bar tinted with the tuned team's primary color, or the dark panel when none is sent. */
@Composable
private fun MiniPlayerBar(player: NowPlaying, clock: Clock, onOpen: () -> Unit, onMainAction: () -> Unit, modifier: Modifier) {
    val palette = miniPlayerPalette(player.item?.color)
    val background by animateColorAsState(palette.background, tween(COLOR_TRANSITION_MS), label = "miniPlayerBackground")
    val ink by animateColorAsState(palette.ink, tween(COLOR_TRANSITION_MS), label = "miniPlayerInk")
    val secondary by animateColorAsState(palette.secondary, tween(COLOR_TRANSITION_MS), label = "miniPlayerSecondary")
    val onAir by animateColorAsState(palette.onAir, tween(COLOR_TRANSITION_MS), label = "miniPlayerOnAir")
    val button by animateColorAsState(palette.button, tween(COLOR_TRANSITION_MS), label = "miniPlayerButton")
    val artworkBacking by animateColorAsState(palette.artworkBacking, tween(COLOR_TRANSITION_MS), label = "miniPlayerArtworkBacking")

    Row(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(CORNER))
            .drawBehind { drawRect(background) }
            .clickable(interactionSource = null, indication = BarIndication, onClick = onOpen)
            .padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .drawBehind { if (player.item?.artworkUrl != null) drawRect(artworkBacking) },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = player.item?.artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(40.dp),
            )
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            BasicText(player.scoredTitle().orEmpty(), style = Sideline.type.label.copy(color = ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
            (player.scoredStatusLine(clock.zone()) ?: player.item?.subtitle)?.let {
                BasicText(
                    it,
                    style = Sideline.type.caption.copy(color = if (player.isOnAir()) onAir else secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
        val action = player.mainAction()
        Box(
            Modifier
                .size(TOUCH_TARGET)
                .drawBehind { drawCircle(button) }
                .clickable(interactionSource = null, indication = RoundIndication, role = Role.Button, onClick = onMainAction),
            contentAlignment = Alignment.Center,
        ) {
            Icon(action.icon, ink, Modifier.size(18.dp), contentDescription = action.label)
        }
    }
}
