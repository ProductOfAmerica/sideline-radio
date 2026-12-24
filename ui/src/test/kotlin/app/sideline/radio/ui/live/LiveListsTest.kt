package app.sideline.radio.ui.live

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Sport
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.api.Game
import app.sideline.radio.data.chips
import app.sideline.radio.data.nextChangeAfter
import app.sideline.radio.data.rowAt
import app.sideline.radio.lists.LatestEpisodes
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.lists.dayLabel
import app.sideline.radio.lists.offeredChips
import app.sideline.radio.lists.upcomingRows
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.rowLogos
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** What Live lists: Upcoming's days, Today's groups under a chip, and when the latest episodes show. */
class LiveListsTest {

    private val chicago = TimeZone.of("America/Chicago")

    // Saturday 5 December, noon in Chicago: the week from Sunday the 6th to Saturday the 12th.
    private val fetchedAt = Instant.parse("2026-12-05T18:00:00Z")

    // Saved 2026-12-05, in the order the API lists them (by window opening). Sunday the 6th: Oklahoma
    // State's all-day wrestling, Duke's countdown show linked to its 1:00 pm game, Oklahoma State at
    // South Carolina at 3:00 pm. Saturday the 12th: South Dakota State and Idaho's unlinked broadcasts of
    // one game with no time, Army's two tailgate shows linked to Army v Navy at 2:00 pm.
    private val week = run {
        val allDay = items("content-upcoming-all-day.json")
        val shows = items("content-upcoming-shows.json")
        val unlinked = items("content-upcoming-unlinked.json")
        listOf(allDay[0], shows[0], shows[1], allDay[1]) + unlinked + shows.drop(2)
    }.map { it.rowAt(fetchedAt, chicago) }

    private val oklahomaState = "oas-1024"
    private val idaho = "oas-1209"

    @Test
    fun `the week is one row per linked game, by day and start, a game with no time after the day's timed ones`() {
        val rows = week.upcomingRows(starred = emptySet(), chicago, fetchedAt)

        assertEquals(emptyList<String>(), rows.mine.map { it.id })
        assertEquals(listOf(LocalDate(year = 2026, month = 12, day = 6), LocalDate(year = 2026, month = 12, day = 12)), rows.days.map { it.date })
        assertEquals(
            listOf("duke:allaccess-Live-1593", "okstate:allaccess-Live-6968", "okstate:allaccess-Live-6994"),
            rows.days[0].rows.map { it.id },
        )
        // Listed by the API before the game, the two broadcasts with no time still come after it.
        assertEquals(
            listOf("goarmy:allaccess-Live-3438", "sdstate:allaccess-Live-6108", "uidaho:allaccess-Live-8228"),
            rows.days[1].rows.map { it.id },
        )
    }

    @Test
    fun `the listener's teams come first over the whole week, and only there`() {
        val rows = week.upcomingRows(starred = setOf(oklahomaState, idaho), chicago, fetchedAt)

        assertEquals(listOf("okstate:allaccess-Live-6968", "okstate:allaccess-Live-6994", "uidaho:allaccess-Live-8228"), rows.mine.map { it.id })
        assertEquals(listOf(listOf("duke:allaccess-Live-1593"), listOf("goarmy:allaccess-Live-3438", "sdstate:allaccess-Live-6108")), rows.days.map { day -> day.rows.map { row -> row.id } })
    }

    @Test
    fun `the next day is Tomorrow and the others are named in full`() {
        val saturday = LocalDate(year = 2026, month = 12, day = 5)

        assertEquals("Tomorrow", dayLabel(date = LocalDate(year = 2026, month = 12, day = 6), today = saturday))
        assertEquals("Saturday, Dec 12", dayLabel(date = LocalDate(year = 2026, month = 12, day = 12), today = saturday))
    }

    @Test
    fun `a chosen chip the list no longer has is still offered, after the list's own`() {
        val wrestling = Chip.SportChip(Sport(key = "wrestling", label = "Wrestling"))
        val basketball = items("content-upcoming-unlinked.json").map { it.rowAt(fetchedAt, chicago) }

        assertEquals(basketball.chips(), offeredChips(basketball, chosen = null))
        assertEquals(basketball.chips(), offeredChips(basketball, chosen = basketball.chips().first()))
        assertEquals(basketball.chips() + wrestling, offeredChips(basketball, wrestling))
    }

    @Test
    fun `a chip narrows today's groups, not the chips offered, the logos kept ready or what counts as on air`() {
        // 18:40Z on the 5th: Rhode Island v Providence (one linked row) is on air, Georgia Southern's game final.
        val at = Instant.parse("2026-12-05T18:40:00Z")
        val linked = items("content-live-linked.json")
        val rows = linked.map { it.rowAt(at) }
        val football = rows.chips().single { it.label == "Football" }

        val today = todayAt(at, linked, chicago, chip = football)

        assertEquals(rows.chips(), today.chips)
        assertEquals(football, today.chip)
        assertEquals(emptyList<String>(), (today.mine + today.onAir + today.later).map { it.id })
        assertEquals(listOf("georgiasouthern:allaccess-Live-2977"), today.finished.map { it.id })
        assertEquals(rows.flatMap { it.rowLogos() }.toSet(), today.logos.toSet())
        assertEquals(LatestEpisodes.SomethingOnAir, today.latest)
        // All shows every row.
        assertEquals(4, todayAt(at, linked, chicago).let { it.mine + it.onAir + it.later + it.finished }.size)
    }

