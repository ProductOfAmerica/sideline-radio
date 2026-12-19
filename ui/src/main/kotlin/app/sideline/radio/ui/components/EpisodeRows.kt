package app.sideline.radio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.PodcastEpisode
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.replayDate

/**
 * An episode as kit.js's episode() draws one: its artwork (else its [show]'s), title, show and date, and the ring play
 * button, in its playing form while it [playing], and how far into it the listener is ([progress], 0 to 1) when given.
 * A tap on the row calls [onPlay]. [show] is null when the list of shows does not have it. The date is written from
 * [today].
 */
@Composable
fun EpisodeRow(episode: PodcastEpisode, show: PodcastShow?, onPlay: () -> Unit, today: ListenerDay, playing: Boolean = false, progress: Float? = null) {
    val playable = episode.streamUrl != null
    val subtitle = remember(show?.title, episode.publishedAt, today) {
        listOfNotNull(show?.title, replayDate(episode.publishedAt, today.date, today.zone)).joinToString(" · ")
    }
    ListRow(
        onClick = if (playable) onPlay else null,
        clickLabel = RowTap.Play.label,
        lead = { Artwork(episode.artworkUrl ?: show?.artworkUrl, size = ROW_ART, corner = 8.dp) },
        end = { if (playable) RingPlay(playing) },
    ) {
        RowTexts(episode.title?.let(::AnnotatedString), subtitle, below = { progress?.let { ProgressLine(it) } })
    }
}
