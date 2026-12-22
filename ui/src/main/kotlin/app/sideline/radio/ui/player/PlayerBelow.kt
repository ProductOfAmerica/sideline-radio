package app.sideline.radio.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.GameDetails
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.CrewOption
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.ListRow
import app.sideline.radio.ui.components.ROW_ART
import app.sideline.radio.ui.components.RetryLine
import app.sideline.radio.ui.components.RingPlay
import app.sideline.radio.ui.components.RowTexts
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.hapticClick
import app.sideline.radio.ui.components.hapticCrewChoice
import app.sideline.radio.ui.follow.FollowButton
import app.sideline.radio.ui.follow.PlayerFollow
import app.sideline.radio.ui.game.Details
import app.sideline.radio.ui.game.hasShownDetails
import app.sideline.radio.ui.theme.Sideline

/** Under the last of what lies below the controls, so it does not end flush with the bottom of the screen. */
private val BELOW_END = 24.dp

/** kit.js's art() at a row's 40 dp: corners a fifth of its side. */
private val SHOW_ART_CORNER = 8.dp

/**
 * What lies under the controls, flat on the field: the [follow] control of the game played, then the [crews] when there
 * are more than the switch holds, then the game's details or the episode's show, from [details]. Nothing while none of
 * them has anything to show, so the page keeps no room for it.
 */
@Composable
internal fun Below(
    crews: List<CrewOption>,
    player: NowPlaying,
    onChooseCrew: (String) -> Unit,
    onPlayPause: () -> Unit,
    details: PlayerDetails?,
    onLink: (String) -> Unit,
    onShow: (String) -> Unit,
    onRetryShow: () -> Unit,
    follow: PlayerFollow?,
) {
    val listed = crews.isNotEmpty() && !crewsInSwitch(crews)
    val game = (details as? PlayerDetails.Broadcast)?.row?.game?.takeIf { it.hasShownDetails(withEvent = false) }
    // Nothing until the lookup answers: only this part of the page waits on it.
    val show = (details as? PlayerDetails.Episode)?.show?.show?.takeIf { it !is Load.Loading }
    val hasDetails = game != null || show != null
    val shown = listed || hasDetails
    if (follow == null && !shown) return
    Column(Modifier.fillMaxWidth().padding(bottom = BELOW_END)) {
        follow?.let { FollowButton(it.offer, it.onTap, Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp)) }
        if (listed) CrewList(crews, selected = player.id, playingId = player.pausableId, listedCrewTap(player, onChooseCrew, onPlayPause))
        game?.let { GameDetailsSection(it, onLink) }
        show?.let { ShowSection(it, onShow, onRetryShow) }
    }
}

/** The line under the show's title in its row: its school, when it has one, then "All 211 episodes" ([episodesText]). */
internal fun PodcastShow.showLine(): String = listOfNotNull(school, episodesText()).joinToString(" · ")

/**
 * kit.js's "Broadcast crews": a row a crew, [selected] the one loaded, in a green pause ring while it plays
 * ([playingId]). One not open yet is dimmed, says when it starts and cannot be chosen.
 */
@Composable
private fun CrewList(options: List<CrewOption>, selected: String?, playingId: String?, onChoose: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        SectionLabel("Broadcast crews")
        options.forEach { option ->
            val open = option is CrewOption.Choosable
            ListRow(
                modifier = Modifier.selectable(selected = option.id == selected, enabled = open, role = Role.RadioButton, onClick = { onChoose(option.id) }),
                end = { if (open) RingPlay(playing = option.id == playingId) },
            ) {
                RowTexts(title = crewTitle(option, open), line = (option as? CrewOption.Unavailable)?.note, titleLines = 1)
            }
        }
    }
}

/** A crew's name, quiet while it cannot be chosen; none for a crew nothing names. */
@Composable
private fun crewTitle(option: CrewOption, open: Boolean): AnnotatedString? {
    val secondary = Sideline.colors.secondary
    return option.label?.let { label -> if (open) AnnotatedString(label) else buildAnnotatedString { withStyle(SpanStyle(color = secondary)) { append(label) } } }
}

/** kit.js's gameDetails(): the label, then the game's details and its links. */
@Composable
private fun GameDetailsSection(game: GameDetails, onLink: (String) -> Unit) {
    Details(game = game, onLink = onLink, heading = "Game details")
}

/** "About the show" over the episode's [show]: one row that opens its page, or why it could not be looked up. */
@Composable
private fun ShowSection(show: Load<PodcastShow>, onShow: (String) -> Unit, onRetry: () -> Unit) {
    SectionLabel("About the show")
    when (show) {
        // Below only passes a lookup that has answered.
        Load.Loading -> Unit

        is Load.Loaded -> ShowRow(show.value, onShow)

        is Load.Failed -> RetryLine(show.reason, onRetry)
    }
}

/** kit.js's chevRow(): the show's art, its title over [showLine], and a chevron. */
@Composable
private fun ShowRow(show: PodcastShow, onShow: (String) -> Unit) {
    ListRow(
        onClick = { onShow(show.id) },
        slim = true,
        lead = { Artwork(url = show.artworkUrl, size = ROW_ART, corner = SHOW_ART_CORNER) },
        end = { Icon(Icons.ChevronRight, Sideline.colors.secondary, Modifier.size(20.dp)) },
    ) {
        RowTexts(title = show.title?.let(::AnnotatedString), line = show.showLine(), titleLines = 1)
    }
}

/** "All 211 episodes", or "All episodes" when the API gives no count. */
private fun PodcastShow.episodesText(): String = episodeCount?.let { "All $it episodes" } ?: "All episodes"

/**
 * A tap on a row of the crew list: the loaded crew's draws a Play or Pause ring and does what that shows
 * ([onPlayPause]); any other crew's chooses it ([onChoose]). The crew switch shows no Play, so it takes [onChoose] alone.
 */
@Composable
private fun listedCrewTap(player: NowPlaying, onChoose: (String) -> Unit, onPlayPause: () -> Unit): (String) -> Unit {
    val choose = hapticCrewChoice(player.id, onChoose)
    val toggle = hapticClick({ player.mainAction().haptic() }, onPlayPause)
    return { id -> if (id == player.id) toggle() else choose(id) }
}
