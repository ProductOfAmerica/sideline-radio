package app.sideline.radio.ui.live

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Chip
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.LatestEpisodes
import app.sideline.radio.lists.dayLabel
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.dayAndTime
import app.sideline.radio.ui.components.ChipFilterLine
import app.sideline.radio.ui.components.ChipRow
import app.sideline.radio.ui.components.EpisodeRow
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.PillButton
import app.sideline.radio.ui.components.RetryCard
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.compactRows
import app.sideline.radio.ui.components.failure
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.panelRows
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.theme.Sideline

private const val LOADING_KEY = "loading"

/** What Today's list does besides its rows: its chips, Edit on my teams, the latest episodes, and Try again. */
internal data class TodayActions(
    val onChip: (Chip?) -> Unit,
    val onEdit: () -> Unit,
    val onPlayEpisode: (LatestEpisode) -> Unit,
    val onRetry: () -> Unit,
    val onRetryEpisodes: () -> Unit,
)

internal fun LazyListScope.today(today: Load<Today>, scoresCannotConnect: Boolean, playingId: String?, rows: RowActions, actions: TodayActions) {
    when (today) {
        Load.Loading -> message(key = LOADING_KEY, text = "Loading today's games")
        is Load.Failed -> failure(what = "Could not load today's games", reason = today.reason, onRetry = actions.onRetry)
        is Load.Loaded -> loadedToday(today, scoresCannotConnect, playingId, rows, actions)
    }
}

internal fun LazyListScope.upcoming(upcoming: Load<Upcoming>, playingId: String?, rows: RowActions, onChip: (Chip?) -> Unit, onRetry: () -> Unit) {
    when (upcoming) {
        Load.Loading -> message(key = LOADING_KEY, text = "Loading the next 7 days")
        is Load.Failed -> failure(what = "Could not load the next 7 days", reason = upcoming.reason, onRetry = onRetry)
        is Load.Loaded -> loadedUpcoming(upcoming, playingId, rows, onChip)
    }
}

/** "My teams" with the small star, and Edit, which opens Search, where teams are starred. */
@Composable
internal fun MyTeamsLabel(onEdit: () -> Unit) {
    val muted = LocalMutedInk.current
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Star, muted, Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        BasicText("My teams", style = Sideline.type.label.copy(color = muted), modifier = Modifier.weight(1f))
        PillButton("Edit", onEdit)
    }
}

private fun LazyListScope.loadedToday(today: Load.Loaded<Today>, scoresCannotConnect: Boolean, playingId: String?, rows: RowActions, actions: TodayActions) {
    val value = today.value
    chips(value.chips, value.chip, "today", actions.onChip)
    refreshNotice(today.lastRefresh)
    // Beside the failed refresh, as both say what on screen may be out of date.
    if (scoresCannotConnect) message(key = "scores-cannot-connect", text = "Could not connect to live scores. Trying again.")
    val nothingListed = value.mine.isEmpty() && value.onAir.isEmpty() && value.later.isEmpty() && value.finished.isEmpty()
    if (nothingListed) message(key = "empty", text = "Nothing on air right now")
    if (value.mine.isNotEmpty()) item(key = "label-My teams", contentType = "label") { MyTeamsLabel(actions.onEdit) }
    compactRows(null, value.mine, playingId, value.starred, rows, value.today)
    compactRows("On air", value.onAir, playingId, value.starred, rows, value.today)
    compactRows("Later today", value.later, playingId, value.starred, rows, value.today)
    compactRows("Finished", value.finished, playingId, value.starred, rows, value.today)
    latestEpisodes(value.latest, actions.onPlayEpisode, actions.onRetryEpisodes)
}

private fun LazyListScope.loadedUpcoming(upcoming: Load.Loaded<Upcoming>, playingId: String?, rows: RowActions, onChip: (Chip?) -> Unit) {
    val value = upcoming.value
    chips(value.chips, value.chip, "upcoming", onChip)
    refreshNotice(upcoming.lastRefresh)
    val today = value.today
    // When the list is cut, where it stops matters more than what it holds.
    value.listedUntil?.let { message(key = "listed-until", text = "Listed until ${dayAndTime(it, today.date, today.zone)}") }
    if (value.mine.isEmpty() && value.days.isEmpty()) message(key = "empty", text = "Nothing scheduled in the next 7 days")
    // Over seven days a start time alone does not say when.
    compactRows("My teams", value.mine, playingId, value.starred, rows, mine = true, withDay = true, today = today)
    value.days.forEach { day -> compactRows(dayLabel(date = day.date, today = today.date), day.rows, playingId, value.starred, rows, today = today) }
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
        is LatestEpisodes.NothingOnAir -> newestEpisodeRows(latest, onPlay, onRetry)
    }
}

private fun LazyListScope.newestEpisodeRows(latest: LatestEpisodes.NothingOnAir, onPlay: (LatestEpisode) -> Unit, onRetry: () -> Unit) {
    when (val episodes = latest.episodes) {
        // Asked for once today's own answer is in; nothing shows until they arrive.
        Load.Loading -> Unit

        is Load.Failed -> {
            episodesLabel()
            item(key = "episodes-failure", contentType = "failure") { RetryCard(episodes.reason, onRetry, Modifier.padding(horizontal = 12.dp)) }
        }

        is Load.Loaded -> if (episodes.value.isNotEmpty()) {
            episodesLabel()
            panelRows(episodes.value, key = { it.episode.id }, contentType = { "episode-row" }) { newest -> EpisodeRow(newest.episode, newest.show, onPlay = { onPlay(newest) }, today = latest.today) }
        }
    }
}

private fun LazyListScope.episodesLabel() {
    item(key = "label-Latest episodes", contentType = "label") { SectionLabel("Latest episodes") }
}
