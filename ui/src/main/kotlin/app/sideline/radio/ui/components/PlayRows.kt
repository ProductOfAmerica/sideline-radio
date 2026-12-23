package app.sideline.radio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.HeardSoFar
import app.sideline.radio.data.PodcastEpisode
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.addressesOnTheWay
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.replayDate

// Rows that end in the ring play button. Only the ring of the loaded item is a button of its own, which pauses it or
// plays it on; any other ring is drawn only, so a tap on it is a tap on its row.

/** The corner of an episode's artwork in a row: kit.js's art(file, 40). */
internal val ROW_ART_CORNER = 8.dp

/**
 * A flat row ending in the ring play button: [lead], [title] over [line] (up to [lineLines]), and [below] under them. A tap on the row calls
 * [onTap] (none: the row is not a tap target), said to screen readers as [clickLabel]. While the row's item is [playing]
 * the ring shows pause in green and a tap on it calls [onPause]; while it is [loaded] and stopped, a tap on the ring
 * calls [onPlayLoaded]. [ring] false leaves the end empty, for an item with
 * nothing to play. [instead] takes the ring's place, as while a list is edited.
 */
@Composable
fun PlayRow(
    title: AnnotatedString?,
    line: String?,
    playing: Boolean,
    onTap: (() -> Unit)?,
    onPause: () -> Unit,
    loaded: Boolean,
    onPlayLoaded: () -> Unit,
    modifier: Modifier = Modifier,
    lead: (@Composable () -> Unit)? = null,
    clickLabel: String? = null,
    ring: Boolean = true,
    instead: (@Composable () -> Unit)? = null,
    lineLines: Int = 1,
    below: @Composable () -> Unit = {},
) {
    val end: @Composable () -> Unit = instead ?: { if (ring) PlayRing(playing, loaded, onPause, onPlayLoaded) }
    ListRow(modifier = modifier, onClick = onTap, clickLabel = clickLabel, lead = lead, end = end) {
        RowTexts(title, line, lineLines = lineLines, below = below)
    }
}

/**
 * An episode as kit.js's episode() draws one: its artwork (else its [show]'s) when [withArt], title, show and date written
 * from [today], and the ring, which pauses it while it is [playing] ([onPause]). A tap on the row calls [onPlay]; an
 * episode with no stream is not a tap target and has no ring. [show] is null when the list of shows does not have it, or
 * on the show's own page, which passes [withArt] false as its artwork is above. The row says what was heard of the episode
 * ([LocalHeard]). [loaded] is whether the player has this episode, which a tap on the row opens the player for, so only
 * a tap on any other is felt as playback starting; the ring of the loaded one plays it on ([onPlayLoaded]).
 */
@Composable
fun EpisodeRow(
    episode: PodcastEpisode,
    show: PodcastShow?,
    today: ListenerDay,
    playing: Boolean,
    loaded: Boolean,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onPlayLoaded: () -> Unit,
    withArt: Boolean = true,
) {
    val playable = episode.streamUrl != null
    remember(episode) { episode.addressesOnTheWay() }.forEach { address -> RowAddress(address) }
    val line = remember(show?.title, episode.publishedAt, today) {
        listOfNotNull(show?.title, replayDate(episode.publishedAt, today.date, today.zone)).joinToString(" · ")
    }
    val feltPlay = hapticClick({ tapHaptic(if (loaded) RowTap.OpenPlayer else RowTap.Play) }, onPlay)
    val heard = LocalHeard.current[episode.id]
    PlayRow(
        title = episode.title?.let(::AnnotatedString),
        line = heardLine(line, heard),
        playing = playing,
        onTap = if (playable) feltPlay else null,
        onPause = onPause,
        loaded = loaded,
        onPlayLoaded = onPlayLoaded,
        lead = if (withArt) ({ Artwork(episode.artworkUrl ?: show?.artworkUrl, size = ROW_ART, corner = ROW_ART_CORNER) }) else null,
        clickLabel = RowTap.Play.label,
        ring = playable,
        lineLines = heardLineLimit(heard),
        below = { (heard as? HeardSoFar.Part)?.let { ProgressLine(it.fraction) } },
    )
}

/**
 * A row's ring: while its item is [playing], a button that calls [onPause]; while it is [loaded] and stopped, a button
 * that calls [onPlayLoaded]; otherwise drawn only, as its row's.
 */
@Composable
internal fun PlayRing(playing: Boolean, loaded: Boolean, onPause: () -> Unit, onPlayLoaded: () -> Unit) {
    when {
        playing -> RingPlayButton(playing = true, onClick = onPause)
        loaded -> RingPlayButton(playing = false, onClick = onPlayLoaded)
        else -> RingPlay(playing = false)
    }
}
