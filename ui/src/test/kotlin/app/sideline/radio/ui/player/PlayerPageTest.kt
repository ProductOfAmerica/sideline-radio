package app.sideline.radio.ui.player

import app.sideline.radio.data.PodcastShow
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** An episode's page: its show is looked up on its own, and only the row that opens the show waits on it. */
class PlayerPageTest {

    private val episodeId = "utexas:podcast-episode-214"
    private val showId = "utexas:podcast-e5fbcb5e2607469da052aad5ec48a801"
    private val published = Instant.parse("2026-12-04T23:00:00Z")
    private val show = PodcastShow(id = showId, title = "Longhorn Network", school = "University of Texas", artworkUrl = null, episodeCount = 211, appleLink = null, spotifyLink = null)

    private val fetched = PlayerPageState.Loading.on(
        PlayerPageEvent.Fetched(episodeId, PlayerDetails.Episode(published, ShowLookup(showId, Load.Loading), ListenerDay(published, TimeZone.UTC), school = null)),
    )

    @Test
    fun `the show card names the school, else the show, and leaves out a name the API never gave`() {
        assertEquals("University of Texas · All 211 episodes", show.cardSummary())
        assertEquals("Longhorn Network · All episodes", show.copy(school = null, episodeCount = null).cardSummary())
        assertEquals("All 211 episodes", show.copy(school = null, title = null).cardSummary())
    }

    @Test
    fun `the episode's page is up before its show is known, and the show fills in its own part`() {
        assertEquals(Load.Loading, showOf(fetched))
        assertEquals(Load.Loaded(show, LastRefresh.Ok), showOf(fetched.on(PlayerPageEvent.ShowLookedUp(LoadEvent.Arrived(show)))))
    }

    @Test
    fun `a failed lookup fails its own part only, and can be asked again`() {
        val failed = fetched.on(PlayerPageEvent.ShowLookedUp(LoadEvent.LoadFailed("GET /content/x returned 503")))
        assertEquals(Load.Failed("GET /content/x returned 503"), showOf(failed))
        assertEquals(episodeId, (failed as PlayerPageState.Loaded).mediaId)
        assertEquals(showId, failed.failedShow())
        assertNull(fetched.failedShow())

        assertEquals(Load.Loaded(show, LastRefresh.Ok), showOf(failed.on(PlayerPageEvent.ShowLookedUp(LoadEvent.Arrived(show)))))
    }

    @Test
    fun `a lookup answering after the page moved on is a bug, and a retry tapped then finds nothing to do`() {
        val moved = fetched.on(PlayerPageEvent.ItemChanged("another"))
        assertEquals(PlayerPageState.Loading, moved)
        assertNull(moved.failedShow())
        assertTrue(runCatching { moved.on(PlayerPageEvent.ShowLookedUp(LoadEvent.Arrived(show))) }.isFailure)
    }

    private fun showOf(page: PlayerPageState): Load<PodcastShow>? = ((page as PlayerPageState.Loaded).details as PlayerDetails.Episode).show?.show
}
