package app.sideline.radio.ui.teams

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.ByStatus
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.Side
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.ChipFilterLine
import app.sideline.radio.ui.components.ChipRow
import app.sideline.radio.ui.components.Feed
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.MatchupLockup
import app.sideline.radio.ui.components.OutlineButton
import app.sideline.radio.ui.components.PlayerIds
import app.sideline.radio.ui.components.PrimaryDisc
import app.sideline.radio.ui.components.PublishStatusStrip
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.RetryLine
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.broadcastRows
import app.sideline.radio.ui.components.endsAboveChrome
import app.sideline.radio.ui.components.hapticClick
import app.sideline.radio.ui.components.isPlaying
import app.sideline.radio.ui.components.listenHaptic
import app.sideline.radio.ui.components.lockupMiddle
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.rememberFeed
import app.sideline.radio.ui.components.schoolWash
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.components.wideWindow
import app.sideline.radio.ui.theme.Sideline
import okhttp3.HttpUrl

private const val FAILURE = "failure"

/** kit.js's chips(): 22 dp under what is over them. */
private val CHIPS_TOP = 22.dp

/** The featured game's team discs. */
private val LOCKUP_DISC = 60.dp

/** The widest the featured game is drawn, in a wide window. */
private val LOCKUP_WIDEST = 560.dp

/** The white disc beside the website, which plays the featured game or pauses it. */
private val ACTION_DISC = 52.dp

/**
 * A school's page, or a national show's, on a wash of the school's [color] (none, no wash). Its header holds the logo, the
 * name, whether it is on air, the website and the one white disc, which plays the featured game, or pauses it while it is the
 * one playing; a featured game, drawn as its lockup, is in the lists under it no more. [player] says what the player has:
 * what the disc and the rings pause, and what a tap on a row opens the player for.
 */
@Composable
fun TeamScreen(
    name: String,
    logoUrl: String?,
    color: ArgbColor?,
    page: SchoolPage,
    player: PlayerIds,
    rows: RowActions,
    onListen: (Matchup) -> Unit,
    onPause: () -> Unit,
    onBack: () -> Unit,
    onStar: () -> Unit,
    onWebsite: (String) -> Unit,
    onChip: (Chip?) -> Unit,
    onRetry: () -> Unit,
    onRefresh: suspend () -> Unit,
) {
    val colors = Sideline.colors
    val screenWash = color?.let(::schoolWash) ?: Wash.None
    val washed = screenWash != Wash.None
    // Remembered as the compiler remembers a lambda written inline: a new one each composition would redraw the page.
    val readWash = remember(screenWash) { { screenWash } }
    val wash = remember(readWash) { Modifier.wash(wash = readWash) }
    if (washed) PublishStatusStrip(readWash)

    CompositionLocalProvider(LocalMutedInk provides if (washed) colors.mutedOnWash else colors.secondary) {
        Box(Modifier.fillMaxSize()) {
            // Below the status bar, where its page paints the wash's top color.
            Spacer(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).then(wash))
            val padding = screenPadding()
            val feed = rememberFeed(padding)
            val wide = wideWindow()
            PullToRefresh(onRefresh, Modifier.fillMaxSize()) {
                Feed(feed, Modifier.fillMaxSize().endsAboveChrome(), padding) {
                    headItems(wide, head = { inLine -> Head(name, logoUrl, page, inLine) }) { head -> TopBar(name, page, onBack, onStar, head) }
                    when (page) {
                        SchoolPage.Reading -> Unit
                        is SchoolPage.Shown -> todayRows(page, TodayPart(player, rows, onListen, onPause, onWebsite, onChip, onRetry))
                    }
                }
            }
        }
    }
}

/** What Today's part of the page needs besides the page: what the player has, and what a tap does. */
private data class TodayPart(
    val player: PlayerIds,
    val rows: RowActions,
    val onListen: (Matchup) -> Unit,
    val onPause: () -> Unit,
    val onWebsite: (String) -> Unit,
    val onChip: (Chip?) -> Unit,
    val onRetry: () -> Unit,
)

private fun LazyListScope.todayRows(page: SchoolPage.Shown, part: TodayPart) {
    when (val today = page.today) {
        // The status line says it is loading.
        Load.Loading -> Unit

        is Load.Failed -> item(key = "failure", contentType = FAILURE) { RetryLine(today.reason, part.onRetry) }

        is Load.Loaded -> loadedTodayRows(page, today.value, part)
    }
}

