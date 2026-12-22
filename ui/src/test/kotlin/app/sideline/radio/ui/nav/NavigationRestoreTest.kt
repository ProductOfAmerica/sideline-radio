package app.sideline.radio.ui.nav

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.ui.game.GameRoute
import app.sideline.radio.ui.player.PlaybackSpeedRoute
import app.sideline.radio.ui.podcasts.PodcastShowRoute
import app.sideline.radio.ui.settings.SettingsRoute
import app.sideline.radio.ui.teams.TeamRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The name the old app and the builds of the new tabs before this one saved Tonight's route under. */
private const val TONIGHT_ROUTE = "app.sideline.radio.ui.nav.TonightRoute"

/** What a saved tab and back stacks come back as, in this build and after routes are gone, and what a sheet gives way to. */
class NavigationRestoreTest {

    private val tabs: Set<NavKey> = linkedSetOf(LiveRoute, ListenRoute, SearchRoute)
    private val team = TeamRoute(sourceUid = "oas-1320", name = "Tennessee", logoUrl = null)
    private val fresh = mapOf<NavKey, List<NavKey>>(LiveRoute to listOf(LiveRoute), ListenRoute to listOf(ListenRoute), SearchRoute to listOf(SearchRoute))

    private val game = GameRoute("oklahoma:allaccess-Live-2617")

    @Test
    fun `a state saved by this build comes back as it was`() {
        val stacks = mapOf(
            LiveRoute to listOf(LiveRoute, PlayerRoute),
            ListenRoute to listOf(ListenRoute, PodcastShowRoute("utexas:podcast-e5fbcb5e2607469da052aad5ec48a801"), SettingsRoute),
            SearchRoute to listOf(SearchRoute, team),
        )

        val restored = restoredNavigation(savedNavigation(SearchRoute, stacks.values), LiveRoute, tabs)

        assertEquals(RestoredNavigation(SearchRoute, stacks), restored)
    }

    @Test
    fun `a team page comes back with its color, and one saved before the route had a color comes back with none`() {
        val milwaukee = TeamRoute(sourceUid = "oas-970", name = "Milwaukee", logoUrl = null, color = ArgbColor(0xFFFFBD00.toInt()))
        val stacks = fresh + (SearchRoute to listOf(SearchRoute, milwaukee))
        val saved = savedNavigation(SearchRoute, stacks.values)
        // The number alone, as the build before saved the color when it was an Int.
        assertTrue(saved, "\"color\":${0xFFFFBD00.toInt()}" in saved)
        assertEquals(RestoredNavigation(SearchRoute, stacks), restoredNavigation(saved, LiveRoute, tabs))

        // A route with no color is saved as the build before saved every team page: without the field.
        val before = savedNavigation(SearchRoute, (fresh + (SearchRoute to listOf(SearchRoute, team))).values)
        assertTrue("saved without a color", "color" !in before)
        val restored = restoredNavigation(before, LiveRoute, tabs).stacks.getValue(SearchRoute).last()
        assertEquals(TeamRoute(sourceUid = "oas-1320", name = "Tennessee", logoUrl = null), restored)
    }

    @Test
    fun `a show page comes back with its color, saved as the number an Int was`() {
        val longhorns = PodcastShowRoute("utexas:podcast-e5fbcb5e2607469da052aad5ec48a801", color = ArgbColor(0xFFB54D00.toInt()))
        val stacks = fresh + (ListenRoute to listOf(ListenRoute, longhorns))
        val saved = savedNavigation(ListenRoute, stacks.values)

        assertTrue(saved, "\"color\":${0xFFB54D00.toInt()}" in saved)
        assertEquals(RestoredNavigation(ListenRoute, stacks), restoredNavigation(saved, LiveRoute, tabs))
    }

