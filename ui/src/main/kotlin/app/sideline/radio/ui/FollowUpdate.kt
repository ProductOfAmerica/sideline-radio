package app.sideline.radio.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.sideline.radio.core.Updating
import app.sideline.radio.rules.ConfirmScreen
import app.sideline.radio.updates.intent

/**
 * Follows an update of the app for as long as the app is in front ([Updating.follow]), which is when Android lets it open
 * the screen that has the listener confirm. That screen in front, the app waits; each return from it starts the wait for
 * Android's answer again.
 */
@Composable
internal fun FollowUpdate(updates: Updating) {
    val activity = checkNotNull(LocalActivity.current) { "Android's screen is opened from an activity" }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(updates, activity, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { updates.follow(activity::opens) }
    }
}

/** Opens [screen] for the install in [session]; false where the phone has none that this app may open. */
private fun Activity.opens(screen: ConfirmScreen, session: Int): Boolean = try {
    startActivity(screen.intent(session))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
