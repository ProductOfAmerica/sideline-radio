package app.sideline.radio.ui.live

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.CatalogEvent
import app.sideline.radio.core.CatalogList
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.LatestWins
import app.sideline.radio.core.Listed
import app.sideline.radio.core.Listing
import app.sideline.radio.core.SurfaceEvent
import app.sideline.radio.core.needAsDaysPass
import app.sideline.radio.core.present
import app.sideline.radio.core.refresh
import app.sideline.radio.core.refreshAsNetworkReturns
import app.sideline.radio.core.shown
import app.sideline.radio.core.shownAs
import app.sideline.radio.data.BroadcastFacts
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Chip
import app.sideline.radio.data.FactsMemo
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.statusAt
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.LatestEpisodes
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.lists.LiveDay
import app.sideline.radio.lists.UpcomingDay
import app.sideline.radio.lists.keptBy
import app.sideline.radio.lists.liveRows
import app.sideline.radio.lists.newestEpisodes
import app.sideline.radio.lists.offeredChips
import app.sideline.radio.lists.upcomingRows
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.ShownAs
import app.sideline.radio.rules.couldNotLoad
import app.sideline.radio.rules.map
import app.sideline.radio.rules.next
import app.sideline.radio.ui.components.NetworkRetries
import app.sideline.radio.ui.components.load
import app.sideline.radio.ui.components.rowLogos
import app.sideline.radio.ui.components.savedChip
import app.sideline.radio.ui.components.savedName
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

// A handful: Live is about what is on air, and Listen's Podcasts has the rest.
private const val EPISODES_SHOWN = 5

// What saved state keeps of the listener's choices.
private const val DAY = "day"
private const val TODAY_CHIP = "todayChip"
private const val WEEK_CHIP = "weekChip"

/**
 * What Live shows: the list chosen, and each list as far as it has loaded. [scoresCannotConnect] says the
 * live score feed has failed to connect enough times in a row to tell the listener.
 */
data class LiveState(val day: LiveDay, val today: Load<Today>, val upcoming: Load<Upcoming>, val scoresCannotConnect: Boolean)

/** Today's list as Live shows it. A broadcast is in one group only, and broadcasts linked as one game are one row. */
data class Today(
    /** The sports and conferences of the whole list, whatever [chip] keeps. */
    val chips: List<Chip>,
    /** The chip chosen, or null for All. The groups hold only what it keeps. */
    val chip: Chip?,
    /** Rows for the listener's teams: on air first, then later, then finished. Not [hero]'s, which shows it already. */
    val mine: List<Matchup>,
    val onAir: List<Matchup>,
    val later: List<Matchup>,
    /** Games over by the API's result. */
    val finished: List<Matchup>,
    /** The game on the hero: see [liveHero]. */
    val hero: Matchup?,
    /** The listener's teams: with none, Live asks for some. */
    val starred: Set<String>,
    /**
     * Every logo of today's broadcasts, the rows first, then those of broadcasts listed under another
     * row or left out by the chip: the widget lists each broadcast, with only the logos the app has already fetched.
     */
    val logos: List<String>,
    val latest: LatestEpisodes,
    /** The day it is at the state's time, which the rows' starts are written from. */
    val today: ListenerDay,
)

/** The seven days after [today] as Upcoming shows them. */
data class Upcoming(
    /** The sports and conferences of the whole week, whatever [chip] keeps. */
    val chips: List<Chip>,
    /** The chip chosen, or null for All. The groups hold only what it keeps. */
    val chip: Chip?,
    /** The listener's teams over all seven days, in start order. */
    val mine: List<Matchup>,
    val days: List<UpcomingDay>,
    /** When not null, the week is whole only before it: the response was cut. */
    val listedUntil: Instant?,
    val starred: Set<String>,
    /** The day it is at the state's time, which the days and the starts are named from ("Tomorrow"). */
    val today: ListenerDay,
)

/** The list Live shows, and the chip each list keeps. */
internal data class Chosen(val day: LiveDay, val todayChip: Chip?, val weekChip: Chip?)

/** Live's today's and week's facts, each made once for each list the catalog holds. */
internal class LiveFacts {
    val today = FactsMemo()
    val week = FactsMemo()
}

