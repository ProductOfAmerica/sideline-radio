package app.sideline.radio.core

import app.sideline.radio.data.BroadcastFacts
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.present
import app.sideline.radio.rules.ShownAs

// What every surface's selector reads of the state besides its own lists.

/** How the listener has rows shown: their stars and the scores switch as their stores last gave them, the board and the hold. Null until both stores are read. */
val CoreState.shownAs: ShownAs?
    get() {
        val stars = choices.stars ?: return null
        val switches = choices.switches ?: return null
        return ShownAs(stars, switches.scores, board, hold)
    }

/** [facts] as [present] shows them at [state]'s time and in its zone, with this board, hold and scores switch. */
fun ShownAs.present(facts: BroadcastFacts, state: CoreState): Matchup = present(facts, state.now, state.zone, board, scores, hold)
