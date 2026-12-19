package app.sideline.radio.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.Clock
import app.sideline.radio.data.BroadcastFacts
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.ContentType
import app.sideline.radio.data.api.item
import app.sideline.radio.data.api.savedPodcastShows
import app.sideline.radio.data.facts
import app.sideline.radio.data.present
import app.sideline.radio.data.schoolColors
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.toPodcastShow
import app.sideline.radio.data.toSchool
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.ShownBoard
import app.sideline.radio.ui.components.load
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import java.io.IOException
import kotlin.time.Instant

/** Fetches the loaded item when the page opens and whenever another item starts, but for another crew of the game on screen. Never on a timer. */
class PlayerViewModel(
    private val api: ContentApi,
    mediaIds: Flow<String?>,
    /** Whether the listener has the live scores switched on. */
    liveScores: Flow<Boolean>,
    /** The live scores as the rows show them ([app.sideline.radio.AppGraph.shownBoard]). */
    boards: Flow<ShownBoard>,
    /** What a fetched broadcast's row is read at. */
    private val clock: Clock,
    /** Where the school list is read into colors, off the main thread. */
    defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val fetched = MutableStateFlow<PlayerPageState>(PlayerPageState.Loading)

    /** The facts of the last broadcast fetched, for [state] to present its row with the live scores. */
    private val fetchedBroadcast = MutableStateFlow<FetchedBroadcast?>(null)

    /**
     * [fetched], its game as the live scores have it, the playing game's hold included ([present]); with the scores, and
     * the links that give a result away, taken out while the listener has them switched off.
     */
    val state: StateFlow<PlayerPageState> =
        combine(fetched, fetchedBroadcast, liveScores, boards) { page, broadcast, scoresOn, board -> page.presented(broadcast, board, scoresOn) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, PlayerPageState.Loading)

    /** Each school's color by its school id, as the school list this process has gives them: a game's away side's in its wash. */
    val knownSchoolColors: StateFlow<Map<Int, ArgbColor>> = api.schoolList.map { sources -> sources?.let(::schoolColors).orEmpty() }
        .flowOn(defaultDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyMap())

    /** A second look for the episode's show, after a failed one. */
    private var showRetry: Job? = null

    init {
        viewModelScope.launch {
            // collectLatest drops the fetch for an item that is no longer playing.
            mediaIds.filterNotNull().distinctUntilChanged().collectLatest(::fetch)
        }
    }

    /** Looks for the episode's show again, when its lookup failed and the page still shows it. */
    fun retryShow() {
        val uid = fetched.value.failedShow() ?: return
        showRetry?.cancel()
        showRetry = viewModelScope.launch { lookUpShow(uid) }
    }

    private suspend fun fetch(mediaId: String) {
        // Before the page moves on, so its answer cannot land on another item's page.
        showRetry?.cancel()
        publish(PlayerPageEvent.ItemChanged(mediaId))
        // Another crew of the game on screen: it stays (see on).
        if (fetched.value is PlayerPageState.Loaded) return
        val item = try {
            api.item(mediaId)
        } catch (_: IOException) {
            publish(PlayerPageEvent.FetchFailed)
            return
        }
        show(mediaId, item)
    }

    /** The page for [item], fetched for [mediaId]. An episode's show is looked up next. */
    private suspend fun show(mediaId: String, item: ContentItem) {
        if (item.type != ContentType.PodcastEpisode.wire) {
            val now = clock.now()
            val zone = clock.zone()
            val facts = item.facts()
            fetchedBroadcast.value = FetchedBroadcast(mediaId, facts, now, zone)
            // Scores off until state presents it, so a row it does not present gives no result away.
            publish(PlayerPageEvent.Fetched(mediaId, PlayerDetails.Broadcast(present(facts, now, zone, Board(), scoresOn = false))))
        } else {
            val showUid = item.parentContentUid
            val school = item.sources.firstOrNull()?.toSchool()
            publish(PlayerPageEvent.Fetched(mediaId, PlayerDetails.Episode(item.publishDate, showUid?.let { ShowLookup(it, Load.Loading) }, ListenerDay(clock.now(), clock.zone()), school)))
            showUid?.let { lookUpShow(it) }
        }
    }

    /** From the shows list Listen saved when it has the show, else from the API. */
    private suspend fun lookUpShow(uid: String) {
        val event = load {
            (api.savedPodcastShows(clock.now())?.firstOrNull { it.contentUid == uid } ?: api.item(uid)).toPodcastShow()
        }
        publish(PlayerPageEvent.ShowLookedUp(event))
    }

    private fun publish(event: PlayerPageEvent) = fetched.update { it.on(event) }
}

/** The broadcast fetched for [mediaId], its [facts], and the moment [at] and the [zone] its row's status is read in: the fetch's. */
private data class FetchedBroadcast(val mediaId: String, val facts: BroadcastFacts, val at: Instant, val zone: TimeZone)

/** Built field by field: the order stays, and a broadcast's record shows as its rows do, [fetched] presented with [board] and [scoresOn]. */
private fun PlayerPageState.presented(fetched: FetchedBroadcast?, board: ShownBoard, scoresOn: Boolean): PlayerPageState = when (this) {
    is PlayerPageState.Loaded -> presentedWith(fetched, board, scoresOn)
    PlayerPageState.Loading, PlayerPageState.Failed -> this
}

private fun PlayerPageState.Loaded.presentedWith(fetched: FetchedBroadcast?, board: ShownBoard, scoresOn: Boolean): PlayerPageState = when (details) {
    is PlayerDetails.Broadcast -> if (fetched?.mediaId != mediaId) this else PlayerPageState.Loaded(mediaId, PlayerDetails.Broadcast(present(fetched.facts, fetched.at, fetched.zone, board.board, scoresOn, board.hold)), crewOrder)
    is PlayerDetails.Episode -> this
}