    @Test
    fun `a selected tab that is no longer a tab opens Live, and the old tabs' stacks go`() {
        // Tonight, Teams and Podcasts as the tabs, Teams selected, in this saver's format (the build
        // before saved another, which a saver test below covers): none of the three is a class any more.
        // Their names are swapped in.
        val saved = savedNavigation(
            SearchRoute,
            listOf(listOf(LiveRoute, PlayerRoute), listOf(SearchRoute, team), listOf(ListenRoute, SettingsRoute)),
        )
            .replace(oldValue = LiveRoute::class.java.name, newValue = TONIGHT_ROUTE)
            .replace(oldValue = SearchRoute::class.java.name, newValue = "app.sideline.radio.ui.nav.TeamsRoute")
            .replace(oldValue = ListenRoute::class.java.name, newValue = "app.sideline.radio.ui.nav.PodcastsRoute")

        val restored = restoredNavigation(saved, LiveRoute, tabs)

        assertEquals(RestoredNavigation(LiveRoute, fresh), restored)
    }

    @Test
    fun `a route this build no longer has or can no longer read is left out on its own`() {
        // In Search: a route whose class is gone between two player pages, and a team page saved
        // without a field it now needs. Listen is selected and comes back whole.
        val saved = savedNavigation(
            ListenRoute,
            listOf(listOf(LiveRoute), listOf(ListenRoute, SettingsRoute), listOf(SearchRoute, PlayerRoute, DriveRoute, PlayerRoute, team)),
        )
            .replace(oldValue = DriveRoute::class.java.name, newValue = "app.sideline.radio.ui.nav.GoneRoute")
            .replace(oldValue = """"name":"Tennessee",""", newValue = "")
        assertTrue("the team page is saved without its name", "Tennessee" !in saved)

        val restored = restoredNavigation(saved, LiveRoute, tabs)

        val expected = mapOf<NavKey, List<NavKey>>(
            LiveRoute to listOf(LiveRoute),
            ListenRoute to listOf(ListenRoute, SettingsRoute),
            SearchRoute to listOf(SearchRoute, PlayerRoute),
        )
        assertEquals(RestoredNavigation(ListenRoute, expected), restored)
    }

    @Test
    fun `the saver keeps the tab and the stacks as they are`() {
        val saver = navigationSaver(LiveRoute, tabs)
        val stacks = mapOf<NavKey, List<NavKey>>(LiveRoute to listOf(LiveRoute, SettingsRoute), ListenRoute to listOf(ListenRoute), SearchRoute to listOf(SearchRoute, team))
        val saved = with(saver) { SaverScope { true }.save(NavigationState(LiveRoute, SearchRoute, stacks)) }

        val restored = saver.restore(checkNotNull(saved))

        assertEquals(SearchRoute, restored?.topLevelRoute)
        assertEquals(stacks, restored?.backStacks?.mapValues { (_, stack) -> stack.toList() })
    }

    @Test
    fun `what the build before the new tabs saved in the saver's place opens Live afresh`() {
        // That build kept its selected tab there as a MutableState; null makes rememberSaveable start afresh.
        // It held Tonight, a class no more; what it holds is never read.
        assertNull(navigationSaver(LiveRoute, tabs).restore(mutableStateOf<NavKey>(LiveRoute)))
    }

    @Test
    fun `a state saved by another process comes back without the player and its sheets`() {
        val saved = savedNavigation(
            SearchRoute,
            listOf(listOf(LiveRoute, PlayerRoute, PlaybackSpeedRoute), listOf(ListenRoute, SettingsRoute, PlayerRoute), listOf(SearchRoute, team, game)),
            process = "a process before this one",
        )

        val restored = restoredNavigation(saved, LiveRoute, tabs)

        val expected = mapOf<NavKey, List<NavKey>>(
            LiveRoute to listOf(LiveRoute),
            ListenRoute to listOf(ListenRoute, SettingsRoute),
            SearchRoute to listOf(SearchRoute, team, game),
        )
        assertEquals(RestoredNavigation(SearchRoute, expected), restored)
    }

