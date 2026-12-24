package app.sideline.radio.lists

import app.sideline.radio.core.CoreState
import app.sideline.radio.core.present
import app.sideline.radio.core.shownAs
import app.sideline.radio.core.todayListed
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.SCHOOL_ORDER
import app.sideline.radio.data.School
import app.sideline.radio.data.SourceKind
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.byStatus
import app.sideline.radio.data.facts
import app.sideline.radio.data.goesBy
import app.sideline.radio.data.kind
import app.sideline.radio.data.linkedAsRows
import app.sideline.radio.data.oneEntryPerSchool
import app.sideline.radio.data.toSchool
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.ShownAs
import app.sideline.radio.rules.map
import kotlinx.datetime.TimeZone

/** What Search shows. */
data class SearchState(
    /** The field's text, trimmed: empty before typing. */
    val query: String,
    /** The listener's teams, which the stars show. */
    val starred: Set<String>,
    val page: SearchPage,
    /** Failed when a list on screen could not be refreshed: one line says so for all of them. */
    val lastRefresh: LastRefresh,
)

sealed interface SearchPage {
    /** Before typing (frames 6 and 21). */
    data class Browse(val directory: Load<Directory>) : SearchPage

    /**
     * For a query (frame 7): the schools matched on the phone, then what the service found by title or school name,
     * the days and dates written from [today], the day it is at the state's time.
     */
    data class Results(val schools: Load<List<School>>, val titles: Titles, val today: ListenerDay) : SearchPage
}

/**
 * The groups the service fills. It matches a title or the school's full name, in any case, and not a short name or a
 * show's title (measured 2026-12-06).
 */
sealed interface Titles {
    /** Shorter than [MIN_QUERY]: the service is not asked. */
    data object TooShort : Titles

    /** Loading also while the query waits to be asked. */
    data class Asked(val broadcasts: Load<List<Matchup>>, val episodes: Load<List<LatestEpisode>>) : Titles
}

/** Every source as Search lists it before typing. A starred national show is in [nationalShows] and [mine]. */
data class Directory(
    /** The sources tagged as national programming, A to Z. */
    val nationalShows: List<School>,
    /** The listener's teams, A to Z. */
    val mine: List<School>,
    /** The rest, A to Z, without the national shows. */
    val others: List<School>,
) {
    /** In the order they are shown, which the launch warms the first of. */
    val inOrder: List<School> get() = nationalShows + mine + others
}

/**
 * [sources] as Search lists them before typing, one row per school ([oneEntryPerSchool]), for the listener's
 * teams [starred], a school's logo found in [held] when it has none.
 */
fun directory(sources: List<Source>, starred: Set<String>, held: List<ContentItem> = emptyList()): Directory {
    val national = sources.filter { it.kind == SourceKind.NationalProgramming }.mapTo(HashSet()) { it.sourceUid }
    val schools = oneEntryPerSchool(sources).map { it.toSchool(held) }.sortedWith(SCHOOL_ORDER)
    val (mine, others) = schools.partition { it.id in starred }
    return Directory(
        nationalShows = schools.filter { it.id in national },
        mine = mine,
        others = others.filter { it.id !in national },
    )
}

/** The schools a fan would call [query] ([goesBy]), one row each: the listener's teams first, each part A to Z, as the team list kept them. */
fun schoolResults(sources: List<Source>, query: String, starred: Set<String>, held: List<ContentItem> = emptyList()): List<School> = schoolRows(sources, starred, held) { it.goesBy(query) }

/** The schools of [sources] that are [wanted], one row each: the listener's teams [starred] first, each part A to Z. */
internal fun schoolRows(sources: List<Source>, starred: Set<String>, held: List<ContentItem> = emptyList(), wanted: (Source) -> Boolean): List<School> {
    val (mine, others) = oneEntryPerSchool(sources).asSequence().filter(wanted).map { it.toSchool(held) }.sortedWith(SCHOOL_ORDER).partition { it.id in starred }
    return mine + others
}

/**
 * The games and replays a search found, [rows] as the listener is shown them, as one group: on air, later (the soonest
 * first), finished, then replays newest first. Broadcasts linked as one game are one row, live ones as on Live and
 * replays as on Listen, the listener's teams [starred] deciding which crew stands for a game.
 */
fun titleRows(rows: List<Matchup>, starred: Set<String>, zone: TimeZone): List<Matchup> {
    val grouped = rows.linkedAsRows(starred).byStatus(zone)
    return grouped.onAir + grouped.later + grouped.finished + grouped.replays
}

/**
 * Search's selector: what it shows for the field's [text], with what the service last answered ([searched]), the
 * school list as [state]'s catalog holds it, and its rows presented at the state's time with its stars, switch and
 * board, the days being its zone's. Null until the stars and the switches are read. Today's list as the catalog holds
 * it lends its logos: the school list holds no game to find the logo of a school without one in, so its rows find it
 * there, and in the broadcasts found for the query.
 */
fun searchState(text: String, searched: Searched, state: CoreState): SearchState? = state.shownAs?.let { shownAs -> searchState(text, searched, state, shownAs) }

/** [searchState] once the stars and the switches are read, as [shownAs]. */
private fun searchState(text: String, searched: Searched, state: CoreState, shownAs: ShownAs): SearchState {
    val sources = state.catalog.schools.load
    val saved = state.catalog.todayListed(state.now).orEmpty()
    val starred = shownAs.starred
    val query = text.trim()
    if (query.isEmpty()) {
        return SearchState(query, starred, SearchPage.Browse(sources.map { directory(it, starred, saved) }), refreshOf(listOf(sources)))
    }
    val term = searchTerm(text)
    val answer = answerTo(term, searched)
    val held = answer?.broadcasts.found() + saved
    val titles = titles(term, answer) { found -> titleRows(found.map { item -> shownAs.present(item.facts(held), state) }, starred, state.zone) }
    val shown = when (titles) {
        Titles.TooShort -> listOf(sources)
        is Titles.Asked -> listOf(sources, titles.broadcasts, titles.episodes)
    }
    val today = ListenerDay(state.now, state.zone)
    return SearchState(query, starred, SearchPage.Results(sources.map { schoolResults(it, query, starred, held) }, titles, today), refreshOf(shown))
}

/** What the service answered for [term], when it is the query asked last. */
private fun answerTo(term: String?, searched: Searched): Searched.For? = when (searched) {
    Searched.None -> null
    is Searched.For -> searched.takeIf { it.term == term }
}

private fun Load<List<ContentItem>>?.found(): List<ContentItem> = when (this) {
    null, Load.Loading, is Load.Failed -> emptyList()
    is Load.Loaded -> value
}

/** The titles for [term], [answer]'s broadcasts as [rows] lists them. */
private fun titles(term: String?, answer: Searched.For?, rows: (List<ContentItem>) -> List<Matchup>): Titles = when {
    term == null -> Titles.TooShort

    // Not asked yet (it will be once typing pauses), or the answer is still another query's.
    answer == null -> Titles.Asked(Load.Loading, Load.Loading)

    else -> Titles.Asked(answer.broadcasts.map(rows), answer.episodes)
}

private fun refreshOf(shown: List<Load<*>>): LastRefresh = if (shown.any { it is Load.Loaded && it.lastRefresh == LastRefresh.Failed }) LastRefresh.Failed else LastRefresh.Ok
