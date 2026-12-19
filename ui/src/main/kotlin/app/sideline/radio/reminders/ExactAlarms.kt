package app.sideline.radio.reminders

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.exactAlarmsAllowed
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.OutlineButton
import app.sideline.radio.ui.components.PrimaryPill
import app.sideline.radio.ui.components.SheetHeight
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.Sheet
import app.sideline.radio.ui.nav.SheetSceneStrategy
import app.sideline.radio.ui.theme.Sideline
import kotlinx.serialization.Serializable

// Exact alarms for the reminders. Android shows no dialog for SCHEDULE_EXACT_ALARM: the app says why in its own words,
// then opens Android's "Alarms & reminders" page for it. Refused, the reminders' alarms are set inexact, which Android
// may hold back. See https://developer.android.com/develop/background-work/services/alarms

/** Whether the reminders' alarms may be exact, read again each time the app comes back on screen, and what opens the page that allows them. */
data class ExactAlarms(val allowed: Boolean, val allow: () -> Unit)

@Composable
fun rememberExactAlarms(): ExactAlarms {
    val activity = checkNotNull(LocalActivity.current) { "Android's page is opened from an activity" }
    var allowed by remember { mutableStateOf(activity.exactAlarmsAllowed()) }
    // Allowed on Android's page meanwhile. Refusing them there stops the app, so a refusal is read as the app starts.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = activity.exactAlarmsAllowed() }
    return ExactAlarms(allowed) { activity.openExactAlarmsPage() }
}

/** Android's "Alarms & reminders" page for this app. Before Android 12 exact alarms need no permission, and nothing offers it. */
internal fun Activity.openExactAlarmsPage() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", packageName, null)))
    }
}

/**
 * Offers exact alarms with [ExactAlarmsRoute], once ever as [store] keeps it: when a reminder would be seen but may
 * come late, as notifications are shown and exact alarms refused. Called where notifications are asked for: the first
 * screen once reminders are set up ([TipOffReminders]), which is also the first screen after an update from a build
 * that never offered them, and reminders switched on ([rememberNotifications]).
 */
internal suspend fun Context.offerExactAlarms(store: ReminderStore, offer: () -> Unit) {
    if (!reminderNotificationsShown() || exactAlarmsAllowed()) return
    if (store.claimExactAlarmsOffer()) offer()
}

/** The offer of exact alarms: see [offerExactAlarms]. */
@Serializable
data object ExactAlarmsRoute : Sheet

/** The sheet that offers exact alarms. Either button closes it, and so do Back and the scrim: the offer is made once. */
fun EntryProviderScope<NavKey>.exactAlarmsEntries(navigator: Navigator) {
    entry<ExactAlarmsRoute>(metadata = { SheetSceneStrategy.sheet(it, SheetHeight.Partial) }) { route ->
        val activity = checkNotNull(LocalActivity.current) { "Android's page is opened from an activity" }
        ExactAlarmsOffer(
            onAllow = {
                navigator.close(route)
                activity.openExactAlarmsPage()
            },
            onDecline = { navigator.close(route) },
        )
    }
}

@Composable
private fun ExactAlarmsOffer(onAllow: () -> Unit, onDecline: () -> Unit) {
    val colors = Sideline.colors
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = LocalBottomChrome.current + 16.dp)) {
        BasicText("Get reminders on time", style = Sideline.type.bigHead.copy(color = colors.ink), modifier = Modifier.semantics { heading() })
        BasicText(
            "Android can hold reminders back unless Sideline is allowed Alarms & reminders. You can allow it on Android's page.",
            style = Sideline.type.body.copy(color = colors.secondary, fontSize = 14.sp),
            modifier = Modifier.padding(top = 10.dp),
        )
        // Allow is the primary action, so the one filled; both buttons are 48 dp tall.
        Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlineButton("Not now", onDecline, Modifier.weight(1f).height(48.dp), wide = true)
            PrimaryPill("Allow", onAllow, Modifier.weight(1f).height(48.dp), wide = true)
        }
    }
}
