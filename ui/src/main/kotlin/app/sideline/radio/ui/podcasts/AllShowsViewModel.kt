package app.sideline.radio.ui.podcasts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.Clock
import app.sideline.radio.core.CoreState
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.podcastShows
import app.sideline.radio.data.api.savedPodcastShows
import app.sideline.radio.data.toPodcastShow
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.invalidTransition
import app.sideline.radio.ui.components.Answers
import app.sideline.radio.ui.components.NetworkRetries
import app.sideline.radio.ui.components.failureReason
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

sealed interface AllShowsState {
    data object Loading : AllShowsState
    data class Loaded(val shows: List<PodcastShow>, val lastRefresh: LastRefresh) : AllShowsState

    /**
     * A request is under way, for a pull to refresh or behind the saved list at a cold start.
     * [shown] stays on screen until the answer, and after a failed one.
     */
    data class Refreshing(val shown: Loaded) : AllShowsState

    /** Only when no list was shown. */
    data class Failed(val reason: String) : AllShowsState
}

/** Every show, as asked for at the time and in the zone [clock] gives. [core] counts the network's returns. */
class AllShowsViewModel(private val api: ContentApi, private val clock: Clock, core: StateFlow<CoreState>) : ViewModel() {

    private val _state = MutableStateFlow<AllShowsState>(AllShowsState.Loading)
    val state: StateFlow<AllShowsState> = _state

    private val answers = Answers<Unit>()
    private val retries = NetworkRetries<Unit>(core)

    init {
        load(api)
    }

    fun retry() {
        val before = _state.value
        send(AllShowsEvent.Retry)
        when (before) {
            is AllShowsState.Failed -> load(api)
            AllShowsState.Loading, is AllShowsState.Loaded, is AllShowsState.Refreshing -> Unit
        }
    }

    /** For a pull to refresh: asks the server again, and returns once the answer is shown. */
    suspend fun refresh() {
        val before = _state.value
        send(AllShowsEvent.Refresh)
        when (before) {
            is AllShowsState.Failed, is AllShowsState.Loaded -> load(api.revalidating).join()

            // Already under way.
            AllShowsState.Loading, is AllShowsState.Refreshing -> Unit
        }
    }

    /** For the page coming on: asks again for a list whose answer has gone stale. */
    fun refreshIfStale() {
        if (answers.isStale(Unit, clock.now())) viewModelScope.launch { refresh() }
    }

    /**
     * For as long as the page is shown: a list that could not load or refresh is asked for again once the network is back.
     * Returns only when cancelled.
     */
    suspend fun whileShown() {
        retries.whileShown(_state) { shown ->
            if (retries.owes(Unit, shown.couldNotLoad)) retryOwed()
        }
    }

    private fun retryOwed() {
        when (_state.value) {
            is AllShowsState.Failed -> retry()

            is AllShowsState.Loaded -> {
                send(AllShowsEvent.Refresh)
                load(api.revalidating)
            }

            // Under way already.
            AllShowsState.Loading, is AllShowsState.Refreshing -> Unit
        }
    }

    private fun load(from: ContentApi): Job = viewModelScope.launch {
        retries.asked(Unit)
        when (_state.value) {
            AllShowsState.Loading -> from.savedPodcastShows(clock.now())?.let { saved -> send(AllShowsEvent.Saved(saved.map { item -> item.toPodcastShow() })) }
            is AllShowsState.Loaded, is AllShowsState.Refreshing, is AllShowsState.Failed -> Unit
        }
        send(
            try {
                AllShowsEvent.Arrived(from.podcastShows(clock.now(), clock.zone()).map { it.toPodcastShow() }).also { answers.answered(Unit, clock.now()) }
            } catch (unreachable: IOException) {
                AllShowsEvent.LoadFailed(failureReason(unreachable))
            },
        )
    }

    private fun send(event: AllShowsEvent) = _state.update { it.next(event) }
}

private val AllShowsState.couldNotLoad: Boolean
    get() = when (this) {
        AllShowsState.Loading, is AllShowsState.Refreshing -> false
        is AllShowsState.Loaded -> lastRefresh == LastRefresh.Failed
        is AllShowsState.Failed -> true
    }

private sealed interface AllShowsEvent {
    /** The list as last kept on this device, shown while the real request runs. */
    data class Saved(val shows: List<PodcastShow>) : AllShowsEvent
    data class Arrived(val shows: List<PodcastShow>) : AllShowsEvent
    data class LoadFailed(val reason: String) : AllShowsEvent
    data object Retry : AllShowsEvent
    data object Refresh : AllShowsEvent
}

// A second "Try again" tap can arrive before the button leaves the screen: it changes nothing.
private fun AllShowsState.next(event: AllShowsEvent): AllShowsState = when (this) {
    AllShowsState.Loading -> loadingAfter(event)

    is AllShowsState.Failed -> when (event) {
        AllShowsEvent.Retry, AllShowsEvent.Refresh -> AllShowsState.Loading
        is AllShowsEvent.Saved, is AllShowsEvent.Arrived, is AllShowsEvent.LoadFailed -> invalidTransition(this, event)
    }

    is AllShowsState.Loaded -> when (event) {
        AllShowsEvent.Retry -> this
        AllShowsEvent.Refresh -> AllShowsState.Refreshing(this)
        is AllShowsEvent.Saved, is AllShowsEvent.Arrived, is AllShowsEvent.LoadFailed -> invalidTransition(this, event)
    }

    is AllShowsState.Refreshing -> refreshingAfter(event)
}

private fun loadingAfter(event: AllShowsEvent): AllShowsState = when (event) {
    is AllShowsEvent.Saved -> AllShowsState.Refreshing(AllShowsState.Loaded(event.shows, LastRefresh.Ok))
    is AllShowsEvent.Arrived -> AllShowsState.Loaded(event.shows, LastRefresh.Ok)
    is AllShowsEvent.LoadFailed -> AllShowsState.Failed(event.reason)
    AllShowsEvent.Retry, AllShowsEvent.Refresh -> AllShowsState.Loading
}

private fun AllShowsState.Refreshing.refreshingAfter(event: AllShowsEvent): AllShowsState = when (event) {
    is AllShowsEvent.Saved -> invalidTransition(this, event)

    is AllShowsEvent.Arrived -> AllShowsState.Loaded(event.shows, LastRefresh.Ok)

    is AllShowsEvent.LoadFailed -> shown.copy(lastRefresh = LastRefresh.Failed)

    // A pull on the screen shown again while the first is under way.
    AllShowsEvent.Retry, AllShowsEvent.Refresh -> this
}
