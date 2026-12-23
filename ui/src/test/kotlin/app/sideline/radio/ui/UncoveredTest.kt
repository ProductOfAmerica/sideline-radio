package app.sideline.radio.ui

import androidx.navigation3.runtime.NavKey
import app.sideline.radio.reminders.ExactAlarmsRoute
import app.sideline.radio.reminders.NotificationsOfferRoute
import app.sideline.radio.ui.game.GameRoute
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.LiveRoute
import app.sideline.radio.ui.nav.NavigationState
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.settings.SettingsRoute
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the app may raise a sheet of its own. */
class UncoveredTest {

    @Test
    fun `a tab and a page are uncovered`() {
        assertEquals(true, uncovered())
        assertEquals(true, uncovered(SettingsRoute))
    }

    @Test
    fun `the player, drive mode and another sheet cover`() {
        assertEquals(false, uncovered(PlayerRoute))
        assertEquals(false, uncovered(DriveRoute))
        assertEquals(false, uncovered(GameRoute("oklahoma:allaccess-Live-2617")))
        assertEquals(false, uncovered(ExactAlarmsRoute))
        assertEquals(false, uncovered(NotificationsOfferRoute))
        // The player under its sheet, and under drive mode.
        assertEquals(false, uncovered(PlayerRoute, DriveRoute))
    }

    private fun uncovered(vararg above: NavKey): Boolean = NavigationState(LiveRoute, LiveRoute, mapOf<NavKey, List<NavKey>>(LiveRoute to listOf(LiveRoute, *above))).uncovered
}
