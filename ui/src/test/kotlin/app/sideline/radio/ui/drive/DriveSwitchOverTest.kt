package app.sideline.radio.ui.drive

import app.sideline.radio.ui.drive.CarEvent.Arrived
import app.sideline.radio.ui.drive.CarEvent.EnteredDriveMode
import app.sideline.radio.ui.drive.CarEvent.Gone
import app.sideline.radio.ui.drive.CarEvent.LeftDriveMode
import app.sideline.radio.ui.drive.CarEvent.Unmarked
import org.junit.Assert.assertEquals
import org.junit.Test

class DriveSwitchOverTest {

    @Test
    fun `drive mode opened by hand stays open while the car comes and goes`() {
        assertEquals(CarDrive.OpenedByHand, CarDrive.Away.then(EnteredDriveMode, Arrived, Gone))
    }

    @Test
    fun `drive mode the car opened closes when the car goes, unless it comes back first`() {
        assertEquals(CarDrive.Closing, CarDrive.Away.then(Arrived, EnteredDriveMode, Gone))
        assertEquals(CarDrive.Away, CarDrive.Closing.after(LeftDriveMode))
        assertEquals(CarDrive.OpenedByCar, CarDrive.Closing.after(Arrived))
    }

    @Test
    fun `left by hand, it stays closed until the car goes, and opens again when the car comes back`() {
        assertEquals(CarDrive.Dismissed, CarDrive.Away.then(Arrived, EnteredDriveMode, LeftDriveMode))
        assertEquals(CarDrive.Connected, CarDrive.Dismissed.then(Gone, Arrived))
    }

    @Test
    fun `clearing the car mark from drive mode leaves it open`() {
        assertEquals(CarDrive.OpenedByHand, CarDrive.OpenedByCar.after(Unmarked))
    }

    // The switch-over sends Arrived only when carConnected is false, Gone or Unmarked only when it
    // is true, and the drive mode events likewise by driveOpen. Every other event must throw.
    @Test
    fun `each state takes exactly the events the switch-over can send it, and they change only what they say`() {
        for (state in CarDrive.entries) {
            val sendable = buildSet {
                if (state.carConnected) addAll(listOf(Gone, Unmarked)) else add(Arrived)
                add(if (state.driveOpen) LeftDriveMode else EnteredDriveMode)
            }
            for (event in CarEvent.entries) assertTakesOnlyWhatItSays(state, event, takes = event in sendable)
        }
    }

    private fun assertTakesOnlyWhatItSays(state: CarDrive, event: CarEvent, takes: Boolean) {
        val next = runCatching { state.after(event) }
        assertEquals("$state takes $event", takes, next.isSuccess)
        if (next.isFailure) assertEquals(IllegalStateException::class, next.exceptionOrNull()!!::class)
        next.onSuccess {
            val aboutTheCar = event == Arrived || event == Gone || event == Unmarked
            assertEquals("$state then $event: car", if (aboutTheCar) !state.carConnected else state.carConnected, it.carConnected)
            assertEquals("$state then $event: drive mode", if (aboutTheCar) state.driveOpen else !state.driveOpen, it.driveOpen)
        }
    }

    private fun CarDrive.then(vararg events: CarEvent) = events.fold(this) { state, event -> state.after(event) }
}
