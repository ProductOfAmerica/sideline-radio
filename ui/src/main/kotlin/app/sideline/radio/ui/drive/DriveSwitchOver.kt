package app.sideline.radio.ui.drive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.Navigator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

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

    /** The car is connected and drive mode stays closed until it goes: the listener left it, or marked the car while it was connected. */
    Dismissed,

    /** The car that opened drive mode is gone: drive mode closes as soon as the app is started. */
    Closing,
}

internal enum class CarEvent {
    Arrived,
    Gone,

    /** The listener marked, in Settings, an output that is connected already. */
    Marked,

    /** The listener cleared the car mark while the car was connected. */
    Unmarked,

    /** Drive mode became the screen on top, whichever way it was opened. */
    EnteredDriveMode,

    /** Drive mode stopped being the screen on top, whichever way it was left. */
    LeftDriveMode,
}

/** Whether [CarDrive] has the car connected. [after] takes [CarEvent.Arrived] and [CarEvent.Marked] only when this is false. */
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
 * disconnects; opened by hand, it stays open until the listener leaves it. The car is connected
 * while the output [carName] marks is among the Bluetooth [outputs]. Marking an output that is connected already moves
 * nothing.
 *
 * Returns what settles the car at once, started or not ([SwitchOver.settle]).
 */
@Composable
fun rememberDriveSwitchOver(carName: Flow<String?>, outputs: Flow<Set<String>>, navigator: Navigator, driveShowing: Boolean): suspend () -> Unit {
    val car = rememberSaveable { mutableStateOf(CarDrive.Away) }
    val switchOver = remember(car, navigator) { SwitchOver(car, navigator) }
    val showing by rememberUpdatedState(driveShowing)
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Both watchers send an event only when what they see differs from what the state says, so a
    // restored state that already agrees is left alone, and one that does not is brought in line.

    // Watched for as long as the activity lives, so a car that goes while the app is hidden is seen going.
    LaunchedEffect(switchOver, carName, outputs) {
        combine(carName, outputs, ::Pair).collect { (marked, outputNames) -> switchOver.see(marked, outputNames) }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { showing }.collect { now ->
            if (now != car.value.driveOpen) car.value = car.value.after(if (now) CarEvent.EnteredDriveMode else CarEvent.LeftDriveMode)
        }
    }
    // Navigates only while the app is started, as it always has: the listener sees the change as it
    // happens, and nothing is recomposed while stopped anyway. Each navigation is told to the state
    // at once, not a frame later when the screen shows it, so a car event in between cannot be
    // taken for the listener's doing.
    LaunchedEffect(lifecycle, switchOver) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow { car.value }.collect(switchOver::follow)
        }
    }
    return remember(switchOver, carName, outputs) { suspend { switchOver.settle(carName, outputs) } }
}

/** The switch-over's steps on the [car] state it keeps, which [navigator] shows. Main thread only. */
internal class SwitchOver(private val car: MutableState<CarDrive>, private val navigator: Navigator) {
    /** The mark as last read; null before the first read, which a mark set long ago must not pass for a new one. */
    private var read: Mark? = null

    /** Takes the event the car's connection brings, if the output [marked] and the [outputs] connected now bring one. */
    fun see(marked: String?, outputs: Set<String>) {
        val justMarked = read?.let { before -> before.name != marked } == true
        read = Mark(marked)
        car.value.carEvent(marked, outputs, justMarked)?.let { event -> car.value = car.value.after(event) }
    }

    /**
     * Brings drive mode in line with the car as it is now, for a tap from outside to be judged against: the app, not yet
     * started, would else still show the drive mode of a car long gone.
     */
    suspend fun settle(carName: Flow<String?>, outputs: Flow<Set<String>>) {
        see(carName.first(), outputs.first())
        follow(car.value)
    }

    /** Opens or closes drive mode as [now] asks. */
    fun follow(now: CarDrive) {
        navigator.followCar(now)?.let { next -> car.value = next }
    }

    private data class Mark(val name: String?)
}

/** The event the car's connection brings, or null while [this] already agrees with it. The car is connected while the output [marked] is among [outputs]. */
internal fun CarDrive.carEvent(marked: String?, outputs: Set<String>, justMarked: Boolean = false): CarEvent? {
    val connected = marked != null && marked in outputs
    return when {
        connected == carConnected -> null

        connected -> if (justMarked) CarEvent.Marked else CarEvent.Arrived

        // Only drive mode's own switch clears the mark.
        marked == null -> CarEvent.Unmarked

        else -> CarEvent.Gone
    }
}

/** Opens or closes drive mode as the car's state asks, and returns the state that tells it so, or null when [now] asks nothing. */
internal fun Navigator.followCar(now: CarDrive): CarDrive? = when (now) {
    CarDrive.Connected -> {
        navigate(DriveRoute)
        now.after(CarEvent.EnteredDriveMode)
    }

    CarDrive.Closing -> {
        close(DriveRoute)
        now.after(CarEvent.LeftDriveMode)
    }

    CarDrive.Away, CarDrive.OpenedByHand, CarDrive.OpenedByCar, CarDrive.OpenedByHandInCar, CarDrive.Dismissed -> null
}
