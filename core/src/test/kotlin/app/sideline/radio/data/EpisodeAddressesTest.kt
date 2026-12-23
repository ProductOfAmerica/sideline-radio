package app.sideline.radio.data

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

class EpisodeAddressesTest {

    @Test
    fun `the server a tracker's address names is on the way, and the artwork's when both are of one site, as at art19`() {
        val stream = "https://dts.podtrac.com/redirect.mp3/rss.art19.com/episodes/1.mp3"
        val artwork = "https://content.production.cdn.art19.com/images/1.jpeg"
        assertEquals(listOf(stream, "https://rss.art19.com/", artwork), episode(stream, artwork).addressesOnTheWay())
        val untracked = "https://rss.art19.com/episodes/1.mp3"
        assertEquals(listOf(untracked, "https://rss.art19.com/", artwork), episode(untracked, artwork).addressesOnTheWay())
    }

    @Test
    fun `artwork kept elsewhere is not, and an episode with nothing to play has no addresses`() {
        val stream = "https://s3.us-east-2.amazonaws.com/sidearm.nextgen.sites/1.mp3"
        assertEquals(listOf(stream), episode(stream, "https://admin.goheels.com/images/1.jpg").addressesOnTheWay())
        assertEquals(listOf(stream), episode(stream, artwork = null).addressesOnTheWay())
        assertEquals(emptyList<String>(), episode(stream = null, "https://content.production.cdn.art19.com/1.jpg").addressesOnTheWay())
    }

    private fun episode(stream: String?, artwork: String?) = PodcastEpisode(id = "1", title = null, publishedAt = Instant.parse("2026-12-23T12:00:00Z"), streamUrl = stream, artworkUrl = artwork, showId = null)
}
