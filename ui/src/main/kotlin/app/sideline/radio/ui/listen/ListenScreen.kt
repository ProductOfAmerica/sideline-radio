package app.sideline.radio.ui.listen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Listened
import app.sideline.radio.data.Matchup
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.ChipFilterLine
import app.sideline.radio.ui.components.ChipRow
import app.sideline.radio.ui.components.EpisodeRow
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.PublishStatusStrip
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.ScreenHeader
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.SegmentedControl
import app.sideline.radio.ui.components.compactRows
import app.sideline.radio.ui.components.failure
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.panelRows
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.components.washColor
import app.sideline.radio.ui.settings.SettingsButton
import app.sideline.radio.ui.theme.Sideline

private const val LOADING_KEY = "loading"
private const val EMPTY_KEY = "empty"
private const val LOADING_REPLAYS = "Loading the replays"
private const val REPLAYS_FAILED = "Could not load the replays"

/**
 * The Listen tab, spec frames 4 and 5: replays across all schools, and the latest episodes across all shows, on a
 * wash of the color of the newest item in [continueCard] (none when there is none or its record has no color).
 * [loadedId] is the item the player has loaded, which the resume disc opens the player for.
 */
@Composable
fun ListenScreen(
    state: ListenState,
    continueCard: ContinueCard,
    playingId: String?,
    loadedId: String?,
    onList: (ListenList) -> Unit,
    onChip: (Chip?) -> Unit,
    onOpen: (Matchup) -> Unit,
    onInfo: (Matchup) -> Unit,
    onResume: (Listened) -> Unit,
    onDismissReset: () -> Unit,
    onOlder: () -> Unit,
    onPlayEpisode: (LatestEpisode) -> Unit,
    onAllShows: () -> Unit,
    onRetry: () -> Unit,
    onRefresh: suspend () -> Unit,
    onSettings: () -> Unit,
) {
    val colors = Sideline.colors
    val top = washColor(continueCard.resumeColor())
    val washed = top != colors.field
    // Remembered as the compiler remembers a lambda written inline: a new one each composition would redraw the page.
    val readTop = remember(top) { { top } }
    val wash = remember(readTop) { Modifier.wash(top = readTop, field = colors.field) }
    if (washed) PublishStatusStrip(readTop)

    CompositionLocalProvider(LocalMutedInk provides if (washed) colors.mutedOnWash else colors.secondary) {
        Box(Modifier.fillMaxSize()) {
            // Below the status bar, where the shell paints the wash's top color.
            Spacer(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).then(wash))
            PullToRefresh(onRefresh, Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = screenPadding()) {
                    // The header's 8 dp and these 8 put the button 16 dp from the edge, as on Live.
                    item(key = "header", contentType = "header") { ScreenHeader("Listen", action = { SettingsButton(onSettings, Modifier.padding(end = 8.dp)) }) }
                    item(key = "continue-listening", contentType = "continue-listening") { ContinueListening(continueCard, loadedId, onResume, onDismissReset) }
                    item(key = "lists", contentType = "segment") {
                        SegmentedControl(ListenList.entries, state.list, ::listName, onList, Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp))
                    }
                    when (state.list) {
                        ListenList.Replays -> replays(state.replays, playingId, ReplayActions(onChip, RowActions(onOpen, onStar = {}, onInfo), onOlder, onRetry), state.today)
                        ListenList.Podcasts -> podcasts(state.podcasts, onPlayEpisode, onAllShows, onRetry, state.today)
                    }
                }
            }
        }
    }
}

/** What the replay list does: its chips, its rows (a replay row has no star), Load older, and Try again. */
private data class ReplayActions(val onChip: (Chip?) -> Unit, val rows: RowActions, val onOlder: () -> Unit, val onRetry: () -> Unit)

private fun LazyListScope.replays(replays: Load<Replays>, playingId: String?, actions: ReplayActions, today: ListenerDay) {
    when (replays) {
        Load.Loading -> message(key = LOADING_KEY, text = LOADING_REPLAYS)
        is Load.Failed -> failure(what = REPLAYS_FAILED, reason = replays.reason, onRetry = actions.onRetry)
        is Load.Loaded -> loadedReplays(replays.value, playingId, actions, today)
    }
}

