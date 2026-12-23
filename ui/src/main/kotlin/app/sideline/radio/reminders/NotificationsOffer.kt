package app.sideline.radio.reminders

import android.Manifest
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.Offer
import app.sideline.radio.ui.nav.SheetSceneStrategy
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Says what the notifications are for before Android asks for them: see [TipOffReminders]. */
@Serializable
data object NotificationsOfferRoute : Offer

/**
 * The sheet that comes before Android's question about notifications. Continue asks it, and the sheet goes once it is
 * answered; "Not now", Back and the scrim close the sheet without asking.
 */
fun EntryProviderScope<NavKey>.notificationsOfferEntries(store: ReminderStore, navigator: Navigator) {
    entry<NotificationsOfferRoute>(metadata = { SheetSceneStrategy.sheet(it) }) { route ->
        NotificationsSheet(store, navigator, close = { navigator.close(route) })
    }
}

@Composable
private fun NotificationsSheet(store: ReminderStore, navigator: Navigator, close: () -> Unit) {
    val activity = checkNotNull(LocalActivity.current) { "Notifications are asked for from an activity" }
    val scope = rememberCoroutineScope()
    // Several permissions' contract, as its empty answer tells a dialog taken down, which leaves the sheet, from a refusal.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        answers[Manifest.permission.POST_NOTIFICATIONS]?.let { granted ->
            scope.launch {
                // Closed first, so the offer takes this sheet's place.
                if (granted) {
                    activity.offerExactAlarms(store) {
                        close()
                        navigator.navigate(ExactAlarmsRoute)
                    }
                }
                close()
            }
        }
    }
    OfferSheet(
        title = "Get game reminders",
        line = "A notification ten minutes before your teams' games. Android asks next whether to allow them.",
        accept = "Continue",
        onAccept = { ask.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) },
        onDecline = close,
    )
}
