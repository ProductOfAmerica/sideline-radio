package app.sideline.radio.data.api

import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cache
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class TonightDaysApiTest {

    private val server = MockWebServer()
    private lateinit var cacheDirectory: File
    private lateinit var api: ContentApi

    private val live = checkNotNull(javaClass.getResource("/content-live-two.json")).readText()

    // 03:38 UTC on 5 December is still 4 December in Chicago.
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
    fun `a refresh sends the cached list's ETag and takes a 304 as the cached list`() = runTest {
        server.enqueue(MockResponse.Builder().addHeader(name = "ETag", value = "W/\"1f2e\"").body(live).build())
        server.enqueue(MockResponse.Builder().code(304).build())

        api.liveAndUpcoming(now, chicago)
        val refreshed = api.revalidating.liveAndUpcoming(now, chicago)

        assertEquals(2, server.requestCount)
        assertNull(server.takeRequest().headers["If-None-Match"])
        val refresh = server.takeRequest()
        assertEquals("W/\"1f2e\"", refresh.headers["If-None-Match"])
        assertEquals("max-age=0", refresh.headers["Cache-Control"])
        assertEquals(listOf("libertyuni:allaccess-Live-772", "uiowa:allaccess-Live-1126"), refreshed.map { it.contentUid })
    }

    @Test
    fun `after a refresh the list is cached again`() = runTest {
        server.enqueue(MockResponse.Builder().addHeader(name = "ETag", value = "W/\"1f2e\"").body(live).build())
        server.enqueue(MockResponse.Builder().code(304).build())

        api.liveAndUpcoming(now, chicago)
        api.revalidating.liveAndUpcoming(now, chicago)
        val again = api.liveAndUpcoming(now.plus(30.seconds), chicago)

        assertEquals(2, server.requestCount)
        assertEquals(2, again.size)
    }

    @Test
    fun `asks for the seven days after today in start order`() = runTest {
        server.enqueue(MockResponse.Builder().body("[]").build())

        api.upcoming(now, chicago, listOf(ContextFilter(sourceUids = listOf("oas-1320")), ContextFilter(sourceUids = listOf("oas-824"))))

        val url = server.takeRequest().url
        assertEquals("/content", url.encodedPath)
        assertEquals("true", url.queryParameter("isLive"))
        assertEquals("ASC", url.queryParameter("orderDirection"))
        // Midnight starting 5 December in Chicago, and seven days on.
        assertEquals("2026-12-05T06:00:00Z", url.queryParameter("dateAfter"))
        assertEquals("2026-12-12T06:00:00Z", url.queryParameter("dateBefore"))
        assertEquals("200", url.queryParameter("take"))
        assertEquals("sourceUid=oas-1320|sourceUid=oas-824", url.queryParameter("contexts"))
    }

    @Test
    fun `a page short of the limit is the whole week`() = runTest {
        server.enqueue(MockResponse.Builder().body(live).build())

        val week = api.upcoming(now, chicago)

        assertEquals(2, week.items.size)
        assertNull(week.listedUntil)
    }

    @Test
    fun `a full page is whole only before its last start time`() = runTest {
        // 200 copies of a real item, a minute apart, the last two starting together.
        val item = Json.parseToJsonElement(live).jsonArray[0].jsonObject
        val start = Instant.parse("2026-12-05T18:00:00Z")
        val page = JsonArray(
            (0 until 200).map { index ->
                JsonObject(
                    item + mapOf(
                        "contentUid" to JsonPrimitive("copy-$index"),
                        "publishDate" to JsonPrimitive((start + minOf(index, 198).minutes).toString()),
                    ),
                )
            },
        )
        server.enqueue(MockResponse.Builder().body(page.toString()).build())

        val week = api.upcoming(now, chicago)

        assertEquals(Instant.parse("2026-12-05T21:18:00Z"), week.listedUntil)
        assertEquals(198, week.items.size)
        assertEquals("copy-197", week.items.last().contentUid)
    }
}
