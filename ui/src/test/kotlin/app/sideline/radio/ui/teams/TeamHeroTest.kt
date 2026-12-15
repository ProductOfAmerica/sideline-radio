package app.sideline.radio.ui.teams

import androidx.compose.ui.unit.dp
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.byStatus
import app.sideline.radio.data.rowAt
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.ui.components.HeroBadge
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** What a team page's hero offers and how much of the first screen it takes. */
class TeamHeroTest {

    private val zone = TimeZone.of("America/New_York")

    // Saved at 06:22Z on 5 December: Gonzaga's game final, North Dakota State's on air, Arkansas's opening at 20:30Z.
    private val finals = items("content-live-final.json")
    private val savedAt = Instant.parse("2026-12-05T06:22:19Z")

    // Drexel v La Salle opens at 14:00Z, its game at 19:00Z.
    private val drexel = items("content-live-pregame.json")[0]

    @Test
    fun `the hero plays the first broadcast on air, with a green LIVE badge`() {
        val lists = finals.map { it.rowAt(savedAt) }.byStatus(zone)
        assertTrue("one on air, one final, one later", lists.onAir.size == 1 && lists.finished.size == 1 && lists.later.size == 1)

        val featured = featuredRow(lists)

        assertEquals(lists.onAir.single(), featured)
        assertEquals(HeroBadge("LIVE", onAir = true), heroBadge(checkNotNull(featured)))
    }

    @Test
    fun `a game on air keeps LIVE, without the green while its score is held behind live or only as of a past moment, as its row`() {
        val onAir = finals.map { it.rowAt(savedAt) }.byStatus(zone).onAir.single()
        fun scored(state: ScoreState) = onAir.copy(gameScore = GameScore(home = "41", away = "38", state = state))

        assertEquals(HeroBadge("LIVE", onAir = true), heroBadge(scored(ScoreState.Current("9:55 - 2nd"))))
        assertEquals(HeroBadge("LIVE", onAir = false), heroBadge(scored(ScoreState.Held("9:55 - 2nd"))))
        assertEquals(HeroBadge("LIVE", onAir = false), heroBadge(scored(ScoreState.AsOf(savedAt.minus(60.seconds)))))
    }

    @Test
    fun `with nothing on air, a broadcast open before its game is played, and one not open yet is not`() {
        val pregame = drexel.rowAt(Instant.parse("2026-12-05T15:00:00Z"))
        val notOpen = drexel.rowAt(Instant.parse("2026-12-05T13:00:00Z"))
        assertTrue(pregame.status is BroadcastStatus.Pregame)
        assertTrue(notOpen.status is BroadcastStatus.StartsAt)

        assertEquals(pregame, featuredRow(listOf(pregame).byStatus(zone)))
        assertEquals(HeroBadge("PREGAME", onAir = true), heroBadge(pregame))
        assertNull(featuredRow(listOf(notOpen).byStatus(zone)))
        // A finished game's broadcast may still play, but nothing is on air: no disc.
        assertNull(featuredRow(finals.map { it.rowAt(savedAt) }.filter { it.status is BroadcastStatus.Final }.byStatus(zone)))
    }

    @Test
    fun `the logo disc keeps its size with room and gives way first on a short screen, down to a floor`() {
        // The Galaxy A16's viewport with the mini player and the bar: 2340 px at 2.8125 px per dp, less the status
        // bar's 100 px and the 473 px from the mini player's top edge down (a screenshot of 2026-12-12), is about 628 dp.
        assertEquals(96.dp, heroLogoDisc(628.dp, fontScale = 1f, hasCard = true))
        assertEquals(96.dp, heroLogoDisc(628.dp, fontScale = 1.3f, hasCard = true))
        // Between: what is left of the viewport.
        assertEquals(70.dp, heroLogoDisc(529.dp, fontScale = 1f, hasCard = true))
        assertEquals(56.dp, heroLogoDisc(300.dp, fontScale = 1f, hasCard = true))
        assertEquals(96.dp, heroLogoDisc(400.dp, fontScale = 1f, hasCard = false))
    }

    private fun items(name: String): List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/$name")).readText())
}
