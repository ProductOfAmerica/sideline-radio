package app.sideline.radio.ui.drive

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.drive.CarEvent.Arrived
import app.sideline.radio.ui.drive.CarEvent.EnteredDriveMode
import app.sideline.radio.ui.drive.CarEvent.Gone
import app.sideline.radio.ui.drive.CarEvent.LeftDriveMode
import app.sideline.radio.ui.drive.CarEvent.Marked
import app.sideline.radio.ui.drive.CarEvent.Unmarked
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.LiveRoute
import app.sideline.radio.ui.nav.NavigationState
import app.sideline.radio.ui.nav.Navigator
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DriveSwitchOverTest {

    private lateinit var navigation: NavigationState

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

    @Test
    fun `marking an output that is connected already opens nothing until it next connects`() {
        val (switchOver, car) = switchOver()

        switchOver.see(marked = null, outputs = setOf("Car"))
        switchOver.see(marked = "Car", outputs = setOf("Car"))
        assertEquals(CarDrive.Dismissed, car.value)

        switchOver.see(marked = "Car", outputs = emptySet())
        switchOver.see(marked = "Car", outputs = setOf("Car"))
        assertEquals(CarDrive.Connected, car.value)
    }

    @Test
    fun `a car marked before the first read has arrived`() {
        val (switchOver, car) = switchOver()

        switchOver.see(marked = "Car", outputs = setOf("Car"))

        assertEquals(CarDrive.Connected, car.value)
    }

    @Test
    fun `marking the connected car with drive mode open by hand keeps it open`() {
        assertEquals(CarDrive.OpenedByHandInCar, CarDrive.OpenedByHand.after(Marked))
    }

    @Test
    fun `settling closes the drive mode of a car that went, though the app is not started`() = runTest {
        val (switchOver, car) = switchOver(CarDrive.OpenedByCar, DriveRoute)

        switchOver.settle(carName = flowOf("Car"), outputs = flowOf(emptySet()))

        assertEquals(CarDrive.Away, car.value)
        assertEquals(listOf<NavKey>(LiveRoute), stack())
    }

    @Test
    fun `settling opens drive mode for a car that has arrived`() = runTest {
        val (switchOver, car) = switchOver()

        switchOver.settle(carName = flowOf("Car"), outputs = flowOf(setOf("Car")))

        assertEquals(CarDrive.OpenedByCar, car.value)
        assertEquals(listOf(LiveRoute, DriveRoute), stack())
    }

    // The switch-over sends Arrived only when carConnected is false, and Marked too but never while Closing, when drive
    // mode's own switch cannot be reached; Gone or Unmarked only when it is true; and the drive mode events likewise by
    // driveOpen. Every other event must throw.
    @Test
    fun `each state takes exactly the events the switch-over can send it, and they change only what they say`() {
        for (state in CarDrive.entries) {
            val sendable = buildSet {
                if (state.carConnected) addAll(listOf(Gone, Unmarked)) else add(Arrived)
                if (!state.carConnected && state != CarDrive.Closing) add(Marked)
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
            val aboutTheCar = event == Arrived || event == Marked || event == Gone || event == Unmarked
            assertEquals("$state then $event: car", if (aboutTheCar) !state.carConnected else state.carConnected, it.carConnected)
            assertEquals("$state then $event: drive mode", if (aboutTheCar) state.driveOpen else !state.driveOpen, it.driveOpen)
        }
    }

    /** A switch-over whose car is [state], on Live with [above] over it. */
    private fun switchOver(state: CarDrive = CarDrive.Away, vararg above: NavKey): Pair<SwitchOver, MutableState<CarDrive>> {
        val car = mutableStateOf(state)
        navigation = NavigationState(LiveRoute, LiveRoute, mapOf<NavKey, List<NavKey>>(LiveRoute to listOf(LiveRoute, *above)))
        return SwitchOver(car, Navigator(navigation)) to car
    }

    private fun stack(): List<NavKey> = navigation.backStacks.getValue(LiveRoute).toList()

    private fun CarDrive.then(vararg events: CarEvent) = events.fold(this) { state, event -> state.after(event) }
}
