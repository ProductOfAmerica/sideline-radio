package app.sideline.radio.ui.settings

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AndroidUriHandler
import androidx.compose.ui.platform.LocalContext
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
import app.sideline.radio.rules.Crash
import app.sideline.radio.rules.releasePage
import app.sideline.radio.ui.components.IconButton
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.NoticeAction
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.components.NoticingUriHandler
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.Navigator
import kotlinx.coroutines.launch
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
        val version = app.versionName
        val newer by app.updates.newer.collectAsStateWithLifecycle(null)
        val update by app.updates.state.collectAsStateWithLifecycle()
        val context = LocalContext.current
        // Its own handler, not the shell's, to learn whether the report opened.
        val links = remember(context) { NoticingUriHandler(AndroidUriHandler(context), notices) }
        var crash by remember { mutableStateOf<Crash?>(null) }
        LaunchedEffect(Unit) { crash = app.crashes.last() }
        val scope = rememberCoroutineScope()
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
            newer = newer?.takeIf { release -> release.apk == null }?.version,
            onRelease = { release -> links.openUri(releasePage(release)) },
            update = updateRow(newer, update),
            onUpdate = { release -> app.updates.startOrSay(release, notices) },
            crashKept = crash != null,
            onReport = {
                val opened = links.opens(reportUrl(version, android = Build.VERSION.RELEASE, model = Build.MODEL, crash = crash))
                if (opened && crash != null) {
                    crash = null
                    scope.launch { app.crashes.forget() }
                }
            },
            onAndroidAuto = { navigator.navigate(AndroidAutoRoute) },
        )
    }
    androidAutoEntries()
}

/** The button that opens [SettingsRoute] at the end of each tab's header: the sliders, plain, as kit.js's tabTop() draws them. */
@Composable
fun SettingsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(Icons.Sliders, "Settings", onClick, modifier)
}
