package app.sideline.radio.core

import app.sideline.radio.data.BroadcastFacts
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.present
import app.sideline.radio.rules.ShownAs
import kotlinx.datetime.TimeZone

// What every surface's selector reads of the state besides its own lists.

/** How the listener has rows shown: their stars and the scores switch as their stores last gave them, the board and the hold. Null until both stores are read. */
val CoreState.shownAs: ShownAs?
    get() {
        val stars = prefs.stars ?: return null
        val switches = prefs.switches ?: return null
        return ShownAs(stars, switches.scores, board, hold)
    }

/** [facts] as [present] shows them at [state]'s time, with this board, hold and scores switch. */
fun ShownAs.present(facts: BroadcastFacts, state: CoreState, zone: TimeZone): Matchup = present(facts, state.now, zone, board, scores, hold)
