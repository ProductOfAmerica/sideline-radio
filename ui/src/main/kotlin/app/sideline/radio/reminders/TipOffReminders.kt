package app.sideline.radio.reminders

import android.Manifest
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
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.sideline.radio.ui.FirstFrameGate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Asks for the notification permission by itself once, when there is first something to remind of ([wanted] true) and
 * [gate] has let the launch screen go; [store] keeps that it asked. With notifications shown then, or allowed in that
 * answer, offers exact alarms once ([offerExactAlarms], which [offer] shows). Switching reminders on asks again: see
 * [rememberNotifications]. The reminders themselves the core works out again as the app comes on screen and as the
 * listener changes their teams or the switch (`reminded`, in the core's RemindersReduce.kt).
 */
@Composable
fun TipOffReminders(wanted: Flow<Boolean>, store: ReminderStore, gate: FirstFrameGate, offer: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The answer is Android's to keep: a reminder checks it when it goes off.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch { context.offerExactAlarms(store, offer) }
    }

    LaunchedEffect(wanted, store) {
        // Only once there is something to remind of.
        wanted.first { it }
        // Over the first screen, not over the launch screen that holds the window until then.
        gate.shown()
        // Read after the wait: switching reminders on in settings may have asked meanwhile.
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val missing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
        if (missing && !store.askedForNotifications()) {
            // Marked before asking, so a dialog still up when the activity is recreated is not asked again.
            store.markAskedForNotifications()
            // The answer goes on in ask's callback.
            ask.launch(permission)
        } else {
            context.offerExactAlarms(store, offer)
        }
    }
}

/** Whether reminders can be seen, and what lets them be: see [rememberNotifications]. */
data class Notifications(
    /** [reminderNotificationsShown], read again each time the app comes back on screen. */
    val shown: Boolean,
    /** For reminders being switched on: asks Android when they cannot be seen, or opens its settings when it no longer asks. */
    val allow: () -> Unit,
)

/**
 * [offer] shows the offer of exact alarms, made once notifications are shown as reminders are switched on
 * ([offerExactAlarms]). [store] keeps that notifications were asked for, and that exact alarms were offered.
 */
@Composable
fun rememberNotifications(store: ReminderStore, offer: () -> Unit): Notifications {
    val activity = checkNotNull(LocalActivity.current) { "Notifications are asked for from an activity" }
    val permission = Manifest.permission.POST_NOTIFICATIONS
    var shown by remember { mutableStateOf(activity.reminderNotificationsShown()) }
    // They may have been allowed or switched off in Android's settings meanwhile. Its dialog is an
    // activity too, so this also follows the answer to it.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { shown = activity.reminderNotificationsShown() }
    var asking by rememberSaveable { mutableStateOf(NotificationAsking.Idle) }
    val refusedOnce = { ActivityCompat.shouldShowRequestPermissionRationale(activity, permission) }
    val openSettings = {
        activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
    }
    val scope = rememberCoroutineScope()
    // Several permissions' contract, as its empty answer tells a cancelled request from a refusal.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        shown = activity.reminderNotificationsShown()
        val answer = when (answers[permission]) {
            null -> PermissionAnswer.Cancelled
            true -> PermissionAnswer.Granted
            false -> PermissionAnswer.Refused
        }
        if (answer == PermissionAnswer.Granted) scope.launch { activity.offerExactAlarms(store, offer) }
        val turn = asking.after(AskingEvent.Answered(answer, refusedOnce()))
        asking = turn.asking
        when (turn.step) {
            AskingStep.Nothing -> Unit
            AskingStep.OpenSettings -> openSettings()
            AskingStep.Ask -> error("${turn.step} after $answer: an answer never asks again")
        }
    }
    return Notifications(shown) {
        scope.launch {
            val permissionMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(activity, permission) != PackageManager.PERMISSION_GRANTED
            val askedBefore = store.askedForNotifications()
            // After that read, with no suspension until the request is out: a second switch-on
            // finds this one's request out and leaves it to answer.
            val turn = asking.after(AskingEvent.SwitchedOn(activity.reminderNotificationsShown(), permissionMissing, askedBefore, refusedOnce()))
            asking = turn.asking
            when (turn.step) {
                // Shown already, or a request is out, whose answer offers them if it allows notifications.
                AskingStep.Nothing -> activity.offerExactAlarms(store, offer)

                // Asked as the listener switches reminders on, under the row saying what they are:
                // the context the guidance asks for, so no screen of its own explains it first.
                AskingStep.Ask -> {
                    ask.launch(arrayOf(permission))
                    // So the first-launch ask never asks by itself after this.
                    store.markAskedForNotifications()
                }

                AskingStep.OpenSettings -> openSettings()
            }
        }
    }
}
