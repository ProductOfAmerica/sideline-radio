package app.sideline.radio.data

import app.sideline.radio.data.api.ContentItem
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** Which broadcast stands for a game one school calls in English and in Spanish. */
class SecondLanguageCallTest {

    // Saved 2026-12-05 (90 days back), in the API's order: Tennessee's Spanish call of its home game
    // against Furman, archived six minutes after its English call and so listed first.
    private val furman = items("content-replays-spanish.json")
    private val tennessee = "oas-1320"
    private val englishCall = "utennessee:allaccess-Archive-25354"

    private val saved = Instant.parse("2026-12-06T03:34:00Z")

    @Test
    fun `a school's English call stands for its game though its Spanish call is listed first`() {
        val rows = furman.map { it.rowAt(saved) }

        assertEquals(listOf("Tennessee vs Furman - Spanish", "Tennessee vs Furman"), rows.map { it.title })
        assertEquals(listOf(englishCall), rows.linkedAsRows(emptySet()).map { it.id })
        assertEquals(listOf(englishCall), rows.linkedAsRows(setOf(tennessee)).map { it.id })
    }

    @Test
    fun `the Spanish call stays one of the row's crews, named by its title`() {
        val row = furman.map { it.rowAt(saved) }.linkedAsRows(emptySet()).single()

        assertEquals("Tennessee vs Furman", row.crew)
        assertEquals(listOf("Tennessee vs Furman - Spanish"), row.crews.map { it.label })
    }

    @Test
    fun `on Live too a starred school's English call stands for its game, whatever the order`() {
        // Saved 2026-12-05: Oklahoma v Michigan at a neutral site, Oklahoma's English and Spanish calls
        // and Michigan's, here in the reverse of the API's order so that the Spanish call comes first.
        val beforeTipOff = Instant.parse("2026-12-05T18:40:00Z")
        val reversed = items("content-live-linked.json").reversed().map { it.rowAt(beforeTipOff) }
        val oklahoma = "oas-1680"

        val game = { starred: Set<String> -> reversed.linkedAsRows(starred).single { row -> row.home.name == "Oklahoma" || row.home.name == "Michigan" } }

        assertEquals("oklahoma:allaccess-Live-2617", game(setOf(oklahoma)).id)
        // With no school starred, the first listed that is not a second-language call.
        assertEquals("umichigan:allaccess-Live-2931", game(emptySet()).id)
    }

    private fun items(name: String): List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/$name")).readText())
}