class LiveViewModel(
    private val api: ContentApi,
    private val core: Core,
    /** What the latest episodes are asked for at. */
    private val clock: Clock,
    /** Keeps the list and the chips chosen past the end of the process. */
    saved: SavedStateHandle,
    defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val dayName = saved.getMutableStateFlow(key = DAY, initialValue = LiveDay.Today.name)
    private val day: LiveDay get() = LiveDay.valueOf(dayName.value)

    // Each list keeps its own chip, as each offers only what it holds.
    private val todayChip = saved.getMutableStateFlow<String?>(key = TODAY_CHIP, initialValue = null)
    private val weekChip = saved.getMutableStateFlow<String?>(key = WEEK_CHIP, initialValue = null)

    private val episodes = MutableStateFlow<Load<List<LatestEpisode>>>(Load.Loading)

    // Today's list and the week are the core's catalog's, each needed the first time it is shown, and what the server
    // sent: rows are made from them at the core's time as it moves, so a row's status follows the clock.
    private val facts = LiveFacts()

    private val chosen = combine(dayName, todayChip, weekChip) { day, todayChip, weekChip -> Chosen(day = LiveDay.valueOf(day), todayChip = savedChip(todayChip), weekChip = savedChip(weekChip)) }

    // About 440 broadcasts in the week: made off the main thread.
    val state: StateFlow<LiveState> =
        combine(core.state, chosen, episodes) { state, chosen, episodes -> live(state, chosen, episodes, facts) }
            .filterNotNull()
            .flowOn(defaultDispatcher)
            .stateIn(viewModelScope, SharingStarted.Eagerly, LiveState(day, Load.Loading, Load.Loading, scoresCannotConnect = false))

    private var weekNeeded = false

    // Live's one list of its own, the episodes, under the one key.
    private val fetches = LatestWins<Unit>(viewModelScope)
    private val retries = NetworkRetries<Unit>(core.state)

    /** The latest request for today whose answer [followAnswers] has acted on. */
    private val handled = MutableStateFlow(0L)

    private val surface = core.surface()

    init {
        // Upcoming chosen before the process ended is shown again.
        show(day)
        viewModelScope.launch {
            // Before following its answers, so one already held counts only if no request follows the need.
            core.after(CatalogEvent.Needed(CatalogList.Today))
            followAnswers()
        }
        // The core follows the live scores of the day shown as its chip keeps it.
        viewModelScope.launch { chosen.collect { chosen -> core.post(SurfaceEvent.Lists(surface, Listed.Live(day = chosen.day, todayChip = chosen.todayChip, weekChip = chosen.weekChip))) } }
        addCloseable(AutoCloseable { core.post(SurfaceEvent.Lists(surface, listed = null)) })
    }

    /** Shows [day]'s list, fetching it the first time. */
    fun show(day: LiveDay) {
        dayName.value = day.name
        when (day) {
            LiveDay.Today -> Unit

            // Only once asked for, never at launch: the week is about 2 MB.
            LiveDay.Upcoming -> if (!weekNeeded) {
                weekNeeded = true
                core.post(CatalogEvent.Needed(CatalogList.Week))
            }
        }
    }

    /** Narrows the list shown to what [chip] keeps; null shows all of it. */
    fun choose(chip: Chip?) {
        when (day) {
            LiveDay.Today -> todayChip.value = chip.savedName
            LiveDay.Upcoming -> weekChip.value = chip.savedName
        }
    }

    fun retry() {
        when (day) {
            LiveDay.Today -> core.post(CatalogEvent.Needed(CatalogList.Today))
            LiveDay.Upcoming -> core.post(CatalogEvent.Needed(CatalogList.Week))
        }
    }

    fun retryEpisodes() {
        fetchEpisodes(api)
    }

    /** For a pull to refresh of the list shown: asks the server again, and returns once the answer is shown. */
    suspend fun refresh() {
        when (day) {
            LiveDay.Today -> {
                val settled = core.refresh(CatalogList.Today).catalog.today.asking.settled ?: return
                // And the episodes asked after it, as they are part of the list shown.
                handled.first { done -> done >= settled }
            }

            LiveDay.Upcoming -> core.refresh(CatalogList.Week)
        }
    }

    /**
     * For as long as the screen is shown: the core wakes for the rows at each moment one of them next reads otherwise
     * (a window opening, a game starting), so "1:00 pm" turns to "Pregame" and then to "On air" with no request, and
     * follows the live scores the day shown wants. It needs today's list, and the week once that was, as the screen
     * comes on and as the date changes, and asks again for what is shown and could not load once the network is back.
     * Returns only when cancelled.
     */
    suspend fun whileShown() {
        coroutineScope {
            launch { core.needAsDaysPass { listOfNotNull(CatalogList.Today, CatalogList.Week.takeIf { weekNeeded }) } }
            launch { core.refreshAsNetworkReturns(dayName.map { name -> listOf(catalogList(LiveDay.valueOf(name))) }) }
            launch { retries.whileShown(state) { live -> retryEpisodesIfOwed(live) } }
            core.shown(surface)
        }
    }

    /**
     * Asks for the latest episodes after each answer to today's request with nothing on air: so never beside
     * that request at launch, and not after it failed, as offline they would fail too and the line of the
     * failed refresh already says so. After a pull to refresh's answer, of the server again too, as the pull's request
     * was. Returns only when cancelled.
     */
    private suspend fun followAnswers() {
        core.state.distinctUntilChangedBy { state -> state.catalog.today }.collect { state ->
            val today = state.catalog.today
            val settled = today.asking.settled ?: return@collect
            // A list waiting for a host or for its request has no answer yet.
            val unanswered = today.asking.underWay || today.asking.waiting
            if (unanswered || settled <= handled.value) return@collect
            if (today.answered() && today.nothingOnAir(state)) fetchEpisodes(if (today.asking.revalidating) api.revalidating else api).join()
            handled.value = settled
        }
    }

    private fun fetchEpisodes(from: ContentApi): Job {
        retries.asked(Unit)
        return fetches.run(Unit, fetch = { load { newestEpisodes(from, clock.now(), clock.zone()).take(EPISODES_SHOWN) } }) { result ->
            episodes.update { held -> held.next(result) }
        }
    }

    /** The episodes under Today again, when they are shown and owed a try. */
    private fun retryEpisodesIfOwed(live: LiveState) {
        val today = (live.today as? Load.Loaded)?.value?.takeIf { live.day == LiveDay.Today } ?: return
        val latest = today.latest as? LatestEpisodes.NothingOnAir ?: return
        if (!retries.owes(Unit, latest.episodes.couldNotLoad)) return
        fetchEpisodes(if (latest.episodes is Load.Failed) api else api.revalidating)
    }
}

