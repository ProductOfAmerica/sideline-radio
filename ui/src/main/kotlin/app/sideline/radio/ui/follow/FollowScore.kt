package app.sideline.radio.ui.follow

import android.app.Activity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sideline.radio.cards.followNotificationsShown
import app.sideline.radio.core.Core
import app.sideline.radio.core.FollowOffer
import app.sideline.radio.core.event
import app.sideline.radio.core.followOffer
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.reminders.ReminderStore
import app.sideline.radio.reminders.rememberNotificationAsk
import app.sideline.radio.ui.components.InfoLine
import app.sideline.radio.ui.components.OutlineButton
import app.sideline.radio.ui.components.isPlaying
import app.sideline.radio.ui.player.PlayerDetails
import app.sideline.radio.ui.player.PlayerPageState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The outline button that follows a game's score outside the app, or stops, as [offer] says, and under it why [tap] could not. */
@Composable
internal fun FollowButton(offer: FollowOffer, tap: FollowTap, modifier: Modifier = Modifier) {
    val label = when (offer) {
        FollowOffer.Start -> "Follow score"
        is FollowOffer.Stop -> "Stop following"
    }
    Column(modifier) {
        OutlineButton(label, onClick = { tap.onTap(offer) }, wide = true)
        tap.onAllow?.let { allow -> InfoLine("Notifications are off, so the score cannot be followed.", action = "Allow", onAction = allow, padding = PaddingValues(top = 8.dp)) }
    }
}

/**
 * What a [FollowButton]'s tap does ([onTap]), and, after a tap that could not follow for want of notifications, the
 * [onAllow] that opens Android's settings for them; null otherwise.
 */
data class FollowTap(val onTap: (FollowOffer) -> Unit, val onAllow: (() -> Unit)?)

/**
 * What a tap on a [FollowButton] does for the game [contentUid] (null while it is not known): [follow] with the offer
 * tapped. A follow starts only once its notification can be seen, so the listener is asked for notifications first, as
 * [rememberNotificationAsk] asks; [store] keeps that they were. Following never makes the one offer of exact alarms.
 */
@Composable
internal fun rememberFollowTap(store: ReminderStore, contentUid: String?, follow: (FollowOffer) -> Unit): FollowTap {
    val ask = rememberNotificationAsk(store, shown = Activity::followNotificationsShown, wantedBy = contentUid) { follow(FollowOffer.Start) }
    val onTap: (FollowOffer) -> Unit = { offer ->
        when (offer) {
            FollowOffer.Start -> ask.allow()
            is FollowOffer.Stop -> follow(offer)
        }
    }
    return FollowTap(onTap, onAllow = ask.openSettings.takeIf { ask.saysOff })
}

/** The follow control of the player's page: what it [offer]s for the game on screen, and what a tap on it does. */
data class PlayerFollow(val offer: FollowOffer, val tap: FollowTap)

/**
 * What the player's page offers of [offer] for [row]'s game, and the [item] a Start follows: [fetched] only where it is
 * that row's broadcast or one of its crews'. Start waits for it; Stop needs none. Null when there is nothing to offer.
 */
internal fun followable(offer: FollowOffer?, row: Matchup?, fetched: ContentItem?): Followable? {
    val item = fetched?.takeIf { row?.isPlaying(it.contentUid) == true }
    return offer?.takeIf { it is FollowOffer.Stop || item != null }?.let { Followable(it, item) }
}

/** See [followable]. */
internal data class Followable(val offer: FollowOffer, val item: ContentItem?)

/**
 * The [PlayerFollow] of the broadcast the page shows ([shown]), with [broadcast] the one last fetched as the API answered
 * it (none without the page's model); null when the page shows none, or nothing is offered for its game ([followable]).
 */
@Composable
internal fun rememberPlayerFollow(core: Core, store: ReminderStore, shown: PlayerPageState.Loaded?, broadcast: StateFlow<ContentItem?>?): PlayerFollow? {
    val row = (shown?.details as? PlayerDetails.Broadcast)?.row
    val offers = remember(core, row) { core.state.map { state -> row?.let(state::followOffer) }.distinctUntilChanged() }
    val offer by offers.collectAsStateWithLifecycle(initialValue = row?.let(core.state.value::followOffer))
    val fetched by remember(broadcast) { broadcast ?: MutableStateFlow(null) }.collectAsStateWithLifecycle()
    val follow = followable(offer, row, fetched)
    val tap = rememberFollowTap(store, row?.id) { tapped -> tapped.event(follow?.item)?.let(core::post) }
    return follow?.let { PlayerFollow(it.offer, tap) }
}
