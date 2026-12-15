package app.sideline.radio.ui.drive

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.AppGraph
import app.sideline.radio.core.playTapped
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.player.collectPlaying
import app.sideline.radio.ui.player.perform

fun EntryProviderScope<NavKey>.driveEntries(app: AppGraph, navigator: Navigator) {
    entry<DriveRoute> {
        val model: DriveViewModel = viewModel(factory = viewModelFactory { initializer { DriveViewModel(app.core, app.car) } })
        val onAir by model.state.collectAsStateWithLifecycle()
        // The tiles follow the clock and the live scores only while they can be seen.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(model, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.whileShown() } }
        val player by app.core.collectPlaying()
        val outputs by remember { bluetoothOutputs(app) }.collectAsStateWithLifecycle(initialValue = emptySet())
        val car by app.car.name.collectAsStateWithLifecycle(initialValue = null)
        DriveScreen(
            onAir = onAir,
            player = player,
            outputs = outputs,
            car = car,
            onMain = { app.player.perform(player) },
            onStop = app.player::stop,
            onSeekBack = app.player::seekBack,
            onGoToLive = app.player::goToLive,
            onPlay = app.core::playTapped,
            onRetry = model::retry,
            onRefresh = model::refresh,
            onToggleCar = model::toggleCar,
            // The page takes taps while it animates out; close() does nothing once it is no longer on top.
            onExit = { navigator.close(DriveRoute) },
        )
    }
}
