package app.sideline.radio.reminders

import android.Manifest
import android.app.Activity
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the reminders' asks are for: reminders are on or off whatever the screen shows. */
private const val REMINDERS = "reminders"

/**
 * Asks for the notification permission by itself once, when there is first something to remind of ([wanted] true) and
 * [gate] has let the launch screen go; [store] keeps that it was answered. Once a launch: a rotation asks nothing, and a
 * dialog Android takes down unanswered, as when a tap outside brings the app up over it, is asked again at the next
 * fresh start. With notifications shown then, or allowed in that answer, offers exact alarms once ([offerExactAlarms], which [offer] shows). Switching reminders on asks again: see
 * [rememberNotifications]. The reminders themselves the core works out again as the app comes on screen and as the
 * listener changes their teams or the switch (`reminded`, in the core's RemindersReduce.kt).
 */
@Composable
fun TipOffReminders(wanted: Flow<Boolean>, store: ReminderStore, gate: FirstFrameGate, offer: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Saved, so that an activity made again neither asks nor offers again.
    var done by rememberSaveable { mutableStateOf(false) }
    // The answer is Android's to keep: a reminder checks it when it goes off. Several permissions' contract, as its empty
    // answer tells a dialog taken down from a refusal.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        answers[Manifest.permission.POST_NOTIFICATIONS]?.let { granted ->
            scope.launch {
                store.markAskedForNotifications()
                if (granted) context.offerExactAlarms(store, offer)
            }
        }
    }

    LaunchedEffect(wanted, store) {
        if (done) return@LaunchedEffect
        // Only once there is something to remind of.
        wanted.first { it }
        // Over the first screen, not over the launch screen that holds the window until then.
        gate.shown()
        // Drive mode may have opened during that wait.
        wanted.first { it }
        // Read after the waits: switching reminders on in settings may have asked meanwhile.
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val missing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
        if (missing && !store.askedForNotifications()) {
            // The answer goes on in ask's callback.
            ask.launch(arrayOf(permission))
        } else {
            context.offerExactAlarms(store, offer)
        }
        done = true
    }
}

/** Whether notifications of a kind can be seen, and what lets them be: see [rememberNotificationAsk]. */
data class Notifications(
    /** Whether they are shown, read again each time the app comes back on screen. */
    val shown: Boolean,
    /** Whether the last [allow] for what is on screen could not show them, which is when to say they are off. */
    val saysOff: Boolean,
    /** For something that wants them: asks Android when they cannot be seen, and goes on once they can be. */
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
fun rememberNotifications(store: ReminderStore, offer: () -> Unit): Notifications = rememberNotificationAsk(store, shown = Activity::reminderNotificationsShown, wantedBy = REMINDERS) { activity -> activity.offerExactAlarms(store, offer) }

/**
 * The notifications that [shown] says can be seen: [Notifications.allow] asks for them, and calls [onAllowed] once they
 * can be seen, at once when they already can. [wantedBy] names what on screen wants them, null while nothing does: an
 * answer from Android's settings goes on only if it is still on screen. [store] keeps that notifications were asked for.
 */
@Composable
fun rememberNotificationAsk(store: ReminderStore, shown: (Activity) -> Boolean, wantedBy: String?, onAllowed: suspend (Activity) -> Unit): Notifications {
    val activity = checkNotNull(LocalActivity.current) { "Notifications are asked for from an activity" }
    val permission = Manifest.permission.POST_NOTIFICATIONS
    var seen by remember { mutableStateOf(shown(activity)) }
    // What the ask that could not show them was for, and what Android's settings were opened for. Saved, as Android's
    // answer and the way back can reach an activity made again.
    var offFor by rememberSaveable { mutableStateOf<String?>(null) }
    var awaited by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // They may have been allowed or switched off in Android's settings meanwhile. Its dialog is an
    // activity too, so this also follows the answer to it.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        seen = shown(activity)
        // Dropped on the first way back, so allowing them later for something else does not go on with this.
        val wanted = awaited
        awaited = null
        if (goesOnAfterSettings(awaited = wanted, onScreen = wantedBy, shown = seen)) scope.launch { onAllowed(activity) }
    }
    fun take(step: AskingStep) {
        offFor = if (step == AskingStep.SayOff) wantedBy else null
        when (step) {
            AskingStep.Nothing, AskingStep.SayOff -> Unit
            AskingStep.GoOn -> scope.launch { onAllowed(activity) }
            AskingStep.Ask -> error("$step is launched by the tap")
        }
    }
    // Several permissions' contract, as its empty answer tells a cancelled request from a refusal.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        seen = shown(activity)
        take(askingAnswered(granted = answers[permission], shown = seen))
    }
    val allow: () -> Unit = {
        val permissionMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(activity, permission) != PackageManager.PERMISSION_GRANTED
        val step = askingTapped(shown = shown(activity), permissionMissing = permissionMissing)
        if (step == AskingStep.Ask) {
            // Asked as the listener switches reminders on or follows a score, under the control saying what
            // it does: the context the guidance asks for, so no screen of its own explains it first.
            ask.launch(arrayOf(permission))
            // So the first-launch ask never asks by itself after this.
            scope.launch { store.markAskedForNotifications() }
        } else {
            take(step)
        }
    }
    val openSettings = {
        awaited = wantedBy
        activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
    }
    return Notifications(seen, saysOff = !seen && offFor != null && offFor == wantedBy, allow, openSettings)
}
