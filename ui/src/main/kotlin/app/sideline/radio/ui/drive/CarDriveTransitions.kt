package app.sideline.radio.ui.drive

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

private fun awayAfter(event: CarEvent): CarDrive = when (event) {
    CarEvent.Arrived -> CarDrive.Connected

    // Marked while connected, from Settings: drive mode waits for the next connection.
    CarEvent.Marked -> CarDrive.Dismissed

    CarEvent.EnteredDriveMode -> CarDrive.OpenedByHand

    CarEvent.Gone, CarEvent.Unmarked, CarEvent.LeftDriveMode -> invalid(CarDrive.Away, event)
}

private fun openedByHandAfter(event: CarEvent): CarDrive = when (event) {
    CarEvent.Arrived, CarEvent.Marked -> CarDrive.OpenedByHandInCar
    CarEvent.LeftDriveMode -> CarDrive.Away
    CarEvent.Gone, CarEvent.Unmarked, CarEvent.EnteredDriveMode -> invalid(CarDrive.OpenedByHand, event)
}

private fun connectedAfter(event: CarEvent): CarDrive = when (event) {
    CarEvent.Gone, CarEvent.Unmarked -> CarDrive.Away

    // Opened by the switch-over, or by hand a frame before it would have: the car's either way.
    CarEvent.EnteredDriveMode -> CarDrive.OpenedByCar

    CarEvent.Arrived, CarEvent.LeftDriveMode, CarEvent.Marked -> invalid(CarDrive.Connected, event)
}

private fun openedByCarAfter(event: CarEvent): CarDrive = when (event) {
    CarEvent.Gone -> CarDrive.Closing

    // Unmarked from drive mode itself, which the listener is using: it is theirs now.
    CarEvent.Unmarked -> CarDrive.OpenedByHand

    CarEvent.LeftDriveMode -> CarDrive.Dismissed

    CarEvent.Arrived, CarEvent.EnteredDriveMode, CarEvent.Marked -> invalid(CarDrive.OpenedByCar, event)
}

private fun openedByHandInCarAfter(event: CarEvent): CarDrive = when (event) {
    CarEvent.Gone, CarEvent.Unmarked -> CarDrive.OpenedByHand
    CarEvent.LeftDriveMode -> CarDrive.Dismissed
    CarEvent.Arrived, CarEvent.EnteredDriveMode, CarEvent.Marked -> invalid(CarDrive.OpenedByHandInCar, event)
}

private fun dismissedAfter(event: CarEvent): CarDrive = when (event) {
    CarEvent.Gone, CarEvent.Unmarked -> CarDrive.Away
    CarEvent.EnteredDriveMode -> CarDrive.OpenedByHandInCar
    CarEvent.Arrived, CarEvent.LeftDriveMode, CarEvent.Marked -> invalid(CarDrive.Dismissed, event)
}

private fun closingAfter(event: CarEvent): CarDrive = when (event) {
    // Back before the app was started again: drive mode stays open, still the car's.
    CarEvent.Arrived -> CarDrive.OpenedByCar

    CarEvent.LeftDriveMode -> CarDrive.Away

    CarEvent.Gone, CarEvent.Unmarked, CarEvent.EnteredDriveMode, CarEvent.Marked -> invalid(CarDrive.Closing, event)
}

private fun invalid(state: CarDrive, event: CarEvent): Nothing = error("Drive mode: $event cannot happen while $state")
