package app.sideline.radio.ui.drive

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.rowAt
import app.sideline.radio.playback.loaded
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** What drive mode lists from today's live list. */
class DriveListTest {

    // Saved 2026-12-05, in the API's order: Georgia Southern's final, Rhode Island v Providence
    // (linked, at Rhode Island, both on air from 17:00), Oklahoma v Michigan at a neutral site (three
    // linked: Oklahoma opens 18:30, Michigan and Oklahoma's Spanish call 18:45, the game is at 19:00),
    // and Bradley's women's basketball, opening 19:20.
    private val linked: List<ContentItem> =
        JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-linked.json")).readText())
    private val georgiaSouthern = linked[0].contentUid
    private val rhodeIsland = linked[1].contentUid
    private val providence = linked[2].contentUid
    private val oklahoma = linked[3].contentUid
    private val michigan = linked[4].contentUid

    private val beforeMichiganOpens = Instant.parse("2026-12-05T18:40:00Z")
    private val allOpen = Instant.parse("2026-12-05T18:50:00Z")

    @Test
    fun `one row per linked game, on air, then pregame, then final, and nothing that has not opened`() {
        val shown = listed(beforeMichiganOpens, starred = emptySet())

        // Bradley and the two calls opening at 18:45 are left out.
        assertEquals(emptyList<String>() to listOf(rhodeIsland, oklahoma, georgiaSouthern), shown.ids())
        assertEquals(listOf(Airing.OnAir, Airing.Pregame, Airing.Final), shown.others.map { it.airing })
        assertEquals(shown.others.map { it.row.id }, shown.others.map { it.playable.id })
    }

    @Test
    fun `a starred school's open crew stands for its game under My teams`() {
        assertEquals(listOf(providence) to listOf(oklahoma, georgiaSouthern), listed(beforeMichiganOpens, setOf("oas-1499")).ids())
    }

    @Test
    fun `a game whose starred crew has not opened is listed under the crew that has, until it opens`() {
        assertEquals(emptyList<String>() to listOf(rhodeIsland, oklahoma, georgiaSouthern), listed(beforeMichiganOpens, setOf("oas-1344")).ids())
        assertEquals(listOf(michigan) to listOf(rhodeIsland, georgiaSouthern), listed(allOpen, setOf("oas-1344")).ids())
    }

    @Test
    fun `the game playing is left out, whichever of its crews plays`() {
        val shown = listed(allOpen, starred = emptySet())

        assertEquals(emptyList<String>() to listOf(rhodeIsland, oklahoma, georgiaSouthern), shown.ids())
        // Michigan's call is one of the crews of Oklahoma's row.
        assertEquals(emptyList<String>() to listOf(rhodeIsland, georgiaSouthern), shown.without(NowPlaying(loaded(michigan, isLive = true))).ids())
        assertEquals(emptyList<String>() to listOf(oklahoma, georgiaSouthern), shown.without(NowPlaying(loaded(providence, isLive = true))).ids())
        assertEquals(shown, shown.without(NowPlaying()))
    }

    private fun listed(now: Instant, starred: Set<String>) = onAir(linked.map { it.rowAt(now) }, starred, TimeZone.of("America/Chicago"))

    private fun OnAir.ids() = mine.map { it.row.id } to others.map { it.row.id }
}
