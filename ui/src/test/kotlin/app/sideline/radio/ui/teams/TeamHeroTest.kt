package app.sideline.radio.ui.teams

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.byStatus
import app.sideline.radio.data.rowAt
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** What a team page's header offers to play, and what the lists under it leave out. */
class TeamHeroTest {

    private val zone = TimeZone.of("America/New_York")

    // Saved at 06:22Z on 5 December: Gonzaga's game final, North Dakota State's on air, Arkansas's opening at 20:30Z.
    private val finals = items("content-live-final.json")
    private val savedAt = Instant.parse("2026-12-05T06:22:19Z")

    // Drexel v La Salle opens at 14:00Z, its game at 19:00Z.
    private val drexel = items("content-live-pregame.json")[0]

    @Test
    fun `the header plays the first broadcast on air`() {
        val lists = finals.map { it.rowAt(savedAt) }.byStatus(zone)
        assertTrue("one on air, one final, one later", lists.onAir.size == 1 && lists.finished.size == 1 && lists.later.size == 1)

        val featured = featuredRow(lists)

        assertEquals(lists.onAir.single(), featured)
    }

    @Test
    fun `with nothing on air, a broadcast open before its game is played, and one not open yet is not`() {
        val pregame = drexel.rowAt(Instant.parse("2026-12-05T15:00:00Z"))
        val notOpen = drexel.rowAt(Instant.parse("2026-12-05T13:00:00Z"))
        assertTrue(pregame.status is BroadcastStatus.Pregame)
        assertTrue(notOpen.status is BroadcastStatus.StartsAt)

        assertEquals(pregame, featuredRow(listOf(pregame).byStatus(zone)))
        assertNull(featuredRow(listOf(notOpen).byStatus(zone)))
        // A finished game's broadcast may still play, but nothing is on air: no disc.
        assertNull(featuredRow(finals.map { it.rowAt(savedAt) }.filter { it.status is BroadcastStatus.Final }.byStatus(zone)))
    }

    @Test
    fun `the featured game is listed under the header no more, and only it leaves`() {
        val lists = finals.map { it.rowAt(savedAt) }.byStatus(zone)
        val featured = checkNotNull(featuredRow(lists))

        val under = withoutFeatured(lists, featured)

        assertEquals(emptyList<String>(), under.onAir.map { it.id })
        assertEquals(lists.later, under.later)
        assertEquals(lists.finished, under.finished)
        assertEquals(lists, withoutFeatured(lists, featured = null))
    }

    @Test
    fun `a featured pregame leaves the later list, and the games after it stay`() {
        val pregame = drexel.rowAt(Instant.parse("2026-12-05T15:00:00Z"))
        val after = finals.map { it.rowAt(savedAt) }.first { it.status is BroadcastStatus.StartsAt }
        val lists = listOf(pregame, after).byStatus(zone)

        assertEquals(listOf(after.id), withoutFeatured(lists, featuredRow(lists)).later.map { it.id })
    }

    @Test
    fun `a featured show has no lockup, so its row stays in the lists`() {
        val show = drexel.rowAt(Instant.parse("2026-12-05T15:00:00Z")).copy(away = null)
        val lists = listOf(show).byStatus(zone)
        assertEquals(show, featuredRow(lists))

        assertEquals(lists, withoutFeatured(lists, show))
    }

    private fun items(name: String): List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/$name")).readText())
}
