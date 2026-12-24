package app.sideline.radio.lists

import app.sideline.radio.core.Catalog
import app.sideline.radio.core.Listing
import app.sideline.radio.core.stateAt
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.rowAt
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

private const val SEC_NETWORK = "oas-2052"
private const val DARTMOUTH = "oas-1474"
private const val COLLEGE_FOOTBALL_BLITZ = "oas-2063"
private const val PROVIDENCE = "oas-1499"
private const val LOUISVILLE = "oas-1044"
private const val MICHIGAN = "oas-1344"

private val JSON = Json { ignoreUnknownKeys = true }

/** What Search lists before typing, and the groups and order of its results. */
class SearchListsTest {

    private val chicago = TimeZone.of("America/Chicago")

    // Saved 2026-12-05: the four national shows, the SEC's network and Dartmouth; then Tennessee,
    // Abilene Christian and Stanford (the SEC's network is in both files).
    private val sources = sources("sources-tagged.json") + sources("sources-four.json").filter { it.sourceUid != SEC_NETWORK }

    // 06:22Z on 5 December: Gonzaga's game is final, North Dakota State's on air, Arkansas's opens at
    // 20:30Z; Rhode Island v Providence, two linked broadcasts, starts at 17:00Z.
    private val saved = Instant.parse("2026-12-05T06:22:19Z")
    private val linked = items("content-live-linked.json")
    private val live = items("content-live-final.json") + linked[1] + linked[2]
    private val replays = items("content-replays-page1.json").take(2)

    @Test
    fun `before typing, the national shows, then the listener's teams, then the rest without the national shows, each A to Z`() {
        val directory = directory(sources, starred = setOf(DARTMOUTH, COLLEGE_FOOTBALL_BLITZ))

        assertEquals(listOf("College Football Blitz", "Compass Media", "Varsity Network National Programing", "Westwood One Sports"), directory.nationalShows.map { it.name })
        // A starred national show is one of the listener's teams too.
        assertEquals(listOf("College Football Blitz", "Dartmouth College"), directory.mine.map { it.name })
        // The SEC's network is no national show, so it stays with the schools.
        assertEquals(listOf("Abilene Christian", "Southeastern Conference", "Stanford", "Tennessee"), directory.others.map { it.name })
        assertEquals(directory.nationalShows + directory.mine + directory.others, directory.inOrder)
    }

    @Test
    fun `with no team starred there is no team of the listener's, and every school is in the rest`() {
        val directory = directory(sources, starred = emptySet())

        assertEquals(emptyList<String>(), directory.mine.map { it.name })
        assertEquals(listOf("Abilene Christian", "Dartmouth College", "Southeastern Conference", "Stanford", "Tennessee"), directory.others.map { it.name })
    }

    @Test
    fun `schools are matched by full name, the listener's first, each part A to Z`() {
        val found = schoolResults(sources, "co", starred = setOf(DARTMOUTH))

        assertEquals(listOf("Dartmouth College", "College Football Blitz", "Compass Media", "Southeastern Conference"), found.map { it.name })
        assertEquals(listOf("Tennessee"), schoolResults(sources, "university of t", emptySet()).map { it.name })
        assertEquals(listOf("Tennessee"), schoolResults(sources, "Vols", emptySet()).map { it.name })
    }

    @Test
    fun `games and replays are on air, later by start, finished, then replays newest first, a linked game as one row`() {
        val rows = (replays + live).map { it.rowAt(saved, chicago) }

        val listed = titleRows(rows, emptySet(), chicago).map { it.id }

        assertEquals(
            listOf(
                "gobison:allaccess-Live-4939",
                // Rhode Island's crew stands for its game, Providence's is listed under it.
                "rhodeisland:allaccess-Live-539",
                "uark:allaccess-Live-912",
                "gonzaga:allaccess-Live-499",
                "miamiohio:allaccess-Archive-6891",
                "wakeforest:allaccess-Archive-5394",
            ),
            listed,
        )
        // As on Live, a starred school's crew stands for its game.
        assertEquals("providence:allaccess-Live-1083", titleRows(rows, setOf(PROVIDENCE), chicago)[1].id)
    }

    @Test
    fun `replays linked as one game are one row, the starred school's crew first, else the home team's`() {
        // The app's search for "louisville", saved at 12:10Z on 6 December and trimmed: Louisville's coaches
        // show, then two linked pairs of replays, Louisville and Michigan at a neutral site, Louisville at Memphis.
        val searched = Instant.parse("2026-12-06T12:10:09Z")
        val rows = items("search-louisville.json").map { it.rowAt(searched, chicago) }
        fun listed(starred: Set<String>) = titleRows(rows, starred, chicago).map { it.id }

        // Neither is at home in Detroit, so the first listed stands for that game; Memphis's crew for its own.
        assertEquals(listOf("louisville:allaccess-Live-12244", "louisville:allaccess-Archive-16602", "memphis:allaccess-Archive-23664"), listed(emptySet()))
        assertEquals(listOf("louisville:allaccess-Live-12244", "umichigan:allaccess-Archive-35346", "memphis:allaccess-Archive-23664"), listed(setOf(MICHIGAN)))
        assertEquals(listOf("louisville:allaccess-Live-12244", "louisville:allaccess-Archive-16602", "louisville:allaccess-Archive-16570"), listed(setOf(LOUISVILLE)))
        // A school's call in Spanish never stands for its game, though listed first.
        val furman = items("content-replays-spanish.json").map { it.rowAt(searched, chicago) }
        assertEquals(listOf("utennessee:allaccess-Archive-25354"), titleRows(furman, emptySet(), chicago).map { it.id })
    }