    @Test
    fun `a rotation, which this process restores, keeps the sheet on top`() {
        val stacks = mapOf<NavKey, List<NavKey>>(LiveRoute to listOf(LiveRoute, game), ListenRoute to listOf(ListenRoute), SearchRoute to listOf(SearchRoute, team, PlayerRoute))

        assertEquals(RestoredNavigation(LiveRoute, stacks), restoredNavigation(savedNavigation(LiveRoute, stacks.values), LiveRoute, tabs))
    }

    @Test
    fun `the player page under drive mode, as the build before sheets saved it, is left out and drive mode stays`() {
        // That build saved no process.
        val saved = savedNavigation(LiveRoute, listOf(listOf(LiveRoute, PlayerRoute, DriveRoute), listOf(ListenRoute), listOf(SearchRoute)))
            .replace(Regex(""","process":"[^"]*""""), "")
        assertTrue("saved without a process", "process" !in saved)

        val restored = restoredNavigation(saved, LiveRoute, tabs)

        assertEquals(fresh + (LiveRoute to listOf(LiveRoute, DriveRoute)), restored.stacks)
    }

    @Test
    fun `a page or the player takes a sheet's place, and drive mode leaves the sheet under it`() {
        val navigation = NavigationState(LiveRoute, LiveRoute, fresh)
        val navigator = Navigator(navigation)
        val live = navigation.backStacks.getValue(LiveRoute)

        navigator.navigate(game)
        // Listen on the game already playing opens the player.
        navigator.navigate(PlayerRoute)
        assertEquals(listOf(LiveRoute, PlayerRoute), live.toList())
        // The car connects.
        navigator.navigate(DriveRoute)
        assertEquals(listOf(LiveRoute, PlayerRoute, DriveRoute), live.toList())
        navigator.goBack()
        navigator.navigate(game)
        navigator.navigate(SettingsRoute)
        assertEquals(listOf(LiveRoute, PlayerRoute, SettingsRoute), live.toList())
    }

    @Test
    fun `a selected tab whose class is gone opens Live, and a save that cannot be read starts afresh`() {
        val goneTab = savedNavigation(SearchRoute, fresh.values).replace(oldValue = SearchRoute::class.java.name, newValue = "app.sideline.radio.ui.nav.GoneRoute")

        assertEquals(RestoredNavigation(LiveRoute, fresh), restoredNavigation(goneTab, LiveRoute, tabs))
        assertEquals(RestoredNavigation(LiveRoute, fresh), restoredNavigation("""{"tab":"Teams"}""", LiveRoute, tabs))
    }

    @Test
    fun `Tonight's route, which this build no longer has, opens Live wherever an earlier build saved it`() {
        // As the selected tab, first in a stack, and above Listen's tab. Drive mode's name is swapped for it.
        val saved = savedNavigation(
            DriveRoute,
            listOf(listOf(DriveRoute, PlayerRoute), listOf(ListenRoute, DriveRoute, SettingsRoute), listOf(SearchRoute, team)),
        ).replace(oldValue = DriveRoute::class.java.name, newValue = TONIGHT_ROUTE)
        assertTrue("saved under Tonight's name", "DriveRoute" !in saved)

        val restored = restoredNavigation(saved, LiveRoute, tabs)

        val expected = mapOf<NavKey, List<NavKey>>(
            LiveRoute to listOf(LiveRoute),
            ListenRoute to listOf(ListenRoute, SettingsRoute),
            SearchRoute to listOf(SearchRoute, team),
        )
        assertEquals(RestoredNavigation(LiveRoute, expected), restored)
    }

    @Test
    fun `a route this build has but that is not a tab, saved as the tab or first in a stack, opens Live`() {
        // As Tonight's route was in the builds between the new tabs and its removal.
        val saved = savedNavigation(DriveRoute, listOf(listOf(DriveRoute, PlayerRoute), listOf(ListenRoute, SettingsRoute), listOf(SearchRoute)))

        val restored = restoredNavigation(saved, LiveRoute, tabs)

        assertEquals(RestoredNavigation(LiveRoute, fresh + (ListenRoute to listOf(ListenRoute, SettingsRoute))), restored)
    }
}
