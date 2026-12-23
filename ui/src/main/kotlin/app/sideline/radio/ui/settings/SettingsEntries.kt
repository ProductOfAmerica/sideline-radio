package app.sideline.radio.ui.settings

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.AppGraph
import app.sideline.radio.reminders.ExactAlarmsRoute
import app.sideline.radio.reminders.rememberExactAlarms
import app.sideline.radio.reminders.rememberNotifications
import app.sideline.radio.ui.components.IconButton
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.NoticeAction
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.Navigator
import kotlinx.serialization.Serializable

/** The listener's switches. Opened with [SettingsButton], on top of whichever tab shows it. */
@Serializable
data object SettingsRoute : NavKey

fun EntryProviderScope<NavKey>.settingsEntries(app: AppGraph, navigator: Navigator, notices: Notices) {
    entry<SettingsRoute> {
        val model: SettingsViewModel = viewModel(factory = viewModelFactory { initializer { SettingsViewModel(app.settings, app.core.state, app.listeningHistory, app.reminderStore, app.car, app.bluetoothOutputs, app.clock) } })
        val page by model.state.collectAsStateWithLifecycle()
        val historyRow by model.historyRow.collectAsStateWithLifecycle()
        val resets by model.resets.collectAsStateWithLifecycle()
        val cars by model.cars.collectAsStateWithLifecycle()
        val notifications = rememberNotifications(app.reminderStore, offer = { navigator.navigate(ExactAlarmsRoute) })
        val exactAlarms = rememberExactAlarms()
        val context = LocalContext.current
        val version = remember(context) { context.versionName() }
        val links = LocalUriHandler.current
        SettingsScreen(
            page = page,
            clock = app.clock,
            resets = resets,
            notificationsShown = notifications.shown,
            exactAlarmsAllowed = exactAlarms.allowed,
            onAllowExactAlarms = exactAlarms.allow,
            onAllowNotifications = notifications.openSettings,
            // close, not goBack: a second tap while the page fades away must not go back again.
            onBack = { navigator.close(SettingsRoute) },
            onDismissReset = model::acknowledgeReset,
            onLiveScores = model::setLiveScores,
            onTipOffReminders = { on ->
                model.setTipOffReminders(on)
                if (on) notifications.allow()
            },
            onDriveMode = { navigator.navigate(DriveRoute) },
            historyRow = historyRow,
            onClearHistory = { model.clearHistory { undo -> notices.show("Listening history cleared", NoticeAction("Undo", undo)) } },
            cars = cars,
            onToggleCar = model::toggleCar,
            version = version,
            onReport = { links.openUri(reportUrl(version, android = Build.VERSION.RELEASE, model = Build.MODEL)) },
        )
    }
}

/** The button that opens [SettingsRoute] at the end of each tab's header: the sliders, plain, as kit.js's tabTop() draws them. */
@Composable
fun SettingsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(Icons.Sliders, "Settings", onClick, modifier)
}

/** As the installed app was built: "0.5.0", or a longer name between releases. */
private fun Context.versionName(): String = checkNotNull(packageManager.getPackageInfo(packageName, 0).versionName) { "Every build names its version" }
