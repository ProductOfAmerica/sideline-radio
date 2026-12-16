package app.sideline.radio.ui.live

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.lists.LiveDay
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.CompactMatchupCard
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.PreloadImages
import app.sideline.radio.ui.components.PrimaryDisc
import app.sideline.radio.ui.components.PublishStatusStrip
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.ROW_LOGO
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.ScreenHeader
import app.sideline.radio.ui.components.SegmentedControl
import app.sideline.radio.ui.components.isPlaying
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
    // Today's list while Today is chosen: its hero heads it.
    val todayShown = when (state.day) {
        LiveDay.Today -> (state.today as? Load.Loaded)?.value
        LiveDay.Upcoming -> null
    }
    val hero = todayShown?.hero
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
                    if (todayShown != null && hero != null) item(key = "hero", contentType = "hero") { Hero(hero, todayShown.today, top, teamDisc, playingId, loadedId, onOpen) }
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
 * does, named for it as the Team page's is, its start written from [today]. isPlaying matches an id against the row and its
 * crews, as the tap's isLoadedIn does.
 */
@Composable
private fun Hero(row: Matchup, today: ListenerDay, wash: Color, teamDisc: Dp, playingId: String?, loadedId: String?, onOpen: (Matchup) -> Unit) {
    val shown = row.withFeedScore()
    val away = checkNotNull(shown.away) { "Live's hero is a game" }
    val context = remember(row) { rowMeta(row) }
    val listening = row.isPlaying(playingId)
    val status = remember(row, listening, today) { rowStatus(row, listening, withDay = false, today) }
    Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp)) {
        CompactMatchupCard(shown, away, wash, context, status, teamDisc) {
            if (row.streamUrl != null) {
                val label = if (row.isPlaying(loadedId)) "Open the player for ${row.title}" else "Play ${row.title}"
                PrimaryDisc(Icons.Play, label, onClick = { onOpen(row) })
            }
        }
    }
}

@Composable
private fun Header(onSettings: () -> Unit) {
    // The header's 8 dp and these 8 put the button 16 dp from the edge, as the spec draws it.
    ScreenHeader("Live", action = { SettingsButton(onSettings, Modifier.padding(end = 8.dp)) })
}

private fun dayName(day: LiveDay): String = when (day) {
    LiveDay.Today -> "Today"
    LiveDay.Upcoming -> "Upcoming"
}
