package app.sideline.radio.ui.player

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.ReplayTeam
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.rowAt
import app.sideline.radio.rules.Playable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

/** The art of what plays, as the mini player and Drive mode draw it: [playingArt]. */
class PlayingArtTest {
    private val alabama = ReplayTeam(name = "Alabama", logoUrl = "https://example.com/alabama.png")
    private val auburn = ReplayTeam(name = "Auburn", logoUrl = "https://example.com/auburn.png")

    @Test
    fun `a playing game shows its teams`() {
        val game = MiniGame(homeLogo = "home.png", awayLogo = "away.png", homeColor = null, awayColor = null)
        assertEquals(PlayingArt.Teams(home = "home.png", away = "away.png"), playingArt(playing(description = null, isLive = true), teamsOf(game)))
    }

    @Test
    fun `a replay resumed with no game shows its two teams on discs`() {
        val replay = ListenedItem.Replay(home = alabama, away = auburn, title = "Alabama v Auburn", sport = "Football")
        assertEquals(PlayingArt.Teams(home = alabama.logoUrl, away = auburn.logoUrl), playingArt(playing(replay), teams = null))
    }

    @Test
    fun `a replay with one team shows its one disc`() {
        val replay = ListenedItem.Replay(home = alabama, away = null, title = "Hey Coach", sport = null)
        assertEquals(PlayingArt.Team(alabama.logoUrl), playingArt(playing(replay), teams = null))
    }

    @Test
    fun `an episode shows its own artwork and a live show its crest`() {
        val episode = ListenedItem.Episode(title = "Episode", show = "Show", artworkUrl = "https://example.com/art.png")
        assertEquals(PlayingArt.Cover("https://example.com/art.png"), playingArt(playing(episode), teams = null))
        assertEquals(PlayingArt.Crest("https://example.com/art.png"), playingArt(playing(description = null, isLive = true), teams = null))
    }

    @Test
    fun `Drive mode's playing row gives its game's two teams, and a show's none`() {
        val items: List<ContentItem> = Json { ignoreUnknownKeys = true }.decodeFromString(checkNotNull(javaClass.getResource("/content-live-linked.json")).readText())
        val oklahoma = items[3].rowAt(Instant.parse("2026-12-05T18:40:00Z"))

        assertEquals(PlayingArt.Teams(home = oklahoma.home.logoUrl, away = oklahoma.away?.logoUrl), teamsOf(oklahoma))
        assertNull(teamsOf(oklahoma.copy(away = null)))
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
