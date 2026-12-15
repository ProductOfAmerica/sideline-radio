package app.sideline.radio.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.PodcastEpisode
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.rules.replayDate
import app.sideline.radio.ui.theme.Sideline
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

private val EPISODE_TITLE_STYLE = Sideline.type.label.copy(color = Sideline.colors.ink)
private val EPISODE_SUBTITLE_STYLE = Sideline.type.caption.copy(color = Sideline.colors.secondary)

// The episode row of the spec's frames 5 and 15: Listen's latest episodes, a show page's, and Live's on a quiet day.

/**
 * An episode as the spec's Listen draws one: its artwork (else its [show]'s), title, show and date,
 * and a play button that does what a tap on the row does. [show] is null when the list of shows does
 * not have it.
 */
@Composable
fun EpisodeRow(episode: PodcastEpisode, show: PodcastShow?, onPlay: () -> Unit, today: LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())) {
    val playable = episode.streamUrl != null
    val subtitle = remember(show?.title, episode.publishedAt, today) {
        listOfNotNull(show?.title, replayDate(episode.publishedAt, today)).joinToString(" · ")
    }
    // Set as a broadcast row is, so the two kinds line up on one screen.
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = playable, onClick = onPlay)
            .padding(start = 11.dp, end = if (playable) PLAY_BUTTON_END else 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(episode.artworkUrl ?: show?.artworkUrl, size = 36.dp, corner = 7.dp)
            Column(Modifier.weight(1f).padding(start = 9.dp)) {
                BasicText(episode.title.orEmpty(), style = EPISODE_TITLE_STYLE, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(
                    subtitle,
                    style = EPISODE_SUBTITLE_STYLE,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        if (playable) PlayButton(onPlay) else Spacer(Modifier.size(48.dp))
    }
}
