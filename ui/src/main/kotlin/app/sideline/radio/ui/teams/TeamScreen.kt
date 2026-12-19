package app.sideline.radio.ui.teams

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.ByStatus
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.Side
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.BackButton
import app.sideline.radio.ui.components.ChipFilterLine
import app.sideline.radio.ui.components.ChipRow
import app.sideline.radio.ui.components.DotLabel
import app.sideline.radio.ui.components.HERO_LOGO
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.LogoDisc
import app.sideline.radio.ui.components.MatchupLockup
import app.sideline.radio.ui.components.OutlineButton
import app.sideline.radio.ui.components.PrimaryDisc
import app.sideline.radio.ui.components.PublishStatusStrip
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.RetryLine
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.StarButton
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.isPlaying
import app.sideline.radio.ui.components.lockupMiddle
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.schoolWash
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.theme.Sideline
import okhttp3.HttpUrl

private const val FAILURE = "failure"

/** kit.css's .teamhead logo and the featured game's team discs. */
private val HEAD_LOGO = 84.dp
private val LOCKUP_DISC = 60.dp

/** The white disc beside the website, which plays the featured game or pauses it. */
private val ACTION_DISC = 52.dp

/**
 * A school's page, or a national show's, on a wash of the school's [color] (none, no wash). Its header holds the logo, the
 * name, whether it is on air, the website and the one white disc, which plays the featured game, or pauses it while it is the
 * one playing; the featured game is in the lists under it no more. [playingId] is the broadcast playing, [loadedId] the one the
 * player has loaded, playing or not, which a tap on its row opens the player for.
 */
// A screen takes what it shows and each thing a tap can do.
@Suppress("LongParameterList")
@Composable
fun TeamScreen(
    name: String,
    logoUrl: String?,
    color: ArgbColor?,
    page: SchoolPage,
    playingId: String?,
    loadedId: String?,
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
            // Below the status bar, where the shell paints the wash's top color.
            Spacer(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).then(wash))
            PullToRefresh(onRefresh, Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = screenPadding()) {
                    item(key = "header", contentType = "header") { TopBar(name, page, onBack, onStar) }
                    item(key = "head", contentType = "head") { Head(name, logoUrl, page) }
                    when (page) {
                        SchoolPage.Reading -> Unit
                        is SchoolPage.Shown -> todayRows(page, TodayPart(loadedId, playingId, rows, onListen, onPause, onWebsite, onChip, onRetry))
                    }
                }
            }
        }
    }
}

/** What Today's part of the page needs besides the page: which broadcast is loaded and which plays, and what a tap does. */
private data class TodayPart(
    val loadedId: String?,
    val playingId: String?,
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
        item(key = "actions", contentType = "actions") { Actions(value.website, featured, part.playingId, part.loadedId, part.onListen, part.onPause, part.onWebsite) }
    }
    val away = featured?.away
    if (featured != null && away != null) item(key = "featured", contentType = "featured") { Featured(featured, away, page.day) }
    if (value.chips.isNotEmpty()) item(key = "chips", contentType = "chips") { ChipRow(value.chips, page.chip, part.onChip, Modifier.padding(top = CHIPS_TOP)) }
    page.chip?.let { chip -> item(key = "filter", contentType = "filter") { ChipFilterLine(chip, onClear = { part.onChip(null) }, Modifier.padding(top = 14.dp)) } }
    refreshNotice(page.lastRefresh)
    broadcastLists(withoutFeatured(value.lists, featured), page.day, part)
    replays(page, part)
}

/** kit.js's chips(): 22 dp under what is over them. */
private val CHIPS_TOP = 22.dp

/** Today's lists, the featured game left out of them ([withoutFeatured]). */
private fun LazyListScope.broadcastLists(lists: ByStatus, day: ListenerDay, part: TodayPart) {
    pausableRows("On air", lists.onAir, part.playingId, part.loadedId, part.rows, day, part.onPause)
    pausableRows("Later today", lists.later, part.playingId, part.loadedId, part.rows, day, part.onPause)
    pausableRows("Finished", lists.finished, part.playingId, part.loadedId, part.rows, day, part.onPause)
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
                item(key = "no-replays", contentType = "label") { SectionLabel("No replays yet") }
            } else {
                pausableRows("Replays", replays.value, part.playingId, part.loadedId, part.rows, page.day, part.onPause)
            }
    }
}

