package app.sideline.radio.ui

import androidx.navigation3.runtime.NavKey
import app.sideline.radio.Arrival
import app.sideline.radio.ui.game.GameRoute
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.LiveRoute
import app.sideline.radio.ui.nav.NavigationState
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.settings.SettingsRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the shell keeps of a tap from outside, and what it then opens. */
class ArrivalsTest {

    private val state = NavigationState(LiveRoute, LiveRoute, mapOf<NavKey, List<NavKey>>(LiveRoute to listOf(LiveRoute)))
    private val navigator = Navigator(state)
    private val tap = OutsideTap()
    private val said = mutableListOf<String>()
    private val game = Arrival.Game("game", notice = "Starts at 8:30 pm")

    private val stack: List<NavKey> get() = state.backStacks.getValue(LiveRoute).toList()

    @Test
    fun `what was tapped opens over the screen the listener is on, with nothing to say`() {
        receive(Arrival.Tapped)
        receive(game)

        assertEquals(listOf(LiveRoute, GameRoute("game")), stack)
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun `a press, a Back or typing since the tap opens nothing and says why the game cannot play`() {
        receive(Arrival.Tapped)
        tap.movedOn()
        receive(Arrival.Player)
        receive(game)

        assertEquals(listOf<NavKey>(LiveRoute), stack)
        assertEquals(listOf("Starts at 8:30 pm"), said)
    }

    @Test
    fun `a page opened since the tap opens nothing`() {
        receive(Arrival.Tapped)
        navigator.navigate(SettingsRoute)
        receive(Arrival.Player)

        assertEquals(listOf(LiveRoute, SettingsRoute), stack)
    }

    @Test
    fun `drive mode is never covered, and the notice is said over it`() {
        navigator.navigate(DriveRoute)
        receive(Arrival.Tapped)
        receive(Arrival.Player)
        receive(game)

        assertEquals(listOf(LiveRoute, DriveRoute), stack)
        assertEquals(listOf("Starts at 8:30 pm"), said)
    }

    @Test
    fun `a refused game with no notice says nothing`() {
        receive(Arrival.Tapped)
        tap.movedOn()
        receive(Arrival.Game("game", notice = null))

        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun `a rotation, which restores the screens anew, keeps where the listener was`() {
        navigator.navigate(SettingsRoute)
        receive(Arrival.Tapped)
        val restored = NavigationState(LiveRoute, LiveRoute, mapOf(LiveRoute to stack))

        Navigator(restored).show(Arrival.Player, tap, said::add)

        assertTrue(restored.playerOpen)
    }

    @Test
    fun `a newer tap is judged from where the listener is then`() {
        receive(Arrival.Tapped)
        tap.movedOn()
        receive(Arrival.Tapped)
        receive(Arrival.Player)

        assertEquals(listOf(LiveRoute, PlayerRoute), stack)
    }

    private fun receive(arrival: Arrival) = navigator.show(arrival, tap, said::add)
}
