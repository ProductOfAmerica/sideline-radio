package app.sideline.radio.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.data.BroadcastFacts
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.Settings
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.item
import app.sideline.radio.data.api.savedPodcastShows
import app.sideline.radio.data.facts
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.toPodcastShow
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.ShownBoard
import app.sideline.radio.rules.next
import app.sideline.radio.ui.components.load
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Instant

private const val EPISODE = "podcast-episode"

/** The loaded item as its own API record describes it: what [app.sideline.radio.core.NowPlaying] does not carry. */
sealed interface PlayerDetails {
    /** A live broadcast or a replay, as the rows have it: two teams, or a show with no opponent. */
    data class Broadcast(val row: Matchup) : PlayerDetails

    /** A podcast episode published at [publishedAt]. [show] is null when the API names no show for it. */
    data class Episode(val publishedAt: Instant, val show: ShowLookup?) : PlayerDetails
}

/** The episode's show [uid], looked up after the episode's own record. Only the row that opens the show waits on it. */
data class ShowLookup(val uid: String, val show: Load<PodcastShow>)

sealed interface PlayerPageState {
    /** Fetching the loaded item. The page shows what the player itself knows. */
    data object Loading : PlayerPageState

    /**
     * [details] describe [mediaId], and stay while another crew of its game plays. [crewOrder] is the
     * crew switch's options ([crewOrder] the function), empty when none is linked.
     */
    data class Loaded(val mediaId: String, val details: PlayerDetails, val crewOrder: List<String>) : PlayerPageState

    /** The API has no such item (a test stream) or could not be reached. The page shows what the player knows. */
    data object Failed : PlayerPageState
}

sealed interface PlayerPageEvent {
    /** Another item started playing. */
    data class ItemChanged(val mediaId: String) : PlayerPageEvent
    data class Fetched(val mediaId: String, val details: PlayerDetails) : PlayerPageEvent
    data object FetchFailed : PlayerPageEvent

    /** The episode's show was looked up. */
    data class ShowLookedUp(val event: LoadEvent<PodcastShow>) : PlayerPageEvent
}

/**
 * Every change to the page state goes through here. Any other pair is a bug in [PlayerViewModel]:
 * a newer item cancels the work for the old one before it can send anything.
 */
internal fun PlayerPageState.on(event: PlayerPageEvent): PlayerPageState = when (event) {
    // Another crew of the game on screen changes nothing but the switch's selection, which follows the
    // player. Its own record would swap the teams' sides and reword the details (each school's record has
    // its own location, channel and links: Oklahoma's and Michigan's in content-live-linked.json).
    is PlayerPageEvent.ItemChanged -> when (this) {
        is PlayerPageState.Loaded -> if (event.mediaId in crewOrder) this else PlayerPageState.Loading
        PlayerPageState.Loading, PlayerPageState.Failed -> PlayerPageState.Loading
    }

    is PlayerPageEvent.Fetched -> when (this) {
        PlayerPageState.Loading -> loaded(event)
        is PlayerPageState.Loaded, PlayerPageState.Failed -> invalid(event)
    }

    PlayerPageEvent.FetchFailed -> when (this) {
        PlayerPageState.Loading -> PlayerPageState.Failed
        is PlayerPageState.Loaded, PlayerPageState.Failed -> invalid(event)
    }

    is PlayerPageEvent.ShowLookedUp -> when (this) {
        is PlayerPageState.Loaded -> withShow(event)
        PlayerPageState.Loading, PlayerPageState.Failed -> invalid(event)
    }
}

/** The show to look up again: the episode's on screen, when its lookup failed. Null otherwise, as after a tap on a page that has moved on. */
internal fun PlayerPageState.failedShow(): String? = when (this) {
    is PlayerPageState.Loaded -> when (details) {
        is PlayerDetails.Episode -> details.show?.takeIf { it.show is Load.Failed }?.uid
        is PlayerDetails.Broadcast -> null
    }

    PlayerPageState.Loading, PlayerPageState.Failed -> null
}

/** What the page draws while the player has [mediaId] loaded: the record on screen, while it is that item's or another crew's of its game. */
internal fun PlayerPageState.shownFor(mediaId: String?): PlayerPageState.Loaded? = when (this) {
    is PlayerPageState.Loaded -> takeIf { it.mediaId == mediaId || mediaId in crewOrder }
    PlayerPageState.Loading, PlayerPageState.Failed -> null
}

