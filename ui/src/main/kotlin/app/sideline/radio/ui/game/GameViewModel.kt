package app.sideline.radio.ui.game

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.FollowOffer
import app.sideline.radio.core.Listed
import app.sideline.radio.core.SurfaceEvent
import app.sideline.radio.core.event
import app.sideline.radio.core.followOffer
import app.sideline.radio.core.present
import app.sideline.radio.core.restored
import app.sideline.radio.core.shown
import app.sideline.radio.core.shownAs
import app.sideline.radio.core.todayListed
import app.sideline.radio.data.Favorites
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.item
import app.sideline.radio.data.facts
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.map
import app.sideline.radio.rules.next
import app.sideline.radio.ui.components.load
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * A game's sheet: its [row], the listener's teams, which its stars show, [today], which a start on another day is named
 * from, and what [follow] offers for its score, null for nothing.
 */
data class GameDetail(val row: Matchup, val starred: Set<String>, val today: ListenerDay, val follow: FollowOffer?)

/**
 * Finds the broadcast [contentUid] in today's list as the [core]'s catalog holds it at the time [clock] gives, or else
 * asks the API for it.
 */
class GameViewModel(
    private val api: ContentApi,
    private val core: Core,
    private val favorites: Favorites,
    private val contentUid: String,
    private val clock: Clock,
) : ViewModel() {

    // What the server sent, which the core lists for the sheet too: the row is made from it when shown, so its status follows the clock.
    private val found = MutableStateFlow<Load<ContentItem>>(Load.Loading)

    /** With the live score, or with the scores and the links that give a result away taken out while the listener has them switched off. */
    val state: StateFlow<Load<GameDetail>> =
        combine(core.state, found) { state, found -> gameSheet(state, found) }
            .filterNotNull()
            .stateIn(viewModelScope, SharingStarted.Eagerly, Load.Loading)

    private var fetching: Job? = null
    private val surface = core.surface()

    init {
        addCloseable(AutoCloseable { core.post(SurfaceEvent.Lists(surface, listed = null)) })
        fetch()
    }

    fun retry() {
        if (found.value is Load.Failed) found.value = Load.Loading
        fetch()
    }

    fun toggleStar(school: School) {
        viewModelScope.launch { favorites.toggle(school.id) }
    }

    /** Follows the game's score, or stops, as [offer] says. */
    fun follow(offer: FollowOffer) {
        offer.event((found.value as? Load.Loaded)?.value)?.let(core::post)
    }

    /**
     * For as long as the sheet is shown: the core wakes for its row when it would next read otherwise, such as its window
     * opening, and follows its game's live score while it wants it.
     */
    suspend fun whileShown() {
        core.shown(surface)
    }

    // A new fetch replaces one under way, so an older answer cannot land after it.
    private fun fetch() {
        fetching?.cancel()
        fetching = viewModelScope.launch {
            // Found in today's list as the catalog holds it, the row needs no request of its own.
            val listed = core.restored().todayListed(clock.now())?.firstOrNull { it.contentUid == contentUid }
            val event = if (listed != null) LoadEvent.Arrived(listed) else load { api.item(contentUid) }
            val next = found.value.next(event)
            // Listed first, so that the state the sheet is made with dates from after it.
            core.after(SurfaceEvent.Lists(surface, Listed.Own(listOfNotNull((next as? Load.Loaded)?.value))))
            found.value = next
        }
    }
}

/** The sheet of the broadcast [found], as [state] has the listener shown it. Null until the stars and the switches are read. */
internal fun gameSheet(state: CoreState, found: Load<ContentItem>): Load<GameDetail>? {
    val shownAs = state.shownAs ?: return null
    return found.map { item ->
        val row = shownAs.present(item.facts(), state)
        GameDetail(row, shownAs.starred, ListenerDay(state.now, state.zone), state.followOffer(row))
    }
}