/** The catalog's list that [day] shows. */
private fun catalogList(day: LiveDay): CatalogList = when (day) {
    LiveDay.Today -> CatalogList.Today
    LiveDay.Upcoming -> CatalogList.Week
}

/**
 * Live's selector: what it shows of [state] with the lists and chips [chosen] and the latest [episodes], the days being
 * the state's zone's, the facts made by [facts]. Null until the stars and the switches are read. The launch screen waits
 * for its first rows and the images they list (holdForRows).
 */
internal fun live(state: CoreState, chosen: Chosen, episodes: Load<List<LatestEpisode>>, facts: LiveFacts = LiveFacts()): LiveState? {
    val shownAs = state.shownAs ?: return null
    val presenting = Presenting(state, shownAs)
    // The snapshot's list at launch, then the answer.
    val today = state.catalog.today.load
    return LiveState(
        day = chosen.day,
        today = today.map { items -> today(facts.today.of(items), presenting, chosen.todayChip, episodes) },
        upcoming = state.catalog.week.load.map { week -> upcoming(facts.week.of(week.items), week.listedUntil, presenting, chosen.weekChip) },
        scoresCannotConnect = shownAs.scores && shownAs.board.cannotConnect,
    )
}

/** How Live's lists are presented: at [state]'s time, as [shownAs], the days being the state's [zone]'s. */
private class Presenting(val state: CoreState, val shownAs: ShownAs) {
    val zone: TimeZone get() = state.zone

    /** The day it is at the state's time: the core wakes as the next one starts. */
    val today: ListenerDay = ListenerDay(state.now, zone)

    fun rows(facts: List<BroadcastFacts>): List<Matchup> = facts.map { broadcast -> shownAs.present(broadcast, state) }
}

/** Today's broadcasts, their [facts], as Live shows them ([presenting]) with [chip] chosen. */
private fun today(facts: List<BroadcastFacts>, presenting: Presenting, chip: Chip?, episodes: Load<List<LatestEpisode>>): Today {
    val starred = presenting.shownAs.starred
    val rows = presenting.rows(facts)
    val shown = rows.keptBy(chip).liveRows(starred, presenting.zone)
    val (mine, others) = shown
    val hero = liveHero(mine)
    return Today(
        chips = offeredChips(rows, chip),
        chip = chip,
        mine = (mine.onAir + mine.later + mine.finished).filterNot { row -> row.id == hero?.id },
        onAir = others.onAir,
        later = others.later,
        finished = others.finished,
        hero = hero,
        starred = starred,
        logos = (shown.inOrder + rows).flatMap(Matchup::rowLogos).distinct(),
        // From the whole list: a chip narrows what is listed, not what is on air. By Varsity Network's statuses, as
        // followAnswers asks for the episodes by them.
        latest = if (facts.none { broadcast -> broadcast.statusAt(presenting.state.now, presenting.zone) is BroadcastStatus.OnAir }) LatestEpisodes.NothingOnAir(episodes, presenting.today) else LatestEpisodes.SomethingOnAir,
        today = presenting.today,
    )
}

/** The week's broadcasts, their [facts], as Upcoming shows them ([presenting]) with [chip] chosen, whole until [listedUntil]. */
private fun upcoming(facts: List<BroadcastFacts>, listedUntil: Instant?, presenting: Presenting, chip: Chip?): Upcoming {
    val rows = presenting.rows(facts)
    val starred = presenting.shownAs.starred
    val grouped = rows.keptBy(chip).upcomingRows(starred, presenting.zone, presenting.state.now)
    return Upcoming(offeredChips(rows, chip), chip, grouped.mine, grouped.days, listedUntil, starred, presenting.today)
}

/** Whether [this] holds an answer of this process to its latest request. */
private fun Listing<*>.answered(): Boolean = asking.settled != null && (load as? Load.Loaded)?.lastRefresh == LastRefresh.Ok

/** Whether nothing in today's whole list is on air at [state]'s time and in its zone, by Varsity Network's statuses, whatever a chip keeps. */
private fun Listing<List<ContentItem>>.nothingOnAir(state: CoreState): Boolean = (load as? Load.Loaded)?.value.orEmpty().none { item -> item.statusAt(state.now, state.zone) is BroadcastStatus.OnAir }