/** Fetches the loaded item when the page opens and whenever another item starts, but for another crew of the game on screen. Never on a timer. */
class PlayerViewModel(
    private val api: ContentApi,
    mediaIds: Flow<String?>,
    settings: Settings,
    /** The live scores as the rows show them ([app.sideline.radio.AppGraph.shownBoard]). */
    boards: Flow<ShownBoard>,
) : ViewModel() {

    private val fetched = MutableStateFlow<PlayerPageState>(PlayerPageState.Loading)

    /** The facts of the last broadcast fetched, for [state] to present its row with the live scores. */
    private val made = MutableStateFlow<Made?>(null)

    /**
     * [fetched], its game as the live scores have it, the playing game's hold included ([present]); with the scores, and
     * the links that give a result away, taken out while the listener has them switched off.
     */
    val state: StateFlow<PlayerPageState> =
        combine(fetched, made, settings.liveScores, boards) { page, made, scoresOn, board -> page.presented(made, board, scoresOn) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, PlayerPageState.Loading)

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
        send(PlayerPageEvent.ItemChanged(mediaId))
        // Another crew of the game on screen: it stays (see on).
        if (fetched.value is PlayerPageState.Loaded) return
        val item = try {
            api.item(mediaId)
        } catch (_: IOException) {
            send(PlayerPageEvent.FetchFailed)
            return
        }
        show(mediaId, item)
    }

    /** The page for [item], fetched for [mediaId]. An episode's show is looked up next. */
    private suspend fun show(mediaId: String, item: ContentItem) {
        if (item.type != EPISODE) {
            val now = Clock.System.now()
            val facts = item.facts()
            made.value = Made(mediaId, facts, now)
            // Scores off until state presents it, so a row it does not present gives no result away.
            send(PlayerPageEvent.Fetched(mediaId, PlayerDetails.Broadcast(present(facts, now, TimeZone.currentSystemDefault(), Board(), scoresOn = false))))
        } else {
            val showUid = item.parentContentUid
            send(PlayerPageEvent.Fetched(mediaId, PlayerDetails.Episode(item.publishDate, showUid?.let { ShowLookup(it, Load.Loading) })))
            showUid?.let { lookUpShow(it) }
        }
    }

    /** From the shows list Listen saved when it has the show, else from the API. */
    private suspend fun lookUpShow(uid: String) {
        val event = load {
            (api.savedPodcastShows(Clock.System.now())?.firstOrNull { it.contentUid == uid } ?: api.item(uid)).toPodcastShow()
        }
        send(PlayerPageEvent.ShowLookedUp(event))
    }

    private fun send(event: PlayerPageEvent) = fetched.update { it.on(event) }
}

private fun loaded(event: PlayerPageEvent.Fetched): PlayerPageState.Loaded {
    val order = when (val details = event.details) {
        is PlayerDetails.Broadcast -> crewOrder(details.row)
        is PlayerDetails.Episode -> emptyList()
    }
    return PlayerPageState.Loaded(event.mediaId, event.details, order)
}

private fun PlayerPageState.Loaded.withShow(event: PlayerPageEvent.ShowLookedUp): PlayerPageState = when (details) {
    is PlayerDetails.Episode -> details.show?.let { lookup ->
        copy(details = details.copy(show = lookup.copy(show = lookup.show.next(event.event))))
    } ?: invalid(event)

    is PlayerDetails.Broadcast -> invalid(event)
}

private fun PlayerPageState.invalid(event: PlayerPageEvent): Nothing = error("Player page: $event is not valid in $this")

/** The broadcast fetched for [mediaId], its [facts], and the moment [at] its row's status is read at: the fetch's. */
private data class Made(val mediaId: String, val facts: BroadcastFacts, val at: Instant)

/** Built field by field: the order stays, and a broadcast's record shows as its rows do, [made] presented with [board] and [scoresOn]. */
private fun PlayerPageState.presented(made: Made?, board: ShownBoard, scoresOn: Boolean): PlayerPageState = when (this) {
    is PlayerPageState.Loaded -> when (details) {
        is PlayerDetails.Broadcast -> if (made?.mediaId != mediaId) this else PlayerPageState.Loaded(mediaId, PlayerDetails.Broadcast(present(made.facts, made.at, TimeZone.currentSystemDefault(), board.board, scoresOn, board.hold)), crewOrder)
        is PlayerDetails.Episode -> this
    }

    PlayerPageState.Loading, PlayerPageState.Failed -> this
}
