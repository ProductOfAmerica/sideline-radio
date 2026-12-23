package app.sideline.radio.ui.listen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Listened
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.ChevronRow
import app.sideline.radio.ui.components.ChipFilterLine
import app.sideline.radio.ui.components.ChipRow
import app.sideline.radio.ui.components.EpisodeRow
import app.sideline.radio.ui.components.Feed
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.PlayerIds
import app.sideline.radio.ui.components.PublishStatusStrip
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.ScreenHeader
import app.sideline.radio.ui.components.ScrollToTopWhenAsked
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.SegmentedControl
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.broadcastRows
import app.sideline.radio.ui.components.endsAboveChrome
import app.sideline.radio.ui.components.failure
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.rememberFeed
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.schoolWash
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.components.wideWindow
import app.sideline.radio.ui.settings.SettingsButton
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.flow.Flow

private const val LOADING_KEY = "loading"
private const val EMPTY_KEY = "empty"
private const val LOADING_REPLAYS = "Loading the replays"
private const val REPLAYS_FAILED = "Could not load the replays"

/** kit.js's seg: 8 dp under the title, 18 under the continue-listening rows. */
private val SWITCH_TOP = 8.dp
private val SWITCH_BELOW_ROWS = 18.dp

/** kit.js's chips(...,'margin-top:14px'), and the gap its replay rows follow. */
private val CHIPS_TOP = 14.dp
private val CHIPS_BELOW = 10.dp

/**
 * The Listen tab: what was left unfinished, then replays across all schools or the latest episodes across all shows, on a
 * wash of the color of the newest item in [continueCard] (none when there is none or its record has no color).
 * [player] says what the player has: the item whose ring pauses it, and the one a tap opens the player for.
 */
@Composable
fun ListenScreen(
    state: ListenState,
    asked: Flow<Unit>,
    continueCard: ContinueCard,
    player: PlayerIds,
    actions: ListenActions,
) {
    val colors = Sideline.colors
    val screenWash = continueCard.resumeColor()?.let(::schoolWash) ?: Wash.None
    val washed = screenWash != Wash.None
    // Remembered as the compiler remembers a lambda written inline: a new one each composition would redraw the page.
    val readWash = remember(screenWash) { { screenWash } }
    val wash = remember(readWash) { Modifier.wash(wash = readWash) }
    if (washed) PublishStatusStrip(readWash)

    CompositionLocalProvider(LocalMutedInk provides if (washed) colors.mutedOnWash else colors.secondary) {
        Box(Modifier.fillMaxSize()) {
            // From the top of the screen, as its page paints the same behind the status bar.
            Spacer(Modifier.fillMaxSize().then(wash))
            val padding = screenPadding()
            val feed = rememberFeed(padding)
            ScrollToTopWhenAsked(asked, feed)
            val wide = wideWindow()
            val lists: @Composable (Modifier) -> Unit = { modifier -> SegmentedControl(ListenList.entries, state.list, ::listName, actions.onList, modifier) }
            PullToRefresh(actions.onRefresh, Modifier.fillMaxSize()) {
                Feed(feed, Modifier.fillMaxSize().endsAboveChrome(), padding) {
                    item(key = "header", contentType = "header") {
                        ScreenHeader("Listen", action = { SettingsButton(actions.onSettings) }, beside = if (wide) ({ lists(Modifier) }) else null)
                    }
                    item(key = "continue-listening", contentType = "continue-listening") {
                        ContinueListening(card = continueCard, player = player, onOpen = actions.onResume, rows = actions.rows, onDismissReset = actions.onDismissReset)
                    }
                    // Empty in a wide window, whose header's line holds it.
                    item(key = "lists", contentType = "segment") {
                        val top = if (continueCard.hasRows()) SWITCH_BELOW_ROWS else SWITCH_TOP
                        if (!wide) lists(Modifier.padding(start = 16.dp, end = 16.dp, top = top))
                    }
                    when (state.list) {
                        ListenList.Replays -> replays(state.replays, player, actions, state.today)
                        ListenList.Podcasts -> podcasts(state.podcasts, player, actions, state.today)
                    }
                }
            }
        }
    }
}

/**
 * What a tap on Listen does: switch lists, choose a chip, tap a replay row ([rows]), resume an unfinished item, pause what
 * plays, dismiss the reset notice, load older replays, play an episode, open All shows, try again, refresh, open Settings.
 */
