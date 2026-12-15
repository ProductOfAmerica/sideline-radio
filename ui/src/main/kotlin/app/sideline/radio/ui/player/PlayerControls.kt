package app.sideline.radio.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.School
import app.sideline.radio.data.withoutScores
import app.sideline.radio.rules.replayDate
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.PrimaryDisc
import app.sideline.radio.ui.components.RoundButton
import app.sideline.radio.ui.components.StarButton
import app.sideline.radio.ui.components.ringed
import app.sideline.radio.ui.components.roundClickable
import app.sideline.radio.ui.components.rowNames
import app.sideline.radio.ui.theme.Sideline

/** What the row under the transport offers: a way back to live, or the episode's show. */
internal data class Utility(val behindLive: Boolean, val loadedShow: PodcastShow?)

@Composable
internal fun PlayerControls(
    player: NowPlaying,
    shown: PlayerPageState.Loaded?,
    action: MainAction,
    utility: Utility?,
    positionMs: Long,
    starred: Set<String>,
    onStar: (School) -> Unit,
    onStop: () -> Unit,
    onPlayPause: () -> Unit,
    onRetry: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onSeek: (Long) -> Unit,
    onGoToLive: () -> Unit,
    onShow: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        MetadataRow(
            title = playerTitle(player, shown?.details),
            subtitle = playerSubtitle(player, shown?.details),
            school = activeSchool(shown?.details, player.id),
            starred = starred,
            onStar = onStar,
        )

        TimelineSlot(
            player = player,
            action = action,
            positionMs = positionMs,
            onSeek = onSeek,
            onGoToLive = onGoToLive,
        )

        TransportRow(
            player = player,
            action = action,
            onSeekBack = onSeekBack,
            onPlayPause = onPlayPause,
            onRetry = onRetry,
            onSeekForward = onSeekForward,
            onGoToLive = onGoToLive,
            onStop = onStop,
        )

        if (utility != null) {
            UtilitySubRow(
                behindLive = utility.behindLive,
                loadedShow = utility.loadedShow,
                onGoToLive = onGoToLive,
                onShow = onShow,
            )
        }
    }
}

@Composable
internal fun TopBar(player: NowPlaying, onClose: () -> Unit, onDrive: () -> Unit) {
    val colors = Sideline.colors
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundButton(Icons.ChevronDown, "Close", onClose)
        // Empty while a replay or an episode simply plays; the buttons keep the bar's height.
        BasicText(
            player.statusLine().orEmpty(),
            style = Sideline.type.label.copy(
                color = if (player.isOnAir()) colors.onAir else LocalMutedInk.current,
                textAlign = TextAlign.Center,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        RoundButton(Icons.Car, "Drive mode", onDrive)
    }
}

/**
 * A broadcast's title as its row words it ("Oklahoma v Michigan", a show's own title), with no score: the player
 * shows none. An episode's, and any until the page's record comes, as the player was given it.
 */
internal fun playerTitle(player: NowPlaying, details: PlayerDetails?): String? = when (details) {
    is PlayerDetails.Broadcast -> rowNames(details.row.withoutScores()).text
    is PlayerDetails.Episode, null -> player.item?.title
}

/** The line under the title: a game's sport as its row names it ("Women's basketball"), a show's school, or an episode's show and date. */
internal fun playerSubtitle(player: NowPlaying, details: PlayerDetails?): String? = when (details) {
    is PlayerDetails.Episode -> listOfNotNull(player.item?.subtitle, replayDate(details.publishedAt))
        .takeIf { it.isNotEmpty() }
        ?.joinToString(" · ")

    is PlayerDetails.Broadcast -> if (details.row.away != null) details.row.genderedSport?.label else details.row.home.name

    null -> player.item?.subtitle
}

@Composable
private fun MetadataRow(
    title: String?,
    subtitle: String?,
    school: School?,
    starred: Set<String>,
    onStar: (School) -> Unit,
) {
    val colors = Sideline.colors
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            title?.let {
                BasicText(
                    it,
                    style = Sideline.type.heading.copy(color = colors.ink),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            subtitle?.takeIf { it.isNotEmpty() }?.let {
                BasicText(
                    it,
                    style = Sideline.type.label.copy(color = LocalMutedInk.current),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        if (school != null) {
            Spacer(Modifier.width(6.dp))
            StarButton(
                starred = school.id in starred,
                name = school.name,
                onClick = { onStar(school) },
            )
        }
    }
}

@Composable
private fun TransportRow(
    player: NowPlaying,
    action: MainAction,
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
            behindLive = player.isBehindLive() && action != MainAction.Retry,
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
            Spacer(Modifier.size(48.dp))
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
            Spacer(Modifier.size(48.dp))
        }
        StopIconButton(onStop)
    }
}

@Composable
private fun OuterLeftTransportSlot(
    isLive: Boolean,
    onAir: Boolean,
    behindLive: Boolean,
    onGoToLive: () -> Unit,
) {
    val colors = Sideline.colors
    when {
        !isLive -> Spacer(Modifier.size(48.dp))

        behindLive -> Box(
            Modifier
                .size(48.dp)
                .roundClickable(onGoToLive)
                .semantics { contentDescription = "Jump to live" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(colors.onAir.copy(alpha = 0.16f))
                    .border(1.dp, colors.onAir.copy(alpha = 0.5f), CircleShape)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            ) {
                BasicText("LIVE", style = Sideline.type.caption.copy(color = colors.onAir))
            }
        }

        else -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(if (onAir) colors.onAir else colors.track, CircleShape),
            )
        }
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
            .size(48.dp)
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
        Modifier.size(48.dp).roundClickable(onStop),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Stop, Sideline.colors.ink, Modifier.size(17.dp), contentDescription = "Stop")
    }
}

@Composable
private fun UtilitySubRow(
    behindLive: Boolean,
    loadedShow: PodcastShow?,
    onGoToLive: () -> Unit,
    onShow: (String) -> Unit,
) {
    val colors = Sideline.colors
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            behindLive -> Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(colors.onAir.copy(alpha = 0.16f))
                    .border(1.dp, colors.onAir.copy(alpha = 0.48f), CircleShape)
                    .roundClickable(onGoToLive)
                    .padding(horizontal = 13.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).background(colors.onAir, CircleShape))
                BasicText("Jump to live", style = Sideline.type.small.copy(color = colors.ink))
            }

            loadedShow != null -> Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .ringed(colors.panel)
                    .roundClickable { onShow(loadedShow.id) }
                    .padding(horizontal = 13.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    loadedShow.episodesText(),
                    style = Sideline.type.small.copy(color = colors.ink),
                )
                Icon(Icons.ChevronRight, colors.secondary, Modifier.size(16.dp))
            }
        }
    }
}
