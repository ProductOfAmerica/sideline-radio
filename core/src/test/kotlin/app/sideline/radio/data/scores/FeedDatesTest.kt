package app.sideline.radio.data.scores

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** The dates a scoreboard event is written with. */
class FeedDatesTest {

    @Test
    fun `a date with no seconds reads, as the scoreboard topic writes it`() {
        assertEquals(Instant.parse("2026-12-12T17:00:00Z"), startOf("2026-12-12T17:00Z"))
    }

    @Test
    fun `a date with seconds and fractions reads too`() {
        assertEquals(Instant.parse("2026-12-12T17:00:30Z"), startOf("2026-12-12T17:00:30Z"))
        assertEquals(Instant.parse("2026-12-12T17:00:30.500Z"), startOf("2026-12-12T17:00:30.500Z"))
    }

    @Test
    fun `a date that is not one makes the feed unreadable`() {
        assertTrue(feedOf("sometime").read() is EventsRead.Unreadable)
    }

    private fun feedOf(date: String): Feed {
        val event = Json.parseToJsonElement(
            """{"uid":"s:1","date":"$date","status":{"type":{"state":"pre","completed":false,"shortDetail":"12/12 - 5:00 PM EST"}},""" +
                """"competitions":[{"competitors":[{"team":{"id":"1","location":"A","shortDisplayName":"A","abbreviation":"A"},"score":"0"}]}]}""",
        ) as JsonObject
        return Feed(mapOf("s:1" to event))
    }

    private fun startOf(date: String): Instant = ((feedOf(date).read() as EventsRead.Read).events.single()).start
}
