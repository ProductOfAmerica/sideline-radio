package app.sideline.radio.data.api

import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.JsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cache
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class ContentApiTest {

    private val server = MockWebServer()
    private lateinit var cacheDirectory: File
    private lateinit var api: ContentApi

    private val fixture = checkNotNull(javaClass.getResource("/content-live-two.json")).readText()
    private val now = Instant.parse("2026-12-05T03:38:53Z")
    private val chicago = TimeZone.of("America/Chicago")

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
    fun `decodes a real response, including an item with a game and one without`() = runTest {
        server.enqueue(MockResponse.Builder().body(fixture).build())

        val items = api.liveAndUpcoming(now, chicago)

        assertEquals(listOf("libertyuni:allaccess-Live-772", "uiowa:allaccess-Live-1126"), items.map { it.contentUid })
        val liberty = items[0]
        assertEquals("Liberty University", liberty.sources.single().name)
        assertEquals("Jacksonville State", liberty.game?.opponent?.name)
        assertEquals("17", liberty.game?.result?.teamScore)
        assertEquals("20", liberty.game?.result?.opponentScore)
        assertNull(items[1].game)
    }

    @Test
    fun `prefers the HLS stream and falls back to the radio feed`() = runTest {
        server.enqueue(MockResponse.Builder().body(fixture).build())

        val items = api.liveAndUpcoming(now, chicago)

        assertEquals("https://cdn.jwplayer.com/live/broadcast/HTCxSM8E.m3u8", items[0].streamUrl())
        assertEquals("https://img.leanstream.co/LF0004-MP3", items[1].streamUrl())
    }

    @Test
    fun `asks for live audio between a rounded start and the end of the local day`() = runTest {
        server.enqueue(MockResponse.Builder().body("[]").build())

        api.liveAndUpcoming(now, chicago, listOf(ContextFilter(sourceUids = listOf("oas-1320"))))

        val url = server.takeRequest().url
        assertEquals("/content", url.encodedPath)
        assertEquals("true", url.queryParameter("isLive"))
        assertEquals("audio", url.queryParameter("streamType"))
        // 12 hours before 03:38 UTC, cut to the hour.
        assertEquals("2026-12-04T15:00:00Z", url.queryParameter("dateAfter"))
        // 03:38 UTC is still 4 December in Chicago, so the day ends at 06:00 UTC on the 5th.
        assertEquals("2026-12-05T06:00:00Z", url.queryParameter("dateBefore"))
        assertEquals("sourceUid=oas-1320", url.queryParameter("contexts"))
    }

    @Test
    fun `a second call within the same hour is served from the cache`() = runTest {
        server.enqueue(MockResponse.Builder().body(fixture).build())

        api.liveAndUpcoming(now, chicago)
        val again = api.liveAndUpcoming(now.plus(30.seconds), chicago)

        assertEquals(2, again.size)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `fetches one item by its id and decodes the single object it returns`() = runTest {
        // The real response to this request, taken from the 2026-12-04 capture of the official app.
        server.enqueue(MockResponse.Builder().body(checkNotNull(javaClass.getResource("/content-item-podcast.json")).readText()).build())

        val item = api.item("utexas:podcast-e5fbcb5e2607469da052aad5ec48a801")

        val url = server.takeRequest().url
        assertEquals("/content/utexas:podcast-e5fbcb5e2607469da052aad5ec48a801", url.encodedPath)
        assertEquals("1", url.queryParameter("includeParentContent"))
        assertEquals("utexas:podcast-e5fbcb5e2607469da052aad5ec48a801", item.contentUid)
        assertEquals("Longhorn Network", item.title)
        assertEquals("University of Texas", item.sources.single().name)
        assertEquals("#b54d00", item.sources.single().colors?.primaryBackground)
        assertNull(item.game)
    }

    @Test
    fun `a server error surfaces as an exception`() {
        server.enqueue(MockResponse.Builder().code(503).build())

        assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { api.liveAndUpcoming(now, chicago) } }
    }

    @Test
    fun `a game whose time is to be decided is read with its calendar date`() = runTest {
        val uncached = ContentApi(OkHttpClient(), server.url("/"))
        server.enqueue(MockResponse.Builder().body(checkNotNull(javaClass.getResource("/content-live-tbd.json")).readText()).build())

        val dateInfo = uncached.liveAndUpcoming(now, chicago).first().game?.dateInfo

        assertEquals(DateInfo(tbd = true, startDate = JsonPrimitive("2026-12-05T00:00:00.000Z")), dateInfo)
        // The 5th, though that instant is the 4th in Chicago.
        assertEquals(LocalDate(year = 2026, month = 12, day = 5), dateInfo?.date)
    }

    @Test
    fun `one game's odd startDate does not stop the list from being read`() {
        val text = checkNotNull(javaClass.getResource("/content-live-tbd.json")).readText()
        val date = """"startDate": "2026-12-05T00:00:00.000Z""""
        check(date in text)

        val odd = listOf(""""startDate": null""", """"startDate": "2026-12-05T06:00:00.000Z"""", """"startDate": "not a date"""", """"startDate": 20261205""", """"startDate": {}""")
        for (changed in odd) {
            // The first item's, the game whose time is to be decided; the hockey game after it keeps its own.
            server.enqueue(MockResponse.Builder().body(text.replaceFirst(oldValue = date, newValue = changed)).build())
            // No cache, which would answer the second request with the first one's response.
            val uncached = ContentApi(OkHttpClient(), server.url("/"))

            val items = kotlinx.coroutines.runBlocking { uncached.liveAndUpcoming(now, chicago) }

            assertEquals(listOf("minnesota:allaccess-Live-5902", "minnesota:allaccess-Live-5933"), items.map { it.contentUid })
            assertEquals(true, items[0].game?.dateInfo?.tbd)
            assertEquals(Instant.parse("2026-12-06T01:00:00Z"), items[1].game?.dateInfo?.startDateTime)
        }
        assertEquals(odd.size, server.requestCount)
    }
}
