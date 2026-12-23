package app.sideline.radio.ui.drive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.CatalogEvent
import app.sideline.radio.core.CatalogList
import app.sideline.radio.core.Core
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.Listed
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.SurfaceEvent
import app.sideline.radio.core.needAsDaysPass
import app.sideline.radio.core.present
import app.sideline.radio.core.refresh
import app.sideline.radio.core.refreshAsNetworkReturns
import app.sideline.radio.core.shown
import app.sideline.radio.core.shownAs
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.ByStatus
import app.sideline.radio.data.FactsMemo
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.linkedAsRows
import app.sideline.radio.data.toPlayable
import app.sideline.radio.data.todayRows
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.map
import app.sideline.radio.rules.scoreClock
import app.sideline.radio.ui.components.isLoadedIn
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone

/** What drive mode offers: broadcasts that can be played now and have a stream, one per game, split as Live splits them. */
data class OnAir(val mine: List<DriveRow>, val others: List<DriveRow>)

/**
 * [row] is the broadcast as listed, its crews included; [playable] is what a tap on it plays; [clock] its game's clock
 * as the feed has it, null with no score in play.
 */
data class DriveRow(val row: Matchup, val playable: Playable, val airing: Airing, val clock: String?)

/**
 * How far along a broadcast drive mode lists is: open for its pregame, its game started, its game
 * over, or open with no clock time for its game (to be decided, or all day), so either of the first two.
 */
enum class Airing { Pregame, OnAir, Final, TimeTbd, AllDay }

class DriveViewModel(
    private val core: Core,
    defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val facts = FactsMemo()

    // Today's list as the core's catalog holds it, made into tiles at the state's time, so what can be played follows
    // the clock. Who is a favorite is read there too, so a new star counts at once, and the live scores can change a status.
    val state: StateFlow<Load<OnAir>> =
        core.state.map { state -> drive(state, facts) }
            .filterNotNull()
            .distinctUntilChanged()
            // Every broadcast listed is made into a tile again at each change of the state: off the main thread.
            .flowOn(defaultDispatcher)
            .stateIn(viewModelScope, SharingStarted.Eagerly, Load.Loading)

    private val surface = core.surface()

    init {
        addCloseable(AutoCloseable { core.post(SurfaceEvent.Lists(surface, listed = null)) })
        core.post(SurfaceEvent.Lists(surface, Listed.Today))
        core.post(CatalogEvent.Needed(CatalogList.Today))
    }

    /** For as long as drive mode is shown: the core wakes for its tiles when one would next read otherwise, such as a pregame opening, and follows their live scores, needs today's list as it comes on and as the date changes, and asks again for one that could not load once the network is back. */
    suspend fun whileShown() {
        coroutineScope {
            launch { core.needAsDaysPass { listOf(CatalogList.Today) } }
            launch { core.refreshAsNetworkReturns(flowOf(listOf(CatalogList.Today))) }
            core.shown(surface)
        }
    }

    fun retry() {
        core.post(CatalogEvent.Needed(CatalogList.Today))
    }

    /** For a pull to refresh: asks the server again, and returns once the answer is shown. */
    suspend fun refresh() {
        core.refresh(CatalogList.Today)
    }
}

/**
 * Drive mode's tiles as [state] has them: today's list as the catalog holds it, presented at the state's time and in its
 * zone with its stars, switch and board, its facts made by [facts]. Null until the stars and the switches are read.
 */
internal fun drive(state: CoreState, facts: FactsMemo = FactsMemo()): Load<OnAir>? {
    val shownAs = state.shownAs ?: return null
    return state.catalog.today.load.map { items -> onAir(facts.of(items).map { broadcast -> shownAs.present(broadcast, state) }, shownAs.starred, state.zone) }
}

/**
 * Today's live list as drive mode lists it: what can be played now, one row per game as Live links
 * them ([linkedAsRows]), the listener's teams first; each on air, then pregame in the order the
 * games start, then games over, still open as listed. The days are [zone]'s.
 */
internal fun onAir(rows: List<Matchup>, starred: Set<String>, zone: TimeZone): OnAir {
    val playable = rows.mapNotNull { row -> row.toDriveRow(zone)?.let { driveRow -> row.id to driveRow } }.toMap()
    // Linked after what cannot be played is left out, so a game whose chosen crew has not opened
    // is listed under one that has, rather than not at all.
    val (mine, others) = rows.filter { it.id in playable }.linkedAsRows(starred).todayRows(starred, zone)
    fun ByStatus.listed() = (onAir + later + finished).map { playable.getValue(it.id) }
    return OnAir(mine = mine.listed(), others = others.listed())
}

/** [this] without the game [player] has loaded, whichever of its crews: the big button stands for it. */
internal fun OnAir.without(player: NowPlaying): OnAir = OnAir(mine = mine.filterNot { it.row.isLoadedIn(player) }, others = others.filterNot { it.row.isLoadedIn(player) })

/** The row of the game [player] has loaded, whichever of its crews, or null when today's list holds none such. */
internal fun OnAir.playing(player: NowPlaying): DriveRow? = (mine + others).firstOrNull { it.row.isLoadedIn(player) }

/** Null for a broadcast that cannot be played now, or that lists no stream. */
private fun Matchup.toDriveRow(zone: TimeZone): DriveRow? {
    val airing = when (val current = status) {
        is BroadcastStatus.Pregame -> Airing.Pregame

        is BroadcastStatus.OnAir -> Airing.OnAir

        is BroadcastStatus.Final -> Airing.Final

        is BroadcastStatus.UntimedOpen -> when (current.kind) {
            BroadcastStatus.Untimed.Kind.TimeTbd -> Airing.TimeTbd
            BroadcastStatus.Untimed.Kind.AllDay -> Airing.AllDay
        }

        // Not open when listed. Today's live list holds no replays.
        is BroadcastStatus.StartsAt, is BroadcastStatus.UntimedNotOpen, is BroadcastStatus.Replay -> return null
    }
    val clock = gameScore?.let { score -> scoreClock(score.state, zone) }
    return toPlayable()?.let { playable -> DriveRow(this, playable, airing, clock) }
}
