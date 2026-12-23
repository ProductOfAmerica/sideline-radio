package app.sideline.radio.ui.podcasts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.Clock
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.LatestWins
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.item
import app.sideline.radio.data.api.nextPageBefore
import app.sideline.radio.data.api.podcastEpisodes
import app.sideline.radio.data.api.podcastEpisodesBefore
import app.sideline.radio.data.plainDescription
import app.sideline.radio.data.toPodcastShow
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.lists.OlderEvent
import app.sideline.radio.lists.Paged
import app.sideline.radio.lists.next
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** A show's page: the show, its description, and its episodes, newest first, as far as they have loaded, dated from [today]. */
data class ShowPage(val show: PodcastShow, val description: String?, val episodes: Paged, val today: ListenerDay)

/**
 * The page of the show [showUid], its episodes asked for at the time and in the zone [clock] gives. [core] counts the
 * network's returns.
 */
class PodcastShowViewModel(private val api: ContentApi, private val showUid: String, private val clock: Clock, core: StateFlow<CoreState>) : ViewModel() {

    private val _state = MutableStateFlow<Load<ShowPage>>(Load.Loading)
    val state: StateFlow<Load<ShowPage>> = _state

    // The first page and the older page are fetched under keys of their own: a first-page refresh cancels
    // any older page under way, while Load older cannot cancel an in-flight pull to refresh.
    private val fetches = LatestWins<ShowFetch>(viewModelScope)
    private val answers = Answers<ShowFetch>()
    private val retries = NetworkRetries<ShowFetch>(core)
    private var olderLoaded = false

    init {
        fetch(api)
    }

    fun retry() {
        // Here only, not in fetch: a refresh keeps the page on screen.
        if (_state.value is Load.Failed) _state.value = Load.Loading
        fetch(api)
    }

    /**
     * For a pull to refresh: asks the server again for the show and its newest episodes, merged over the
     * episodes loaded ([withFirstPage]), and returns once the answer is shown.
     */
    suspend fun refresh() {
        fetch(api.revalidating).join()
    }

    /**
     * For the page coming on: asks again when its answer has gone stale. A page with older episodes loaded is left for a
     * pull, as fresh newest episodes that do not reach them would start the list again.
     */
    fun refreshIfStale() {
        if (!olderLoaded && answers.isStale(ShowFetch.Page, clock.now())) viewModelScope.launch { refresh() }
    }

    /**
     * For as long as the page is shown: one that could not load or refresh is asked for again once the network is back.
     * Returns only when cancelled.
     */
    suspend fun whileShown() {
        retries.whileShown(_state) { shown ->
            if (retries.owes(ShowFetch.Page, shown.couldNotLoad)) {
                if (_state.value is Load.Failed) retry() else fetch(api.revalidating)
            }
        }
    }

    /** Asks for the episodes published before the oldest shown. */
    fun loadOlder() {
        when (val shown = _state.value) {
            is Load.Loaded -> if (shown.value.episodes.canLoadOlder) fetchOlder(shown.value.episodes)

            // The button shows only under a loaded page, which stays loaded.
            Load.Loading, is Load.Failed -> error("Load older tapped with no episodes shown")
        }
    }

    private fun fetch(from: ContentApi): Job {
        retries.asked(ShowFetch.Page)
        fetches.cancel(ShowFetch.OlderPage)
        // The episodes are asked for again from the newest, so an older page under way is dropped and
        // new older-page asks wait until the refresh settles.
        _state.update { shown -> shown.map { page -> page.copy(episodes = page.episodes.next(OlderEvent.RefreshStarted)) } }
        val fetch = suspend {
            load {
                val now = clock.now()
                val zone = clock.zone()
                // Either request failing fails the scope, which cancels the other and rethrows here.
                coroutineScope {
                    val episodes = async { from.podcastEpisodes(showUid, now, zone) }
                    from.item(showUid) to episodes.await()
                }
            }
        }
        return fetches.run(ShowFetch.Page, fetch) { result ->
            if (result is LoadEvent.Arrived) answers.answered(ShowFetch.Page, clock.now())
            _state.update { shown ->
                val settled = when (result) {
                    is LoadEvent.LoadFailed -> shown.map(ShowPage::afterFailedRefresh)
                    is LoadEvent.Arrived, is LoadEvent.Saved -> shown
                }
                val held = settled.map(ShowPage::episodes)
                settled.next(result.map { (show, episodes) -> ShowPage(show.toPodcastShow(), show.plainDescription(), held.withFirstPage(episodes), ListenerDay(clock.now(), clock.zone())) })
            }
        }
    }

    private fun fetchOlder(episodes: Paged) {
        val before = checkNotNull(episodes.items.nextPageBefore()) { "Load older is offered only under a list that has episodes" }
        updateEpisodes(OlderEvent.Asked)
        val fetch = suspend {
            try {
                OlderEvent.Arrived(api.podcastEpisodesBefore(showUid, before))
            } catch (unreachable: IOException) {
                OlderEvent.LoadFailed(failureReason(unreachable))
            }
        }
        fetches.run(ShowFetch.OlderPage, fetch) { event ->
            if (event is OlderEvent.Arrived) olderLoaded = true
            updateEpisodes(event)
        }
    }

    private fun updateEpisodes(event: OlderEvent) = _state.update { shown -> shown.map { page -> page.copy(episodes = page.episodes.next(event)) } }
}

/** This page once a refresh of it failed: its episodes, if they were refreshing, stop. */
private fun ShowPage.afterFailedRefresh(): ShowPage = if (episodes.refreshing) copy(episodes = episodes.next(OlderEvent.RefreshFailed)) else this

/** What a fetch of a show page's is for, each its own key in [LatestWins]. */
private enum class ShowFetch { Page, OlderPage }
