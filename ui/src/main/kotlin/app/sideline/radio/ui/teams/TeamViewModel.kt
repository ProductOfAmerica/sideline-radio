package app.sideline.radio.ui.teams

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.LatestWins
import app.sideline.radio.core.Listed
import app.sideline.radio.core.SurfaceEvent
import app.sideline.radio.core.restored
import app.sideline.radio.core.shown
import app.sideline.radio.core.todayListed
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Favorites
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.liveAndUpcoming
import app.sideline.radio.data.api.nextGames
import app.sideline.radio.data.api.replays
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.couldNotLoad
import app.sideline.radio.rules.next
import app.sideline.radio.ui.components.Answers
import app.sideline.radio.ui.components.NetworkRetries
import app.sideline.radio.ui.components.load
import app.sideline.radio.ui.components.savedChip
import app.sideline.radio.ui.components.savedName
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

// What saved state keeps of the listener's choice.
private const val CHIP = "chip"

/**
 * A school's page, a national show's too. On opening it asks for today's broadcasts, the latest replays and the
 * broadcasts its next game is found in, of every entry of the school ([Favorites.sameSchool]), one request for each
 * list, and reads the school list for its website (this entry's) and sports (all its entries'), at the time and in the
 * zone [clock] gives.
 */
class TeamViewModel(
    private val api: ContentApi,
    private val core: Core,
    private val favorites: Favorites,
    private val sourceUid: String,
    private val clock: Clock,
    /** Keeps the chip chosen past the end of the process. */
    private val savedState: SavedStateHandle,
) : ViewModel() {

    private val today = MutableStateFlow<Load<SchoolDay>>(Load.Loading)
    private val replays = MutableStateFlow(ChipReplays(chip = savedChip(savedState[CHIP]), replays = Load.Loading))

    /** Today's list as the core's catalog holds it, read again before each list goes up: see schoolPage. */
    private val saved = MutableStateFlow<List<ContentItem>>(emptyList())

    private val next = MutableStateFlow(NextGames(holdsReplays = true))

    // Rows are made at the core's time as it moves, so their status follows the clock.
    val state: StateFlow<SchoolPage> =
        combine(core.state, today, replays, saved, next) { state, today, replays, saved, next ->
            schoolPage(sourceUid, today, replays, state, saved, next)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, SchoolPage.Reading)

    private val fetches = LatestWins<TeamFetch>(viewModelScope)
    private val surface = core.surface()

    // A surface of its own, so that neither list's answer can list over the other's.
    private val nextSurface = core.surface()
    private val answers = Answers<TeamFetch>()
    private val retries = NetworkRetries<TeamFetch>(core.state)

    init {
        addCloseable(AutoCloseable { core.post(SurfaceEvent.Lists(surface, listed = null)) })
        addCloseable(AutoCloseable { core.post(SurfaceEvent.Lists(nextSurface, listed = null)) })
        fetchToday(api)
        fetchNext(api)
        fetchReplays(api)
    }

    /** Narrows the page to [chip]'s sport, or shows all for null: today's rows on the phone, the replays by a request. */
    fun choose(chip: Chip?) {
        if (chip == replays.value.chip) return
        savedState[CHIP] = chip.savedName
        replays.update { it.next(ReplaysEvent.Chosen(chip)) }
        fetchReplays(api)
    }

    /** Asks again for what failed with nothing to show. */
    fun retry() {
        if (today.value is Load.Failed) {
            today.value = Load.Loading
            fetchToday(api)
        }
        if (replays.value.replays is Load.Failed) {
            replays.update { it.next(ReplaysEvent.Retried) }
            fetchReplays(api)
        }
        // Its failure shows nothing to tap, so it is asked again with the others.
        if (next.value.items is Load.Failed) fetchNext(api)
    }

    /** For a pull to refresh: asks the server again, and returns once the answers are shown. */
    suspend fun refresh() {
        joinAll(fetchToday(api.revalidating), fetchReplays(api.revalidating), fetchNext(api.revalidating))
    }

    /**
     * For as long as the page is shown: the core wakes for today's rows and the next game at each moment one of them
     * next reads otherwise, with no request, and follows the live scores they want. A replay reads the same at any time.
     * A list whose answer has gone stale is asked for again as the page comes on, and one that could not load once the
     * network is back. Returns only when cancelled.
     */
    suspend fun whileShown() {
        if (answers.isStale(TeamFetch.Today, clock.now())) fetchToday(api.revalidating)
        if (answers.isStale(TeamFetch.Replays, clock.now())) fetchReplays(api.revalidating)
        if (answers.isStale(TeamFetch.Next, clock.now())) fetchNext(api.revalidating)
        coroutineScope {
            launch { core.shown(nextSurface) }
            launch { retries.whileShown(combine(today, replays, next) { _, _, _ -> }) { retryOwed() } }
            core.shown(surface)
        }
    }

    /** Stars or unstars this school. */
    fun toggleStar() {
        viewModelScope.launch { favorites.toggle(sourceUid) }
    }

    /** Asks again for each list owed a try now that the network is back. */
    private fun retryOwed() {
        val day = today.value
        if (retries.owes(TeamFetch.Today, day.couldNotLoad)) {
            if (day is Load.Failed) today.value = Load.Loading
            fetchToday(if (day is Load.Failed) api else api.revalidating)
        }
        val shown = replays.value.replays
        if (retries.owes(TeamFetch.Replays, shown.couldNotLoad)) {
            if (shown is Load.Failed) replays.update { it.next(ReplaysEvent.Retried) }
            fetchReplays(if (shown is Load.Failed) api else api.revalidating)
        }
        val ahead = next.value.items
        if (retries.owes(TeamFetch.Next, ahead.couldNotLoad)) fetchNext(if (ahead is Load.Failed) api else api.revalidating)
    }

    // A new fetch replaces the one under way for its list, so an older answer cannot land after it.

    private fun fetchToday(from: ContentApi): Job {
        retries.asked(TeamFetch.Today)
        val fetch = suspend {
            val result = load { schoolDayFrom(from, clock, favorites, sourceUid) }
            readSaved()
            result
        }
        return fetches.run(TeamFetch.Today, fetch) { result ->
            if (result is LoadEvent.Arrived) answers.answered(TeamFetch.Today, clock.now())
            // Offline, the request fails a minute after the page was last shown, as the HTTP cache keeps it no longer.
            // Today's list in the catalog then stands in, as it does on Live, and the failure keeps it as maybe out of date.
            val stands = if (result is LoadEvent.LoadFailed && today.value is Load.Loading) savedDay() else null
            if (stands != null) showToday(today.value.next(LoadEvent.Saved(stands)))
            showToday(today.value.next(result))
        }
    }

    /** Lists [next]'s broadcasts in the core, then shows it, so that the state its rows are made with dates from after it. */
    private suspend fun showToday(next: Load<SchoolDay>) {
        val items = when (next) {
            Load.Loading, is Load.Failed -> emptyList()
            is Load.Loaded -> next.value.items
        }
        core.after(SurfaceEvent.Lists(surface, Listed.Own(items)))
        // Before today's list turns from Failed, so the replays on screen are not held again by a retry.
        if (next is Load.Failed) this.next.update { held -> held.copy(holdsReplays = false) }
        today.value = next
    }

    private fun fetchNext(from: ContentApi): Job {
        retries.asked(TeamFetch.Next)
        val fetch = suspend {
            val result = load { from.nextGames(clock.now(), clock.zone(), schoolFilters(favorites.entriesOf(sourceUid), chip = null)) }
            readSaved()
            result
        }
        return fetches.run(TeamFetch.Next, fetch) { result ->
            if (result is LoadEvent.Arrived) answers.answered(TeamFetch.Next, clock.now())
            val items = next.value.items.next(result)
            // Listed for its wakes only: a game still to start has no live score.
            core.after(SurfaceEvent.Lists(nextSurface, Listed.Own((items as? Load.Loaded)?.value.orEmpty(), wantsScores = false)))
            next.update { held -> held.copy(items = items) }
        }
    }

    /** [savedSchoolDay] from today's list in the catalog and the school list this process has, or null when the catalog has no list. */
    private suspend fun savedDay(): SchoolDay? {
        val items = core.restored().todayListed(clock.now()) ?: return null
        return savedSchoolDay(sourceUid, sources = api.schoolList.first().orEmpty(), entries = favorites.entriesOf(sourceUid), saved = items)
    }

    /** Before either list goes up, whichever is first, so its rows come up with the logos found in it. */
    private suspend fun readSaved() {
        saved.value = core.restored().todayListed(clock.now()).orEmpty()
    }

    private fun fetchReplays(from: ContentApi): Job {
        retries.asked(TeamFetch.Replays)
        val chip = replays.value.chip
        val fetch = suspend {
            val result = load { from.replays(clock.now(), schoolFilters(favorites.entriesOf(sourceUid), chip)) }
            readSaved()
            result
        }
        return fetches.run(TeamFetch.Replays, fetch) { result ->
            if (result is LoadEvent.Arrived) answers.answered(TeamFetch.Replays, clock.now())
            replays.update { held -> held.next(ReplaysEvent.Loaded(chip, result)) }
        }
    }
}

/** A school page's three lists, each fetched under its own key in [LatestWins]. */
private enum class TeamFetch { Today, Replays, Next }

/** [uid]'s school's entries: read from memory once Search has listed the school, from the HTTP cache after the app was closed. */
private suspend fun Favorites.entriesOf(uid: String): Set<String> = sameSchool.first().of(uid)

private suspend fun schoolDayFrom(from: ContentApi, clock: Clock, favorites: Favorites, sourceUid: String): SchoolDay {
    val now = clock.now()
    val zone = clock.zone()
    val entries = favorites.entriesOf(sourceUid)
    return coroutineScope {
        val live = async { from.liveAndUpcoming(now, zone, schoolFilters(entries, chip = null)) }
        // Its website and sports, from the school list, which the HTTP cache keeps for a day (see ContentApi.sources).
        schoolDay(sourceUid, sources = from.sources(), entries = entries, items = live.await())
    }
}
