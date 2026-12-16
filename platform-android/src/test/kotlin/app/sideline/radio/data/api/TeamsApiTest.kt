package app.sideline.radio.data.api

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.time.Instant

/** The school list and team replays. Kept apart from [ContentApiTest] so parallel branches merge cleanly. */
class TeamsApiTest {

    private val server = MockWebServer()
    private lateinit var cacheDirectory: File
    private lateinit var client: OkHttpClient
    private lateinit var api: ContentApi

    private val now = Instant.parse("2026-12-05T03:38:53Z")

    @Before
    fun setUp() {
        server.start()
        cacheDirectory = Files.createTempDirectory("http-cache").toFile()
        client = OkHttpClient.Builder()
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
    fun `asks for every source with one fixed URL`() = runTest {
        server.enqueue(MockResponse.Builder().body("[]").build())

        api.sources()

        val url = server.takeRequest().url
        assertEquals("/content/sources", url.encodedPath)
        assertEquals("0", url.queryParameter("withContent"))
        assertEquals("1000", url.queryParameter("take"))
        assertEquals("av,podcast-episode", url.queryParameter("type"))
        // No date in it, so the cached copy stays valid and is revalidated with its ETag.
        assertNull(url.queryParameter("dateBefore"))
    }

    @Test
    fun `decodes a real source list, including an empty logo and a conference`() = runTest {
        server.enqueue(MockResponse.Builder().body(fixture("/sources-four.json")).build())

        val sources = api.sources()

        assertEquals(listOf("oas-1320", "oas-270", "oas-2644", "oas-2052"), sources.map { it.sourceUid })
        assertEquals("University of Tennessee", sources[0].name)
        assertEquals("https://clients.sidearmsports.com/sidearm_files/logos/sec/ut_logo.png", sources[0].logo?.url)
        assertEquals("Abilene Christian ", sources[1].name)
        assertEquals("https://", sources[2].logo?.url)
        assertEquals("Southeastern Conference Streaming", sources[3].name)
    }

    @Test
    fun `the source list stays fresh for a day and content lists for a minute`() {
        server.enqueue(MockResponse.Builder().body("[]").build())
        server.enqueue(MockResponse.Builder().body("[]").build())

        val sources = client.newCall(Request.Builder().url(server.url("/content/sources")).build()).execute().use { it.header("Cache-Control") }
        val content = client.newCall(Request.Builder().url(server.url("/content")).build()).execute().use { it.header("Cache-Control") }

        assertEquals("max-age=86400", sources)
        assertEquals("max-age=60", content)
    }

    @Test
    fun `asks for one team's finished audio broadcasts, newest first`() = runTest {
        server.enqueue(MockResponse.Builder().body("[]").build())

        api.replays(now, listOf(ContextFilter(sourceUids = listOf("oas-1320"))))

        val url = server.takeRequest().url
        assertEquals("/content", url.encodedPath)
        assertEquals("av", url.queryParameter("type"))
        assertEquals("audio", url.queryParameter("streamType"))
        assertEquals("false", url.queryParameter("isLive"))
        assertEquals("publishDate", url.queryParameter("order"))
        assertEquals("DESC", url.queryParameter("orderDirection"))
        // 03:38 rounded up to the hour.
        assertEquals("2026-12-05T04:00:00Z", url.queryParameter("dateBefore"))
        assertEquals("10", url.queryParameter("take"))
        assertEquals("sourceUid=oas-1320", url.queryParameter("contexts"))
    }

    @Test
    fun `decodes real replays with their final score and the game's start`() = runTest {
        server.enqueue(MockResponse.Builder().body(fixture("/content-replays-two.json")).build())

        val items = api.replays(now, listOf(ContextFilter(sourceUids = listOf("oas-1320"))))

        assertEquals(listOf("utennessee:allaccess-Archive-25760", "utennessee:allaccess-Archive-25747"), items.map { it.contentUid })
        val first = items[0]
        assertFalse(first.isLive)
        assertNull(first.expireDate)
        assertEquals("oas-1320", first.sources.single().sourceUid)
        assertEquals("Virginia Tech", first.game?.opponent?.name)
        assertEquals("74", first.game?.result?.teamScore)
        assertEquals("75", first.game?.result?.opponentScore)
        assertEquals(Instant.parse("2026-12-04T06:32:39.167Z"), first.publishDate)
        assertEquals(Instant.parse("2026-12-04T02:00:00Z"), first.game?.dateInfo?.startDateTime)
        assertEquals("https://cdn.jwplayer.com/manifests/QgBmatbX.m3u8", first.streamUrl())
    }

    @Test
    fun `one request lists the replays of two sources, newest first, each object of the filter one source`() = runTest {
        // Asked for on 2026-12-06 for Louisville and Kansas before 06:00Z on 22 October, trimmed to their exhibition game.
        server.enqueue(MockResponse.Builder().body(fixture("/content-replays-two-sources.json")).build())

        val items = api.replays(now, listOf(ContextFilter(sourceUids = listOf("oas-1044")), ContextFilter(sourceUids = listOf("oas-2566"))))

        assertEquals("sourceUid=oas-1044|sourceUid=oas-2566", server.takeRequest().url.queryParameter("contexts"))
        assertEquals(listOf("oas-1044", "oas-2566"), items.map { it.sources.single().sourceUid })
    }

    @Test
    fun `the school list a new process starts with is the one the HTTP cache holds, read with no request`() = runTest {
        server.enqueue(MockResponse.Builder().body(fixture("/sources-same-school.json")).build())
        // As Search's warm-up fetched it while the app was last open.
        api.sources()
        client.cache?.close()
        val cache = Cache(cacheDirectory, 1024L * 1024L)

        val next = ContentApi(OkHttpClient.Builder().cache(cache).build(), server.url("/"))

        assertEquals(listOf("oas-1320", "oas-2245", "oas-2058", "oas-1513", "oas-2566", "oas-2052", "oas-2053"), next.schoolList.first()?.map { it.sourceUid })
        assertEquals(1, server.requestCount)
        cache.close()
    }

    @Test
    fun `with no school list cached there is none until one is fetched, and looking asks nothing`() = runTest {
        assertNull(api.schoolList.first())
        assertEquals(0, server.requestCount)

        // A pull to refresh on Search fetches through the revalidating twin.
        server.enqueue(MockResponse.Builder().body(fixture("/sources-same-school.json")).build())
        val fetched = api.revalidating.sources()

        assertEquals(fetched, api.schoolList.first())
    }

    private fun fixture(name: String): String = checkNotNull(javaClass.getResource(name)).readText()
}
