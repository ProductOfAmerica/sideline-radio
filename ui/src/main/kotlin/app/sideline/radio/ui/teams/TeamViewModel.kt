package app.sideline.radio.ui.teams

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.Core
import app.sideline.radio.core.LatestWins
import app.sideline.radio.core.Listed
import app.sideline.radio.core.SurfaceEvent
import app.sideline.radio.core.restored
import app.sideline.radio.core.shown
import app.sideline.radio.core.todayListed
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Favorites
import app.sideline.radio.data.School
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.liveAndUpcoming
import app.sideline.radio.data.api.replays
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.next
import app.sideline.radio.ui.components.load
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
import kotlinx.datetime.TimeZone
import kotlin.time.Clock

/**
 * A school's page (frame 14), a national show's too. On opening it asks for today's broadcasts and the latest
 * replays of every entry of the school ([Favorites.sameSchool]), one request for each list, and reads the school
 * list for its website (this entry's) and sports (all its entries').
 */
class TeamViewModel(
    private val api: ContentApi,
    private val core: Core,
    private val favorites: Favorites,
    private val sourceUid: String,
) : ViewModel() {

    private val today = MutableStateFlow<Load<SchoolDay>>(Load.Loading)
    private val replays = MutableStateFlow(ChipReplays(chip = null, replays = Load.Loading))

    /** Today's list as the core's catalog holds it, read again before each list goes up: see schoolPage. */
    private val saved = MutableStateFlow<List<ContentItem>>(emptyList())

    // Rows are made at the core's time as it moves, so their status follows the clock.
    val state: StateFlow<SchoolPage> =
        combine(core.state, today, replays, saved) { state, today, replays, saved ->
            schoolPage(sourceUid, today, replays, state, TimeZone.currentSystemDefault(), saved)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, SchoolPage.Reading)

    private val fetches = LatestWins<TeamFetch>(viewModelScope)
    private val surface = core.surface()

    init {
        addCloseable(AutoCloseable { core.post(SurfaceEvent.Lists(surface, listed = null)) })
        fetchToday(api)
        fetchReplays(api)
    }

    /** Narrows the page to [chip]'s sport, or shows all for null: today's rows on the phone, the replays by a request. */
    fun choose(chip: Chip?) {
        if (chip == replays.value.chip) return
        replays.update { it.next(ReplaysEvent.Chosen(chip)) }
        fetchReplays(api)
    }

    /** Asks again for what failed with nothing to show. */
    fun retry() {
        if (today.value is Load.Failed) fetchToday(api)
        if (replays.value.replays is Load.Failed) fetchReplays(api)
    }

    /** For a pull to refresh: asks the server again, and returns once the answers are shown. */
    suspend fun refresh() {
        joinAll(fetchToday(api.revalidating), fetchReplays(api.revalidating))
    }

    /**
     * For as long as the page is shown: the core wakes for today's rows at each moment one of them next reads
     * otherwise, with no request, and follows the live scores they want. A replay reads the same at any time.
     * Returns only when cancelled.
     */
    suspend fun whileShown() {
        core.shown(surface)
    }

    /** Stars or unstars this school. */
    fun toggleStar() {
        viewModelScope.launch { favorites.toggle(sourceUid) }
    }

    /** Stars or unstars [school], the one whose broadcast a row is. */
    fun toggleRowStar(school: School) {
        viewModelScope.launch { favorites.toggle(school.id) }
    }

    // A new fetch replaces the one under way for its list, so an older answer cannot land after it.

    private fun fetchToday(from: ContentApi): Job {
        val fetch = suspend {
            val result = load {
                val now = Clock.System.now()
                val entries = entries()
                coroutineScope {
                    val live = async { from.liveAndUpcoming(now, TimeZone.currentSystemDefault(), schoolFilters(entries, chip = null)) }
                    // Its website and sports, from the school list, which the HTTP cache keeps for a day (see ContentApi.sources).
                    schoolDay(sourceUid, sources = from.sources(), entries = entries, items = live.await())
                }
            }
            readSaved()
            result
        }
        return fetches.run(TeamFetch.Today, fetch) { result ->
            // Lists next's broadcasts in the core, then shows it, so that the state its rows are made with dates from after it.
            suspend fun show(next: Load<SchoolDay>) {
                val items = when (next) {
                    Load.Loading, is Load.Failed -> emptyList()
                    is Load.Loaded -> next.value.items
                }
                core.after(SurfaceEvent.Lists(surface, Listed.Own(items)))
                today.value = next
            }

            // Offline, the request fails a minute after the page was last shown, as the HTTP cache keeps it no longer.
            // Today's list in the catalog then stands in, as it does on Live, and the failure keeps it as maybe out of date.
            if (result is LoadEvent.LoadFailed && today.value is Load.Loading) savedDay()?.let { day -> show(today.value.next(LoadEvent.Saved(day))) }
            show(today.value.next(result))
        }
    }

    /** [savedSchoolDay] from today's list in the catalog and the school list this process has, or null when the catalog has no list. */
    private suspend fun savedDay(): SchoolDay? {
        val items = core.restored().todayListed(Clock.System.now()) ?: return null
        return savedSchoolDay(sourceUid, sources = api.schoolList.first().orEmpty(), entries = entries(), saved = items)
    }

    /** Before either list goes up, whichever is first, so its rows come up with the logos found in it. */
    private suspend fun readSaved() {
        saved.value = core.restored().todayListed(Clock.System.now()).orEmpty()
    }

    private fun fetchReplays(from: ContentApi): Job {
        val chip = replays.value.chip
        val fetch = suspend {
            val result = load { from.replays(Clock.System.now(), schoolFilters(entries(), chip)) }
            readSaved()
            result
        }
        return fetches.run(TeamFetch.Replays, fetch) { result -> replays.update { held -> held.next(ReplaysEvent.Loaded(chip, result)) } }
    }

    /** This school's entries: read from memory once Search has listed the school, from the HTTP cache after the app was closed. */
    private suspend fun entries(): Set<String> = favorites.sameSchool.first().of(sourceUid)
}

/** A school page's two lists, each fetched under its own key in [LatestWins]. */
private enum class TeamFetch { Today, Replays }
