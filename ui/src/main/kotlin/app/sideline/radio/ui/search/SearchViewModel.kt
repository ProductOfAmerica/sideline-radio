package app.sideline.radio.ui.search

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.CatalogEvent
import app.sideline.radio.core.CatalogList
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.LatestWins
import app.sideline.radio.core.Listed
import app.sideline.radio.core.SurfaceEvent
import app.sideline.radio.core.refresh
import app.sideline.radio.core.refreshAsNetworkReturns
import app.sideline.radio.core.shown
import app.sideline.radio.data.Favorites
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.School
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.searchBroadcasts
import app.sideline.radio.data.api.searchEpisodes
import app.sideline.radio.data.toPodcastEpisode
import app.sideline.radio.lists.Asking
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.SearchEvent
import app.sideline.radio.lists.SearchPage
import app.sideline.radio.lists.SearchState
import app.sideline.radio.lists.Searched
import app.sideline.radio.lists.Trigger
import app.sideline.radio.lists.next
import app.sideline.radio.lists.searchState
import app.sideline.radio.lists.searchTerm
import app.sideline.radio.lists.whenAsked
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.couldNotLoad
import app.sideline.radio.ui.components.NetworkRetries
import app.sideline.radio.ui.components.load
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// What saved state keeps of the field.
private const val QUERY = "query"

class SearchViewModel(
    private val api: ContentApi,
    private val core: Core,
    private val favorites: Favorites,
    /** What the service is asked at. */
    private val clock: Clock,
    /** Keeps the query past the end of the process, from which its results are asked for again. */
    savedState: SavedStateHandle,
    defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    /** The search field. Schools are matched on the phone as it changes; see SearchQuery.kt for when the service is asked. */
    val search = savedState.get<String>(QUERY)?.let { query -> TextFieldState(query) } ?: TextFieldState()

    private val text = snapshotFlow { search.text.toString() }
    private val searched = MutableStateFlow<Searched>(Searched.None)

    // Rows are made off the main thread, at the core's time as it moves, so their status follows the clock.
    val state: StateFlow<SearchState> =
        combine(text, searched, core.state) { text, searched, state ->
            withContext(defaultDispatcher) {
                searchState(text, searched, state)
            }
        }
            .filterNotNull()
            .stateIn(viewModelScope, SharingStarted.Eagerly, SearchState(query = "", starred = emptySet(), page = SearchPage.Browse(Load.Loading), lastRefresh = LastRefresh.Ok))

    private val searchKeys = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val fetches = LatestWins<SearchFetch>(viewModelScope)
    private val retries = NetworkRetries<SearchFetch>(core.state)
    private val surface = core.surface()

    init {
        addCloseable(AutoCloseable { core.post(SurfaceEvent.Lists(surface, listed = null)) })
        // Listed before anything is found too, as the school list finds logos in today's list.
        core.post(SurfaceEvent.Lists(surface, Listed.Found(emptyList())))
        core.post(CatalogEvent.Needed(CatalogList.Schools))
        viewModelScope.launch { text.collect { query -> savedState[QUERY] = query } }
        viewModelScope.launch {
            merge(
                text.map { Settling(searchTerm(it), Trigger.Typing) }.distinctUntilChanged(),
                searchKeys.map { Settling(searchTerm(search.text.toString()), Trigger.SearchKey) },
            ).collectLatest { settling ->
                // A newer settling cancels this one's pause, and with it a query typed past.
                when (val asking = whenAsked(settling.term, searched.value, settling.trigger)) {
                    Asking.No -> Unit

                    is Asking.After -> {
                        delay(asking.pause)
                        settle(SearchEvent.Asked(asking.term))
                        fetchBroadcasts(api, asking.term)
                        fetchEpisodes(api, asking.term)
                    }
                }
            }
        }
    }

    /** The keyboard's search key: asks at once for the query in the field, unless it is already asked. */
    fun searchNow() {
        searchKeys.tryEmit(Unit)
    }

    fun retrySchools() {
        core.post(CatalogEvent.Needed(CatalogList.Schools))
    }

    fun retryBroadcasts() {
        fetchBroadcasts(api, searched.value.askedTerm())
    }

    fun retryEpisodes() {
        fetchEpisodes(api, searched.value.askedTerm())
    }

    /** For a pull to refresh: asks the server again for what is shown, and returns once the answers are in. */
    suspend fun refresh() {
        // The answers of the query asked last are shown only while the field still holds it.
        val shown = when (val last = searched.value) {
            Searched.None -> null
            is Searched.For -> last.term.takeIf { it == searchTerm(search.text.toString()) }
        }
        val jobs = buildList {
            add(viewModelScope.launch { core.refresh(CatalogList.Schools) })
            if (shown != null) {
                add(fetchBroadcasts(api.revalidating, shown))
                add(fetchEpisodes(api.revalidating, shown))
            }
        }
        jobs.joinAll()
    }

    /**
     * For as long as the screen is shown: the core wakes for the result rows at each moment one of them next reads
     * otherwise, and as today's list lending the logos changes, with no request, and follows the live scores the rows
     * want; what is shown and could not load is asked for again once the network is back. Returns only when cancelled.
     */
    suspend fun whileShown() {
        coroutineScope {
            launch { core.refreshAsNetworkReturns(flowOf(listOf(CatalogList.Schools))) }
            launch { retries.whileShown(combine(text, searched) { _, _ -> }) { retryOwed() } }
            core.shown(surface)
        }
    }

    fun toggleStar(school: School) {
        viewModelScope.launch { favorites.toggle(school.id) }
    }

    fun acknowledgeReset() {
        viewModelScope.launch { favorites.acknowledgeReset() }
    }

    /** Asks again for each group of the results shown that is owed a try now that the network is back. */
    private fun retryOwed() {
        val last = searched.value as? Searched.For ?: return
        // Shown only while the field still holds the query.
        if (last.term != searchTerm(search.text.toString())) return
        if (retries.owes(SearchFetch.Broadcasts, last.broadcasts.couldNotLoad)) {
            fetchBroadcasts(if (last.broadcasts is Load.Failed) api else api.revalidating, last.term)
        }
        if (retries.owes(SearchFetch.Episodes, last.episodes.couldNotLoad)) {
            fetchEpisodes(if (last.episodes is Load.Failed) api else api.revalidating, last.term)
        }
    }

    // Each fetch replaces the one under way for its group, so an older answer cannot land after it, and a newer
    // query's fetch cancels the older query's.

    private fun fetchBroadcasts(from: ContentApi, term: String): Job {
        retries.asked(SearchFetch.Broadcasts)
        return fetches.run(SearchFetch.Broadcasts, fetch = { load { from.searchBroadcasts(term, clock.now(), clock.zone()) } }) { result ->
            settle(SearchEvent.BroadcastsLoaded(term, result))
        }
    }

    /**
     * Applies [event], whose broadcasts the core lists first, so that the state the rows are made with dates from after
     * them. Only one fetch of the broadcasts runs at a time, and only it and an asking change them, so they are as listed.
     */
    private suspend fun settle(event: SearchEvent) {
        core.after(SurfaceEvent.Lists(surface, Listed.Found(searched.value.next(event).found())))
        searched.update { last -> last.next(event) }
    }

    private fun fetchEpisodes(from: ContentApi, term: String): Job {
        retries.asked(SearchFetch.Episodes)
        return fetches.run(SearchFetch.Episodes, fetch = { load { from.searchEpisodes(term, clock.now(), clock.zone()).map(ContentItem::withShow) } }) { result ->
            searched.update { last -> last.next(SearchEvent.EpisodesLoaded(term, result)) }
        }
    }
}

