package app.sideline.radio.reminders

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.sideline.radio.ui.FirstFrameGate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Asks about notifications by itself once ever, when there is first something to remind of ([wanted] true) and [gate]
 * has let the launch screen go: with [explain], the sheet that says what they are for before Android asks
 * ([NotificationsOfferRoute]). That waits until nothing covers the screens ([uncovered]), and [store] keeps that it was
 * shown, whatever is answered. Once a launch: a rotation asks nothing. With no need to ask, offers exact alarms once
 * ([offerExactAlarms], which [offer] shows). Switching reminders on asks Android itself: see [rememberNotifications].
 * The reminders themselves the core works out again as the app comes on screen and as the listener changes their teams
 * or the switch (`reminded`, in the core's RemindersReduce.kt).
 */
@Composable
fun TipOffReminders(wanted: Flow<Boolean>, uncovered: Flow<Boolean>, store: ReminderStore, gate: FirstFrameGate, explain: () -> Unit, offer: () -> Unit) {
    val context = LocalContext.current
    // Saved, so that an activity made again neither asks nor offers again.
    var done by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(wanted, store) {
        if (done) return@LaunchedEffect
        // Only once there is something to remind of.
        wanted.first { it }
        // Over the first screen, not over the launch screen that holds the window until then.
        gate.shown()
        // Drive mode may have opened during that wait.
        wanted.first { it }
        // Read after each wait: switching reminders on in settings may have asked meanwhile.
        suspend fun askDue() = context.notificationsNotYetGranted() && !store.askedForNotifications()
        // Not over the player, drive mode or another sheet.
        if (askDue()) combine(wanted, uncovered) { something, clear -> something && clear }.first { it }
        if (askDue()) {
            store.markAskedForNotifications()
            explain()
        } else {
            context.offerExactAlarms(store, offer)
        }
        done = true
    }
}

/** Whether reminders can be seen, and what lets them be: see [rememberNotifications]. */
data class Notifications(
    /** [reminderNotificationsShown], read again each time the app comes back on screen. */
    val shown: Boolean,
    /** Whether the last [allow] could not show them, which is when to say they are off. */
    val saysOff: Boolean,
    /** For reminders being switched on: asks Android when they cannot be seen, and goes on once they can be. */
    val allow: () -> Unit,
    /** For an Allow the listener taps: opens Android's settings, and goes on if they are shown on the way back. */
    val openSettings: () -> Unit,
)

/**
 * The reminders' notifications, for reminders being switched on: once they are shown, offers exact alarms once
 * ([offerExactAlarms], which [offer] shows). [store] keeps that notifications were asked for, and that exact alarms were
 * offered.
 */
@Composable
fun rememberNotifications(store: ReminderStore, offer: () -> Unit): Notifications {
    val activity = checkNotNull(LocalActivity.current) { "Notifications are asked for from an activity" }
    val permission = Manifest.permission.POST_NOTIFICATIONS
    var seen by remember { mutableStateOf(activity.reminderNotificationsShown()) }
    // Whether the last ask could not show them, and whether Android's settings were opened for them. Saved, as Android's
    // answer and the way back can reach an activity made again.
    var off by rememberSaveable { mutableStateOf(false) }
    var awaited by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val goOn: () -> Unit = { scope.launch { activity.offerExactAlarms(store, offer) } }
    // They may have been allowed or switched off in Android's settings meanwhile. Its dialog is an
    // activity too, so this also follows the answer to it.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        seen = activity.reminderNotificationsShown()
        // Dropped on the first way back, so allowing them later does not go on with this.
        val wanted = awaited
        awaited = false
        if (wanted && seen) goOn()
    }
    fun take(step: AskingStep) {
        off = step == AskingStep.SayOff
        when (step) {
            AskingStep.Nothing, AskingStep.SayOff -> Unit
            AskingStep.GoOn -> goOn()
            AskingStep.Ask -> error("$step is launched by the tap")
        }
    }
    // Several permissions' contract, as its empty answer tells a cancelled request from a refusal.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        seen = activity.reminderNotificationsShown()
        take(askingAnswered(granted = answers[permission], shown = seen))
    }
    val allow: () -> Unit = {
        val step = askingTapped(shown = activity.reminderNotificationsShown(), permissionMissing = activity.notificationsNotYetGranted())
        if (step == AskingStep.Ask) {
            // Asked as the listener switches reminders on, under the row saying what they are:
            // the context the guidance asks for, so no screen of its own explains it first.
            ask.launch(arrayOf(permission))
            // So the app never asks by itself after this.
            scope.launch { store.markAskedForNotifications() }
        } else {
            take(step)
        }
    }
    val openSettings = {
        awaited = true
        activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
    }
    return Notifications(seen, saysOff = !seen && off, allow, openSettings)
}

/** Whether Android has yet to grant notifications, which it asks about from Android 13. */
private fun Context.notificationsNotYetGranted(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
