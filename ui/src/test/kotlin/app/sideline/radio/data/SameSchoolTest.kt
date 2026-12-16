package app.sideline.radio.data

import app.sideline.radio.core.stateAt
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.scores.Board
import app.sideline.radio.lists.SavedOn
import app.sideline.radio.lists.WidgetContent
import app.sideline.radio.lists.directory
import app.sideline.radio.lists.schoolResults
import app.sideline.radio.lists.widgetContent
import app.sideline.radio.reminders.reminders
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.ShownAs
import app.sideline.radio.ui.drive.onAir
import app.sideline.radio.ui.live.todayAt
import app.sideline.radio.ui.teams.ChipReplays
import app.sideline.radio.ui.teams.SchoolPage
import app.sideline.radio.ui.teams.schoolPage
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

private const val SC_OLD = "oas-1513"
private const val SC = "oas-2245"
private const val KU_OLD = "oas-2053"
private const val KU = "oas-2566"
private const val TENNESSEE = "oas-1320"
private const val SEC_NETWORK = "oas-2052"
private const val NATIONAL = "oas-2058"
private const val SC_GAME = "unisouthcarolinastream:allaccess-Live-769"
private const val GEORGIA_SHOW = "ugeorgia:allaccess-Live-5176"

private val JSON = Json { ignoreUnknownKeys = true }

/** Entries of the school list that share a school id are one school: one row, one star, and the stars' one rule. */
class SameSchoolTest {

    private val chicago = TimeZone.of("America/Chicago")

    // The school list of 2026-12-05, trimmed: Tennessee, South Carolina's two entries (school id 178), a national
    // show, Kansas's two entries (81), and the SEC's network, which has no school id.
    private val sources: List<Source> = JSON.decodeFromString(fixture("sources-same-school.json"))
    private val sameSchool = sameSchool(sources)

    // Georgia's show (15:00 to 17:00Z on 6 December) and South Carolina's game against UT Martin, carried by
    // oas-2245 (16:30 to 21:30Z), as the week saved on 2026-12-05 lists them; then the one broadcast oas-1513
    // carries at all, a replay of 2018 (asked for on 2026-12-06).
    private val items: List<ContentItem> = JSON.decodeFromString(fixture("content-same-school.json"))
    private val day = items.take(2)
    private val oldReplay = items[2]
    private val bothOnAir = Instant.parse("2026-12-06T16:45:00Z")

    @Test
    fun `entries that share a school id are one school, and every other entry is one of its own`() {
        assertEquals(setOf(SC_OLD, SC), sameSchool.of(SC_OLD))
        assertEquals(setOf(SC_OLD, SC), sameSchool.of(SC))
        assertEquals(setOf(KU_OLD, KU), sameSchool.of(KU_OLD))
        assertEquals(setOf(TENNESSEE), sameSchool.of(TENNESSEE))
        assertEquals(setOf(SEC_NETWORK), sameSchool.of(SEC_NETWORK))
        assertEquals(setOf(NATIONAL), sameSchool.of(NATIONAL))
        // Before this device has a school list.
        assertEquals(setOf(SC_OLD), SameSchool.Unknown.of(SC_OLD))
    }

    @Test
    fun `no school id, a zero one, or a national show never makes one school`() {
        // None of these is in the list of 2026-12-05: its one entry with no id is the SEC's network, none has
        // zero, and no national show shares an id. Made from its entries to hold the owner's rule.
        val sec = sources.single { it.sourceUid == SEC_NETWORK }
        val tennessee = sources.single { it.sourceUid == TENNESSEE }
        val national = sources.single { it.sourceUid == NATIONAL }
        val twins = sameSchool(
            sources + sec.copy(sourceUid = "no-id") +
                tennessee.copy(sourceUid = "zero-a", globalSchoolId = 0) + tennessee.copy(sourceUid = "zero-b", globalSchoolId = 0) +
                national.copy(sourceUid = "national-178", globalSchoolId = 178),
        )

        assertEquals(setOf(SEC_NETWORK), twins.of(SEC_NETWORK))
        assertEquals(setOf("no-id"), twins.of("no-id"))
        assertEquals(setOf("zero-a"), twins.of("zero-a"))
        assertEquals(setOf("national-178"), twins.of("national-178"))
        assertEquals(setOf(SC_OLD, SC), twins.of(SC))
    }

    @Test
    fun `Search lists one row per school, named by the entry that lists the most sports`() {
        assertEquals(listOf(TENNESSEE, SC_OLD, NATIONAL, KU, SEC_NETWORK), oneEntryPerSchool(sources).map { it.sourceUid })

        val directory = directory(sources, starred = emptySet())
        assertEquals(listOf("Kansas", "South Carolina", "Southeastern Conference Streaming", "Tennessee"), directory.others.map { it.name })
        assertEquals(listOf("https://clients.sidearmsports.com/sidearm_files/logos/sec/south_carolina.png"), directory.others.filter { it.id == SC_OLD }.map { it.logoUrl })
        assertEquals(listOf(SC_OLD), schoolResults(sources, "south carolina", emptySet()).map { it.id })
    }

