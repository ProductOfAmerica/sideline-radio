package app.sideline.radio.data.playoffs

import app.sideline.radio.data.api.ContentContext
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.playoffs.EspnSchedule.Fbs
import app.sideline.radio.data.playoffs.EspnSchedule.Fcs
import app.sideline.radio.data.playoffs.EspnSchedule.MensBasketball
import app.sideline.radio.data.playoffs.EspnSchedule.WomensBasketball
import app.sideline.radio.data.scores.fixture
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class UnconfirmedRoundTest {
    // The Live list of 2026-12-31 at 06:30Z, cut to seven broadcasts. BYU had beaten Indiana in the first round on the 18th.
    private val listed: List<ContentItem> = Json { ignoreUnknownKeys = true }.decodeFromString(fixture("content-playoffs.json"))
    private val iowa = listed[0] // v Notre Dame in the quarterfinals, with no game record, as Indiana's
    private val georgia = listed[1] // v BYU, with a game record
    private val indiana = listed[2] // v Georgia in the quarterfinals
    private val montana = listed[3] // v TBD on the day of the FCS final, out since the second round
    private val southDakotaState = listed[4] // v Montana State in that final, with a game record
    private val indianaSemifinal = listed[5]
    private val iowaSemifinal = listed[6] // filed under no sport

    private val now = Instant.parse("2026-12-31T06:30:00Z")
    private val newYearsDay = LocalDate(year = 2027, month = 1, day = 1)

    private val quarterfinals = EspnDay(Fbs, newYearsDay) to espnGames(fixture("espn-fbs-20270101.json"))
    private val orangeBowl = EspnDay(Fbs, LocalDate(year = 2027, month = 1, day = 14)) to espnGames(fixture("espn-fbs-20270114.json"))
    private val sugarBowl = EspnDay(Fbs, LocalDate(year = 2027, month = 1, day = 15)) to espnGames(fixture("espn-fbs-20270115.json"))
    private val fcsFinal = EspnDay(Fcs, LocalDate(year = 2027, month = 1, day = 11)) to espnGames(fixture("espn-fcs-20270111.json"))

    @Test
    fun `reads each game's teams and round, a team not decided as none`() {
        assertEquals(
            listOf(
                EspnGame(teams = listOf("Notre Dame", "Iowa"), round = "College Football Playoff Quarterfinal at the Goodyear Cotton Bowl Classic"),
                EspnGame(teams = listOf("Georgia", "BYU"), round = "College Football Playoff Quarterfinal at the Chick-fil-A Peach Bowl"),
                EspnGame(teams = listOf("Wake Forest", "Texas"), round = "College Football Playoff Quarterfinal at the Rose Bowl Game Pres. by Prudential"),
            ),
            quarterfinals.second,
        )
        assertEquals(listOf(EspnGame(teams = listOf("Utah", null), round = "College Football Playoff Semifinal at the Allstate Sugar Bowl")), sugarBowl.second)
    }

    @Test
    fun `a round its school did not reach goes, and the day's real games stay`() = runTest {
        val espn = Espn(quarterfinals)

        assertEquals(ids(listed - indiana), ids(listed.withoutRoundsNotReached(now, espn)))
        assertEquals("one day asked once, for both schools", listOf(quarterfinals.first), espn.asked)
    }

    @Test
    fun `a round stays while ESPN has a team of its day not decided`() = runTest {
        val aWeekBefore = Instant.parse("2027-01-08T18:00:00Z")
        val semifinals = listOf(indianaSemifinal, iowaSemifinal)

        assertEquals(ids(semifinals), ids(semifinals.withoutRoundsNotReached(aWeekBefore, Espn(orangeBowl, sugarBowl))))
    }

    @Test
    fun `once a round's teams are decided it stays for a school among them only`() = runTest {
        val aWeekBefore = Instant.parse("2027-01-08T18:00:00Z")
        fun decided(day: EspnDay, vararg teams: String) = day to listOf(EspnGame(teams.toList(), round = "College Football Playoff Semifinal"))
        val espn = Espn(decided(orangeBowl.first, "Georgia", "Texas"), decided(sugarBowl.first, "Utah", "Iowa"))

        assertEquals(ids(listOf(iowaSemifinal)), ids(listOf(indianaSemifinal, iowaSemifinal).withoutRoundsNotReached(aWeekBefore, espn)))
    }

    @Test
    fun `the FCS playoffs are looked up on their own schedule`() = runTest {
        val espn = Espn(fcsFinal)

        assertEquals(ids(listOf(southDakotaState)), ids(listOf(montana, southDakotaState).withoutRoundsNotReached(Instant.parse("2027-01-05T18:00:00Z"), espn)))
        assertEquals(listOf(fcsFinal.first), espn.asked)
    }

    @Test
    fun `a tournament round goes once ESPN has the day without its school`() = runTest {
        // Oklahoma lost to Arkansas on the 14th, and the listing of the final stayed (oklahoma:allaccess-Archive-15478).
        val selectionSunday = LocalDate(year = 2026, month = 3, day = 15)
        val oklahoma = round("Oklahoma vs TBD - SEC Tournament", school = "University of Oklahoma", sport = "mbball", opens = Instant.parse("2026-03-15T15:00:00Z"))
        val men = EspnDay(MensBasketball, selectionSunday) to listOf(EspnGame(teams = listOf("Arkansas", "Vanderbilt"), round = "SEC Tournament - Final"), EspnGame(teams = listOf("Yale", "Pennsylvania"), round = "Ivy League Tournament pres. by TIAA - Final"))
        val women = EspnDay(WomensBasketball, selectionSunday) to listOf(EspnGame(teams = listOf("Holy Cross", "Lehigh"), round = "Patriot League Championship - Final"))
        val theNightBefore = Instant.parse("2026-03-15T01:00:00Z")

        assertEquals(emptyList<ContentItem>(), listOf(oklahoma).withoutRoundsNotReached(theNightBefore, Espn(men, women)))
        assertEquals("one schedule is not enough", listOf(oklahoma), listOf(oklahoma).withoutRoundsNotReached(theNightBefore, Espn(men)))
    }

    @Test
    fun `a women's game filed as a men's stays`() = runTest {
        // marshall:allaccess-Archive-1519, and the day's games of the same tournament.
        val marshall = round("Marshall WBB vs South Alabama - Sun Belt Tournament", school = "Marshall University", sport = "mbball", opens = Instant.parse("2026-03-06T17:00:00Z"))
        val day = LocalDate(year = 2026, month = 3, day = 6)
        val men = EspnDay(MensBasketball, day) to listOf(EspnGame(teams = listOf("Texas State", "Southern Miss"), round = "Sun Belt Championship - 4th Round"))
        val women = EspnDay(WomensBasketball, day) to listOf(EspnGame(teams = listOf("Marshall", "South Alabama"), round = "Sun Belt Championship - 4th Round"))

        assertEquals(listOf(marshall), listOf(marshall).withoutRoundsNotReached(Instant.parse("2026-03-06T05:00:00Z"), Espn(men, women)))
    }

    @Test
    fun `a tournament is looked up a day ahead only`() = runTest {
        val round = round("Providence vs TBD - Big East Semifinal", school = "Providence College", sport = "mbball", opens = Instant.parse("2026-03-13T21:00:00Z"))
        val asked = listOf("2026-03-11T18:00:00Z", "2026-03-12T18:00:00Z").map { time ->
            Espn().also { espn -> listOf(round).withoutRoundsNotReached(Instant.parse(time), espn) }.asked
        }
        val friday = LocalDate(year = 2026, month = 3, day = 13)

        assertEquals(listOf(emptyList(), listOf(EspnDay(MensBasketball, friday), EspnDay(WomensBasketball, friday))), asked)
    }

    @Test
    fun `everything stays when ESPN gives no answer, or lists no game of the playoffs that day`() = runTest {
        val bowls = quarterfinals.first to listOf(EspnGame(teams = listOf("Oklahoma", "Wisconsin"), round = "Citrus Bowl"))

        for (espn in listOf(Espn(), Espn(quarterfinals.first to emptyList()), Espn(bowls))) assertEquals(ids(listed), ids(listed.withoutRoundsNotReached(now, espn)))
    }

    @Test
    fun `ESPN is asked about no other broadcast`() = runTest {
        val others = mapOf(
            "with a game record" to georgia,
            "a replay" to indiana.copy(isLive = false),
            "a show" to indiana.copy(title = "Indiana vs Georgia Pregame Show - CFP Quarterfinals"),
            "naming no opponent" to indiana.copy(title = "CFP Quarterfinals @ Peach Bowl"),
            "of a bowl" to indiana.copy(title = "Indiana vs Georgia - Peach Bowl"),
            "of another sport" to indiana.copy(contexts = listOf(ContentContext(sportGlobalShortname = "msoc"))),
            "of two sports" to indiana.copy(contexts = listOf("football", "msoc").map { sport -> ContentContext(sportGlobalShortname = sport) }),
            "of a school ESPN is not known to name" to indiana.copy(sources = indiana.sources.map { source -> source.copy(name = "Washburn University") }),
            "of no source" to indiana.copy(sources = emptyList()),
            "too far ahead" to indianaSemifinal,
            "open for days" to indiana.copy(expireDate = indiana.publishDate + 3.days),
        )
        for ((what, item) in others) {
            val espn = Espn(quarterfinals)
            assertEquals(what, listOf(item), listOf(item).withoutRoundsNotReached(now, espn))
            assertEquals(what, emptyList<EspnDay>(), espn.asked)
        }
    }

    @Test
    fun `a window over midnight is looked up on both its days`() = runTest {
        val late = iowa.copy(publishDate = Instant.parse("2027-01-02T04:00:00Z"), expireDate = Instant.parse("2027-01-02T12:00:00Z"))
        val nextDay = EspnDay(Fbs, LocalDate(year = 2027, month = 1, day = 2))
        val withoutIowa = listOf(EspnGame(teams = listOf("Georgia", "BYU"), round = "College Football Playoff Quarterfinal"))

        assertEquals(listOf(late), listOf(late).withoutRoundsNotReached(now, Espn(quarterfinals.first to withoutIowa)))
        assertEquals(emptyList<ContentItem>(), listOf(late).withoutRoundsNotReached(now, Espn(quarterfinals.first to withoutIowa, nextDay to emptyList())))
    }

    @Test
    fun `a school goes by ESPN's name for it`() {
        assertEquals(listOf("Indiana", "Eastern Michigan", "North Dakota State", "Ole Miss", "Miami (OH)", null), listOf("Indiana", "Eastern Michigan", "North Dakota State", "Mississippi", "Miami University (OH)", "Washburn").map(::espnName))
    }

    private fun ids(items: List<ContentItem>) = items.map(ContentItem::contentUid)

    /** [title], of [school] and [sport], open for five hours from [opens], as [indiana] otherwise. */
    private fun round(title: String, school: String, sport: String, opens: Instant) = indiana.copy(
        title = title,
        publishDate = opens,
        expireDate = opens + 5.hours,
        contexts = listOf(ContentContext(sportGlobalShortname = sport)),
        sources = indiana.sources.map { source -> source.copy(name = school) },
    )

    /** ESPN's schedule of the days it was read on at [now], and the days asked for. */
    private class Espn(vararg saved: Pair<EspnDay, List<EspnGame>?>) : EspnDays {
        val asked = mutableListOf<EspnDay>()
        private val saved = saved.toMap()

        override suspend fun games(day: EspnDay): List<EspnGame>? {
            asked += day
            return saved[day]
        }
    }
}
