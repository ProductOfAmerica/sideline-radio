package app.sideline.radio.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.time.Instant

/** What the app lists when the content API names one item twice: an item's id is its row's key, and two rows of one key close the app. */
class RepeatedItemsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private lateinit var api: ContentApi

    private val now = Instant.parse("2026-12-05T03:38:53Z")
    private val chicago = TimeZone.of("America/Chicago")

    @Before
    fun setUp() {
        server.start()
        api = ContentApi(OkHttpClient(), server.url("/"), SavedCopies(folder.root, Dispatchers.IO))
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `every list holds an item once, however often its answer does`() = runTest {
        val lists = mapOf<String, suspend () -> List<ContentItem>>(
            "today" to { api.liveAndUpcoming(now, chicago) },
            "the week" to { api.upcoming(now, chicago).items },
            "a school's next games" to { api.nextGames(now, chicago, emptyList()) },
            "a school's replays" to { api.replays(now, emptyList()) },
            "the latest replays" to { api.latestReplays(now) },
            "older replays" to { api.replaysBefore(now) },
            "the shows" to { api.podcastShows(now, chicago) },
            "a show's episodes" to { api.podcastEpisodes("show", now, chicago) },
            "a show's older episodes" to { api.podcastEpisodesBefore("show", now) },
            "the latest episodes" to { api.latestEpisodes(now, chicago) },
            "the broadcasts found" to { api.searchBroadcasts("iowa", now, chicago) },
            "the episodes found" to { api.searchEpisodes("iowa", now, chicago) },
        )
        val held = lists.mapValues { (_, ask) ->
            respond("[${item("first")},${item("second")},${item("first")}]")
            ask().map { listed -> listed.contentUid }
        }

        assertEquals(lists.mapValues { listOf("first", "second") }, held)
    }

    @Test
    fun `a school listed twice under one id is one school`() = runTest {
        respond("""[{"sourceUid":"iowa","name":"Iowa"},{"sourceUid":"drake","name":"Drake"},{"sourceUid":"iowa","name":"Iowa"}]""")

        assertEquals(listOf("iowa", "drake"), api.sources().map { it.sourceUid })
    }

    @Test
    fun `a copy of the shows that an earlier build kept with a repeat holds each once`() = runTest {
        folder.root.resolve("shows.json").writeText("[${item("first")},${item("second")},${item("first")}]")

        assertEquals(listOf("first", "second"), api.savedPodcastShows(now)?.map { it.contentUid })
    }

    private fun respond(body: String) = server.enqueue(MockResponse.Builder().body(body).build())

    // An episode, as the search for them keeps nothing else.
    private fun item(contentUid: String): String = """{"contentUid":"$contentUid","type":"podcast-episode","publishDate":"2026-12-04T00:00:00Z"}"""
}
