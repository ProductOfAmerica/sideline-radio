package app.sideline.radio.ui.drive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.sideline.radio.AppGraph
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.Navigator
import kotlinx.coroutines.flow.combine

/** Whether the listener's car is connected, and whether drive mode is open and who opened it. Only the output marked as the car counts. */
internal enum class CarDrive {
    /** The car is not connected and drive mode is closed. */
    Away,

    /** The car is not connected and the listener opened drive mode: it stays open until they leave it. */
    OpenedByHand,

    /** The car is connected and drive mode is closed: it opens as soon as the app is started. */
    Connected,

    /** The car is connected and opened drive mode: it closes when the car goes. */
    OpenedByCar,

    /** The car is connected and the listener opened drive mode, before or after it connected: it stays open until they leave it. */
    OpenedByHandInCar,

    /** The car is connected and the listener left drive mode: it stays closed until the car goes. */
    Dismissed,

    /** The car that opened drive mode is gone: drive mode closes as soon as the app is started. */
    Closing,
}

internal enum class CarEvent {
    Arrived,
    Gone,

    /** The listener cleared the car mark while the car was connected. */
    Unmarked,

    /** Drive mode became the screen on top, whichever way it was opened. */
    EnteredDriveMode,

    /** Drive mode stopped being the screen on top, whichever way it was left. */
    LeftDriveMode,
}

/** The only place [CarDrive] changes. */
internal fun CarDrive.after(event: CarEvent): CarDrive = when (this) {
    CarDrive.Away -> awayAfter(event)
    CarDrive.OpenedByHand -> openedByHandAfter(event)
    CarDrive.Connected -> connectedAfter(event)
    CarDrive.OpenedByCar -> openedByCarAfter(event)
    CarDrive.OpenedByHandInCar -> openedByHandInCarAfter(event)
    CarDrive.Dismissed -> dismissedAfter(event)
    CarDrive.Closing -> closingAfter(event)
}

/** Whether [CarDrive] has the car connected. [after] takes [CarEvent.Arrived] exactly when this is false. */
internal val CarDrive.carConnected: Boolean
    get() = when (this) {
        CarDrive.Connected, CarDrive.OpenedByCar, CarDrive.OpenedByHandInCar, CarDrive.Dismissed -> true
        CarDrive.Away, CarDrive.OpenedByHand, CarDrive.Closing -> false
    }

/** Whether [CarDrive] has drive mode on top. [after] takes [CarEvent.LeftDriveMode] exactly when this is true. */
internal val CarDrive.driveOpen: Boolean
    get() = when (this) {
        CarDrive.OpenedByHand, CarDrive.OpenedByCar, CarDrive.OpenedByHandInCar, CarDrive.Closing -> true
        CarDrive.Away, CarDrive.Connected, CarDrive.Dismissed -> false
    }

/**
 * Opens drive mode while the app is started and the listener's car is connected, and closes it
 * when that car disconnects if the car opened it. Left by hand, it stays closed until the car
 * disconnects; opened by hand, it stays open until the listener leaves it.
 */
