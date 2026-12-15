package app.sideline.radio.data

import app.sideline.radio.data.api.ContentItem
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** When a row next reads otherwise with time alone, which the widget redraws at and Live makes its rows again at. */
class NextChangeTest {

    private val liveTwo: List<ContentItem> = items("content-live-two.json")
    private val liberty = liveTwo[0] // opens 2026-12-04T21:30Z, game at 23:00Z, ends 2026-12-05T06:00Z
    private val iowa = liveTwo[1] // 2026-12-04T22:45Z to 2026-12-05T04:45Z, no game start
    private val drexel = items("content-live-pregame.json")[0] // opens 2026-12-05T14:00Z, game at 19:00Z, ends 23:00Z

    // From the same answer: Minnesota's volleyball game on 2026-12-05, its time "tbd", and its hockey game that evening.
    private val tbd: List<ContentItem> = items("content-live-tbd.json")
    private val volleyball = tbd[0] // opens 2026-12-06T00:00Z, ends 03:00Z
    private val afternoon = Instant.parse("2026-12-05T20:00:00Z")
    private val chicago = TimeZone.of("America/Chicago")

    @Test
    fun `a broadcast with a game start changes when it opens, again when its game starts, then at its end`() {
        assertEquals(Instant.parse("2026-12-05T14:00:00Z"), next(listOf(drexel), Instant.parse("2026-12-05T13:00:00Z")))
        assertEquals(Instant.parse("2026-12-05T19:00:00Z"), next(listOf(drexel), Instant.parse("2026-12-05T14:00:00Z")))
        assertEquals(Instant.parse("2026-12-05T23:00:00Z"), next(listOf(drexel), Instant.parse("2026-12-05T19:00:00Z")))
    }

    @Test
    fun `a broadcast that ends before its game starts changes at its end, then when its game starts`() {
        // As the Bowling Green item in the same capture: scheduled to end a minute after it opens.
        val cut = drexel.copy(expireDate = Instant.parse("2026-12-05T14:01:00Z"))

        assertEquals(Instant.parse("2026-12-05T14:01:00Z"), next(listOf(cut), Instant.parse("2026-12-05T14:00:00Z")))
        assertEquals(Instant.parse("2026-12-05T19:00:00Z"), next(listOf(cut), Instant.parse("2026-12-05T14:01:00Z")))
    }

    @Test
    fun `the soonest change of any row counts, and with everything on air that is the first end`() {
        assertEquals(Instant.parse("2026-12-04T22:45:00Z"), next(listOf(liberty, iowa), Instant.parse("2026-12-04T22:00:00Z")))
        assertEquals(Instant.parse("2026-12-05T04:45:00Z"), next(listOf(liberty, iowa), Instant.parse("2026-12-04T23:00:00Z")))
    }

    @Test
    fun `a game whose time is to be decided changes when it opens, as it becomes playable, then at its end`() {
        val opening = checkNotNull(next(listOf(volleyball), afternoon, chicago))
        assertEquals(volleyball.publishDate, opening)
        // Its row reads "Time TBD" either side of the opening, so the next change is its end.
        assertEquals(Instant.parse("2026-12-06T03:00:00Z"), next(listOf(volleyball), opening, chicago))
        // Beside it, the hockey broadcast opens later.
        assertEquals(volleyball.publishDate, next(tbd, afternoon, chicago))
    }

    @Test
    fun `an all day game changes when it opens, then at its end`() {
        // Oklahoma State's all day wrestling opens 2026-12-06T09:00Z and ends 10:00Z; its basketball opens 20:30Z.
        val allDay = items("content-upcoming-all-day.json")

        val opening = checkNotNull(next(allDay, Instant.parse("2026-12-06T06:00:00Z"), chicago))
        assertEquals(allDay[0].publishDate, opening)
        assertEquals(Instant.parse("2026-12-06T10:00:00Z"), next(allDay, opening, chicago))
    }

    @Test
    fun `a moment already past is not the next one`() {
        // At 22:30Z on the 5th Georgia Southern's broadcast (ended 07:00Z), Rhode Island's (20:30Z),
        // Providence's (22:00Z) and Oklahoma's Spanish call (22:15Z) have ended; the rest end at 23:00Z.
        val linked = items("content-live-linked.json")

        assertEquals(Instant.parse("2026-12-05T23:00:00Z"), next(linked, Instant.parse("2026-12-05T22:30:00Z")))
        // At 18:40Z, Michigan's and the Spanish call's windows open next, at 18:45Z.
        assertEquals(Instant.parse("2026-12-05T18:45:00Z"), next(linked, Instant.parse("2026-12-05T18:40:00Z")))
    }

    @Test
    fun `nothing that changes with time, no next change`() {
        // After Liberty's game has started at 23:00, with no end.
        assertNull(next(listOf(liberty.copy(expireDate = null)), Instant.parse("2026-12-04T23:00:00Z")))
        assertNull(next(emptyList(), afternoon))
        // Everything ended.
        assertNull(next(listOf(liberty, iowa), Instant.parse("2026-12-05T07:00:00Z")))
    }

    private fun next(items: List<ContentItem>, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Instant? = items.map { it.rowAt(now, zone) }.nextChangeAfter(now)

    private fun items(name: String): List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/$name")).readText())
}
