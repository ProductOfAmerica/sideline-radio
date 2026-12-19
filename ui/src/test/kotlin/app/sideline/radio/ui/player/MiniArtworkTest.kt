package app.sideline.radio.ui.player

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.ReplayTeam
import app.sideline.radio.rules.Playable
import org.junit.Assert.assertEquals
import org.junit.Test

class MiniArtworkTest {
    private val alabama = ReplayTeam(name = "Alabama", logoUrl = "https://example.com/alabama.png")
    private val auburn = ReplayTeam(name = "Auburn", logoUrl = "https://example.com/auburn.png")

    @Test
    fun `a playing game shows its teams`() {
        val game = MiniGame(homeLogo = "home.png", awayLogo = "away.png", homeColor = null, awayColor = null)
        assertEquals(MiniArtwork.Teams(home = "home.png", away = "away.png"), miniArtwork(playing(description = null, isLive = true), game))
    }

    @Test
    fun `a replay resumed with no game shows its two teams on discs`() {
        val replay = ListenedItem.Replay(home = alabama, away = auburn, title = "Alabama v Auburn", sport = "Football")
        assertEquals(MiniArtwork.Teams(home = alabama.logoUrl, away = auburn.logoUrl), miniArtwork(playing(replay), game = null))
    }

    @Test
    fun `a replay with one team shows its one disc`() {
        val replay = ListenedItem.Replay(home = alabama, away = null, title = "Hey Coach", sport = null)
        assertEquals(MiniArtwork.Team(alabama.logoUrl), miniArtwork(playing(replay), game = null))
    }

    @Test
    fun `an episode shows its own artwork and a live show its crest`() {
        val episode = ListenedItem.Episode(title = "Episode", show = "Show", artworkUrl = "https://example.com/art.png")
        assertEquals(MiniArtwork.Cover("https://example.com/art.png"), miniArtwork(playing(episode), game = null))
        assertEquals(MiniArtwork.Crest("https://example.com/art.png"), miniArtwork(playing(description = null, isLive = true), game = null))
    }

    private fun playing(description: ListenedItem?, isLive: Boolean = false) = NowPlaying(
        item = Playable(
            id = "item",
            streamUrl = "https://example.com/stream",
            title = "Title",
            subtitle = null,
            artworkUrl = "https://example.com/art.png",
            isLive = isLive,
            description = description,
        ),
    )
}
