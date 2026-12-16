package app.sideline.radio.lists

import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.PodcastEpisode
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.toPlayable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

/** How Live's newest episodes play, with their show known or not. */
class LatestEpisodesTest {

    private val episode = PodcastEpisode(
        id = "utexas:podcast-episode-1",
        title = "Defend the Block",
        publishedAt = Instant.parse("2026-12-04T12:00:00Z"),
        streamUrl = "https://example.com/episode.mp3",
        artworkUrl = "https://example.com/episode.jpg",
        showId = "utexas:podcast-1",
        color = ArgbColor(0xFFB54D00.toInt()),
    )

    @Test
    fun `an episode whose show is not known plays with no subtitle and keeps its colour in the history`() {
        val playable = checkNotNull(LatestEpisode(episode, show = null).toPlayable())

        assertNull(playable.subtitle)
        assertEquals(ArgbColor(0xFFB54D00.toInt()), playable.color)
        assertEquals(ListenedItem.Episode(title = "Defend the Block", show = null, artworkUrl = "https://example.com/episode.jpg", color = ArgbColor(0xFFB54D00.toInt())), playable.description)
    }

    @Test
    fun `an episode whose show is known plays under its title, as the show page plays it`() {
        val show = PodcastShow(id = "utexas:podcast-1", title = "Longhorns", school = "Texas", artworkUrl = null, episodeCount = 3, appleLink = null, spotifyLink = null, color = ArgbColor(0xFF01274C.toInt()))

        assertEquals(episode.toPlayable(show), LatestEpisode(episode, show).toPlayable())
        assertEquals("Longhorns", LatestEpisode(episode, show).toPlayable()?.subtitle)
    }
}
