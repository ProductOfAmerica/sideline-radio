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
import app.sideline.radio.AppGraph
import app.sideline.radio.ui.FirstFrameGate
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Asks for the notification permission by itself once, when there is first something to remind of and [gate] has let
 * the launch screen go. With notifications shown then, or allowed in that answer, offers exact alarms once
 * ([offerExactAlarms], which [offer] shows). Switching reminders on asks again: see [rememberNotifications]. The
 * reminders themselves the core works out again as the app comes on screen and as the listener changes their teams or
 * the switch (`reminded`, in the core's RemindersReduce.kt).
 */
@Composable
fun TipOffReminders(app: AppGraph, gate: FirstFrameGate, offer: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The answer is Android's to keep: a reminder checks it when it goes off.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch { app.offerExactAlarms(offer) }
    }

    LaunchedEffect(app) {
        // Only once there is something to remind of.
        combine(app.settings.tipOffReminders, app.favorites.teams) { on, teams -> on && teams.isNotEmpty() }.first { it }
        // Over the first screen, not over the launch screen that holds the window until then.
        gate.shown()
        // Read after the wait: switching reminders on in settings may have asked meanwhile.
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val missing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
        if (missing && !app.reminderStore.askedForNotifications()) {
            // Marked before asking, so a dialog still up when the activity is recreated is not asked again.
            app.reminderStore.markAskedForNotifications()
            // The answer goes on in ask's callback.
            ask.launch(permission)
        } else {
            app.offerExactAlarms(offer)
        }
    }
}

/** Whether reminders can be seen, and what lets them be: see [rememberNotifications]. */
data class Notifications(
    /** [NoticesOnDevice.notificationsShown], read again each time the app comes back on screen. */
    val shown: Boolean,
    /** For reminders being switched on: asks Android when they cannot be seen, or opens its settings when it no longer asks. */
    val allow: () -> Unit,
)

/** [offer] shows the offer of exact alarms, made once notifications are shown as reminders are switched on ([offerExactAlarms]). */
@Composable
fun rememberNotifications(app: AppGraph, offer: () -> Unit): Notifications {
    val activity = checkNotNull(LocalActivity.current) { "Notifications are asked for from an activity" }
    val permission = Manifest.permission.POST_NOTIFICATIONS
    var shown by remember { mutableStateOf(app.reminderNotices.notificationsShown()) }
    // They may have been allowed or switched off in Android's settings meanwhile. Its dialog is an
    // activity too, so this also follows the answer to it.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { shown = app.reminderNotices.notificationsShown() }
    var asking by rememberSaveable { mutableStateOf(Asking.Idle) }
    val refusedOnce = { ActivityCompat.shouldShowRequestPermissionRationale(activity, permission) }
    val openSettings = {
        activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
    }
    val scope = rememberCoroutineScope()
    // Several permissions' contract, as its empty answer tells a cancelled request from a refusal.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        shown = app.reminderNotices.notificationsShown()
        val answer = when (answers[permission]) {
            null -> PermissionAnswer.Cancelled
            true -> PermissionAnswer.Granted
            false -> PermissionAnswer.Refused
        }
        if (answer == PermissionAnswer.Granted) scope.launch { app.offerExactAlarms(offer) }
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
            val askedBefore = app.reminderStore.askedForNotifications()
            // After that read, with no suspension until the request is out: a second switch-on
            // finds this one's request out and leaves it to answer.
            val turn = asking.after(AskingEvent.SwitchedOn(app.reminderNotices.notificationsShown(), permissionMissing, askedBefore, refusedOnce()))
            asking = turn.asking
            when (turn.step) {
                // Shown already, or a request is out, whose answer offers them if it allows notifications.
                AskingStep.Nothing -> app.offerExactAlarms(offer)

                // Asked as the listener switches reminders on, under the row saying what they are:
                // the context the guidance asks for, so no screen of its own explains it first.
                AskingStep.Ask -> {
                    ask.launch(arrayOf(permission))
                    // So the first-launch ask never asks by itself after this.
                    app.reminderStore.markAskedForNotifications()
                }

                AskingStep.OpenSettings -> openSettings()
            }
        }
    }
}
