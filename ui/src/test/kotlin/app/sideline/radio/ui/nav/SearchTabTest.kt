package app.sideline.radio.ui.nav

import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.teams.TeamRoute
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which taps on the bar's tabs ask Search for its field. */
class SearchTabTest {

    private val fresh = mapOf<NavKey, List<NavKey>>(LiveRoute to listOf(LiveRoute), ListenRoute to listOf(ListenRoute), SearchRoute to listOf(SearchRoute))
    private val team = TeamRoute(sourceUid = "oas-1320", name = "Tennessee", logoUrl = null)

    @Test
    fun `a tap on Search's tab asks for its field only with Search's own screen on top`() = runTest {
        val navigator = Navigator(NavigationState(LiveRoute, LiveRoute, fresh))
        var asks = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { navigator.searchAsked.collect { asks++ } }

        // The first tap only switches to Search.
        navigator.navigate(SearchRoute)
        assertEquals(0, asks)
        navigator.navigate(SearchRoute)
        navigator.navigate(SearchRoute)
        assertEquals(2, asks)

        // A team page, then the player, over Search: its tab does nothing.
        navigator.navigate(team)
        navigator.navigate(SearchRoute)
        navigator.navigate(PlayerRoute)
        navigator.navigate(SearchRoute)
        assertEquals(2, asks)
        navigator.goBack()
        navigator.goBack()
        navigator.navigate(SearchRoute)
        assertEquals(3, asks)

        // Live's and Listen's tabs, each tapped again.
        navigator.navigate(LiveRoute)
        navigator.navigate(LiveRoute)
        navigator.navigate(ListenRoute)
        navigator.navigate(ListenRoute)
        // And back to Search, once.
        navigator.navigate(SearchRoute)
        assertEquals(3, asks)
    }
}