@Composable
fun DriveSwitchOver(app: AppGraph, navigator: Navigator, driveShowing: Boolean) {
    var car by rememberSaveable { mutableStateOf(CarDrive.Away) }
    val showing by rememberUpdatedState(driveShowing)
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Both watchers send an event only when what they see differs from what the state says, so a
    // restored state that already agrees is left alone, and one that does not is brought in line.

    // Watched for as long as the activity lives, so a car that goes while the app is hidden is seen going.
    LaunchedEffect(app) {
        combine(app.car.name, bluetoothOutputs(app), ::Pair).collect { (marked, outputs) ->
            val connected = marked != null && marked in outputs
            if (connected != car.carConnected) {
                car = car.after(
                    when {
                        connected -> CarEvent.Arrived

                        // Only drive mode's own switch clears the mark.
                        marked == null -> CarEvent.Unmarked

                        else -> CarEvent.Gone
                    },
                )
            }
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { showing }.collect { now ->
            if (now != car.driveOpen) car = car.after(if (now) CarEvent.EnteredDriveMode else CarEvent.LeftDriveMode)
        }
    }
    // Navigates only while the app is started, as it always has: the listener sees the change as it
    // happens, and nothing is recomposed while stopped anyway. Each navigation is told to the state
    // at once, not a frame later when the screen shows it, so a car event in between cannot be
    // taken for the listener's doing.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow { car }.collect { now ->
                when (now) {
                    CarDrive.Connected -> {
                        navigator.navigate(DriveRoute)
                        car = now.after(CarEvent.EnteredDriveMode)
                    }

                    CarDrive.Closing -> {
                        navigator.close(DriveRoute)
                        car = now.after(CarEvent.LeftDriveMode)
                    }

                    CarDrive.Away, CarDrive.OpenedByHand, CarDrive.OpenedByCar, CarDrive.OpenedByHandInCar, CarDrive.Dismissed -> Unit
                }
            }
        }
    }
}

private fun awayAfter(event: CarEvent): CarDrive = when (event) {
    CarEvent.Arrived -> CarDrive.Connected
    CarEvent.EnteredDriveMode -> CarDrive.OpenedByHand
    CarEvent.Gone, CarEvent.Unmarked, CarEvent.LeftDriveMode -> invalid(CarDrive.Away, event)
}

private fun openedByHandAfter(event: CarEvent): CarDrive = when (event) {
    CarEvent.Arrived -> CarDrive.OpenedByHandInCar
    CarEvent.LeftDriveMode -> CarDrive.Away
    CarEvent.Gone, CarEvent.Unmarked, CarEvent.EnteredDriveMode -> invalid(CarDrive.OpenedByHand, event)
}

private fun connectedAfter(event: CarEvent): CarDrive = when (event) {
    CarEvent.Gone, CarEvent.Unmarked -> CarDrive.Away

    // Opened by the switch-over, or by hand a frame before it would have: the car's either way.
    CarEvent.EnteredDriveMode -> CarDrive.OpenedByCar

    CarEvent.Arrived, CarEvent.LeftDriveMode -> invalid(CarDrive.Connected, event)
}

private fun openedByCarAfter(event: CarEvent): CarDrive = when (event) {
    CarEvent.Gone -> CarDrive.Closing

    // Unmarked from drive mode itself, which the listener is using: it is theirs now.
    CarEvent.Unmarked -> CarDrive.OpenedByHand

    CarEvent.LeftDriveMode -> CarDrive.Dismissed

    CarEvent.Arrived, CarEvent.EnteredDriveMode -> invalid(CarDrive.OpenedByCar, event)
}

private fun openedByHandInCarAfter(event: CarEvent): CarDrive = when (event) {
    CarEvent.Gone, CarEvent.Unmarked -> CarDrive.OpenedByHand
    CarEvent.LeftDriveMode -> CarDrive.Dismissed
    CarEvent.Arrived, CarEvent.EnteredDriveMode -> invalid(CarDrive.OpenedByHandInCar, event)
}

private fun dismissedAfter(event: CarEvent): CarDrive = when (event) {
    CarEvent.Gone, CarEvent.Unmarked -> CarDrive.Away
    CarEvent.EnteredDriveMode -> CarDrive.OpenedByHandInCar
    CarEvent.Arrived, CarEvent.LeftDriveMode -> invalid(CarDrive.Dismissed, event)
}

private fun closingAfter(event: CarEvent): CarDrive = when (event) {
    // Back before the app was started again: drive mode stays open, still the car's.
    CarEvent.Arrived -> CarDrive.OpenedByCar

    CarEvent.LeftDriveMode -> CarDrive.Away

    CarEvent.Gone, CarEvent.Unmarked, CarEvent.EnteredDriveMode -> invalid(CarDrive.Closing, event)
}

private fun invalid(state: CarDrive, event: CarEvent): Nothing = error("Drive mode: $event cannot happen while $state")
