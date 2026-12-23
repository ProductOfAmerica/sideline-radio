package app.sideline.radio.ui.listen

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.Clock
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.LatestWins
import app.sideline.radio.data.BroadcastFacts
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContextFilter
import app.sideline.radio.data.api.latestReplays
import app.sideline.radio.data.api.nextPageBefore
import app.sideline.radio.data.api.replaysBefore
import app.sideline.radio.data.facts
import app.sideline.radio.data.filter
import app.sideline.radio.data.linkedAsRows
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.Board
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.lists.Older
import app.sideline.radio.lists.OlderEvent
import app.sideline.radio.lists.Paged
import app.sideline.radio.lists.afterFirstPage
import app.sideline.radio.lists.newestEpisodes
import app.sideline.radio.lists.next
import app.sideline.radio.lists.offeredChips
import app.sideline.radio.lists.startingFirstPage
import app.sideline.radio.lists.withFirstPage
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.couldNotLoad
import app.sideline.radio.rules.map
import app.sideline.radio.rules.next
import app.sideline.radio.ui.components.Answers
import app.sideline.radio.ui.components.NetworkRetries
import app.sideline.radio.ui.components.failureReason
import app.sideline.radio.ui.components.load
import app.sideline.radio.ui.components.savedChip
import app.sideline.radio.ui.components.savedName
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

// What saved state keeps of the listener's choices.
private const val LIST = "list"
private const val CHIP = "chip"

/** Listen's two lists. */
enum class ListenList { Replays, Podcasts }

/** What Listen shows: the list chosen, each list as far as it has loaded, and [today], which the rows' dates are written from. */
data class ListenState(val list: ListenList, val replays: Load<Replays>, val podcasts: Load<List<LatestEpisode>>, val today: ListenerDay)

/** The replays as Listen shows them, once the unfiltered list has loaded. */
data class Replays(
    /** The sports and conferences of the unfiltered list's loaded pages, whatever [chip] keeps. */
    val chips: List<Chip>,
    /** The chip chosen, or null for All. */
    val chip: Chip?,
    /** What the server lists for [chip], as far as it has loaded. */
    val shown: Load<ReplayRows>,
    /** The listener's teams, which choose the crew a linked row stands for. */
    val starred: Set<String>,
)

/** One row per linked game, newest first, the next older page, and whether the first page is being asked for again. */
data class ReplayRows(val rows: List<Matchup>, val older: Older, val refreshing: Boolean)

