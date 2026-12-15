package app.sideline.radio.ui.live

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.LatestEpisodes
import app.sideline.radio.lists.LiveDay
import app.sideline.radio.lists.dayLabel
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.dayAndTime
import app.sideline.radio.ui.components.ChipFilterLine
import app.sideline.radio.ui.components.ChipRow
import app.sideline.radio.ui.components.CompactMatchupCard
import app.sideline.radio.ui.components.EpisodeRow
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.PillButton
import app.sideline.radio.ui.components.PreloadImages
import app.sideline.radio.ui.components.PrimaryDisc
import app.sideline.radio.ui.components.PublishStatusStrip
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.ROW_LOGO
import app.sideline.radio.ui.components.RetryCard
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.ScreenHeader
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.SegmentedControl
import app.sideline.radio.ui.components.compactRows
import app.sideline.radio.ui.components.failure
import app.sideline.radio.ui.components.isPlaying
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.panelRows
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.rowMeta
import app.sideline.radio.ui.components.rowStatus
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.components.washColor
import app.sideline.radio.ui.components.withFeedScore
import app.sideline.radio.ui.settings.SettingsButton
import app.sideline.radio.ui.theme.Sideline

/**
 * Live's two lists. On Today, the listener's first game on air, else their next today ([Today.hero]), heads the
 * list as a compact matchup card on a wash of its school's color; [loadedId] is the broadcast the player has
 * loaded, playing or not, which the card's disc then opens the player for.
 */
@Composable
fun LiveScreen(
    state: LiveState,
    playingId: String?,
    loadedId: String?,
    onDay: (LiveDay) -> Unit,
    onChip: (Chip?) -> Unit,
    onOpen: (Matchup) -> Unit,
    onStar: (School) -> Unit,
    onInfo: (Matchup) -> Unit,
    onEdit: () -> Unit,
    onPlayEpisode: (LatestEpisode) -> Unit,
    onRetry: () -> Unit,
    onRetryEpisodes: () -> Unit,
    onRefresh: suspend () -> Unit,
    onSettings: () -> Unit,
) {
    // Past the first screen, the rest of today's logos load quietly so a scroll finds them ready.
    (state.today as? Load.Loaded)?.value?.let { PreloadImages(it.logos, ROW_LOGO, ROW_LOGO) }
    val rows = RowActions(onOpen, onStar, onInfo)
    val colors = Sideline.colors
    val hero = when (state.day) {
        LiveDay.Today -> (state.today as? Load.Loaded)?.value?.hero
        LiveDay.Upcoming -> null
    }
    val top = washColor(hero?.school?.color)
    val washed = top != colors.field
    // Remembered as the compiler remembers a lambda written inline: a new one each composition would redraw the list.
    val readTop = remember(top) { { top } }
    val wash = remember(readTop) { Modifier.wash(top = readTop, field = colors.field) }
    if (washed) PublishStatusStrip(readTop)

    CompositionLocalProvider(LocalMutedInk provides if (washed) colors.mutedOnWash else colors.secondary) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Below the status bar, where the shell paints the wash's top color.
            Spacer(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).then(wash))
            val viewport = maxHeight - WindowInsets.statusBars.asPaddingValues().calculateTopPadding() - LocalBottomChrome.current
            val teamDisc = heroTeamDisc(viewport, LocalDensity.current.fontScale)
            PullToRefresh(onRefresh, Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = screenPadding()) {
                    item(key = "header", contentType = "header") { Header(onSettings) }
                    item(key = "days", contentType = "segment") {
                        SegmentedControl(LiveDay.entries, state.day, ::dayName, onDay, Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp))
                    }
                    hero?.let { row -> item(key = "hero", contentType = "hero") { Hero(row, top, teamDisc, playingId, loadedId, onOpen) } }
                    when (state.day) {
                        LiveDay.Today -> today(state.today, state.scoresCannotConnect, playingId, rows, TodayActions(onChip, onEdit, onPlayEpisode, onRetry, onRetryEpisodes))
                        LiveDay.Upcoming -> upcoming(state.upcoming, playingId, rows, onChip, onRetry)
                    }
                }
            }
        }
    }
}

/**
 * [row] as Live's hero on [wash], saying what its row says, and the white disc that does what a tap on its row
 * does, named for it as the Team page's is. isPlaying matches an id against the row and its crews, as the tap's
 * isLoadedIn does.
 */
@Composable
private fun Hero(row: Matchup, wash: Color, teamDisc: Dp, playingId: String?, loadedId: String?, onOpen: (Matchup) -> Unit) {
    val shown = row.withFeedScore()
    val away = checkNotNull(shown.away) { "Live's hero is a game" }
    val context = remember(row) { rowMeta(row) }
    val listening = row.isPlaying(playingId)
    val status = remember(row, listening) { rowStatus(row, listening, withDay = false) }
    Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp)) {
        CompactMatchupCard(shown, away, wash, context, status, teamDisc) {
            if (row.streamUrl != null) {
                val label = if (row.isPlaying(loadedId)) "Open the player for ${row.title}" else "Play ${row.title}"
                PrimaryDisc(Icons.Play, label, onClick = { onOpen(row) })
            }
        }
    }
}

/** What Today's list does besides its rows: its chips, Edit on my teams, the latest episodes, and Try again. */
private data class TodayActions(
    val onChip: (Chip?) -> Unit,
    val onEdit: () -> Unit,
    val onPlayEpisode: (LatestEpisode) -> Unit,
    val onRetry: () -> Unit,
    val onRetryEpisodes: () -> Unit,
)

