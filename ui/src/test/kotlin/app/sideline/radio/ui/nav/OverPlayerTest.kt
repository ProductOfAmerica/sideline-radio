package app.sideline.radio.ui.nav

import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.game.GameRoute
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where a small sheet of the player's own can be, and what takes it and the player away. */
class OverPlayerTest {

    private val state = NavigationState(LiveRoute, LiveRoute, mapOf(LiveRoute to listOf(LiveRoute)))
    private val navigator = Navigator(state)
    private val game = GameRoute("oklahoma:allaccess-Live-2617")

    @Test
    fun `it opens over the player and leaves it there, and Back returns to the player`() {
        opening(PlayerRoute, Choices)
        assertStack(LiveRoute, PlayerRoute, Choices)

        navigator.goBack()

        assertStack(LiveRoute, PlayerRoute)
    }

    @Test
    fun `what else opens over it takes the player with it`() {
        opening(PlayerRoute, Choices, DriveRoute)
        assertStack(LiveRoute, DriveRoute)

        navigator.goBack()
        opening(PlayerRoute, Choices, game)

        assertStack(LiveRoute, game)
    }

    @Test
    fun `the player opening again, or another choice, leaves one sheet over one player`() {
        opening(PlayerRoute, Choices, PlayerRoute)
        assertStack(LiveRoute, PlayerRoute)

        opening(Choices, OtherChoices)
        assertStack(LiveRoute, PlayerRoute, OtherChoices)

        opening(OtherChoices)
        assertStack(LiveRoute, PlayerRoute, OtherChoices)
    }

    @Test
    fun `over another sheet it takes that sheet's place`() {
        opening(game, Choices)

        assertStack(LiveRoute, Choices)
    }

    private fun opening(vararg routes: NavKey) = routes.forEach(navigator::navigate)

    private fun assertStack(vararg routes: NavKey) {
        assertEquals(routes.toList(), state.backStacks.getValue(LiveRoute).toList())
    }
}

private data object Choices : OverPlayer

private data object OtherChoices : OverPlayer
