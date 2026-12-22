package app.sideline.radio.ui.follow

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sideline.radio.cards.followNotificationsShown
import app.sideline.radio.core.Core
import app.sideline.radio.core.FollowOffer
import app.sideline.radio.core.event
import app.sideline.radio.core.followOffer
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.reminders.ReminderStore
import app.sideline.radio.reminders.rememberNotificationAsk
import app.sideline.radio.ui.components.OutlineButton
import app.sideline.radio.ui.player.PlayerDetails
import app.sideline.radio.ui.player.PlayerPageState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The outline button that follows a game's score outside the app, or stops, as [offer] says. */
@Composable
internal fun FollowButton(offer: FollowOffer, onFollow: (FollowOffer) -> Unit, modifier: Modifier = Modifier) {
    val label = when (offer) {
        FollowOffer.Start -> "Follow score"
        is FollowOffer.Stop -> "Stop following"
    }
    OutlineButton(label, onClick = { onFollow(offer) }, modifier = modifier, wide = true)
}

/**
 * What a tap on a [FollowButton] does: [follow] with the offer tapped. A follow starts only once its notification can be
 * seen, so the listener is asked for notifications first, as [rememberNotificationAsk] asks; [store] keeps that they were.
 * Following never makes the one offer of exact alarms.
 */
@Composable
internal fun rememberFollowTap(store: ReminderStore, follow: (FollowOffer) -> Unit): (FollowOffer) -> Unit {
    val ask = rememberNotificationAsk(store, shown = Activity::followNotificationsShown) { follow(FollowOffer.Start) }
    return { offer ->
        when (offer) {
            FollowOffer.Start -> ask.allow()
            is FollowOffer.Stop -> follow(offer)
        }
    }
}

/** The follow control of the player's page: what it [offer]s for the game on screen, and what a tap on it does. */
data class PlayerFollow(val offer: FollowOffer, val onTap: (FollowOffer) -> Unit)

/**
 * The [PlayerFollow] of the broadcast the page shows ([shown]), which [broadcast] gives as the API answered it; null when
 * the page shows none, or nothing is offered for its game.
 */
@Composable
internal fun rememberPlayerFollow(core: Core, store: ReminderStore, shown: PlayerPageState.Loaded?, broadcast: () -> ContentItem?): PlayerFollow? {
    val row = (shown?.details as? PlayerDetails.Broadcast)?.row
    val offers = remember(core, row) { core.state.map { state -> row?.let(state::followOffer) }.distinctUntilChanged() }
    val offer by offers.collectAsStateWithLifecycle(initialValue = row?.let(core.state.value::followOffer))
    val tap = rememberFollowTap(store) { tapped -> tapped.event(broadcast())?.let(core::post) }
    return offer?.let { PlayerFollow(it, tap) }
}
