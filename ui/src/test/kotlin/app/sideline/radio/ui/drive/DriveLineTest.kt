package app.sideline.radio.ui.drive

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.rowAt
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.ui.theme.Sideline
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** The line under a drive row's names. */
class DriveLineTest {

    private val zone = TimeZone.of("America/Chicago")

    // At 18:40 Rhode Island v Providence is on air, Oklahoma v Michigan is in its pregame and Georgia Southern's is over.
    private val rows = onAir(
        JSON.decodeFromString<List<ContentItem>>(checkNotNull(javaClass.getResource("/content-live-linked.json")).readText()).map { it.rowAt(Instant.parse("2026-12-05T18:40:00Z")) },
        starred = emptySet(),
        zone,
    ).others

    @Test
    fun `where the game is comes first`() {
        val (onAir, pregame, final) = rows
        val scored = onAir.copy(row = onAir.row.copy(gameScore = GameScore("31", "36", ScoreState.Current("9:55 - 2nd"))))

        assertTrue(line(scored).startsWith("9:55 - 2nd · "))
        assertTrue(line(pregame).startsWith("Pregame · "))
        assertTrue(line(final).startsWith("Final · "))
        // With no score from the feed, a game on air has nothing to say before its sport.
        assertEquals(line(scored).removePrefix("9:55 - 2nd · "), line(onAir))
    }

    private fun line(row: DriveRow): String = driveLine(row, Sideline.colors.onAir, zone).text
}
