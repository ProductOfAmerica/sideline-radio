package app.sideline.radio.data.api

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cache
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.time.Instant

/**
 * The redesign's requests, each against the response it got when measured on 2026-12-05, trimmed to a
 * few real items. Kept apart from [ContentApiTest] so parallel branches merge cleanly.
 */
class RedesignApiTest {

    private val server = MockWebServer()
    private lateinit var cacheDirectory: File
    private lateinit var api: ContentApi

    /** The freshness the interceptor gave each response, in the order they came. */
    private val freshness = mutableListOf<String?>()

    private val chicago = TimeZone.of("America/Chicago")

    // When the measurements were made: 9:33 pm on 5 December in Chicago.
    private val measured = Instant.parse("2026-12-06T03:33:00Z")

    @Before
    fun setUp() {
        server.start()
        cacheDirectory = Files.createTempDirectory("http-cache").toFile()
        val client = OkHttpClient.Builder()
            .cache(Cache(cacheDirectory, 1024L * 1024L))
            .addInterceptor { chain -> chain.proceed(chain.request()).also { response -> freshness += response.header("Cache-Control") } }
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
    fun `the unfiltered live list is asked for exactly as before the redesign`() = runTest {
        respond("[]")

        api.liveAndUpcoming(Instant.parse("2026-12-05T06:22:19Z"), chicago)

        // Recorded with the code this branch started from (fd65c3c).
        assertEquals(
            "/content?includeParentContent=1&type=av&streamType=audio&order=publishDate&orderDirection=ASC&isLive=true" +
                "&dateAfter=2026-12-04T18%3A00%3A00Z&dateBefore=2026-12-06T06%3A00%3A00Z&take=200&contexts=",
            server.takeRequest().url.pathAndQuery(),
        )
    }

    @Test
    fun `the live list narrowed to a conference asks the server by conference`() = runTest {
        val uncached = ContentApi(OkHttpClient(), server.url("/"))
        respond(fixture("content-live-sec.json"))

        val items = uncached.liveAndUpcoming(measured, chicago, listOf(ContextFilter(conferences = listOf("sec"))))

        assertEquals("conference=sec", server.takeRequest().url.queryParameter("contexts"))
        assertEquals(listOf("ugeorgia:allaccess-Live-5174", "utexas:allaccess-Live-971"), items.map { it.contentUid })
        assertEquals(listOf(ContentContext(sportGlobalShortname = "football", conferenceShortname = "sec")), items[0].contexts)
    }

    @Test
    fun `the live list narrowed to a sport asks the server by sport`() = runTest {
        respond(fixture("content-live-mbball.json"))

        val items = api.liveAndUpcoming(measured, chicago, listOf(ContextFilter(sports = listOf("mbball"))))

        assertEquals("sport=mbball", server.takeRequest().url.queryParameter("contexts"))
        assertEquals(listOf(ContentContext(sportGlobalShortname = "mbball", conferenceShortname = "big_sky")), items.single().contexts)
    }

    @Test
    fun `a conference is encoded with the key the API filters by`() {
        assertEquals("conference=sec", encodeContexts(listOf(ContextFilter(conferences = listOf("sec")))))
        assertEquals("sport=mbball&conference=mid-americ", encodeContexts(listOf(ContextFilter(sports = listOf("mbball"), conferences = listOf("mid-americ")))))
    }

    @Test
    fun `the whole week is one request of up to a thousand, as upcoming asks for it`() = runTest {
        respond(fixture("content-upcoming-unlinked.json"))

        val week = api.upcomingWeek(measured, chicago, listOf(ContextFilter(sports = listOf("mbball"))))

        assertEquals(
            "/content?includeParentContent=1&type=av&streamType=audio&order=publishDate&orderDirection=ASC&isLive=true" +
                "&dateAfter=2026-12-06T06%3A00%3A00Z&dateBefore=2026-12-13T06%3A00%3A00Z&take=1000&contexts=sport%3Dmbball",
            server.takeRequest().url.pathAndQuery(),
        )
        assertEquals(listOf("sdstate:allaccess-Live-6108", "uidaho:allaccess-Live-8228"), week.items.map { it.contentUid })
        assertNull(week.listedUntil)
        // Two broadcasts of one game that the API does not link.
        assertEquals(listOf(emptyList<Alternate>(), emptyList()), week.items.map { it.alternates })
    }

    @Test
    fun `a school's next game is looked for from the start of today to a year on, in one request`() = runTest {
        respond("[]")

        api.nextGames(measured, chicago, listOf(ContextFilter(sourceUids = listOf("oas-1047"))))

        assertEquals(
            "/content?includeParentContent=1&type=av&streamType=audio&order=publishDate&orderDirection=ASC&isLive=true" +
                "&dateAfter=2026-12-05T06%3A00%3A00Z&dateBefore=2027-12-05T06%3A00%3A00Z&take=200&contexts=sourceUid%3Doas-1047",
            server.takeRequest().url.pathAndQuery(),
        )
    }

    @Test
    fun `replays of every school are asked for a page of fifty before the hour after now`() = runTest {
        respond(fixture("content-replays-page1.json"))

        val page = api.latestReplays(measured, listOf(ContextFilter(conferences = listOf("sec"))))

        assertEquals(
            "/content?includeParentContent=1&type=av&streamType=audio&order=publishDate&orderDirection=DESC&isLive=false" +
                "&dateBefore=2026-12-06T04%3A00%3A00Z&take=50&contexts=conference%3Dsec",
            server.takeRequest().url.pathAndQuery(),
        )
        assertEquals(
            listOf("miamiohio:allaccess-Archive-6891", "wakeforest:allaccess-Archive-5394", "wku:allaccess-Archive-4103", "oklahoma:allaccess-Archive-16321"),
            page.map { it.contentUid },
        )
        // Replays are linked as live broadcasts are.
        val oklahoma = page[3].alternates
        assertEquals(listOf("oklahoma:allaccess-Archive-16321", "umichigan:allaccess-Archive-35348", "oklahoma:allaccess-Archive-16319"), oklahoma.map { it.contentUid })
        assertEquals(
            Alternate(
                contentUid = "umichigan:allaccess-Archive-35348",
                title = "Replay: Michigan Women's Basketball Radio vs. Oklahoma",
                publishDate = Instant.parse("2026-12-05T23:02:42Z"),
                isLive = false,
                playbackFormats = mapOf("HLSDVR" to "https://cdn.jwplayer.com/manifests/FPl1IjDB.m3u8", "MobileH264" to "https://cdn.jwplayer.com/manifests/FPl1IjDB.m3u8"),
                sources = listOf(
                    AlternateSource(
                        sourceUid = "oas-1344",
                        name = "University of Michigan",
                        logo = Logo("https://clients.sidearmsports.com/sidearm_files/logos/big_ten/michigan_logo_200x200.png"),
                        colors = SourceColors("#01274c"),
                        globalSchoolId = 70,
                    ),
                ),
            ),
            oklahoma[1],
        )
        assertEquals("https://cdn.jwplayer.com/manifests/FPl1IjDB.m3u8", oklahoma[1].streamUrl())
    }

    @Test
    fun `the next page is asked for before the oldest shown, and what it repeats is dropped`() = runTest {
        respond(fixture("content-replays-page1.json"))
        respond(fixture("content-replays-page2.json"))
        val first = api.latestReplays(measured)

        val before = checkNotNull(first.nextPageBefore())
        val second = api.replaysBefore(before)
        val shown = first.plusPage(second)

        server.takeRequest()
        // The measured second page's bound, to the millisecond.
        assertEquals("2026-12-05T23:03:21.427Z", server.takeRequest().url.queryParameter("dateBefore"))
        // The second page repeats the last three of the first: one at the bound and two after it.
        assertEquals(
            listOf(
                "miamiohio:allaccess-Archive-6891",
                "wakeforest:allaccess-Archive-5394",
                "wku:allaccess-Archive-4103",
                "oklahoma:allaccess-Archive-16321",
                "emu:allaccess-Archive-1273",
                "umichigan:allaccess-Archive-35348",
            ),
            shown.map { it.contentUid },
        )
        assertNull(emptyList<ContentItem>().nextPageBefore())
    }

    @Test
    fun `the latest episodes of every show are asked for as measured, each naming its show by id`() = runTest {
        respond(fixture("episodes-latest.json"))

        val episodes = api.latestEpisodes(measured, chicago)

        assertEquals(
            "/content?includeParentContent=0&type=podcast-episode&streamType=audio&isLive=false&order=publishDate&orderDirection=DESC" +
                "&dateAfter=1970-01-01T00%3A00%3A00Z&dateBefore=2026-12-06T06%3A00%3A00Z&take=50&contexts=",
            server.takeRequest().url.pathAndQuery(),
        )
        assertEquals(
            listOf("umichigan:podcast-754ef3bbc640e991885d6d47e45666d5", "wvuni:podcast-3ab70a0817a58e446ca84cd42fe0e79f", "duke:podcast-cedbfe863f9fc7453816a5d2ef469be7"),
            episodes.map { it.parentContentUid },
        )
        assertEquals("Defend the Block 421 - Louisville Recap", episodes[0].title)
    }

    @Test
    fun `episodes published after now are left out of the latest`() = runTest {
        respond(fixture("episodes-latest.json"))

        // Michigan's episode was published at 00:02Z on the 6th.
        val episodes = api.latestEpisodes(Instant.parse("2026-12-06T00:00:00Z"), chicago)

        assertEquals(listOf("Ross Hodge Postgame Interview | December 5, 2026 vs. Virginia Tech", "Game Rewind - Harvard"), episodes.map { it.title })
    }

    @Test
    fun `a show's older episodes are asked for before the oldest shown`() = runTest {
        respond(fixture("episodes-older.json"))
        val michigan = "umichigan:podcast-754ef3bbc640e991885d6d47e45666d5"

        val episodes = api.podcastEpisodesBefore(michigan, Instant.parse("2026-10-05T05:00:00Z"))

        assertEquals(
            "/content?includeParentContent=0&type=podcast-episode&streamType=audio&isLive=false&parentContentUid=umichigan%3Apodcast-754ef3bbc640e991885d6d47e45666d5" +
                "&order=publishDate&orderDirection=DESC&dateAfter=1970-01-01T00%3A00%3A00Z&dateBefore=2026-10-05T05%3A00%3A00Z&take=50&contexts=",
            server.takeRequest().url.pathAndQuery(),
        )
        assertEquals(listOf("In the Trenches 612 - Minnesota Recap", "In the Trenches 611 - Minnesota Preview"), episodes.map { it.title })
        assertEquals(listOf(michigan, michigan), episodes.map { it.parentContentUid })
    }

    @Test
    fun `broadcasts are searched by title over three weeks ahead, live and finished alike`() = runTest {
        respond(fixture("search-broadcasts.json"))

        val found = api.searchBroadcasts("vandy", measured, chicago)

        // The measured request (question 8).
        assertEquals(
            "/content?includeParentContent=1&type=av&streamType=audio&order=publishDate&orderDirection=DESC" +
                "&dateBefore=2026-12-27T06%3A00%3A00Z&take=50&contexts=query%3Dvandy",
            server.takeRequest().url.pathAndQuery(),
        )
        assertEquals("BSB: WKU at #5 Vandy (Audio)", found.single().title)
        assertFalse(found.single().isLive)
    }

    @Test
    fun `episodes are searched by title, with shows asked for as measured`() = runTest {
        respond(fixture("search-episodes.json"))

        val found = api.searchEpisodes("court", measured, chicago)

        // The measured request (question 9).
        assertEquals(
            "/content?includeParentContent=1&type=podcast%2Cpodcast-episode&order=publishDate&orderDirection=DESC" +
                "&dateAfter=1970-01-01T00%3A00%3A00Z&dateBefore=2026-12-06T06%3A00%3A00Z&take=50&contexts=query%3Dcourt",
            server.takeRequest().url.pathAndQuery(),
        )
        assertEquals(listOf("Open Court with Tony Williams: Being Butta", "Open Court with Chris Casey: On to the Metro"), found.map { it.title })
        assertEquals(listOf("podcast-episode", "podcast-episode"), found.map { it.type })
    }

    @Test
    fun `a searched episode carries its show's title and artwork, so a search need not ask for the shows`() = runTest {
        respond(fixture("search-episodes.json"))

        val found = api.searchEpisodes("court", measured, chicago)

        assertEquals(listOf("Stags Sports Network Podcast", "Stags Sports Network Podcast"), found.map { it.parentContent?.title })
        assertEquals(List(2) { "https://fairfieldstags.com/images/logos/site/site.png?ftype=jpg" }, found.map { it.parentContent?.image?.url })
    }

    @Test
    fun `a blank search is refused before anything is asked`() {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { api.searchBroadcasts(" ", measured, chicago) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { api.searchEpisodes("", measured, chicago) } }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `episodes stay fresh for half an hour, and every other new list for a minute`() = runTest {
        repeat(8) { respond("[]") }

        api.latestReplays(measured)
        api.replaysBefore(measured)
        api.upcomingWeek(measured, chicago)
        api.liveAndUpcoming(measured, chicago, listOf(ContextFilter(conferences = listOf("sec"))))
        api.searchBroadcasts("vandy", measured, chicago)
        api.searchEpisodes("court", measured, chicago)
        api.latestEpisodes(measured, chicago)
        api.podcastEpisodesBefore("umichigan:podcast-754ef3bbc640e991885d6d47e45666d5", measured)
        api.latestEpisodes(measured, chicago)

        assertEquals(List(6) { "max-age=60" } + List(2) { "max-age=1800" }, freshness.take(8))
        // The second call is answered by the cache.
        assertEquals(8, server.requestCount)
    }

    @Test
    fun `the school list's tags, home pages and sports are read`() = runTest {
        respond(fixture("sources-tagged.json"))

        val sources = api.sources().associateBy { it.sourceUid }

        assertEquals(SourceTags(isNationalProgramming = true), sources.getValue("oas-2058").tags)
        assertEquals(SourceTags(isConference = true), sources.getValue("oas-2052").tags)
        val dartmouth = sources.getValue("oas-1474")
        assertEquals(SourceTags(), dartmouth.tags)
        assertEquals("https://dartmouthsports.com", dartmouth.homePage)
        assertEquals(listOf("football", "mbball", "mhockey", "wbball", "whockey"), dartmouth.sportGlobalShortnames)
    }

    @Test
    fun `a show's episode count and its Apple Podcasts and Spotify links are read`() = runTest {
        respond(fixture("podcast-show.json"))

        val show = api.item("utexas:podcast-e5fbcb5e2607469da052aad5ec48a801")

        assertEquals(211, show.totalEpisodes)
        assertEquals("1478310539", show.itunesPodcastId)
        assertEquals("https://podcasts.apple.com/podcast/id1478310539", show.appleLink)
        assertEquals("https://open.spotify.com/show/2aHp0utIeuU40sRYzOWhcZ", show.spotifyPodcastLink)
    }

    @Test
    fun `the live list is read with the crews, contexts and game details`() = runTest {
        val uncached = ContentApi(OkHttpClient(), server.url("/"))
        respond(fixture("content-live-linked.json"))
        val now = Instant.parse("2026-12-05T06:22:19Z")

        val fetched = uncached.liveAndUpcoming(now, chicago)

        val georgiaSouthern = fetched[0]
        assertEquals(GameLocation(name = "Statesboro, GA", facility = "Allen E. Paulson Stadium", han = "H"), georgiaSouthern.game?.location)
        assertEquals(Named("ESPN"), georgiaSouthern.game?.tv)
        assertEquals(GameLinks(livestats = Link("https://stats.statbroadcast.com/broadcast/?id=695051"), boxscore = Link("https://gseagles.com/boxscore.aspx?id=17917")), georgiaSouthern.game?.links)
        assertEquals(listOf("georgiasouthern:allaccess-Live-2977", "latech:allaccess-Live-11376"), georgiaSouthern.alternates.map { it.contentUid })
    }

    private fun respond(body: String) = server.enqueue(MockResponse.Builder().body(body).build())

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()

    private fun HttpUrl.pathAndQuery() = "$encodedPath?$encodedQuery"
}
