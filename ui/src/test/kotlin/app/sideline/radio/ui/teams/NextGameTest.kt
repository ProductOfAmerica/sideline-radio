package app.sideline.radio.ui.teams

import app.sideline.radio.core.stateAt
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Sport
import app.sideline.radio.data.api.ContentContext
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.api.Game
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.api.Team
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** The game a school's page shows on a day off, and what the page shows while it is looked for. */
class NextGameTest {

    private val chicago = TimeZone.of("America/Chicago")

    // 8 pm on Tuesday 22 December in Chicago.
    private val evening = Instant.parse("2026-12-23T02:00:00Z")
    private val hockey = Chip.SportChip(Sport(key = "mhockey", label = "Men's hockey"))

    private val coachShow = item("coach", opens = "2026-12-23T23:00:00Z", window = 1.hours, title = "This Week in Army Football")
    private val longShow = item("long-show", opens = "2026-12-24T11:00:00Z", window = 13.hours, title = "Rocket Coach's Show")
    private val countdown = item("countdown", opens = "2026-12-28T17:00:00Z", window = 1.hours, title = "Countdown to Tipoff", start = "2026-12-28T19:00:00Z")
    private val timeUnknown = item("unknown", opens = "2026-12-26T06:00:00Z", window = 23.hours, title = "MBB at Marshall")

    // Its broadcast opens before the other's, but its game starts after it.
    private val football = item("football", opens = "2026-12-28T15:00:00Z", window = 8.hours, sport = "football", start = "2026-12-28T20:00:00Z")
    private val basketball = item("basketball", opens = "2026-12-28T18:30:00Z", window = 3.hours, sport = "wbball", start = "2026-12-28T19:00:00Z")
    private val noRecord = item("no-record", opens = "2027-01-02T16:00:00Z", window = 5.hours, title = "Iowa vs. Ohio State", context = "mhockey")

    private val season = listOf(coachShow, longShow, football, countdown, basketball, noRecord)

    private val noReplays = Load.Loaded(emptyList<Nothing>(), LastRefresh.Ok)

    @Test
    fun `the next game is the first to start, never a show`() {
        assertEquals("basketball", next(season))
        assertEquals("no-record", next(listOf(coachShow, longShow, countdown, noRecord)))
        assertNull(next(listOf(coachShow, longShow, countdown)))
        assertNull(next(emptyList()))
    }

    @Test
    fun `with a chip chosen it is that sport's, or none`() {
        assertEquals("no-record", next(season, chip = hockey))
        assertNull(next(listOf(basketball, football), chip = hockey))
    }

    @Test
    fun `a game that has started is not the next, and while one is on air there is none`() {
        assertEquals("basketball", next(season, at = Instant.parse("2026-12-28T18:59:59Z")))
        assertNull(next(season, at = Instant.parse("2026-12-28T19:00:00Z")))
        // Its broadcast has ended, so nothing is on air and the one after it is next.
        assertEquals("no-record", next(listOf(basketball, noRecord), at = Instant.parse("2026-12-28T22:00:00Z")))
    }

    @Test
    fun `across midnight the list from the evening before still finds the game of the day now begun`() {
        assertEquals("basketball", next(season, at = Instant.parse("2026-12-28T06:30:00Z")))
    }

    @Test
    fun `a game with no clock time is next by its day, until a broadcast of today's has opened`() {
        val tbd = item("tbd", opens = "2026-12-28T13:00:00Z", window = 1.hours, tbdOn = "2026-12-28")

        // As Upcoming lists them: after the timed games of its day, before any of a later day.
        assertEquals("basketball", next(listOf(tbd, basketball), at = evening))
        assertEquals("tbd", next(listOf(tbd, noRecord), at = evening))
        // On its day, before its broadcast opens and after.
        assertEquals("tbd", next(listOf(tbd), at = Instant.parse("2026-12-28T12:59:00Z")))
        assertNull(next(listOf(tbd), at = Instant.parse("2026-12-28T13:30:00Z")))
    }

    @Test
    fun `a game with an opponent on record is next by its start, whatever its window`() {
        val placeholder = item("placeholder", opens = "2026-12-27T09:00:00Z", window = 1.minutes, start = "2026-12-28T01:00:00Z", opponent = "UIC")

        assertEquals("placeholder", next(season + placeholder))
    }

