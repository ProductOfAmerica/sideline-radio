package app.sideline.radio.data.playoffs

import app.sideline.radio.data.api.ApiFreshnessInterceptor
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.liveAndUpcoming
import app.sideline.radio.data.api.nextGames
import app.sideline.radio.data.api.searchBroadcasts
import app.sideline.radio.data.api.upcoming
import app.sideline.radio.data.api.upcomingWeek
import app.sideline.radio.data.scores.fixture
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Cache
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** ESPN's schedule over HTTP, and the content API's lists with it. */
class EspnSiteTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val espnServer = MockWebServer()
    private val contentServer = MockWebServer()
    private lateinit var espn: EspnSite

    private val newYearsDay = EspnDay(EspnSchedule.Fbs, LocalDate(year = 2027, month = 1, day = 1))
    private val now = Instant.parse("2026-12-31T06:30:00Z")
    private val newYork = TimeZone.of("America/New_York")

    @Before
    fun setUp() {
        espnServer.start()
        contentServer.start()
        espn = EspnSite(OkHttpClient(), espnServer.url("/sports/"))
    }

    @After
    fun tearDown() {
        espnServer.close()
        contentServer.close()
    }

    @Test
    fun `asks for a day of a group and reads its games`() = runTest {
        answerWith(fixture("espn-fbs-20270101.json"))

        assertEquals(listOf(listOf("Notre Dame", "Iowa"), listOf("Georgia", "BYU"), listOf("Wake Forest", "Texas")), espn.games(newYearsDay)?.map(EspnGame::teams))
        assertEquals("/sports/football/college-football/scoreboard?dates=20270101&groups=80", espnServer.takeRequest().target)
    }

    @Test
    fun `gives no answer when ESPN refuses, sends something else or drops the connection`() = runTest {
        answerWith("""{"code":400}""", code = 400)
        answerWith("""{"code":400}""")
        answerWith("<html>")
        espnServer.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build())

        repeat(4) { assertNull(espn.games(newYearsDay)) }
    }

    @Test
    fun `a day asked for again soon comes out of the cache`() = runTest {
        val client = OkHttpClient.Builder().cache(Cache(folder.root, maxSize = 1024L * 1024)).addNetworkInterceptor(ApiFreshnessInterceptor(espnServer.hostName, listMaxAge = 10.minutes)).build()
        val cached = EspnSite(client, espnServer.url("/sports/"))
        espnServer.enqueue(MockResponse.Builder().body(fixture("espn-fbs-20270101.json")).setHeader(name = "Cache-Control", value = "max-age=0").build())

        assertEquals(3, cached.games(newYearsDay)?.size)
        assertEquals(3, cached.games(newYearsDay)?.size)
        assertEquals(1, espnServer.requestCount)
    }

    @Test
    fun `every list of games to come leaves out a round its school did not reach`() = runTest {
        val api = ContentApi(OkHttpClient(), contentServer.url("/"), espn = espn)
        val lists = mapOf<String, suspend () -> List<ContentItem>>(
            "today" to { api.liveAndUpcoming(now, newYork) },
            "seven days" to { api.upcoming(now, newYork).items },
            "the week" to { api.upcomingWeek(now, newYork).items },
            "a pull to refresh" to { api.revalidating.week(now, newYork).items },
            "a school's next games" to { api.nextGames(now, newYork, emptyList()) },
            "the broadcasts found" to { api.searchBroadcasts("georgia", now, newYork) },
        )
        for ((what, ask) in lists) {
            contentServer.enqueue(MockResponse.Builder().body(fixture("content-playoffs.json")).build())
            answerWith(fixture("espn-fbs-20270101.json"))

            val titles = ask().mapNotNull(ContentItem::title)
            assertEquals(what, listOf("Iowa vs Notre Dame - CFP Quarterfinals @ Cotton Bowl", "FB Game Audio - Chick-fil-A Peach Bowl"), titles.take(2))
            assertEquals(what, 6, titles.size)
        }
    }

    @Test
    fun `a list shows whole when ESPN gives no answer`() = runTest {
        val api = ContentApi(OkHttpClient(), contentServer.url("/"), espn = espn)
        contentServer.enqueue(MockResponse.Builder().body(fixture("content-playoffs.json")).build())
        answerWith("", code = 503)

        assertEquals(7, api.liveAndUpcoming(now, newYork).size)
    }

    private fun answerWith(body: String, code: Int = 200) = espnServer.enqueue(MockResponse.Builder().code(code).body(body).build())
}