private fun LazyListScope.today(today: Load<Today>, scoresCannotConnect: Boolean, playingId: String?, rows: RowActions, actions: TodayActions) {
    when (today) {
        Load.Loading -> message(key = "loading", text = "Loading today's games")

        is Load.Failed -> failure(what = "Could not load today's games", reason = today.reason, onRetry = actions.onRetry)

        is Load.Loaded -> {
            val value = today.value
            chips(value.chips, value.chip, "today", actions.onChip)
            refreshNotice(today.lastRefresh)
            // Beside the failed refresh, as both say what on screen may be out of date.
            if (scoresCannotConnect) message(key = "scores-cannot-connect", text = "Could not connect to live scores. Trying again.")
            val nothingListed = value.mine.isEmpty() && value.onAir.isEmpty() && value.later.isEmpty() && value.finished.isEmpty()
            if (nothingListed) message(key = "empty", text = "Nothing on air right now")
            if (value.mine.isNotEmpty()) item(key = "label-My teams", contentType = "label") { MyTeamsLabel(actions.onEdit) }
            compactRows(null, value.mine, playingId, value.starred, rows)
            compactRows("On air", value.onAir, playingId, value.starred, rows)
            compactRows("Later today", value.later, playingId, value.starred, rows)
            compactRows("Finished", value.finished, playingId, value.starred, rows)
            latestEpisodes(value.latest, actions.onPlayEpisode, actions.onRetryEpisodes)
        }
    }
}

private fun LazyListScope.upcoming(upcoming: Load<Upcoming>, playingId: String?, rows: RowActions, onChip: (Chip?) -> Unit, onRetry: () -> Unit) {
    when (upcoming) {
        Load.Loading -> message(key = "loading", text = "Loading the next 7 days")

        is Load.Failed -> failure(what = "Could not load the next 7 days", reason = upcoming.reason, onRetry = onRetry)

        is Load.Loaded -> {
            val value = upcoming.value
            chips(value.chips, value.chip, "upcoming", onChip)
            refreshNotice(upcoming.lastRefresh)
            val today = value.today
            // When the list is cut, where it stops matters more than what it holds.
            value.listedUntil?.let { message(key = "listed-until", text = "Listed until ${dayAndTime(it, today)}") }
            if (value.mine.isEmpty() && value.days.isEmpty()) message(key = "empty", text = "Nothing scheduled in the next 7 days")
            // Over seven days a start time alone does not say when.
            compactRows("My teams", value.mine, playingId, value.starred, rows, mine = true, withDay = true, today = today)
            value.days.forEach { day -> compactRows(dayLabel(day.date, today), day.rows, playingId, value.starred, rows, today = today) }
        }
    }
}

/** The chips of a [list], and the line saying what the chosen one keeps. */
private fun LazyListScope.chips(chips: List<Chip>, chosen: Chip?, list: String, onChip: (Chip?) -> Unit) {
    // Each list its own row, so each keeps its own scroll.
    if (chips.isNotEmpty()) item(key = "chips-$list", contentType = "chips") { ChipRow(chips, chosen, onChip, Modifier.padding(top = 8.dp)) }
    chosen?.let { chip -> item(key = "filter", contentType = "filter") { ChipFilterLine(chip, onClear = { onChip(null) }, Modifier.padding(top = 8.dp)) } }
}

/** Under the lists while nothing is on air: a few of the newest episodes, each playing on a tap. */
private fun LazyListScope.latestEpisodes(latest: LatestEpisodes, onPlay: (LatestEpisode) -> Unit, onRetry: () -> Unit) {
    when (latest) {
        LatestEpisodes.SomethingOnAir -> Unit

        is LatestEpisodes.NothingOnAir -> when (val episodes = latest.episodes) {
            // Asked for once today's own answer is in; nothing shows until they arrive.
            Load.Loading -> Unit

            is Load.Failed -> {
                item(key = "label-Latest episodes", contentType = "label") { SectionLabel("Latest episodes") }
                item(key = "episodes-failure", contentType = "failure") { RetryCard(episodes.reason, onRetry, Modifier.padding(horizontal = 12.dp)) }
            }

            is Load.Loaded -> if (episodes.value.isNotEmpty()) {
                item(key = "label-Latest episodes", contentType = "label") { SectionLabel("Latest episodes") }
                panelRows(episodes.value, key = { it.episode.id }, contentType = { "episode-row" }) { newest -> EpisodeRow(newest.episode, newest.show, onPlay = { onPlay(newest) }, today = latest.today) }
            }
        }
    }
}

@Composable
private fun Header(onSettings: () -> Unit) {
    // The header's 8 dp and these 8 put the button 16 dp from the edge, as the spec draws it.
    ScreenHeader("Live", action = { SettingsButton(onSettings, Modifier.padding(end = 8.dp)) })
}

/** "My teams" with the small star, and Edit, which opens Search, where teams are starred. */
@Composable
private fun MyTeamsLabel(onEdit: () -> Unit) {
    val muted = LocalMutedInk.current
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Star, muted, Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        BasicText("My teams", style = Sideline.type.label.copy(color = muted), modifier = Modifier.weight(1f))
        PillButton("Edit", onEdit)
    }
}

private fun dayName(day: LiveDay): String = when (day) {
    LiveDay.Today -> "Today"
    LiveDay.Upcoming -> "Upcoming"
}