    @Test
    fun `a school's page shows the sports of all its entries, the kept entry's first`() {
        assertEquals(listOf("Football"), schoolSports(sources, sameSchool.of(SC)).map { it.label })
        assertEquals(
            listOf("Baseball", "Football", "Men's basketball", "Women's basketball", "Women's volleyball"),
            schoolSports(sources, sameSchool.of(KU_OLD)).map { it.label },
        )
    }

    @Test
    fun `a star writes every entry of the school, and an unstar removes every one`() {
        assertEquals(setOf(SC_OLD, SC), toggledStar(emptySet(), SC, sameSchool))
        assertEquals(emptySet<String>(), toggledStar(setOf(SC_OLD, SC), SC_OLD, sameSchool))
        // A star from the build before this one holds one entry; either row's star takes it away.
        assertEquals(setOf(TENNESSEE), toggledStar(setOf(SC_OLD, TENNESSEE), SC, sameSchool))
        assertEquals(setOf(TENNESSEE), toggledStar(setOf(SC_OLD, TENNESSEE), SC_OLD, sameSchool))
        assertEquals(setOf(TENNESSEE), toggledStar(emptySet(), TENNESSEE, sameSchool))
    }

    @Test
    fun `a star stored on the old entry stars the school's games, wherever the starred teams count`() {
        val stored = setOf(SC_OLD)
        val starred = starredSources(stored, sameSchool)
        val rows = day.rowsAt(bothOnAir, chicago)
        assertEquals(setOf(SC_OLD, SC), starred)

        // Live's My teams, and the star on the row, which reads "Remove South Carolina from my teams".
        val live = todayAt(bothOnAir, day, chicago, starred)
        assertEquals(listOf(SC_GAME), live.mine.map { it.id })
        assertEquals(listOf(GEORGIA_SHOW), live.onAir.map { it.id })
        val school = checkNotNull(live.mine.single().school)
        assertTrue(school.id in starred)
        assertEquals("South Carolina", school.name)
        // The stored id alone, as before this change: the game was not under My teams.
        assertEquals(emptyList<String>(), todayAt(bothOnAir, day, chicago, stored).mine.map { it.id })

        // The widget lists it first, and drive mode under My teams.
        assertEquals(listOf(SC_GAME, GEORGIA_SHOW), (widgetContent(day.facts(), SavedOn.Today, ShownAs(starred, scores = true, Board()), bothOnAir, chicago) as WidgetContent.Rows).rows.map { it.id })
        assertEquals(listOf(SC_GAME), onAir(rows, starred, chicago).mine.map { it.row.id })

        // Its reminder, ten minutes before it opens, the stored entry carrying nothing.
        val morning = Instant.parse("2026-12-06T12:00:00Z")
        assertEquals(listOf(SC_GAME to Instant.parse("2026-12-06T16:20:00Z")), reminders(day, starred, morning, chicago, undelivered = emptySet()).map { it.contentUid to it.at })

        // Search's row and the school page's star.
        assertEquals(listOf(SC_OLD), directory(sources, starred).mine.map { it.id })
        assertFalse(directory(sources, starred).others.any { it.id in sameSchool.of(SC) })
        assertTrue((schoolPage(SC_OLD, Load.Loading, ChipReplays(chip = null, Load.Loading), stateAt(bothOnAir, starred, zone = chicago)) as SchoolPage.Shown).favorite)
    }

    @Test
    fun `a star stored on the entry with today's games stars the old entry's replay too`() {
        val starred = starredSources(setOf(SC), sameSchool)

        val school = checkNotNull(listOf(oldReplay).rowsAt(bothOnAir, chicago).linkedAsRows(starred).single().school)

        assertEquals(SC_OLD, school.id)
        assertTrue(school.id in starred)
    }

    @Test
    fun `a linked game shows the starred school's crew, starred on its other entry`() {
        // Kansas at UConn on 13 December, linked: UConn is at home, so its crew stands for the game unless
        // Kansas is starred, here by its entry that carries no broadcast.
        val (kansas, uconn) = JSON.decodeFromString<List<ContentItem>>(fixture("content-upcoming-kansas-uconn.json"))
        val rows = listOf(uconn, kansas).rowsAt(Instant.parse("2026-12-12T12:00:00Z"), chicago)

        assertEquals(listOf(uconn.contentUid), rows.linkedAsRows(emptySet()).map { it.id })
        assertEquals(listOf(kansas.contentUid), rows.linkedAsRows(starredSources(setOf(KU_OLD), sameSchool)).map { it.id })
    }

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()
}
