package app.sideline.radio.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cache
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class ContentApiPodcastTest {

    private val server = MockWebServer()
    private lateinit var cacheDirectory: File
    private lateinit var api: ContentApi

    // Trimmed real responses: the official app's show list, one show, and one show's episodes.
    private val shows = fixture("podcast-shows.json")
    private val show = fixture("podcast-show.json")
    private val episodes = fixture("podcast-episodes.json")

    private val now = Instant.parse("2026-12-05T03:38:53Z")
    private val chicago = TimeZone.of("America/Chicago")
    private val texas = "utexas:podcast-e5fbcb5e2607469da052aad5ec48a801"

    @Before
    fun setUp() {
        server.start()
        cacheDirectory = Files.createTempDirectory("http-cache").toFile()
        val client = OkHttpClient.Builder()
            .cache(Cache(cacheDirectory, 1024L * 1024L))
            .addNetworkInterceptor(ApiFreshnessInterceptor(server.hostName))
            .build()
        api = ContentApi(client, server.url("/"))
    }

    @After
    fun tearDown() {
        server.close()
        cacheDirectory.deleteRecursively()
    }

    @Test
    fun `asks for every show, the most recently updated first, up to the end of the local day`() = runTest {
        respond("[]")

        api.podcastShows(now, chicago)

        val url = server.takeRequest().url
        assertEquals("/content", url.encodedPath)
        assertEquals("podcast", url.queryParameter("type"))
        assertNull(url.queryParameter("streamType"))
        assertEquals("expireDate", url.queryParameter("order"))
        assertEquals("DESC", url.queryParameter("orderDirection"))
        assertEquals("1970-01-01T00:00:00Z", url.queryParameter("dateAfter"))
        // 03:38 UTC is still 4 December in Chicago, so the day ends at 06:00 UTC on the 5th.
        assertEquals("2026-12-05T06:00:00Z", url.queryParameter("dateBefore"))
        assertEquals("200", url.queryParameter("take"))
    }

    @Test
    fun `decodes real shows, including HTML, plain text and empty artwork`() = runTest {
        respond(shows)

        val items = api.podcastShows(now, chicago)

        assertEquals(
            listOf(texas, "fairfielduni:podcast-55aa66ed6e75d1898278351dd47fe765", "missouriwestern:podcast-f40520b45df4af4903617e619ecf7646"),
            items.map { it.contentUid },
        )
        val longhorn = items[0]
        assertEquals("Longhorn Network", longhorn.title)
        assertEquals("<p>Official on-demand audio content from Texas athletics</p>", longhorn.description)
        assertEquals("University of Texas", longhorn.sources.single().name)
        assertEquals(
            "https://content.production.cdn.art19.com/images/b2/78/f9/f1/b278f9f1-7ae1-4bbd-bea0-5c4164164dbb/" +
                "f722459f961963710becb945b709543efda1483e21beb94d967318c3acb56bae83718d74f8eb8694bb0c513f9f1a7168cf66fdb04ebd454c949b920b03635cc5.jpeg",
            longhorn.image?.url,
        )
        assertEquals("Stags Sports Network Podcast", items[1].description)
        assertEquals("", items[2].image?.url)
    }

    @Test
    fun `leaves out shows first published after now`() = runTest {
        respond(shows)

        // Missouri Western's show was first published on 17 August 2021.
        val items = api.podcastShows(Instant.parse("2021-01-01T00:00:00Z"), chicago)

        assertEquals(listOf("Longhorn Network", "Stags Sports Network Podcast"), items.map { it.title })
    }

    @Test
    fun `asks for one item by its contentUid`() = runTest {
        respond(show)

        val item = api.item(texas)

        assertEquals("/content/$texas", server.takeRequest().url.encodedPath)
        assertEquals("podcast", item.type)
        assertEquals("Longhorn Network", item.title)
        assertEquals("University of Texas", item.sources.single().name)
        assertEquals("<p>Official on-demand audio content from Texas athletics</p>", item.description)
    }

    @Test
    fun `asks for the show's own episodes, newest first, without the show on each`() = runTest {
        respond("[]")

        api.podcastEpisodes(texas, now, chicago)

        val url = server.takeRequest().url
        assertEquals("/content", url.encodedPath)
        assertEquals("podcast-episode", url.queryParameter("type"))
        assertEquals("audio", url.queryParameter("streamType"))
        assertEquals("false", url.queryParameter("isLive"))
        assertEquals(texas, url.queryParameter("parentContentUid"))
        assertEquals("0", url.queryParameter("includeParentContent"))
        assertEquals("publishDate", url.queryParameter("order"))
        assertEquals("DESC", url.queryParameter("orderDirection"))
        assertEquals("1970-01-01T00:00:00Z", url.queryParameter("dateAfter"))
        assertEquals("2026-12-05T06:00:00Z", url.queryParameter("dateBefore"))
        assertEquals("50", url.queryParameter("take"))
    }

    @Test
    fun `decodes real episodes and keeps the stream URL from the JSON`() = runTest {
        respond(episodes)

        val items = api.podcastEpisodes(texas, now, chicago)

        assertEquals(listOf("TeXas & O's - 214", "Longhorn Weekly - 12-3-26"), items.map { it.title })
        assertEquals(Instant.parse("2026-12-04T23:00:00Z"), items[0].publishDate)
        assertEquals(false, items[0].isLive)
        assertNull(items[0].description)
        // The redirect behind it hands out a short-lived token, so this exact URL is what gets played.
        assertEquals(
            "https://dts.podtrac.com/redirect.mp3/rss.art19.com/episodes/9c97379d-ff31-410e-bfb3-47bf6258858b.mp3" +
                "?rss_browser=BAhJIgxQcm9qZWN0BjoGRVQ%3D--cfecbbb58c8dbcf77fdff0a96e05e2f4353325fa",
            items[0].streamUrl(),
        )
    }

    @Test
    fun `leaves out episodes published after now`() = runTest {
        respond(episodes)

        val items = api.podcastEpisodes(texas, Instant.parse("2026-12-04T22:00:00Z"), chicago)

        assertEquals(listOf("Longhorn Weekly - 12-3-26"), items.map { it.title })
    }

    @Test
    fun `the episodes URL stays the same through the local day, so the HTTP cache can answer`() = runTest {
        respond(episodes)

        api.podcastEpisodes(texas, now, chicago)
        val again = api.podcastEpisodes(texas, now + 2.hours, chicago)

        assertEquals(2, again.size)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `the show list is saved to its file and read back for a day, the shows published after now left out`() = runTest {
        val savedDirectory = Files.createTempDirectory("saved").toFile()
        try {
            respond(shows)
            val fetched = ContentApi(OkHttpClient(), server.url("/"), SavedCopies(savedDirectory, Dispatchers.IO)).podcastShows(now, chicago)
            val file = File(savedDirectory, "shows.json")
            assertTrue(file.exists())

            // Another API over the same folder, as the next process has it: read from the file, with no request.
            val next = ContentApi(OkHttpClient(), server.url("/"), SavedCopies(savedDirectory, Dispatchers.IO))
            assertEquals(fetched, next.savedPodcastShows(now))
            assertEquals(1, server.requestCount)
            // Missouri Western's show was first published on 17 August 2021.
            assertEquals(listOf("Longhorn Network", "Stags Sports Network Podcast"), next.savedPodcastShows(Instant.parse("2021-01-01T00:00:00Z"))?.map { it.title })

            // Kept for a day from when it was written, and no longer.
            file.setLastModified((now - 24.hours).toEpochMilliseconds())
            assertEquals(fetched, next.savedPodcastShows(now))
            file.setLastModified((now - 24.hours - 1.seconds).toEpochMilliseconds())
            assertNull(next.savedPodcastShows(now))
        } finally {
            savedDirectory.deleteRecursively()
        }
    }

    private fun respond(body: String) = server.enqueue(MockResponse.Builder().body(body).build())

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()
}
