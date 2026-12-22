package app.sideline.radio.ui.teams

import app.sideline.radio.core.CoreState
import app.sideline.radio.core.present
import app.sideline.radio.core.shownAs
import app.sideline.radio.data.ByStatus
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.Sport
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.ContextFilter
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.byStatus
import app.sideline.radio.data.facts
import app.sideline.radio.data.filter
import app.sideline.radio.data.filteredBy
import app.sideline.radio.data.linkedAsRows
import app.sideline.radio.data.schoolSports
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.invalidTransition
import app.sideline.radio.rules.map
import app.sideline.radio.rules.next
import kotlinx.datetime.TimeZone
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// What the school page does with what it loaded. A sport chip narrows today's rows on the
// phone, as today's list of one school is whole; it asks the service for that sport's replays, as the
// replays are only the latest few and a filter on them would hide older ones of the sport.

// What is kept is what the server sent: rows are made from it whenever it is shown, at the core's time,
// so a row's status follows the clock.

/** What the page fetches with today's broadcasts: what the school list says of the school, and the broadcasts. */
internal data class SchoolDay(
    /** Its website, when the school list gives one that opens. */
    val website: HttpUrl?,
    /** The sports it has audio for, of all its entries ([app.sideline.radio.data.schoolSports]). */
    val sports: List<Sport>,
    val items: List<ContentItem>,
)

/** [sourceUid]'s day with [items]: its website from the school list [sources], and the sports of all its [entries]. */
internal fun schoolDay(sourceUid: String, sources: List<Source>, entries: Set<String>, items: List<ContentItem>): SchoolDay = SchoolDay(
    website = sources.firstOrNull { it.sourceUid == sourceUid }?.homePage?.toHttpUrlOrNull(),
    sports = schoolSports(sources, entries),
    items = items,
)

/**
 * [schoolDay] with the broadcasts of any of [entries] in [saved], today's list as the core's catalog holds it: what stands in
 * when the page's own request fails with nothing shown, as on Live. Narrowed as the service narrows today's list for
 * [schoolFilters] (the same items for four schools on 2026-12-12).
 */
internal fun savedSchoolDay(sourceUid: String, sources: List<Source>, entries: Set<String>, saved: List<ContentItem>): SchoolDay = schoolDay(
    sourceUid,
    sources = sources,
    entries = entries,
    items = saved.filter { item -> item.sources.any { source -> source.sourceUid in entries } },
)

/** The replays of [chip] (all of them for null), as far as they have loaded. Its chip is the page's. */
internal data class ChipReplays(val chip: Chip?, val replays: Load<List<ContentItem>>)

internal sealed interface ReplaysEvent {
    /** Another chip than the one shown is chosen. */
    data class Chosen(val chip: Chip?) : ReplaysEvent

    /** The chip's replays, which failed, are asked for again. */
    data object Retried : ReplaysEvent

    data class Loaded(val chip: Chip?, val event: LoadEvent<List<ContentItem>>) : ReplaysEvent
}

/** The only place [ChipReplays] changes. Replays come only for the chip chosen: a fetch for another is cancelled. */
internal fun ChipReplays.next(event: ReplaysEvent): ChipReplays = when (event) {
    is ReplaysEvent.Chosen -> if (event.chip != chip) ChipReplays(event.chip, Load.Loading) else invalidTransition(this, event)
    ReplaysEvent.Retried -> if (replays is Load.Failed) copy(replays = Load.Loading) else invalidTransition(this, event)
    is ReplaysEvent.Loaded -> if (event.chip == chip) copy(replays = replays.next(event.event)) else invalidTransition(this, event)
}

/** The school page as it is drawn. The saved favorites take a moment to read; until then it draws its header only. */
sealed interface SchoolPage {
    data object Reading : SchoolPage

    data class Shown(
        /** Whether this school is one of the listener's: its own star. */
        val favorite: Boolean,
        /** The listener's teams, which the rows' stars show. */
        val starred: Set<String>,
        val today: Load<SchoolToday>,
        /** The chip chosen, or null for All. */
        val chip: Chip?,
        val replays: Load<List<Matchup>>,
        /** The next game, on a day with nothing on air and nothing later; null with none in reach. */
        val nextGame: Matchup?,
        /** Failed when a list on screen could not be refreshed: one line says so for both. */
        val lastRefresh: LastRefresh,
        /** The day it is at the state's time, which the rows' starts and the replays' dates are written from. */
        val day: ListenerDay,
    ) : SchoolPage
}

data class SchoolToday(
    val website: HttpUrl?,
    /** The school's sports, as chips. None: no chip row. */
    val chips: List<Chip>,
    /** Today's broadcasts the chip keeps, one row per linked game. */
    val lists: ByStatus,
    /** All of today's broadcasts, whatever the chip: what the status line says. */
    val day: ByStatus,
)

