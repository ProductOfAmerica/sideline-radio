package app.sideline.radio.ui.nav

import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.game.GameRoute
import app.sideline.radio.ui.settings.SettingsRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A small sheet of the player's own opens over the open player and leaves it there; anything else takes its place. */
class OverPlayerTest {

    private val game = GameRoute("oklahoma:allaccess-Live-2617")
    private val state = NavigationState(LiveRoute, LiveRoute, mapOf<NavKey, List<NavKey>>(LiveRoute to listOf(LiveRoute)))
    private val navigator = Navigator(state)

    private val stack: List<NavKey> get() = state.backStacks.getValue(LiveRoute).toList()

    @Test
    fun `a sheet of the player's opens over it and leaves it open, and another takes its place`() {
        navigator.navigate(PlayerRoute)
        navigator.navigate(SleepRoute)
        assertEquals(listOf(LiveRoute, PlayerRoute, SleepRoute), stack)
        assertTrue(state.playerOpen)
        navigator.navigate(SpeedRoute)
        assertEquals(listOf(LiveRoute, PlayerRoute, SpeedRoute), stack)
        assertTrue(state.playerOpen)
    }

    @Test
    fun `back takes the sheet off and leaves the player`() {
        navigator.navigate(PlayerRoute)
        navigator.navigate(SleepRoute)
        navigator.goBack()
        assertEquals(listOf(LiveRoute, PlayerRoute), stack)
    }

    @Test
    fun `the player opened again closes its sheet`() {
        navigator.navigate(PlayerRoute)
        navigator.navigate(SleepRoute)
        navigator.navigate(PlayerRoute)
        assertEquals(listOf(LiveRoute, PlayerRoute), stack)
    }

    @Test
    fun `drive mode over a sheet of the player's leaves no player under it`() {
        navigator.navigate(PlayerRoute)
        navigator.navigate(SleepRoute)
        navigator.navigate(DriveRoute)
        assertEquals(listOf(LiveRoute, DriveRoute), stack)
        assertFalse(state.playerOpen)
    }

    @Test
    fun `with no player under it, such a sheet takes another sheet's place as any sheet does`() {
        navigator.navigate(game)
        navigator.navigate(SleepRoute)
        assertEquals(listOf(LiveRoute, SleepRoute), stack)
        assertFalse(state.playerOpen)
    }

    @Test
    fun `the player is open on top of the tab, not under a page`() {
        assertFalse(state.playerOpen)
        navigator.navigate(PlayerRoute)
        assertTrue(state.playerOpen)
        navigator.navigate(SettingsRoute)
        assertFalse(state.playerOpen)
    }

    @Test
    fun `closing the player closes its sheet first, and closes nothing while it is not open`() {
        navigator.navigate(PlayerRoute)
        navigator.navigate(SleepRoute)
        navigator.closePlayer()
        assertEquals(listOf(LiveRoute), stack)
        navigator.navigate(SettingsRoute)
        navigator.closePlayer()
        assertEquals(listOf(LiveRoute, SettingsRoute), stack)
    }
}

private data object SleepRoute : OverPlayer

private data object SpeedRoute : OverPlayer