private fun LazyListScope.loadedReplays(value: Replays, playingId: String?, actions: ReplayActions, today: ListenerDay) {
    if (value.chips.isNotEmpty()) item(key = "chips-replays", contentType = "chips") { ChipRow(value.chips, value.chip, actions.onChip, Modifier.padding(top = 8.dp)) }
    value.chip?.let { chip -> item(key = "filter", contentType = "filter") { ChipFilterLine(chip, onClear = { actions.onChip(null) }, Modifier.padding(top = 8.dp)) } }
    when (val shown = value.shown) {
        Load.Loading -> message(key = LOADING_KEY, text = LOADING_REPLAYS)
        is Load.Failed -> failure(what = REPLAYS_FAILED, reason = shown.reason, onRetry = actions.onRetry)
        is Load.Loaded -> shownReplays(shown, value.starred, playingId, actions, today)
    }
}

private fun LazyListScope.shownReplays(shown: Load.Loaded<ReplayRows>, starred: Set<String>, playingId: String?, actions: ReplayActions, today: ListenerDay) {
    refreshNotice(shown.lastRefresh)
    val rows = shown.value.rows
    // One panel with no label, as frame 4 draws it, 8 dp under the controls as the spec spaces them.
    if (rows.isEmpty()) message(key = EMPTY_KEY, text = "No replays right now") else item(key = "replays-gap", contentType = "gap") { Spacer(Modifier.height(8.dp)) }
    // A replay row has a play button where a live row has its star and details (CompactRow).
    compactRows(null, rows, playingId, starred, actions.rows, today)
    loadOlder(shown.value.older, shown.value.refreshing, "Could not load older replays", actions.onOlder)
}

private fun LazyListScope.podcasts(podcasts: Load<List<LatestEpisode>>, onPlay: (LatestEpisode) -> Unit, onAllShows: () -> Unit, onRetry: () -> Unit, today: ListenerDay) {
    when (podcasts) {
        Load.Loading -> message(key = LOADING_KEY, text = "Loading the latest episodes")

        is Load.Failed -> failure(what = "Could not load the latest episodes", reason = podcasts.reason, onRetry = onRetry)

        is Load.Loaded -> {
            refreshNotice(podcasts.lastRefresh)
            latestEpisodes(podcasts.value, onPlay, onAllShows, today)
        }
    }
}

private fun LazyListScope.latestEpisodes(episodes: List<LatestEpisode>, onPlay: (LatestEpisode) -> Unit, onAllShows: () -> Unit, today: ListenerDay) {
    if (episodes.isEmpty()) message(key = EMPTY_KEY, text = "No episodes right now") else item(key = "label", contentType = "label") { SectionLabel("Latest episodes") }
    // All shows closes the episodes' panel, as frame 5 draws it.
    panelRows(
        episodes.map(PodcastsRow::Episode) + PodcastsRow.AllShows,
        key = PodcastsRow::key,
        contentType = ::podcastsRowType,
    ) { row ->
        when (row) {
            is PodcastsRow.Episode -> EpisodeRow(row.latest.episode, row.latest.show, onPlay = { onPlay(row.latest) }, today = today)
            PodcastsRow.AllShows -> AllShowsRow(onAllShows)
        }
    }
}

private fun podcastsRowType(row: PodcastsRow): String = when (row) {
    is PodcastsRow.Episode -> "episode-row"
    PodcastsRow.AllShows -> "all-shows-row"
}

/** A row of the Podcasts panel. */
private sealed interface PodcastsRow {
    val key: String

    data class Episode(val latest: LatestEpisode) : PodcastsRow {
        override val key: String get() = "episode-${latest.episode.id}"
    }

    data object AllShows : PodcastsRow {
        override val key: String get() = "all-shows"
    }
}

/** The way to every show: the whole row opens it, the chevron only says so. */
@Composable
private fun AllShowsRow(onClick: () -> Unit) {
    val colors = Sideline.colors
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(start = 12.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText("All shows", style = Sideline.type.label.copy(color = colors.ink), modifier = Modifier.weight(1f))
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(Icons.ChevronRight, colors.ink, Modifier.size(16.dp)) }
    }
}

private fun listName(list: ListenList): String = when (list) {
    ListenList.Replays -> "Replays"
    ListenList.Podcasts -> "Podcasts"
}
