package app.sideline.radio.ui.listen

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.PodcastEpisode
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.replayDate
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.BroadcastRow
import app.sideline.radio.ui.components.ListRow
import app.sideline.radio.ui.components.LogoPair
import app.sideline.radio.ui.components.ROW_ART
import app.sideline.radio.ui.components.RingPlay
import app.sideline.radio.ui.components.RingPlayButton
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.RowTap
import app.sideline.radio.ui.components.RowTexts
import app.sideline.radio.ui.components.ShowLogo
import app.sideline.radio.ui.components.isPlaying
import app.sideline.radio.ui.components.rowLine
import app.sideline.radio.ui.components.rowNames
import app.sideline.radio.ui.components.rowTap

// Listen's and the show page's rows that play at once. The kit's rows draw their ring but leave it to the row's tap; these
// make it a button, so a tap on the ring of what plays pauses it.

/** kit.css's .row logo pair: two 30 dp discs. */
internal val PAIR_LOGO = 30.dp

/** An episode's artwork in a row: kit.js's art(file, 40). */
internal val ART_CORNER = 8.dp

/**
 * A flat row whose end is a play ring. A tap on the row calls [onTap] (none: the row is not a tap target, and its ring only
 * draws), said to screen readers as [clickLabel]. While the row's item is [playing] the ring shows pause in green, and a
 * tap on it calls [onPause]; otherwise a tap on it calls [onTap], as the row does. [ring] false leaves the end empty.
 */
@Composable
internal fun PlayRow(
    title: AnnotatedString?,
    line: String?,
    playing: Boolean,
    onTap: (() -> Unit)?,
    onPause: () -> Unit,
    modifier: Modifier = Modifier,
    lead: (@Composable () -> Unit)? = null,
    clickLabel: String? = null,
    ring: Boolean = true,
    below: @Composable () -> Unit = {},
) {
    ListRow(
        modifier = modifier,
        onClick = onTap,
        clickLabel = clickLabel,
        lead = lead,
        end = { if (ring) PlayRing(playing, onTap, onPause) },
    ) {
        RowTexts(title, line, below = below)
    }
}

/**
 * An episode as kit.js's episode() draws it: its artwork (else its [show]'s) when [withArt], title, its show and date
 * written from [today], and a ring. A show's page passes [withArt] false and no [show], as its artwork is above. A tap on the
 * row calls [onPlay]; an episode with no stream is not a tap target and has no ring.
 */
@Composable
internal fun EpisodeRow(
    episode: PodcastEpisode,
    show: PodcastShow?,
    today: ListenerDay,
    playing: Boolean,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    withArt: Boolean = true,
) {
    val playable = episode.streamUrl != null
    val line = remember(show?.title, episode.publishedAt, today) {
        listOfNotNull(show?.title, replayDate(episode.publishedAt, today.date, today.zone)).joinToString(" · ")
    }
    PlayRow(
        title = episode.title?.let(::AnnotatedString),
        line = line,
        playing = playing,
        onTap = if (playable) onPlay else null,
        onPause = onPause,
        lead = if (withArt) ({ Artwork(episode.artworkUrl ?: show?.artworkUrl, size = ROW_ART, corner = ART_CORNER) }) else null,
        clickLabel = RowTap.Play.label,
        ring = playable,
    )
}

/**
 * Replay rows, keyed by id: a replay's two logos (or its show's school logo), names and line, and a ring that pauses what
 * plays ([playingId]). [loadedId] is what the player has loaded: see [rowTap]. A row that is not a replay is the kit's own.
 */
// Besides its rows, a list takes what its screen's lists share: what plays, the actions, the day.
@Suppress("LongParameterList")
internal fun LazyListScope.replayRows(rows: List<Matchup>, playingId: String?, loadedId: String?, actions: RowActions, onPause: () -> Unit, today: ListenerDay) {
    items(rows, key = Matchup::id, contentType = { "broadcast-row" }) { row ->
        // Read as the row is drawn, as broadcastRows reads it.
        val tap = rowTap(row, loadedId, actions.clock.now())
        val playing = row.isPlaying(playingId)
        val onTap = tap?.let { chosen -> { actions.onTap(row, chosen) } }
        if (row.status is BroadcastStatus.Replay) {
            ReplayRow(row, playing, today, tap, onTap, onPause)
        } else {
            BroadcastRow(row, listening = playing, withDay = false, today = today, tap = tap, onTap = onTap ?: {})
        }
    }
}

@Composable
private fun PlayRing(playing: Boolean, onTap: (() -> Unit)?, onPause: () -> Unit) {
    when {
        playing -> RingPlayButton(playing = true, onClick = onPause)
        onTap != null -> RingPlayButton(playing = false, onClick = onTap)
        else -> RingPlay(playing = false)
    }
}

@Composable
private fun ReplayRow(row: Matchup, playing: Boolean, today: ListenerDay, tap: RowTap?, onTap: (() -> Unit)?, onPause: () -> Unit) {
    val title = remember(row) { rowNames(row, unbreakable = true) }
    val line = remember(row, today) { rowLine(row, today) }
    PlayRow(title, line, playing, onTap, onPause, lead = { ReplayArt(row) }, clickLabel = tap?.label)
}

/** A game's two logos, or a show's school logo. */
@Composable
private fun ReplayArt(row: Matchup) {
    val away = row.away
    if (away != null) LogoPair(home = row.home.logoUrl, away = away.logoUrl, size = PAIR_LOGO) else ShowLogo(row.home.logoUrl, ROW_ART)
}
