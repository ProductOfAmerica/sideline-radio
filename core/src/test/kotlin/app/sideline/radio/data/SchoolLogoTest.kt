package app.sideline.radio.data

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Source
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

/** Purdue's logo as Iowa State's site serves it, on Iowa State's call of their game. */
private const val PURDUE_ON_IOWA_STATE = "https://cyclones.com/services/logo_handler.ashx?image_path=/images/logos/purdue_200x200.png&thumb_prefix=rp_sched"

private val JSON = Json { ignoreUnknownKeys = true }

/** The logo of a school whose source has none, found by the school's id in what a screen already holds (schoolLogo). */
class SchoolLogoTest {

    // Today's list saved on 2026-12-05, in the API's order: Louisville's and Michigan's calls of their game,
    // each carrying the other school's logo from its own site; two broadcasts of Purdue's stream, whose
    // source has no logo (school id 76) and which carry no game record; Iowa State's call of Iowa State v
    // Purdue, whose opponent is Purdue under id 76, with a logo.
    private val day = items("content-live-purdue.json")
    private val louisville = day[0]
    private val michigan = day[1]
    private val purdueTournament = day[2]
    private val purdueAtIowaState = day[3]
    private val iowaState = day[4]

    // The week after 2026-12-05, from its saved answer: Stanford's stream (4281, no logo, and no game in the
    // week names it), Missouri's stream (83, no logo) v Kansas, Kansas's call of that game (opponent
    // Missouri, 83, with a logo), and Tulsa at Missouri State (260), another school with "Missouri" in its name.
    private val week = items("content-upcoming-missouri.json")
    private val stanford = week[0]
    private val missouri = week[1]
    private val kansas = week[2]
    private val tulsa = week[3]

    private val saved = Instant.parse("2026-12-05T00:22:00Z")

    @Test
    fun `a broadcast whose source has no logo shows its school's from a game in the same list`() {
        val rows = day.rowsAt(saved).associateBy { it.id }

        for (purdue in listOf(purdueTournament, purdueAtIowaState)) {
            val row = rows.getValue(purdue.contentUid)
            assertEquals(PURDUE_ON_IOWA_STATE, row.home.logoUrl)
            // Its star's school too, which the game sheet draws.
            assertEquals(PURDUE_ON_IOWA_STATE, row.school?.logoUrl)
        }
        assertEquals(PURDUE_ON_IOWA_STATE, rows.getValue(iowaState.contentUid).away?.logoUrl)
    }

    @Test
    fun `a source's own logo stays, though another school's game carries a copy from its own site`() {
        val rows = day.rowsAt(saved).associateBy { it.id }

        assertEquals("https://clients.sidearmsports.com/sidearm_files/logos/acc/Louisville_2026.png", rows.getValue(louisville.contentUid).home.logoUrl)
        assertEquals("https://clients.sidearmsports.com/sidearm_files/logos/big_ten/michigan_logo_200x200.png", rows.getValue(michigan.contentUid).home.logoUrl)
    }

    @Test
    fun `a list that holds no game of the school leaves the badge empty, as does a broadcast alone`() {
        assertNull(purdueAtIowaState.rowAt(saved).home.logoUrl)
        assertEquals(listOf(null, null), listOf(purdueTournament, purdueAtIowaState).rowsAt(saved).map { it.home.logoUrl })
        // Stanford's stream: no game in the whole week names its school.
        assertNull(week.rowsAt(saved).single { it.id == stanford.contentUid }.home.logoUrl)
    }

    @Test
    fun `a logo is found by the school's id, never by a name`() {
        fun logoOf(items: List<ContentItem>) = items.rowsAt(saved).single { it.id == missouri.contentUid }.home.logoUrl

        // Missouri State (260) is another school, though its name holds "Missouri".
        assertNull(logoOf(listOf(missouri, tulsa)))
        assertEquals("https://kuathletics.com/services/logo_handler.ashx?image_path=/images/logos/mizzou.png&thumb_prefix=rp_sched", logoOf(listOf(missouri, tulsa, kansas)))
        // And not from another school's game in another list.
        assertNull(logoOf(listOf(missouri) + day))
    }

    @Test
    fun `a school list entry finds its school's logo the same way, in what it is given`() {
        val purdue = purdueAtIowaState.sources.single()

        assertEquals(PURDUE_ON_IOWA_STATE, purdue.toSchool(held = day).logoUrl)
        assertNull(purdue.toSchool().logoUrl)
        // Stanford as the school list sends it: its logo is "https://", and no game names it.
        val stanfordEntry = JSON.decodeFromString<List<Source>>(fixture("sources-four.json")).single { it.sourceUid == stanford.sources.single().sourceUid }
        assertNull(stanfordEntry.toSchool(held = week + day).logoUrl)
    }

    private fun items(name: String): List<ContentItem> = JSON.decodeFromString(fixture(name))

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()
}
