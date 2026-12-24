package app.sideline.radio.ui.live

import app.sideline.radio.core.Catalog
import app.sideline.radio.core.Listing
import app.sideline.radio.core.stateAt
import app.sideline.radio.data.Chip
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.scores.Board
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.LiveDay
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/**
 * Live's Today as its selector makes it at [now] from today's [items], answered then, the days being [zone]'s: with
 * [starred] teams, scores on and [board], [chip] chosen and the latest [episodes].
 */
internal fun todayAt(
    now: Instant,
    items: List<ContentItem>,
    zone: TimeZone,
    starred: Set<String> = emptySet(),
    board: Board = Board(),
    chip: Chip? = null,
    episodes: Load<List<LatestEpisode>> = Load.Loading,
): Today {
    val state = stateAt(now, starred, board = board, catalog = Catalog(today = Listing(Load.Loaded(items, LastRefresh.Ok), asOf = now)), zone = zone)
    val live = checkNotNull(live(state, Chosen(LiveDay.Today, todayChip = chip, weekChip = null), episodes))
    return (live.today as Load.Loaded).value
}

/**
 * Live's Upcoming as its selector makes it at [now] from the week's [items], answered then and whole until [listedUntil],
 * the days being [zone]'s, with [starred] teams.
 */
internal fun upcomingAt(now: Instant, items: List<ContentItem>, zone: TimeZone, starred: Set<String> = emptySet(), listedUntil: Instant? = null): Upcoming {
    val state = stateAt(now, starred, catalog = Catalog(week = Listing(Load.Loaded(Scheduled(items, listedUntil), LastRefresh.Ok), asOf = now)), zone = zone)
    val live = checkNotNull(live(state, Chosen(LiveDay.Upcoming, todayChip = null, weekChip = null), Load.Loading))
    return (live.upcoming as Load.Loaded).value
}