/** Search's two groups found by the service, each fetched under its own key in [LatestWins]. */
private enum class SearchFetch { Broadcasts, Episodes }

private data class Settling(val term: String?, val trigger: Trigger)

/** The broadcasts the service found for the query asked last, as far as they have loaded. */
private fun Searched.found(): List<ContentItem> = when (this) {
    Searched.None -> emptyList()

    is Searched.For -> when (val found = broadcasts) {
        Load.Loading, is Load.Failed -> emptyList()
        is Load.Loaded -> found.value
    }
}

/** The query asked last, for a Try again on one of its groups. */
private fun Searched.askedTerm(): String = when (this) {
    Searched.None -> error("Nothing has been searched for, so there is nothing to ask again")
    is Searched.For -> term
}

/**
 * A found episode with its show as the search sent it: its id and title, which name it on the row and
 * under the player, and its artwork, which the row shows when the episode has none. With no show when
 * the id or the title is missing.
 */
private fun ContentItem.withShow(): LatestEpisode {
    val showUid = parentContentUid
    val showItem = parentContent
    val showTitle = showItem?.title
    val show = if (showUid != null && showTitle != null) {
        // As data/Podcast.kt reads a show's artwork: one show sends {"url": ""} when it has none.
        val artwork = showItem.image?.url?.takeIf { it.isNotBlank() }
        PodcastShow(id = showUid, title = showTitle, school = null, artworkUrl = artwork, episodeCount = null, appleLink = null, spotifyLink = null)
    } else {
        null
    }
    return LatestEpisode(toPodcastEpisode(), show)
}
