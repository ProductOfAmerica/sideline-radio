package app.sideline.radio.ui.live

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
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
import app.sideline.radio.ui.components.InfoLine
import app.sideline.radio.ui.components.PlayerIds
import app.sideline.radio.ui.components.QuietActionLine
import app.sideline.radio.ui.components.RetryLine
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.broadcastRows
import app.sideline.radio.ui.components.failure
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.shortAndWide

private const val MY_TEAMS = "My teams"

/** The key broadcastRows gives the label it writes, which the prompt and the Edit link stand in for. */
private const val MY_TEAMS_KEY = "label-$MY_TEAMS"

private const val NOTHING_OF_MINE_KEY = "nothing-of-mine"

private const val LOADING_KEY = "loading"

/** The content type broadcastRows gives its labels, so the lazy list can reuse one label for another. */
private const val LABEL_TYPE = "label"

/** kit.js's chips(): 22 dp under the hero, 16 under the day switch. A short window spends little height on space. */
private val CHIPS_UNDER_HERO = ChipsGap(tall = 22.dp, short = 2.dp)
private val CHIPS_UNDER_DAYS = ChipsGap(tall = 16.dp, short = 7.dp)

/** What Today's list does besides its rows: its chips, Edit on my teams, the latest episodes, and Try again. */
internal data class TodayActions(
    val onChip: (Chip?) -> Unit,
    val onEdit: () -> Unit,
    val onPlayEpisode: (LatestEpisode) -> Unit,
    val onRetry: () -> Unit,
    val onRetryEpisodes: () -> Unit,
)

internal fun LazyListScope.today(today: Load<Today>, scoresCannotConnect: Boolean, player: PlayerIds, rows: RowActions, actions: TodayActions) {
    when (today) {
        Load.Loading -> message(key = LOADING_KEY, text = "Loading today's games")
        is Load.Failed -> failure(what = "Could not load today's games", reason = today.reason, onRetry = actions.onRetry)
        is Load.Loaded -> loadedToday(today, scoresCannotConnect, player, rows, actions)
    }
}

internal fun LazyListScope.upcoming(upcoming: Load<Upcoming>, player: PlayerIds, rows: RowActions, onChip: (Chip?) -> Unit, onRetry: () -> Unit) {
    when (upcoming) {
        Load.Loading -> message(key = LOADING_KEY, text = "Loading the next 7 days")
        is Load.Failed -> failure(what = "Could not load the next 7 days", reason = upcoming.reason, onRetry = onRetry)
        is Load.Loaded -> loadedUpcoming(upcoming, player, rows, onChip)
    }
}

/**
 * What My teams says while the list has other broadcasts and none of theirs, so that a team just starred is not simply
 * missing. Null when it has rows or no team is starred, and when the list is empty or not whole.
 */
internal fun Today.nothingOfMine(): String? = when {
    starred.isEmpty() || mine.isNotEmpty() -> null

    chip != null || nothingListed -> null

    // Their one game heads the screen, and My teams stays hidden.
    hero != null -> null

    else -> "Nothing from your teams today"
}

/** As [Today.nothingOfMine], for the week. */
internal fun Upcoming.nothingOfMine(): String? = when {
    starred.isEmpty() || mine.isNotEmpty() -> null

    // A week that is cut may leave out theirs.
    chip != null || listedUntil != null -> null

    days.isEmpty() -> null

    else -> "Nothing from your teams in the next 7 days"
}

private fun LazyListScope.loadedToday(today: Load.Loaded<Today>, scoresCannotConnect: Boolean, player: PlayerIds, rows: RowActions, actions: TodayActions) {
    val value = today.value
    chips(value.chips, value.chip, "today", actions.onChip, gap = if (value.hero != null) CHIPS_UNDER_HERO else CHIPS_UNDER_DAYS)
    refreshNotice(today.lastRefresh)
    // Beside the failed refresh, as both say what on screen may be out of date.
    if (scoresCannotConnect) item(key = "scores-cannot-connect", contentType = "info") { InfoLine("Could not connect to live scores. Trying again.") }
    if (value.starred.isEmpty()) starPrompt(actions.onEdit)
    if (value.nothingListed) message(key = "empty", text = "Nothing on air right now")
    val nothingOfMine = value.nothingOfMine()
    // Teams are starred on Search, which Edit opens.
    if (value.mine.isNotEmpty() || nothingOfMine != null) item(key = MY_TEAMS_KEY, contentType = LABEL_TYPE) { SectionLabel(MY_TEAMS, starred = true, link = "Edit", onLink = actions.onEdit) }
    nothingOfMine?.let { text -> message(key = NOTHING_OF_MINE_KEY, text = text) }
    broadcastRows(null, value.mine, player, rows, value.today)
    broadcastRows("On air", value.onAir, player, rows, value.today)
    broadcastRows("Later today", value.later, player, rows, value.today)
    broadcastRows("Finished", value.finished, player, rows, value.today)
    latestEpisodes(value.latest, player, rows, actions)
}

