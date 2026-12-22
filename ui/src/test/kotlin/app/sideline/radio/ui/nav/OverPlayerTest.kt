package app.sideline.radio.ui.nav

import androidx.navigation3.runtime.NavKey
import app.sideline.radio.reminders.ExactAlarmsRoute
import app.sideline.radio.ui.game.GameRoute
import app.sideline.radio.ui.settings.SettingsRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the player and the sheets of its own stay under, and what takes them off. */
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
    fun `drive mode leaves the player and its sheet under it`() {
        navigator.navigate(PlayerRoute)
        navigator.navigate(SleepRoute)
        navigator.navigate(DriveRoute)
        assertEquals(listOf(LiveRoute, PlayerRoute, SleepRoute, DriveRoute), stack)
        assertTrue(state.playerOpen)
    }

    @Test
    fun `with no player under it, such a sheet stacks over another sheet`() {
        navigator.navigate(game)
        navigator.navigate(SleepRoute)
        assertEquals(listOf(LiveRoute, game, SleepRoute), stack)
        assertFalse(state.playerOpen)
    }

    @Test
    fun `the player is open on top of the tab or under its sheets and drive mode, not under a page`() {
        assertFalse(state.playerOpen)
        navigator.navigate(PlayerRoute)
        assertTrue(state.playerOpen)
        navigator.navigate(SettingsRoute)
        assertFalse(state.playerOpen)
    }

    @Test
    fun `a page opened from the player leaves it under, and the mini player brings the one player to the top`() {
        navigator.navigate(PlayerRoute)
        navigator.navigate(SettingsRoute)
        assertEquals(listOf(LiveRoute, PlayerRoute, SettingsRoute), stack)
        assertTrue(state.pageFromPlayer)
        navigator.navigate(PlayerRoute)
        assertEquals(listOf(LiveRoute, SettingsRoute, PlayerRoute), stack)
    }

    @Test
    fun `closing the player closes its sheet first, and closes nothing while something else is over it`() {
        navigator.navigate(PlayerRoute)
        navigator.navigate(SleepRoute)
        navigator.closePlayer()
        assertEquals(listOf(LiveRoute), stack)
        navigator.navigate(PlayerRoute)
        navigator.navigate(DriveRoute)
        navigator.closePlayer()
        assertEquals(listOf(LiveRoute, PlayerRoute, DriveRoute), stack)
    }

    @Test
    fun `what is tapped outside goes under an unanswered offer, which then has a sheet under it`() {
        navigator.navigate(ExactAlarmsRoute)
        assertEquals(emptyList<NavKey>(), state.sheetsUnder(ExactAlarmsRoute))
        navigator.arrive(game)
        assertEquals(listOf(LiveRoute, game, ExactAlarmsRoute), stack)
        assertEquals(listOf<NavKey>(game), state.sheetsUnder(ExactAlarmsRoute))
        navigator.close(ExactAlarmsRoute)
        assertNull("sliding away, it is on no stack", state.sheetsUnder(ExactAlarmsRoute))
    }

    @Test
    fun `with nothing loaded the player goes from under a page, and waits for drive mode to go`() {
        navigator.navigate(PlayerRoute)
        navigator.navigate(SettingsRoute)
        navigator.nothingLoaded()
        assertEquals(listOf(LiveRoute, SettingsRoute), stack)

        navigator.navigate(PlayerRoute)
        navigator.navigate(SleepRoute)
        navigator.navigate(DriveRoute)
        navigator.nothingLoaded()
        assertEquals(listOf(LiveRoute, SettingsRoute, PlayerRoute, DriveRoute), stack)
        navigator.goBack()
        navigator.nothingLoaded()
        assertEquals(listOf(LiveRoute, SettingsRoute), stack)
    }
}

private data object SleepRoute : OverPlayer

private data object SpeedRoute : OverPlayer