/**
 * The chips of a school's [sports], in the school list's order, and [chosen] after them
 * when the school no longer lists it (a refresh can take it away), so it still shows as chosen and can be cleared.
 */
internal fun schoolChips(sports: List<Sport>, chosen: Chip?): List<Chip> {
    val chips = sports.map(Chip::SportChip)
    return if (chosen == null || chosen in chips) chips else chips + chosen
}

/** The replays a page asks for: the school's, and of [chip]'s sport when one is chosen, in one filter, whose keys narrow together. */
internal fun replaysFilter(sourceUid: String, chip: Chip?): ContextFilter {
    val school = ContextFilter(sourceUids = listOf(sourceUid))
    return chip?.filter?.copy(sourceUids = school.sourceUids) ?: school
}

/**
 * What a page asks with, today's list with no chip: one [replaysFilter] for each of the school's [entries], in
 * one request, as the service answers it with the broadcasts of any of them (Louisville's and Kansas's in one
 * answer, 2026-12-06). Sorted, so the same school makes the same URL, which the HTTP cache can answer.
 */
internal fun schoolFilters(entries: Set<String>, chip: Chip?): List<ContextFilter> = entries.sorted().map { replaysFilter(it, chip) }

/** Today's [rows] of one school as its page lists them with [chip] chosen, in the order data/Rows.kt sets: the filter, then linking, then groups. */
internal fun schoolLists(rows: List<Matchup>, chip: Chip?, starred: Set<String>, zone: TimeZone): ByStatus = (if (chip == null) rows else rows.filteredBy(chip)).linkedAsRows(starred).byStatus(zone)

/**
 * [lists] without the [featured] game, which the page's header already draws as its lockup: a broadcast is matched by
 * its id, so it leaves whichever list holds it, and a list left empty is not drawn. A featured show has no lockup, so its
 * row stays.
 */
internal fun withoutFeatured(lists: ByStatus, featured: Matchup?): ByStatus {
    if (featured?.away == null) return lists
    fun List<Matchup>.others() = filter { it.id != featured.id }
    return lists.copy(onAir = lists.onAir.others(), later = lists.later.others(), finished = lists.finished.others(), replays = lists.replays.others())
}

/**
 * The page of [sourceUid] as it is drawn: its rows presented at [state]'s time, with its stars, switch and board, from
 * what it has loaded, the days being its zone's; [SchoolPage.Reading] until the stars and the switches are read. [saved]
 * is today's list as the core's catalog holds it: one school's own broadcasts hold no game to find the logo of a school
 * without one in, so each list finds it there too, as Search, which opens the page with that logo in its header, does.
 * With nothing on air or later today it holds the [next] game ([nextGame]).
 */
internal fun schoolPage(
    sourceUid: String,
    today: Load<SchoolDay>,
    replays: ChipReplays,
    state: CoreState,
    saved: List<ContentItem> = emptyList(),
    next: NextGames = NextGames(),
): SchoolPage {
    val shownAs = state.shownAs ?: return SchoolPage.Reading
    val starred = shownAs.starred
    val zone = state.zone
    fun shown(items: List<ContentItem>): List<Matchup> {
        val held = items + saved
        return items.map { item -> shownAs.present(item.facts(held), state) }
    }
    val todayShown = today.map { day ->
        val rows = shown(day.items)
        SchoolToday(website = day.website, chips = schoolChips(day.sports, replays.chip), lists = schoolLists(rows, replays.chip, starred, zone), day = rows.byStatus(zone))
    }
    val replaysShown = replays.replays.map(::shown)
    val refreshFailed = listOf(todayShown, replaysShown).any { it is Load.Loaded && it.lastRefresh == LastRefresh.Failed }
    val dayOff = todayShown is Load.Loaded && todayShown.value.day.let { it.onAir.isEmpty() && it.later.isEmpty() }
    val ahead = (next.items as? Load.Loaded)?.value?.takeIf { dayOff }
    val holds = next.holdsReplays && (todayShown is Load.Loading || (dayOff && next.items is Load.Loading))
    return SchoolPage.Shown(
        favorite = sourceUid in starred,
        starred = starred,
        today = todayShown,
        chip = replays.chip,
        replays = if (holds) Load.Loading else replaysShown,
        nextGame = ahead?.let { items -> nextGame(items.zip(shown(items)), replays.chip, starred, state.now, zone) },
        lastRefresh = if (refreshFailed) LastRefresh.Failed else LastRefresh.Ok,
        day = ListenerDay(state.now, zone),
    )
}
