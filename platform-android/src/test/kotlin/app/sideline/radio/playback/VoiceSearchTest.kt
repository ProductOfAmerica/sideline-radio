package app.sideline.radio.playback

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Crew
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.facts
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.Board
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** Which broadcasts on air a voice request for a school plays, and in what order. */
class VoiceSearchTest {

    private val now = Instant.parse("2026-12-04T22:00:00Z")

    // Any broadcast will do: each test sets what it is about.
    private val row: Matchup = present(
        JSON.decodeFromString<List<ContentItem>>(checkNotNull(javaClass.getResource("/content-live-two.json")).readText()).first().facts(),
        now,
        TimeZone.UTC,
        Board(),
        scoresOn = false,
    )

    @Test
    fun `a countdown show linked to a game does not stand for it`() {
        val show = broadcast("show", carriesGame = false, linked = "game")
        val game = broadcast("game", linked = "show")

        assertEquals(listOf("game"), played(show, game))
    }

    @Test
    fun `the listener's team plays ahead of one listed first`() {
        assertEquals(listOf("theirs", "other"), played(broadcast("other"), broadcast("theirs"), starred = setOf("theirs")))
    }

    @Test
    fun `a game under way plays ahead of a pregame, a finished one comes last, and one not open is left out`() {
        val rows = arrayOf(
            broadcast("over", BroadcastStatus.Final(endsAt = null)),
            broadcast("pregame", BroadcastStatus.Pregame(time = now + 1.hours, endsAt = null)),
            broadcast("later", BroadcastStatus.StartsAt(time = now + 3.hours, opens = now + 2.hours, endsAt = null)),
            broadcast("live"),
        )

        assertEquals(listOf("live", "pregame", "over"), played(*rows))
    }

    /** A broadcast by the source [id], of the same game as the broadcast [linked] when given. */
    private fun broadcast(
        id: String,
        status: BroadcastStatus = BroadcastStatus.OnAir(endsAt = null),
        carriesGame: Boolean = true,
        linked: String? = null,
    ): Matchup = row.copy(
        id = id,
        sourceUids = listOf(id),
        status = status,
        streamUrl = "https://example.test/$id",
        carriesGame = carriesGame,
        crews = listOfNotNull(linked?.let { Crew(id = it, label = null, school = null, status = status, streamUrl = null) }),
    )

    private fun played(vararg rows: Matchup, starred: Set<String> = emptySet()): List<String> = onAirOf(rows.toList(), rows.flatMapTo(HashSet()) { it.sourceUids }, starred, now, TimeZone.UTC).map { it.id }
}
