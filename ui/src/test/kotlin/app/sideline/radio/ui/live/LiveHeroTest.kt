package app.sideline.radio.ui.live

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.rowAt
import app.sideline.radio.lists.liveRows
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** Which of the listener's games Live's hero shows, and how much of the first screen it takes. */
class LiveHeroTest {

    // Saved at 06:22Z on 5 December: Gonzaga's game final, North Dakota State's on air, Arkansas's broadcast (no
    // game in it) opening at 20:30Z.
    private val savedAt = Instant.parse("2026-12-05T06:22:19Z")
    private val final = items("content-live-final.json").map { it.rowAt(savedAt) }

    // Drexel v La Salle opens at 14:00Z, its game at 19:00Z: not open yet at 06:22Z.
    private val drexel = items("content-live-pregame.json")[0].rowAt(savedAt)
    private val rows = final + drexel
    private val chicago = TimeZone.of("America/Chicago")

    private val gonzaga = "oas-1503"
    private val northDakotaState = "oas-832"
    private val arkansas = "oas-2049"
    private val drexelUid = "oas-41"

    @Test
    fun `the hero is the listener's first game on air, else their next one today, else none`() {
        val onAir = final.single { it.sourceUids == listOf(northDakotaState) }
        assertTrue(onAir.status is BroadcastStatus.OnAir && drexel.status is BroadcastStatus.StartsAt)

        assertEquals(onAir, liveHero(rows.liveRows(setOf(northDakotaState, drexelUid), chicago).mine))
        assertEquals(drexel, liveHero(rows.liveRows(setOf(drexelUid, gonzaga), chicago).mine))
        // A finished game is not offered, nor a game of a team not starred.
        assertNull(liveHero(rows.liveRows(setOf(gonzaga), chicago).mine))
        assertNull(liveHero(rows.liveRows(emptySet(), chicago).mine))
    }

    @Test
    fun `a broadcast with no opponent has none to put on the card and gives way to the next game`() {
        val arkansasBroadcast = final.single { it.sourceUids == listOf(arkansas) }
        assertNull(arkansasBroadcast.away)
        val asShow = rows.map { row -> if (northDakotaState in row.sourceUids) row.copy(away = null) else row }

        assertNull(liveHero(rows.liveRows(setOf(arkansas), chicago).mine))
        assertEquals(drexel, liveHero(asShow.liveRows(setOf(northDakotaState, arkansas, drexelUid), chicago).mine))
        assertNull(liveHero(asShow.liveRows(setOf(northDakotaState), chicago).mine))
    }

    @Test
    fun `the team discs keep their size with room and give way on a short screen, down to a floor`() {
        assertDp(expected = 70.dp, actual = heroTeamDisc(600.dp, fontScale = 1f))
        assertDp(expected = 70.dp, actual = heroTeamDisc(600.dp, fontScale = 1.3f))
        // Between: what the rest leaves (327 dp, 49.85 of text and the first row's 24), less as the text grows.
        assertDp(expected = 59.15.dp, actual = heroTeamDisc(460.dp, fontScale = 1f))
        assertDp(expected = 49.3.dp, actual = heroTeamDisc(500.dp, fontScale = 2f))
        assertDp(expected = 36.dp, actual = heroTeamDisc(300.dp, fontScale = 1f))
    }

    @Test
    fun `a wide window draws the discs larger when it is tall, and as one line's when it is short`() {
        assertDp(expected = 70.dp, actual = HeroShape.Full.teamDisc(900.dp, fontScale = 1f))
        assertDp(expected = 88.dp, actual = HeroShape.Centred.teamDisc(900.dp, fontScale = 1f))
        assertDp(expected = 58.dp, actual = HeroShape.Line.teamDisc(300.dp, fontScale = 2f))
    }

    private fun assertDp(expected: Dp, actual: Dp) = assertEquals(expected.value, actual.value, 0.001f)

    private fun items(name: String): List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/$name")).readText())
}
