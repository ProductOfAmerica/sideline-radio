package app.sideline.radio.ui.teams

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.byStatus
import app.sideline.radio.data.rowAt
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** What a team page's status line says of today's broadcasts. */
class TeamStatusTest {

    private val zone = TimeZone.of("America/New_York")

    // Drexel v La Salle opens at 14:00Z, its game at 19:00Z.
    private val drexel = JSON.decodeFromString<List<ContentItem>>(checkNotNull(javaClass.getResource("/content-live-pregame.json")).readText())[0]

    @Test
    fun `a pregame is on the air, and a broadcast not open yet is later today`() {
        assertEquals(StatusText("On air later today", live = false), statusAt("2026-12-05T13:00:00Z"))
        assertEquals(StatusText("Pregame on air", live = true), statusAt("2026-12-05T15:00:00Z"))
        assertEquals(StatusText("On air now", live = true), statusAt("2026-12-05T19:30:00Z"))
    }

    @Test
    fun `with nothing today it says so`() {
        assertEquals(StatusText("Nothing on air today", live = false), statusOf(emptyList<ContentItem>().map { it.rowAt(Instant.parse("2026-12-05T15:00:00Z")) }.byStatus(zone)))
    }

    private fun statusAt(time: String): StatusText = statusOf(listOf(drexel.rowAt(Instant.parse(time))).byStatus(zone))
}
