package app.sideline.radio.ui

import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.nav.LiveRoute
import app.sideline.radio.ui.nav.NavigationState
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.podcasts.PodcastShowRoute
import app.sideline.radio.ui.settings.SettingsRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Which changes of page move, and which are there at once. */
class PageMotionTest {

    private val show = PodcastShowRoute("show:1")
    private val state = NavigationState(LiveRoute, LiveRoute, mapOf<NavKey, List<NavKey>>(LiveRoute to listOf(LiveRoute)))
    private val navigator = Navigator(state)

    @Test
    fun `a page opened slides in, and back slides it out another way`() {
        navigator.navigate(SettingsRoute)
        val push = state.pushMotion(withTab = false)
        assertNotSame(AT_ONCE, push)
        navigator.goBack()
        val pop = state.popMotion(withTab = false)
        assertNotSame(AT_ONCE, pop)
        assertNotSame(push, pop)
    }

    @Test
    fun `between the player and a page opened from it, only the card moves`() {
        navigator.navigate(PlayerRoute)
        navigator.navigate(show)
        assertSame(AT_ONCE, state.pushMotion(withTab = false))
        navigator.goBack()
        assertSame(AT_ONCE, state.popMotion(withTab = false))
    }

    @Test
    fun `a page opened over that one slides, and so does the way back to it`() {
        navigator.navigate(PlayerRoute)
        navigator.navigate(show)
        navigator.navigate(SettingsRoute)
        assertNotSame(AT_ONCE, state.pushMotion(withTab = false))
        navigator.goBack()
        assertNotSame(AT_ONCE, state.popMotion(withTab = false))
    }

    @Test
    fun `a page that changed as its tab was switched to is there at once`() {
        val arrival = TabArrival(top = "search", shown = true)
        // Left on another page, then switched away from and back to with that page closed.
        arrival.see(top = "team", shown = true)
        assertNull(arrival.page)
        arrival.see(top = "team", shown = false)
        arrival.see(top = "search", shown = true)
        assertEquals("search", arrival.page)
        assertSame(AT_ONCE, state.popMotion(withTab = true))
        arrival.see(top = "team", shown = true)
        assertNull(arrival.page)
    }
}