    @Test
    fun `with scores off no game or replay shows a score`() {
        val loaded = Load.Loaded(sources, LastRefresh.Ok)
        val asked = Searched.For("gonzaga", Load.Loaded(replays + live, LastRefresh.Ok), Load.Loaded(emptyList(), LastRefresh.Ok))
        fun titles(scores: Boolean) = (searchState("Gonzaga", asked, stateAt(saved, scores = scores, catalog = Catalog(schools = Listing(loaded)), zone = chicago))?.page as SearchPage.Results)
            .titles.let { it as Titles.Asked }.broadcasts.let { it as Load.Loaded }.value

        assertTrue(titles(scores = true).any { it.home.score != null })
        assertTrue(titles(scores = false).all { it.home.score == null && it.away?.score == null })
    }

    @Test
    fun `the field decides the page, empty browses, short matches schools only, a query not yet asked is searching`() {
        val loaded = Load.Loaded(sources, LastRefresh.Ok)
        val asked = Searched.For("louisville", Load.Loaded(emptyList(), LastRefresh.Ok), Load.Loaded(emptyList(), LastRefresh.Ok))

        assertTrue(searchState("  ", loaded, asked, saved)?.page is SearchPage.Browse)
        assertEquals(Titles.TooShort, results("co", loaded, asked).titles)
        assertEquals(Titles.Asked(Load.Loading, Load.Loading), results("Louisvil", loaded, asked).titles)
        assertEquals(Titles.Asked(Load.Loading, Load.Loading), results("Louisville", loaded, Searched.None).titles)
        assertEquals(Titles.Asked(Load.Loaded(emptyList(), LastRefresh.Ok), Load.Loaded(emptyList(), LastRefresh.Ok)), results(" Louisville ", loaded, asked).titles)
    }

    @Test
    fun `a failed search never hides the schools, and a failed refresh of any group says so once`() {
        val loaded = Load.Loaded(sources, LastRefresh.Ok)
        val failed = Searched.For("dartmouth", Load.Failed("offline"), Load.Loaded(emptyList(), LastRefresh.Failed))

        val state = checkNotNull(searchState("Dartmouth", loaded, failed, saved))

        val schools = (state.page as SearchPage.Results).schools as Load.Loaded
        assertEquals(listOf("Dartmouth College"), schools.value.map { it.name })
        assertEquals(LastRefresh.Failed, state.lastRefresh)
        assertEquals(LastRefresh.Ok, searchState("", loaded, failed, saved)?.lastRefresh)
    }

    @Test
    fun `a result's status follows the clock, its row made again from what the service sent`() {
        val loaded = Load.Loaded(sources, LastRefresh.Ok)
        val asked = Searched.For("rhode island", Load.Loaded(listOf(linked[1]), LastRefresh.Ok), Load.Loaded(emptyList(), LastRefresh.Ok))
        fun status(at: Instant) = (searchState("Rhode Island", loaded, asked, at)?.page as SearchPage.Results)
            .titles.let { it as Titles.Asked }.broadcasts.let { it as Load.Loaded }.value.single().status

        // Its window opens at 16:30Z and its game starts at 17:00Z.
        assertTrue(status(saved) is BroadcastStatus.StartsAt)
        assertTrue(status(Instant.parse("2026-12-05T16:45:00Z")) is BroadcastStatus.Pregame)
        assertTrue(status(Instant.parse("2026-12-05T17:30:00Z")) is BroadcastStatus.OnAir)
    }

    @Test
    fun `results write their days from the state's day, which moves on as a day starts where the listener is`() {
        val loaded = Load.Loaded(sources, LastRefresh.Ok)
        fun today(at: Instant) = (searchState("Dartmouth", loaded, Searched.None, at)?.page as SearchPage.Results).today.date

        // 23:59:59 on the 5th in Chicago, then just past midnight there.
        assertEquals(LocalDate(year = 2026, month = 12, day = 5), today(Instant.parse("2026-12-06T05:59:59Z")))
        assertEquals(LocalDate(year = 2026, month = 12, day = 6), today(Instant.parse("2026-12-06T06:00:00.001Z")))
    }

    private fun results(text: String, sources: Load<List<Source>>, searched: Searched): SearchPage.Results = searchState(text, sources, searched, saved)?.page as SearchPage.Results

    /** Search's selector at [at] with the school list [sources] and no team starred. */
    private fun searchState(text: String, sources: Load<List<Source>>, searched: Searched, at: Instant): SearchState? = searchState(text, searched, stateAt(at, catalog = Catalog(schools = Listing(sources)), zone = chicago))

    private fun sources(name: String): List<Source> = JSON.decodeFromString(fixture(name))

    private fun items(name: String): List<ContentItem> = JSON.decodeFromString(fixture(name))

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()
}