private fun LazyListScope.loadedTodayRows(page: SchoolPage.Shown, value: SchoolToday, part: TodayPart) {
    val featured = page.featured()
    if (value.website != null || featured != null) {
        item(key = "actions", contentType = "actions") { Actions(value.website, featured, player = part.player, onListen = part.onListen, onPause = part.onPause, onWebsite = part.onWebsite) }
    }
    val away = featured?.away
    if (featured != null && away != null) item(key = "featured", contentType = "featured") { Featured(featured, away, page.day) }
    if (value.chips.isNotEmpty()) item(key = "chips", contentType = "chips") { ChipRow(value.chips, page.chip, part.onChip, Modifier.padding(top = CHIPS_TOP)) }
    page.chip?.let { chip -> item(key = "filter", contentType = "filter") { ChipFilterLine(chip, onClear = { part.onChip(null) }, Modifier.padding(top = 14.dp)) } }
    refreshNotice(page.lastRefresh)
    broadcastLists(withoutFeatured(value.lists, featured), page.day, part)
    // Days away, so its row says which, as Upcoming's do.
    broadcastRows(label = "Next game", rows = listOfNotNull(page.nextGame), player = part.player, actions = part.rows, today = page.day, withDay = true)
    replays(page, part)
}

/** Today's lists, the featured game left out of them ([withoutFeatured]). */
private fun LazyListScope.broadcastLists(lists: ByStatus, day: ListenerDay, part: TodayPart) {
    broadcastRows(label = "On air", rows = lists.onAir, player = part.player, actions = part.rows, today = day)
    broadcastRows(label = "Later today", rows = lists.later, player = part.player, actions = part.rows, today = day)
    broadcastRows(label = "Finished", rows = lists.finished, player = part.player, actions = part.rows, today = day)
}

/** [page]'s replays, dated from its day. */
private fun LazyListScope.replays(page: SchoolPage.Shown, part: TodayPart) {
    when (val replays = page.replays) {
        Load.Loading -> message(key = "replays-loading", text = "Loading replays")

        is Load.Failed -> {
            item(key = "label-Replays", contentType = "label") { SectionLabel("Replays") }
            item(key = "replays-failure", contentType = FAILURE) { RetryLine(replays.reason, part.onRetry) }
        }

        is Load.Loaded ->
            if (replays.value.isEmpty()) {
                message(key = "no-replays", text = "No replays yet")
            } else {
                broadcastRows(label = "Replays", rows = replays.value, player = part.player, actions = part.rows, today = page.day)
            }
    }
}

/**
 * The school's website, an outline pill that opens in the browser as the game sheet's links do, and the white disc: it
 * plays [featured] (or says when it starts), opening the player too when [player] has it loaded, and pauses it while it plays.
 */
@Composable
private fun Actions(
    website: HttpUrl?,
    featured: Matchup?,
    player: PlayerIds,
    onListen: (Matchup) -> Unit,
    onPause: () -> Unit,
    onWebsite: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        // Takes what the disc leaves, so that a long address is never pushed off with it.
        Box(Modifier.weight(1f)) {
            website?.let { site -> OutlineButton(site.host, onClick = { onWebsite(site.toString()) }, trailingIcon = Icons.ExternalLink) }
        }
        // isPlaying matches an id against the row and its crews, as isLoadedIn does.
        featured?.let { row ->
            val playing = row.isPlaying(player.pausable)
            val haptic = { listenHaptic(playing) }
            if (playing) {
                PrimaryDisc(Icons.Pause, "Pause ${row.title}", onClick = hapticClick(haptic, onPause), size = ACTION_DISC)
            } else {
                PrimaryDisc(Icons.Play, "Play ${row.title}", onClick = hapticClick(haptic) { onListen(row) }, size = ACTION_DISC)
            }
        }
    }
}

/** The featured game as a lockup on the wash, its days and times written from [day]. */
@Composable
private fun Featured(row: Matchup, away: Side, day: ListenerDay) {
    val middle = remember(row, day) { lockupMiddle(row, day) }
    Box(Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = LOCKUP_WIDEST).padding(start = 20.dp, end = 20.dp, top = 22.dp)) {
        MatchupLockup(row.home, away, middle, LOCKUP_DISC, context = featuredContext(row))
    }
}

private fun SchoolPage.featured(): Matchup? = when (this) {
    SchoolPage.Reading -> null

    is SchoolPage.Shown -> when (val day = today) {
        Load.Loading, is Load.Failed -> null
        is Load.Loaded -> featuredRow(day.value.lists)
    }
}
