package app.sideline.radio.ui.player

import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.School
import app.sideline.radio.data.withoutScores
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.replayDate
import app.sideline.radio.ui.components.CrewOption
import app.sideline.radio.ui.components.CrewSwitch
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.IconButton
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.StarButton
import app.sideline.radio.ui.components.TOUCH_TARGET
import app.sideline.radio.ui.components.ringed
import app.sideline.radio.ui.components.roundClickable
import app.sideline.radio.ui.components.rowNames
import app.sideline.radio.ui.theme.Sideline
import kotlin.time.Duration

/** What the utility row under the transport offers: one of these, or no row. */
internal sealed interface UtilityOffer {
    /** Back to the live edge, for a live broadcast heard behind it. */
    data object JumpToLive : UtilityOffer

    /** The page of [show], the loaded episode's. */
    data class ShowLink(val show: PodcastShow) : UtilityOffer
}

/**
 * What sits under the stage: the switch between [crews] when it holds them, an episode's or a show's title with its
 * star (a game's teams are in the hero), the timeline and the transport.
 */
@Composable
internal fun PlayerControls(
    player: NowPlaying,
    shown: PlayerPageState.Loaded?,
    crews: List<CrewOption>,
    onChooseCrew: (String) -> Unit,
    position: Duration,
    starred: Set<String>,
    onStar: (School) -> Unit,
    onStop: () -> Unit,
    onPlayPause: () -> Unit,
    onRetry: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onSeek: (Duration) -> Unit,
    onGoToLive: () -> Unit,
    onShow: (String) -> Unit,
) {
    val action = player.mainAction()
    val loadedShow = ((shown?.details as? PlayerDetails.Episode)?.show?.show as? Load.Loaded)?.value
    val offer = when {
        player.isBehindLive() && action != MainAction.Retry -> UtilityOffer.JumpToLive
        loadedShow != null -> UtilityOffer.ShowLink(loadedShow)
        else -> null
    }
    Column(Modifier.fillMaxWidth()) {
        if (crewsInSwitch(crews)) CrewSwitch(crews, selected = player.id, onChoose = onChooseCrew, modifier = Modifier.padding(horizontal = 16.dp))
        if (!shown.isGame()) {
            MetadataRow(
                title = playerTitle(player, shown?.details),
                subtitle = playerSubtitle(player, shown?.details),
                school = activeSchool(shown?.details, player.id),
                starred = starred,
                onStar = onStar,
            )
        }

        TimelineSlot(
            player = player,
            action = action,
            position = position,
            onSeek = onSeek,
            onGoToLive = onGoToLive,
        )

        TransportRow(
            player = player,
            action = action,
            jumpToLive = offer == UtilityOffer.JumpToLive,
            onSeekBack = onSeekBack,
            onPlayPause = onPlayPause,
            onRetry = onRetry,
            onSeekForward = onSeekForward,
            onGoToLive = onGoToLive,
            onStop = onStop,
        )

        if (offer != null) UtilitySubRow(offer, onGoToLive = onGoToLive, onShow = onShow)
    }
}

/** kit.css's .pbar: the close chevron, the status centered (in on-air green while on air), and drive mode. */
@Composable
internal fun TopBar(player: NowPlaying, onClose: () -> Unit, onDrive: () -> Unit) {
    val colors = Sideline.colors
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Icons.ChevronDown, "Close", onClose, size = 24.dp)
        // Empty while a replay or an episode simply plays; the buttons keep the bar's height.
        BasicText(
            player.statusLine().orEmpty(),
            style = Sideline.type.status.copy(
                color = if (player.isOnAir()) colors.onAir else LocalMutedInk.current,
                textAlign = TextAlign.Center,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        IconButton(Icons.Car, "Drive mode", onDrive, size = 24.dp)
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
    is PlayerDetails.Episode -> listOfNotNull(player.item?.subtitle, replayDate(details.publishedAt, details.today.date, details.today.zone))
        .takeIf { it.isNotEmpty() }
        ?.joinToString(" · ")

    is PlayerDetails.Broadcast -> if (details.row.away != null) details.row.genderedSport?.label else details.row.home.name

    null -> player.item?.subtitle
}

/** Whether the page shows a game of two teams, whose hero names them. */
private fun PlayerPageState.Loaded?.isGame(): Boolean = (this?.details as? PlayerDetails.Broadcast)?.row?.away != null

/** kit.css's .meta: an episode's or a show's [title] over its [subtitle], and the star of its [school] at the end. */
@Composable
private fun MetadataRow(
    title: String?,
    subtitle: String?,
    school: School?,
    starred: Set<String>,
    onStar: (School) -> Unit,
) {
    val colors = Sideline.colors
    // The star's 48 dp target reaches 14 dp past its icon, so its icon lines up with the timeline's end.
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 10.dp, top = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            title?.let {
                BasicText(
                    it,
                    style = Sideline.type.heading.copy(color = colors.ink, letterSpacing = (-0.2).sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            subtitle?.takeIf { it.isNotEmpty() }?.let {
                BasicText(
                    it,
                    style = Sideline.type.small.copy(color = LocalMutedInk.current, fontSize = 13.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (school != null) StarButton(starred = school.id in starred, name = school.name, onClick = { onStar(school) })
    }
}

@Composable
private fun UtilitySubRow(
    offer: UtilityOffer,
    onGoToLive: () -> Unit,
    onShow: (String) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (offer) {
            UtilityOffer.JumpToLive -> JumpToLivePill(onGoToLive)
            is UtilityOffer.ShowLink -> ShowLinkPill(offer.show, onShow)
        }
    }
}

@Composable
private fun JumpToLivePill(onGoToLive: () -> Unit) {
    val colors = Sideline.colors
    Row(
        Modifier
            .heightIn(min = TOUCH_TARGET)
            .liveOutline(colors.onAir)
            .roundClickable(onGoToLive)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(colors.onAir, CircleShape))
        BasicText("Jump to live", style = Sideline.type.small.copy(color = colors.ink))
    }
}

@Composable
private fun ShowLinkPill(show: PodcastShow, onShow: (String) -> Unit) {
    val colors = Sideline.colors
    Row(
        Modifier
            .heightIn(min = TOUCH_TARGET)
            .ringed(colors.panel)
            .roundClickable { onShow(show.id) }
            .padding(horizontal = 13.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(show.episodesText(), style = Sideline.type.small.copy(color = colors.ink))
        Icon(Icons.ChevronRight, colors.secondary, Modifier.size(16.dp))
    }
}
