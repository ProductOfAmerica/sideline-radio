package app.sideline.radio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.sideline.radio.Arrival
import app.sideline.radio.core.Core
import app.sideline.radio.core.Updating
import app.sideline.radio.data.Releases
import app.sideline.radio.playback.WarmConnections
import app.sideline.radio.reminders.ExactAlarmsRoute
import app.sideline.radio.reminders.NotificationsOfferRoute
import app.sideline.radio.reminders.ReminderStore
import app.sideline.radio.reminders.TipOffReminders
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.components.RowAddresses
import app.sideline.radio.ui.drive.rememberDriveSwitchOver
import app.sideline.radio.ui.nav.LiveRoute
import app.sideline.radio.ui.nav.NavigationState
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.Sheet
import app.sideline.radio.ui.player.PlaybackSpeedRoute
import app.sideline.radio.ui.player.collectPlaying
import app.sideline.radio.ui.settings.SettingsRoute
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Whether there is something to remind of, reminders [switchedOn] and a team among [starred], and it can be asked about:
 * not while drive mode is up ([driveOpen]).
 */
internal fun remindersWanted(switchedOn: Flow<Boolean>, starred: Flow<Set<String>>, driveOpen: Flow<Boolean>): Flow<Boolean> = combine(switchedOn, starred, driveOpen) { on, teams, driving -> on && teams.isNotEmpty() && !driving }

/** Whether nothing is over the screens: no sheet, player or drive mode, so that the app may raise a sheet of its own. */
internal val NavigationState.uncovered: Boolean get() = current !is Sheet && !playerOpen && !driveOpen

/** What the shell does, drawing nothing: the car, the taps from outside, the reminders' ask, news of a release, the app's update to it, the launch screen and the focus. */
@Composable
internal fun ShellEffects(
    navigation: NavigationState,
    navigator: Navigator,
    gate: FirstFrameGate,
    carName: Flow<String?>,
    bluetoothOutputs: Flow<Set<String>>,
    remindersWanted: Flow<Boolean>,
    reminderStore: ReminderStore,
    arrivals: Flow<Arrival>,
    tap: OutsideTap,
    notices: Notices,
    releases: Releases,
    updates: Updating,
) {
    val focusManager = LocalFocusManager.current
    LaunchedEffect(navigation.topLevelRoute) {
        focusManager.clearFocus()
    }
    val driveOpen = navigation.driveOpen
    // A field under drive mode loses focus, and its keyboard goes with it.
    LaunchedEffect(driveOpen) {
        if (driveOpen) focusManager.clearFocus()
    }
    // A restored session can open on another screen, and the launch screen is held for Live only.
    if (navigation.screen != LiveRoute || driveOpen) SideEffect { gate.post(FirstFrameEvent.ScreenShown) }
    val settle = rememberDriveSwitchOver(carName, bluetoothOutputs, navigator, driveShowing = driveOpen)
    ShowArrivals(arrivals, navigator, tap, notices, settle)
    val uncovered = remember(navigation) { snapshotFlow { navigation.uncovered } }
    TipOffReminders(
        remindersWanted,
        uncovered,
        reminderStore,
        gate,
        explain = { navigator.navigate(NotificationsOfferRoute) },
        offer = { navigator.navigate(ExactAlarmsRoute) },
    )
    ReleaseNews(releases, updates, gate, driveOpen = { navigation.driveOpen }, notices, openSettings = { navigator.navigate(SettingsRoute) })
    FollowUpdate(updates)
}

/** Keeps [connections] to the servers of the replays and episodes that the [rows] on screen play, while nothing is over them. */
@Composable
internal fun KeepRowServers(connections: WarmConnections, rows: RowAddresses, navigation: NavigationState) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(connections, rows, navigation, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { connections.keepToOnDemand(rows.tappable(uncovered = snapshotFlow { navigation.uncovered })) }
    }
}

/**
 * What goes by itself: the player once nothing is loaded ([Navigator.nothingLoaded]), which waits for drive mode to go,
 * and the speed's choices once a live item plays.
 */
@Composable
internal fun DropWhatCannotStay(core: Core, navigator: Navigator, hasItem: Boolean, driveOpen: Boolean) {
    LaunchedEffect(hasItem, driveOpen) {
        if (!hasItem) navigator.nothingLoaded()
    }
    val isLive by core.collectPlaying { it.isLive }
    LaunchedEffect(isLive) {
        if (isLive) navigator.withdraw(PlaybackSpeedRoute)
    }
}