/** kit.css's .top.back: the way back at the left, the school's star at the right. */
@Composable
private fun TopBar(name: String, page: SchoolPage, onBack: () -> Unit, onStar: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 2.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton(onBack)
        Spacer(Modifier.weight(1f))
        when (page) {
            // No star until it can be drawn right; the back button keeps the row's height.
            SchoolPage.Reading -> Unit

            // One call site, so a toggle updates the button rather than replacing it (and its focus).
            is SchoolPage.Shown -> StarButton(page.favorite, name, onStar)
        }
    }
}

/** kit.css's .teamhead: the logo, and beside it the name over what is on air. */
@Composable
private fun Head(name: String, logoUrl: String?, page: SchoolPage) {
    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        LogoDisc(logoUrl, HEAD_LOGO, image = HERO_LOGO)
        Column(Modifier.weight(1f)) {
            BasicText(name, style = Sideline.type.title.copy(color = Sideline.colors.ink), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box(Modifier.padding(top = 6.dp)) { BroadcastsStatus(page) }
        }
    }
}

/**
 * The school's website, an outline pill that opens in the browser as the game sheet's links do, and the white disc: it
 * plays [featured] (or says when it starts), opens the player when [loadedId] is it, and pauses it while [playingId] is it.
 */
@Composable
private fun Actions(
    website: HttpUrl?,
    featured: Matchup?,
    playingId: String?,
    loadedId: String?,
    onListen: (Matchup) -> Unit,
    onPause: () -> Unit,
    onWebsite: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        website?.let { site -> OutlineButton(site.host, onClick = { onWebsite(site.toString()) }, trailingIcon = Icons.ExternalLink) }
        Spacer(Modifier.weight(1f))
        // isPlaying matches an id against the row and its crews, as isLoadedIn does.
        featured?.let { row ->
            when {
                row.isPlaying(playingId) -> PrimaryDisc(Icons.Pause, "Pause ${row.title}", onClick = onPause, size = ACTION_DISC)
                row.isPlaying(loadedId) -> PrimaryDisc(Icons.Play, "Open the player for ${row.title}", onClick = { onListen(row) }, size = ACTION_DISC)
                else -> PrimaryDisc(Icons.Play, "Play ${row.title}", onClick = { onListen(row) }, size = ACTION_DISC)
            }
        }
    }
}

/** The featured game as a lockup on the wash, its days and times written from [day]. */
@Composable
private fun Featured(row: Matchup, away: Side, day: ListenerDay) {
    val middle = remember(row, day) { lockupMiddle(row, day) }
    Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp)) {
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

/** What the status line says, and whether it is drawn as live. */
private data class StatusText(val text: String, val live: Boolean)

@Composable
private fun BroadcastsStatus(page: SchoolPage) {
    val status = when (page) {
        SchoolPage.Reading -> StatusText("Loading broadcasts", live = false)
        is SchoolPage.Shown -> broadcastsStatus(page.today)
    }
    if (status.live) {
        DotLabel(status.text, Sideline.colors.onAir, Sideline.type.state)
    } else {
        BasicText(status.text, style = Sideline.type.status.copy(color = LocalMutedInk.current))
    }
}

private fun broadcastsStatus(today: Load<SchoolToday>): StatusText = when (today) {
    Load.Loading -> StatusText("Loading broadcasts", live = false)
    is Load.Failed -> StatusText("Could not load broadcasts", live = false)
    is Load.Loaded -> statusOf(today.value.day)
}

private fun statusOf(broadcasts: ByStatus): StatusText = when {
    broadcasts.onAir.isNotEmpty() -> StatusText("On air now", live = true)
    broadcasts.later.isNotEmpty() -> StatusText("On air later today", live = false)
    broadcasts.finished.isNotEmpty() -> StatusText("Nothing more on air today", live = false)
    else -> StatusText("Nothing on air today", live = false)
}