private fun LazyListScope.loadedUpcoming(upcoming: Load.Loaded<Upcoming>, player: PlayerIds, rows: RowActions, onChip: (Chip?) -> Unit) {
    val value = upcoming.value
    chips(value.chips, value.chip, "upcoming", onChip, gap = CHIPS_UNDER_DAYS)
    refreshNotice(upcoming.lastRefresh)
    val today = value.today
    // When the list is cut, where it stops matters more than what it holds.
    value.listedUntil?.let { message(key = "listed-until", text = "Listed until ${dayAndTime(it, today.date, today.zone)}") }
    if (value.mine.isEmpty() && value.days.isEmpty()) message(key = "empty", text = "Nothing scheduled in the next 7 days")
    value.nothingOfMine()?.let { text ->
        item(key = MY_TEAMS_KEY, contentType = LABEL_TYPE) { SectionLabel(MY_TEAMS, starred = true) }
        message(key = NOTHING_OF_MINE_KEY, text = text)
    }
    // Over seven days a start time alone does not say when, nor does a day's label once it has scrolled away.
    broadcastRows(MY_TEAMS, value.mine, player, rows, today, mine = true, withDay = true)
    value.days.forEach { day -> broadcastRows(dayLabel(date = day.date, today = today.date), day.rows, player, rows, today, withDay = true) }
}

private val Today.nothingListed: Boolean get() = hero == null && mine.isEmpty() && onAir.isEmpty() && later.isEmpty() && finished.isEmpty()

/** Where "My teams" will be, while the listener has none: Find teams opens Search, as Edit does once there are some. */
private fun LazyListScope.starPrompt(onFindTeams: () -> Unit) {
    item(key = MY_TEAMS_KEY, contentType = LABEL_TYPE) { SectionLabel(MY_TEAMS, starred = true) }
    item(key = "star-prompt", contentType = "prompt") { QuietActionLine(text = "Star your teams to see them first", action = "Find teams", onAction = onFindTeams, Modifier.padding(top = 6.dp)) }
}

/** The chips of a [list], [gap] under what is over them, and the line saying what the chosen one keeps. */
private fun LazyListScope.chips(chips: List<Chip>, chosen: Chip?, list: String, onChip: (Chip?) -> Unit, gap: ChipsGap) {
    // Each list its own row, so each keeps its own scroll.
    if (chips.isNotEmpty()) item(key = "chips-$list", contentType = "chips") { ChipRow(chips, chosen, onChip, Modifier.padding(top = if (shortAndWide()) gap.short else gap.tall), name = list) }
    chosen?.let { chip -> item(key = "filter", contentType = "filter") { ChipFilterLine(chip, onClear = { onChip(null) }, Modifier.padding(top = 14.dp)) } }
}

/** The space over the chips in a window [tall] enough, and in a [short] one. */
private data class ChipsGap(val tall: Dp, val short: Dp)

/** Under the lists while nothing is on air: a few of the newest episodes, each playing on a tap, the one playing pausing on its ring. */
private fun LazyListScope.latestEpisodes(latest: LatestEpisodes, player: PlayerIds, rows: RowActions, actions: TodayActions) {
    when (latest) {
        LatestEpisodes.SomethingOnAir -> Unit
        is LatestEpisodes.NothingOnAir -> newestEpisodeRows(latest, player, rows, actions)
    }
}

private fun LazyListScope.newestEpisodeRows(latest: LatestEpisodes.NothingOnAir, player: PlayerIds, rows: RowActions, actions: TodayActions) {
    when (val episodes = latest.episodes) {
        // Asked for once today's own answer is in; nothing shows until they arrive.
        Load.Loading -> Unit

        is Load.Failed -> {
            episodesLabel()
            item(key = "episodes-failure", contentType = "failure") { RetryLine(episodes.reason, actions.onRetryEpisodes) }
        }

        is Load.Loaded -> if (episodes.value.isNotEmpty()) {
            episodesLabel()
            items(episodes.value, key = { it.episode.id }, contentType = { "episode-row" }) { newest ->
                EpisodeRow(newest.episode, newest.show, latest.today, playing = newest.episode.id == player.pausable, loaded = newest.episode.id == player.loaded, onPlay = { actions.onPlayEpisode(newest) }, onPause = rows.onPause, onPlayLoaded = rows.onPlayLoaded)
            }
        }
    }
}

private fun LazyListScope.episodesLabel() {
    item(key = "label-Latest episodes", contentType = LABEL_TYPE) { SectionLabel("Latest episodes") }
}