class ListenViewModel(
    private val api: ContentApi,
    starred: Flow<Set<String>>,
    liveScores: Flow<Boolean>,
    /** What the lists are asked for and shown at. */
    private val clock: Clock,
    /** Keeps the list and the chip chosen past the end of the process. */
    saved: SavedStateHandle,
    /** Counts the network's returns. */
    core: StateFlow<CoreState>,
    defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val listName = saved.getMutableStateFlow(key = LIST, initialValue = ListenList.Replays.name)
    private val chipName = saved.getMutableStateFlow<String?>(key = CHIP, initialValue = null)

    // Each chip's list (All's under null) once asked for, kept so that a chip chosen again shows it
    // without a request. A list loads the first time it is shown and keeps what it has while it loads again.
    private val replays = MutableStateFlow<Map<Chip?, Load<Paged>>>(emptyMap())
    private val episodes = MutableStateFlow<Load<List<LatestEpisode>>>(Load.Loading)

    private val shownAs = combine(starred, liveScores, ::Pair)

    val state: StateFlow<ListenState> =
        combine(listName, chipName, replays, episodes, shownAs) { listName, chipName, replays, episodes, (starred, scores) ->
            val list = ListenList.valueOf(listName)
            val chip = savedChip(chipName)
            val now = clock.now()
            val zone = clock.zone()
            // Replays are not followed: no board.
            val noBoard = Board()
            ListenState(list, replaysShown(replays, chip, starred) { facts -> present(facts, now, zone, noBoard, scores) }, episodes, ListenerDay(now, zone))
        }
            // Every page loaded is read again on each change: off the main thread.
            .flowOn(defaultDispatcher)
            .stateIn(viewModelScope, SharingStarted.Eagerly, ListenState(list, Load.Loading, Load.Loading, ListenerDay(clock.now(), clock.zone())))

    private val list: ListenList get() = ListenList.valueOf(listName.value)
    private val chip: Chip? get() = savedChip(chipName.value)

    private val fetches = LatestWins<ListenFetch>(viewModelScope)
    private var episodesAsked = false
    private val answers = Answers<ListenFetch>()
    private val retries = NetworkRetries<ListenFetch>(core)

    // The chips whose replays have older pages loaded.
    private val olderLoaded = mutableSetOf<Chip?>()

    init {
        // All's replays, which the chips are offered from; a chip and Podcasts chosen before the process ended too.
        fetchReplays(null, api)
        choose(chip)
        show(list)
    }

    /**
     * For as long as the screen is shown: a list shown that could not load or refresh is asked for again once the network
     * is back. Returns only when cancelled.
     */
    suspend fun whileShown() {
        retries.whileShown(combine(listName, chipName, replays, episodes) { _, _, _, _ -> }) { retryOwed() }
    }

    /** Shows [list], fetching it the first time. */
    fun show(list: ListenList) {
        listName.value = list.name
        when (list) {
            ListenList.Replays -> Unit
            ListenList.Podcasts -> if (!episodesAsked) fetchEpisodes(api)
        }
        refreshIfStale()
    }

    /** Shows the replays [chip] keeps (all of them for null), asking the server for them the first time. */
    fun choose(chip: Chip?) {
        chipName.value = chip.savedName
        if (chip !in replays.value) fetchReplays(chip, api)
        refreshIfStale()
    }

    fun retry() {
        when (list) {
            ListenList.Replays -> fetchReplays(chip, api)
            ListenList.Podcasts -> fetchEpisodes(api)
        }
    }

    /**
     * For a pull to refresh of the list shown: asks the server again for its first page, merged over the
     * pages loaded ([withFirstPage]), and returns once the answer is shown.
     */
    suspend fun refresh() {
        when (list) {
            ListenList.Replays -> fetchReplays(chip, api.revalidating).join()
            ListenList.Podcasts -> fetchEpisodes(api.revalidating).join()
        }
    }

    /**
     * For the screen coming on: asks again for the list shown when its answer has gone stale. Replays with older pages
     * loaded are left for a pull, as a fresh first page that does not reach them would start the list again.
     */
    fun refreshIfStale() {
        val stale = when (list) {
            ListenList.Replays -> chip !in olderLoaded && answers.isStale(ListenFetch.FirstPage(chip), clock.now())
            ListenList.Podcasts -> answers.isStale(ListenFetch.Podcasts, clock.now())
        }
        if (stale) viewModelScope.launch { refresh() }
    }

    /** Asks for the page of the replays shown that comes before the oldest of them. */
    fun loadOlder() {
        val chip = chip
        when (val shown = replays.value[chip]) {
            is Load.Loaded -> if (shown.value.canLoadOlder) fetchOlder(chip, shown.value)

            // A tap that reached the button as another chip was chosen.
            Load.Loading, is Load.Failed, null -> Unit
        }
    }

    /** Asks again for the list shown when it is owed a try now that the network is back: All's too, which the chips are offered from. */
    private fun retryOwed() {
        when (list) {
            ListenList.Replays -> listOf(null, chip).distinct().forEach { shown ->
                val held = replays.value[shown]
                if (held != null && retries.owes(ListenFetch.FirstPage(shown), held.couldNotLoad)) fetchReplays(shown, if (held is Load.Failed) api else api.revalidating)
            }

            ListenList.Podcasts -> episodes.value.let { held ->
                if (retries.owes(ListenFetch.Podcasts, held.couldNotLoad)) fetchEpisodes(if (held is Load.Failed) api else api.revalidating)
            }
        }
    }

    // A chip's first page and its older page are fetched under keys of their own: a refresh cancels any older
    // page under way, while Load older cannot cancel an in-flight pull to refresh.

    private fun fetchReplays(chip: Chip?, from: ContentApi): Job {
        retries.asked(ListenFetch.FirstPage(chip))
        fetches.cancel(ListenFetch.OlderPage(chip))
        replays.update { lists -> lists + (chip to (lists[chip]?.startingFirstPage() ?: Load.Loading)) }
        return fetches.run(ListenFetch.FirstPage(chip), fetch = { load { from.latestReplays(clock.now(), replayFilters(chip)) } }) { result ->
            if (result is LoadEvent.Arrived) answers.answered(ListenFetch.FirstPage(chip), clock.now())
            replays.update { lists -> lists + (chip to lists.getValue(chip).afterFirstPage(result)) }
        }
    }

    private fun fetchOlder(chip: Chip?, shown: Paged) {
        val before = checkNotNull(shown.items.nextPageBefore()) { "Load older is offered only under a list that has replays" }
        replays.update { lists -> lists + (chip to lists.getValue(chip).map { paged -> paged.next(OlderEvent.Asked) }) }
        val fetch = suspend {
            try {
                OlderEvent.Arrived(api.replaysBefore(before, replayFilters(chip)))
            } catch (unreachable: IOException) {
                OlderEvent.LoadFailed(failureReason(unreachable))
            }
        }
        fetches.run(ListenFetch.OlderPage(chip), fetch) { event ->
            if (event is OlderEvent.Arrived) olderLoaded += chip
            replays.update { lists -> lists + (chip to lists.getValue(chip).map { paged -> paged.next(event) }) }
        }
    }

    private fun fetchEpisodes(from: ContentApi): Job {
        episodesAsked = true
        retries.asked(ListenFetch.Podcasts)
        return fetches.run(ListenFetch.Podcasts, fetch = { load { newestEpisodes(from, clock.now(), clock.zone()) } }) { result ->
            if (result is LoadEvent.Arrived) answers.answered(ListenFetch.Podcasts, clock.now())
            episodes.update { held -> held.next(result) }
        }
    }
}

/** What a replay list asks the server for: nothing more for All, a chip's sport or conference otherwise. */
internal fun replayFilters(chip: Chip?): List<ContextFilter> = listOfNotNull(chip?.filter)

/**
 * The replays shown for [chip], from each list in [lists] as far as it has loaded, for the listener's
 * teams [starred], each made a row by [rowOf]. A list missing from [lists] is about to be asked for.
 */
internal fun replaysShown(lists: Map<Chip?, Load<Paged>>, chip: Chip?, starred: Set<String>, rowOf: (BroadcastFacts) -> Matchup): Load<Replays> {
    fun rowsOf(paged: Paged): List<Matchup> = paged.items.facts().map(rowOf)
    return (lists[null] ?: Load.Loading).map { all ->
        val allRows = rowsOf(all)
        Replays(
            // As Live offers them: from the whole list, before its rows are linked.
            chips = offeredChips(allRows, chip),
            chip = chip,
            shown = (lists[chip] ?: Load.Loading).map { paged -> ReplayRows((if (chip == null) allRows else rowsOf(paged)).linkedAsRows(starred), paged.older, paged.refreshing) },
            starred = starred,
        )
    }
}

/** What a fetch of Listen's is for, each its own key in [LatestWins]. */
private sealed interface ListenFetch {
    data class FirstPage(val chip: Chip?) : ListenFetch

    data class OlderPage(val chip: Chip?) : ListenFetch

    data object Podcasts : ListenFetch
}
