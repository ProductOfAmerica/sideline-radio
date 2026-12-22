package app.sideline.radio.ui.teams

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Chip
import app.sideline.radio.data.ListedStart
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.hasEnded
import app.sideline.radio.data.dayOfGameAtUnknownTime
import app.sideline.radio.data.filteredBy
import app.sideline.radio.data.isGame
import app.sideline.radio.data.linkedAsRows
import app.sideline.radio.data.listedOrder
import app.sideline.radio.data.shownStart
import app.sideline.radio.rules.Load
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

// The game a school's page shows on a day with nothing on air and nothing later.

/** What a school's page looks for its next game in, as far as it has loaded. */
internal data class NextGames(
    val items: Load<List<ContentItem>> = Load.Loading,
    /**
     * Whether the page's replays wait for today's list, and with nothing on air or later for [items] too, so that
     * nothing arrives over replays already being read. No longer once today's list has failed: they are on screen then.
     */
    val holdsReplays: Boolean = false,
)

/**
 * The first game of [broadcasts], each with its row made at [now], to start after [now] with [chip] chosen (any sport
 * for null), one row per linked game. Null when there is none, and while any broadcast is on air: a list from before
 * midnight holds games of the day now begun. [zone] is the listener's.
 */
internal fun nextGame(broadcasts: List<Pair<ContentItem, Matchup>>, chip: Chip?, starred: Set<String>, now: Instant, zone: TimeZone): Matchup? {
    if (broadcasts.any { (item, row) -> row.status is BroadcastStatus.OnAir && !item.hasEnded(now) }) return null
    val games = broadcasts.mapNotNull { (item, row) -> gameRow(item, row, zone) }
    return (if (chip == null) games else games.filteredBy(chip))
        .linkedAsRows(starred)
        .mapNotNull { row -> row.startAfter(now, zone)?.let { start -> start to row } }
        .minWithOrNull(compareBy(listedOrder(zone)) { (start, _) -> start })
        ?.second
}

/** [row] as the next game shows it, or null when [item] is no game. One whose time is not known shows its day alone. */
private fun gameRow(item: ContentItem, row: Matchup, zone: TimeZone): Matchup? {
    if (item.isGame()) return row
    val day = item.dayOfGameAtUnknownTime(zone) ?: return null
    val status = row.status as? BroadcastStatus.StartsAt ?: return null
    return row.copy(status = BroadcastStatus.UntimedNotOpen(day, BroadcastStatus.Untimed.Kind.TimeTbd, opens = status.opens, endsAt = status.endsAt))
}

/** What this row is listed by when its game is still to start after [now], or null. */
private fun Matchup.startAfter(now: Instant, zone: TimeZone): ListedStart? = when (val status = status) {
    is BroadcastStatus.NotStarted -> ListedStart.At(shownStart(status)).takeIf { start -> start.time > now }

    // With no clock time, one of today whose broadcast has opened may have started.
    is BroadcastStatus.Untimed -> ListedStart.Untimed(status.day)
        .takeIf { status is BroadcastStatus.UntimedNotOpen || status.day > now.toLocalDateTime(zone).date }

    is BroadcastStatus.OnAir, is BroadcastStatus.Final, is BroadcastStatus.Replay -> null
}
