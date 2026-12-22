package app.sideline.radio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.ViewModel
import app.sideline.radio.Arrival
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.game.GameRoute
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.Place
import app.sideline.radio.ui.nav.PlayerRoute
import kotlinx.coroutines.flow.Flow

/**
 * Where the listener was at the last tap from outside, kept across a rotation, which may come while what it named still
 * loads.
 */
internal class OutsideTap : ViewModel() {
    /** Null once the listener has done something since: what was tapped then opens nothing. */
    var since: Place? = null
        private set

    fun tapped(at: Place) {
        since = at
    }

    /** The listener did something, which [Place] may not show. */
    fun movedOn() {
        since = null
    }
}

/** Shows each of [arrivals], with the car [settle]d first, so that drive mode is as the car has it when the tap is judged. */
@Composable
internal fun ShowArrivals(arrivals: Flow<Arrival>, navigator: Navigator, tap: OutsideTap, notices: Notices, settle: suspend () -> Unit) {
    LaunchedEffect(arrivals, navigator) {
        arrivals.collect { arrival ->
            settle()
            navigator.show(arrival, tap, notices::show)
        }
    }
}

/** Shows what [arrival] names over where the listener was at the [tap], or, where that may not open, says its notice. */
internal fun Navigator.show(arrival: Arrival, tap: OutsideTap, say: (String) -> Unit) {
    when (arrival) {
        Arrival.Tapped -> tap.tapped(place)

        Arrival.Player -> tap.since?.let { arrive(PlayerRoute, it) }

        is Arrival.Game -> {
            val opened = tap.since?.let { arrive(GameRoute(arrival.contentUid), it) } == true
            if (!opened) arrival.notice?.let(say)
        }
    }
}