    @Test
    fun `a game with no record whose time is not known is next with its day alone`() {
        val row = page(today = loaded(), next = answered(listOf(timeUnknown, basketball))).nextGame

        val status = row?.status as BroadcastStatus.UntimedNotOpen
        assertEquals("unknown", row.id)
        assertEquals(LocalDate(year = 2026, month = 12, day = 26), status.day)
        assertEquals(BroadcastStatus.Untimed.Kind.TimeTbd, status.kind)
    }

    @Test
    fun `the page shows it on a day with nothing on air or later, and no other`() {
        assertEquals("basketball", page(today = loaded()).nextGame?.id)
        // Finished games leave the day with nothing more.
        val over = item("over", opens = "2026-12-22T18:00:00Z", window = 3.hours, start = "2026-12-22T18:00:00Z", over = true)
        assertEquals("basketball", page(today = loaded(over)).nextGame?.id)

        val tonight = item("tonight", opens = "2026-12-23T03:00:00Z", window = 3.hours, start = "2026-12-23T03:30:00Z")
        assertNull(page(today = loaded(tonight)).nextGame)
        assertNull(page(today = Load.Loading).nextGame)
        assertNull(page(today = Load.Failed("No internet connection")).nextGame)
    }

    @Test
    fun `the replays wait for what could go above them`() {
        val waiting = NextGames(Load.Loading, holdsReplays = true)

        assertEquals(Load.Loading, page(today = Load.Loading, next = waiting).replays)
        assertEquals(Load.Loading, page(today = loaded(), next = waiting).replays)
        assertEquals(Load.Loading, page(today = Load.Loading, next = answered(season)).replays)
        assertEquals(noReplays, page(today = loaded(), next = answered(season)).replays)
        // A day with a game of its own does not wait for the next.
        val tonight = item("tonight", opens = "2026-12-23T03:00:00Z", window = 3.hours, start = "2026-12-23T03:30:00Z")
        assertEquals(noReplays, page(today = loaded(tonight), next = waiting).replays)
        // Once today's list has failed they are on screen, and a retry leaves them there.
        assertEquals(noReplays, page(today = Load.Loading, next = NextGames(Load.Loading, holdsReplays = false)).replays)
    }

    @Test
    fun `with none in reach, or its request failed, the page is as without it`() {
        for (next in listOf(answered(emptyList()), NextGames(Load.Failed("No internet connection"), holdsReplays = true))) {
            val page = page(today = loaded(), next = next)

            assertNull(page.nextGame)
            assertEquals(noReplays, page.replays)
            assertEquals(LastRefresh.Ok, page.lastRefresh)
        }
    }

    private fun next(items: List<ContentItem>, at: Instant = evening, chip: Chip? = null): String? = page(today = loaded(), next = answered(items), at = at, chip = chip).nextGame?.id

    private fun loaded(vararg items: ContentItem) = Load.Loaded(SchoolDay(website = null, sports = emptyList(), items = items.toList()), LastRefresh.Ok)

    private fun answered(items: List<ContentItem>) = NextGames(Load.Loaded(items, LastRefresh.Ok), holdsReplays = true)

    private fun page(today: Load<SchoolDay>, next: NextGames = answered(season), at: Instant = evening, chip: Chip? = null) = schoolPage("oas-1047", today, ChipReplays(chip, Load.Loaded(emptyList(), LastRefresh.Ok)), stateAt(at, zone = chicago), next = next) as SchoolPage.Shown

    /** A broadcast open for [window] from [opens]: of a game starting at [start] or on [tbdOn], or with no game record. */
    private fun item(
        id: String,
        opens: String,
        window: Duration,
        title: String = id,
        sport: String? = null,
        context: String? = null,
        start: String? = null,
        tbdOn: String? = null,
        over: Boolean = false,
        opponent: String? = null,
    ): ContentItem {
        val opening = Instant.parse(opens)
        val dateInfo = when {
            start != null -> DateInfo(startDateTime = Instant.parse(start))
            tbdOn != null -> DateInfo(tbd = true, startDate = JsonPrimitive("${tbdOn}T00:00:00.000Z"))
            else -> null
        }
        val away = opponent?.let { name -> Team(name = name) }
        val result = if (over) GameResult(teamScore = "1", opponentScore = "0", status = "W") else null
        return ContentItem(
            contentUid = id,
            type = "av",
            title = title,
            publishDate = opening,
            expireDate = opening + window,
            isLive = true,
            game = dateInfo?.let { Game(sportGlobalShortname = sport, opponent = away, dateInfo = it, result = result) },
            contexts = listOfNotNull(context?.let { ContentContext(sportGlobalShortname = it) }),
        )
    }
}