    @Test
    fun `starred teams with nothing today are said to have nothing, but not under a chip or before any is starred`() {
        // 18:40Z on the 5th: Rhode Island v Providence is on air, among others' games.
        val at = Instant.parse("2026-12-05T18:40:00Z")
        val linked = items("content-live-linked.json")
        val providence = "oas-1499"
        val football = linked.map { it.rowAt(at) }.chips().single { it.label == "Football" }

        assertEquals("Nothing from your teams today", todayAt(at, linked, chicago, starred = setOf(idaho)).nothingOfMine())
        assertEquals("their one game heads the screen", null, todayAt(at, linked, chicago, starred = setOf(providence)).nothingOfMine())
        assertEquals(null, todayAt(at, linked, chicago).nothingOfMine())
        assertEquals(null, todayAt(at, linked, chicago, starred = setOf(idaho), chip = football).nothingOfMine())
        // The list says itself that it is empty.
        assertEquals(null, todayAt(at, emptyList(), chicago, starred = setOf(idaho)).nothingOfMine())
    }

    @Test
    fun `starred teams with nothing this week are said to have nothing, unless the week is cut`() {
        val shows = items("content-upcoming-shows.json")

        assertEquals("Nothing from your teams in the next 7 days", upcomingAt(fetchedAt, shows, chicago, starred = setOf(idaho)).nothingOfMine())
        assertEquals(null, upcomingAt(fetchedAt, shows, chicago, starred = setOf(idaho), listedUntil = fetchedAt).nothingOfMine())
        assertEquals(null, upcomingAt(fetchedAt, shows, chicago).nothingOfMine())
    }

    @Test
    fun `with nothing on air the latest episodes show, as far as they have loaded`() {
        // 15:00Z on the 5th: Drexel's pregame is open, Bowling Green's game with no time is open, neither on air.
        val at = Instant.parse("2026-12-05T15:00:00Z")
        val pregame = items("content-live-pregame.json")
        val episodes = Load.Failed("The latest episodes could not be loaded")

        assertTrue(pregame.map { it.rowAt(at) }.none { it.status is BroadcastStatus.OnAir })
        assertEquals(LatestEpisodes.NothingOnAir(episodes, ListenerDay(LocalDate(year = 2026, month = 12, day = 5), chicago)), todayAt(at, pregame, chicago, episodes = episodes).latest)
        assertEquals(LatestEpisodes.NothingOnAir(Load.Loading, ListenerDay(LocalDate(year = 2026, month = 12, day = 5), chicago)), todayAt(at, emptyList(), chicago).latest)
    }

    @Test
    fun `a row of the week on air is listed at the time, so it passes the start of a row whose broadcast opens after its game starts`() {
        fun game(id: String, opens: String, start: String) = ContentItem(
            contentUid = id,
            type = "av",
            publishDate = Instant.parse(opens),
            expireDate = Instant.parse("2026-12-12T21:00:00Z"),
            isLive = true,
            game = Game(dateInfo = DateInfo(startDateTime = Instant.parse(start))),
        )
        val week = listOf(game("kansas", opens = "2026-12-12T16:00:00Z", start = "2026-12-12T16:30:00Z"), game("baylor", opens = "2026-12-12T18:30:00Z", start = "2026-12-12T18:00:00Z"))
        fun order(at: String) = upcomingAt(Instant.parse(at), week, TimeZone.UTC).days.single().rows.map { it.id }

        assertEquals(listOf("kansas", "baylor"), order("2026-12-12T17:59:59Z"))
        // Baylor's row still reads its start, as its broadcast has not opened.
        assertEquals(listOf("baylor", "kansas"), order("2026-12-12T18:00:00.001Z"))
    }

    @Test
    fun `Upcoming and the latest episodes are dated from the state's day, which moves on as a day starts where the listener is`() {
        // 23:59:59 on the 5th in Chicago, then just past midnight there.
        val days = listOf(Instant.parse("2026-12-06T05:59:59Z") to LocalDate(year = 2026, month = 12, day = 5), Instant.parse("2026-12-06T06:00:00.001Z") to LocalDate(year = 2026, month = 12, day = 6))
        for ((at, day) in days) {
            assertEquals("$at", day, (todayAt(at, emptyList(), chicago).latest as LatestEpisodes.NothingOnAir).today.date)
            assertEquals("$at", day, upcomingAt(at, emptyList(), chicago).today.date)
        }
    }

    @Test
    fun `made again when a row next changes, a row listed before its window opened reads pregame, then on air`() {
        // Drexel's window opens at 14:00Z for its game at 19:00Z.
        val fetched = items("content-live-pregame.json").take(1)
        fun rowAt(now: Instant) = todayAt(now, fetched, chicago).let { it.later + it.onAir }.single()

        val opens = checkNotNull(fetched.map { it.rowAt(Instant.parse("2026-12-05T13:00:00Z")) }.nextChangeAfter(Instant.parse("2026-12-05T13:00:00Z")))
        assertTrue(rowAt(opens).status is BroadcastStatus.Pregame)
        val starts = checkNotNull(fetched.map { it.rowAt(opens) }.nextChangeAfter(opens))
        assertTrue(rowAt(starts).status is BroadcastStatus.OnAir)
    }

    private fun items(name: String): List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/$name")).readText())
}
