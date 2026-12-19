package app.sideline.radio.ui.teams

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.ByStatus
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.BackButton
import app.sideline.radio.ui.components.ChipFilterLine
import app.sideline.radio.ui.components.ChipRow
import app.sideline.radio.ui.components.HERO_LOGO
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.InsideCircle
import app.sideline.radio.ui.components.ListImage
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.MatchupHeroCard
import app.sideline.radio.ui.components.OutlineButton
import app.sideline.radio.ui.components.PrimaryDisc
import app.sideline.radio.ui.components.PublishStatusStrip
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.RetryLine
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.StarButton
import app.sideline.radio.ui.components.StatusLine
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.broadcastRows
import app.sideline.radio.ui.components.isPlaying
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.ringed
import app.sideline.radio.ui.components.schoolWash
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.components.washColor
import app.sideline.radio.ui.components.withFeedScore
import app.sideline.radio.ui.theme.Sideline
import kotlinx.datetime.TimeZone
import okhttp3.HttpUrl

private const val FAILURE = "failure"

/**
 * A school's page, or a national show's (frame 14), on a wash of the school's [color] (none, no wash).
 * [loadedId] is the broadcast the player has loaded, playing or not, which a tap on its row opens the player for.
 */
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
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Below the status bar, where the shell paints the wash's top color.
            Spacer(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).then(wash))
            val featured = page.featured()
            val viewport = maxHeight - WindowInsets.statusBars.asPaddingValues().calculateTopPadding() - LocalBottomChrome.current
            val logoDisc = heroLogoDisc(viewport, LocalDensity.current.fontScale, hasCard = featured?.away != null)
            PullToRefresh(onRefresh, Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = screenPadding()) {
                    item(key = "header", contentType = "header") { TopBar(name, page, onBack, onStar) }
                    item(key = "hero", contentType = "hero") { Hero(name, logoUrl, logoDisc, page) }
                    when (page) {
                        SchoolPage.Reading -> Unit
                        is SchoolPage.Shown -> todayRows(page, TodayPart(loadedId, playingId, washColor(color), rows, onListen, onWebsite, onChip, onRetry))
                    }
                }
            }
        }
    }
}

/** What Today's part of the page needs besides the page: which broadcast is loaded and which plays, the wash, and what a tap does. */
private data class TodayPart(
    val loadedId: String?,
    val playingId: String?,
    val wash: Color,
    val rows: RowActions,
    val onListen: (Matchup) -> Unit,
    val onWebsite: (String) -> Unit,
    val onChip: (Chip?) -> Unit,
    val onRetry: () -> Unit,
)

private fun LazyListScope.todayRows(page: SchoolPage.Shown, part: TodayPart) {
    when (val today = page.today) {
        // The status line says it is loading.
        Load.Loading -> Unit

        is Load.Failed -> item(key = "failure", contentType = FAILURE) {
            RetryLine(today.reason, part.onRetry, Modifier.padding(top = 16.dp))
        }

        is Load.Loaded -> loadedTodayRows(page, today.value, part)
    }
}

private fun LazyListScope.loadedTodayRows(page: SchoolPage.Shown, value: SchoolToday, part: TodayPart) {
    val featured = page.featured()
    if (value.website != null || featured != null) {
        item(key = "actions", contentType = "actions") { Actions(value.website, featured, part.loadedId, part.wash, page.day.zone, part.onListen, part.onWebsite) }
    }
    if (value.chips.isNotEmpty()) item(key = "chips", contentType = "chips") { ChipRow(value.chips, page.chip, part.onChip, Modifier.padding(top = 10.dp)) }
    page.chip?.let { chip -> item(key = "filter", contentType = "filter") { ChipFilterLine(chip, onClear = { part.onChip(null) }, Modifier.padding(top = 8.dp)) } }
    refreshNotice(page.lastRefresh)
    broadcastRows("On air", value.lists.onAir, playingId = part.playingId, loadedId = part.loadedId, actions = part.rows, today = page.day)
    broadcastRows("Later today", value.lists.later, playingId = part.playingId, loadedId = part.loadedId, actions = part.rows, today = page.day)
    broadcastRows("Finished", value.lists.finished, playingId = part.playingId, loadedId = part.loadedId, actions = part.rows, today = page.day)
    replays(page, playingId = part.playingId, loadedId = part.loadedId, rows = part.rows, onRetry = part.onRetry)
}

/** [page]'s replays, dated from its day. */
private fun LazyListScope.replays(page: SchoolPage.Shown, playingId: String?, loadedId: String?, rows: RowActions, onRetry: () -> Unit) {
    when (val replays = page.replays) {
        Load.Loading -> message(key = "replays-loading", text = "Loading replays")

        is Load.Failed -> {
            item(key = "label-Replays", contentType = "label") { SectionLabel("Replays") }
            item(key = "replays-failure", contentType = FAILURE) { RetryLine(replays.reason, onRetry) }
        }

        is Load.Loaded ->
            if (replays.value.isEmpty()) {
                item(key = "no-replays", contentType = "label") { SectionLabel("No replays yet") }
            } else {
                broadcastRows("Replays", replays.value, playingId, loadedId, rows, page.day)
            }
    }
}

@Composable
private fun TopBar(name: String, page: SchoolPage, onBack: () -> Unit, onStar: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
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

@Composable
private fun Hero(name: String, logoUrl: String?, logoDisc: Dp, page: SchoolPage) {
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(logoDisc).ringed(Sideline.colors.inner), contentAlignment = Alignment.Center) {
            // Unclipped (see Round.kt), so scaled to stay inside the ring, as a row's badge.
            ListImage(logoUrl, HERO_LOGO, HERO_LOGO, Modifier.size(logoDisc * HERO_LOGO.value / LOGO_DISC.value), contentScale = InsideCircle)
        }
        Column(Modifier.padding(start = 16.dp)) {
            BasicText(name, style = Sideline.type.title.copy(color = Sideline.colors.ink), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box(Modifier.padding(top = 4.dp)) { BroadcastsStatus(page) }
        }
    }
}

/**
 * The school's website, which opens in the browser as the game sheet's links do, and the disc that plays
 * [featured], or opens the player when [loadedId] is it, above its matchup card on [wash] when it is a game, its times in [zone].
 */
@Composable
private fun Actions(website: HttpUrl?, featured: Matchup?, loadedId: String?, wash: Color, zone: TimeZone, onListen: (Matchup) -> Unit, onWebsite: (String) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            website?.let { site -> OutlineButton(site.host, onClick = { onWebsite(site.toString()) }) }
            Spacer(Modifier.weight(1f))
            // Plays the featured broadcast (or says when it starts), or opens the player when it is the one loaded, and is
            // named for it. isPlaying matches an id against the row and its crews, as isLoadedIn does.
            featured?.let { row ->
                val label = if (row.isPlaying(loadedId)) "Open the player for ${row.title}" else "Play ${row.title}"
                PrimaryDisc(Icons.Play, label, onClick = { onListen(row) })
            }
        }
        val shown = featured?.withFeedScore()
        val away = shown?.away
        if (shown != null && away != null) {
            Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 16.dp)) {
                MatchupHeroCard(
                    row = shown,
                    away = away,
                    badge = heroBadge(shown),
                    wash = wash,
                    minHeight = 0.dp,
                    embeddedCrews = emptyList(),
                    selectedCrew = null,
                    onChooseCrew = {},
                    zone = zone,
                )
            }
        }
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
    StatusLine(status.text, status.live)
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
