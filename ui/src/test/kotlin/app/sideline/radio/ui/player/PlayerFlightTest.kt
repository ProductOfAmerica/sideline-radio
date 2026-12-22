package app.sideline.radio.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

private const val HOME_LOGO = "home.png"
private const val AWAY_LOGO = "away.png"

/** Which of the mini player's pieces of art fly to which of the hero's. */
class PlayerFlightTest {

    private val teams = mapOf(ArtSlot.Home to HOME_LOGO, ArtSlot.Away to AWAY_LOGO)

    @Test
    fun `each logo flies to its own, whichever side the page has it on`() {
        assertEquals(mapOf(ArtSlot.Home to ArtSlot.Home, ArtSlot.Away to ArtSlot.Away), artPairs(mini = teams, hero = teams))
        val swapped = mapOf(ArtSlot.Home to AWAY_LOGO, ArtSlot.Away to HOME_LOGO)
        assertEquals(mapOf(ArtSlot.Home to ArtSlot.Away, ArtSlot.Away to ArtSlot.Home), artPairs(mini = teams, hero = swapped))
    }

    @Test
    fun `a piece whose image the page has another of flies to its slot, unless another piece took it`() {
        val sized = mapOf(ArtSlot.Home to "home-large.png", ArtSlot.Away to "away-large.png")
        assertEquals(mapOf(ArtSlot.Home to ArtSlot.Home, ArtSlot.Away to ArtSlot.Away), artPairs(mini = teams, hero = sized))
        // The mini player's home logo is the page's away one; its away logo has no other to fly to.
        val moved = mapOf(ArtSlot.Home to "other.png", ArtSlot.Away to HOME_LOGO)
        assertEquals(mapOf(ArtSlot.Home to ArtSlot.Away), artPairs(mini = teams, hero = moved))
    }

    @Test
    fun `a piece with no image, or with no partner, stays`() {
        assertEquals(mapOf(ArtSlot.Away to ArtSlot.Away), artPairs(mini = mapOf(ArtSlot.Home to null, ArtSlot.Away to AWAY_LOGO), hero = teams))
        assertEquals(emptyMap<ArtSlot, ArtSlot>(), artPairs(mini = mapOf(ArtSlot.Single to "cover.png"), hero = teams))
        assertEquals(emptyMap<ArtSlot, ArtSlot>(), artPairs(mini = mapOf(ArtSlot.Single to "cover.png"), hero = emptyMap()))
    }
}