data class ListenActions(
    val onList: (ListenList) -> Unit,
    val onChip: (Chip?) -> Unit,
    val rows: RowActions,
    val onResume: (Listened) -> Unit,
    val onPause: () -> Unit,
    val onDismissReset: () -> Unit,
    val onOlder: () -> Unit,
    val onPlayEpisode: (LatestEpisode) -> Unit,
    val onAllShows: () -> Unit,
    val onRetry: () -> Unit,
    val onRefresh: suspend () -> Unit,
    val onSettings: () -> Unit,
)

private fun LazyListScope.replays(replays: Load<Replays>, player: PlayerIds, actions: ListenActions, today: ListenerDay) {
    when (replays) {
        Load.Loading -> message(key = LOADING_KEY, text = LOADING_REPLAYS)
        is Load.Failed -> failure(what = REPLAYS_FAILED, reason = replays.reason, onRetry = actions.onRetry)
        is Load.Loaded -> loadedReplays(replays.value, player, actions, today)
    }
}

private fun LazyListScope.loadedReplays(value: Replays, player: PlayerIds, actions: ListenActions, today: ListenerDay) {
    if (value.chips.isNotEmpty()) item(key = "chips-replays", contentType = "chips") { ChipRow(value.chips, value.chip, actions.onChip, Modifier.padding(top = CHIPS_TOP)) }
    value.chip?.let { chip -> item(key = "filter", contentType = "filter") { ChipFilterLine(chip, onClear = { actions.onChip(null) }, Modifier.padding(top = CHIPS_TOP)) } }
    when (val shown = value.shown) {
        Load.Loading -> message(key = LOADING_KEY, text = LOADING_REPLAYS)
        is Load.Failed -> failure(what = REPLAYS_FAILED, reason = shown.reason, onRetry = actions.onRetry)
        is Load.Loaded -> shownReplays(shown, player, actions, today)
    }
}

private fun LazyListScope.shownReplays(shown: Load.Loaded<ReplayRows>, player: PlayerIds, actions: ListenActions, today: ListenerDay) {
    refreshNotice(shown.lastRefresh)
    val rows = shown.value.rows
    if (rows.isEmpty()) message(key = EMPTY_KEY, text = "No replays right now") else item(key = "replays-gap", contentType = "gap") { Spacer(Modifier.height(CHIPS_BELOW)) }
    broadcastRows(label = null, rows = rows, player = player, actions = actions.rows, today = today)
    loadOlder(shown.value.older, shown.value.refreshing, "Could not load older replays", actions.onOlder)
}

private fun LazyListScope.podcasts(podcasts: Load<List<LatestEpisode>>, player: PlayerIds, actions: ListenActions, today: ListenerDay) {
    when (podcasts) {
        Load.Loading -> message(key = LOADING_KEY, text = "Loading the latest episodes")

        is Load.Failed -> {
            failure(what = "Could not load the latest episodes", reason = podcasts.reason, onRetry = actions.onRetry)
            // Every show is a list of its own, which may load.
            allShows(actions.onAllShows)
        }

        is Load.Loaded -> {
            refreshNotice(podcasts.lastRefresh)
            latestEpisodes(podcasts.value, player, actions, today)
        }
    }
}

private fun LazyListScope.latestEpisodes(episodes: List<LatestEpisode>, player: PlayerIds, actions: ListenActions, today: ListenerDay) {
    if (episodes.isEmpty()) message(key = EMPTY_KEY, text = "No episodes right now") else item(key = "label", contentType = "label") { SectionLabel("Latest episodes") }
    items(episodes, key = { "episode-${it.episode.id}" }, contentType = { "episode-row" }) { latest ->
        EpisodeRow(latest.episode, latest.show, today, playing = latest.episode.id == player.pausable, loaded = latest.episode.id == player.loaded, onPlay = { actions.onPlayEpisode(latest) }, onPause = actions.onPause, onPlayLoaded = actions.rows.onPlayLoaded)
    }
    allShows(actions.onAllShows)
}

private fun LazyListScope.allShows(onAllShows: () -> Unit) {
    item(key = "all-shows", contentType = "all-shows-row") { ChevronRow("All shows", onAllShows) }
}

private fun listName(list: ListenList): String = when (list) {
    ListenList.Replays -> "Replays"
    ListenList.Podcasts -> "Podcasts"
}
