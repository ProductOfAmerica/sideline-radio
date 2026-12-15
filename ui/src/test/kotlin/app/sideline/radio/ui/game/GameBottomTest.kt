package app.sideline.radio.ui.game

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.rowAt
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.TimeZone
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** What the bottom of a game's sheet offers in each state of its broadcast, as spec frames 12 and 13 draw it. */
class GameBottomTest {

    // Start times are written in the listener's zone: here New York, where all of these are on 5 and 6 December.
    private val zone = TimeZone.getDefault()

    // Oklahoma's window opened at 18:30Z, Michigan's and the Spanish call open at 18:45Z, the game is at 19:00Z (2:00 pm in New York).
    private val linked = items("content-live-linked.json")
    private val oklahoma = linked[3]
    private val michigan = linked[4]
    private val beforeTipOff = Instant.parse("2026-12-05T18:40:00Z")

    // Drexel v La Salle opens at 14:00Z, the game at 19:00Z; Bowling Green's game has its time "tbd" and opens at 08:00Z.
    private val pregame = items("content-live-pregame.json")
    private val drexel = pregame[0]
    private val bowlingGreen = pregame[1]

    // Saved at 06:22Z on 5 December: Gonzaga's game final, North Dakota State's on air, Arkansas's opening at 20:30Z (3:30 pm).
    private val finals = items("content-live-final.json")
    private val savedAt = Instant.parse("2026-12-05T06:22:19Z")

    // Oklahoma State's wrestling on Sunday 6 December, all day, opening at 09:00Z.
    private val wrestling = items("content-upcoming-all-day.json")[0]

    @Before
    fun inNewYork() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
    }

    @After
    fun back() {
        TimeZone.setDefault(zone)
    }

    @Test
    fun `an open broadcast offers Listen with its crew, on air, before its game, final, or a replay`() {
        val pregameRow = oklahoma.rowAt(beforeTipOff)
        val onAir = finals[1].rowAt(savedAt)
        val final = finals[0].rowAt(savedAt)
        val replay = items("content-replays-two.json")[0].rowAt(savedAt)
        assertTrue(pregameRow.status is BroadcastStatus.Pregame)
        assertTrue(onAir.status is BroadcastStatus.OnAir)
        assertTrue(final.status is BroadcastStatus.Final)
        assertTrue(replay.status is BroadcastStatus.Replay)

        for (row in listOf(pregameRow, onAir, final, replay)) {
            val offer = listen(row.bottomFor(crew = null, savedAt))
            assertEquals(row.crew, offer.crew)
            assertEquals(row.id, offer.playable.id)
        }
        assertEquals("Oklahoma vs. Michigan", listen(pregameRow.bottomFor(crew = null, now = beforeTipOff)).crew)
    }

    @Test
    fun `a crew whose window has not opened says when the game starts, and offers Listen once it has opened`() {
        val row = oklahoma.rowAt(beforeTipOff)
        val michiganCrew = row.crews.single { it.id == michigan.contentUid }
        val opens = Instant.parse("2026-12-05T18:45:00Z")

        assertEquals(GameBottom.NotOpen("Starts at 2:00 pm", opens), row.bottomFor(michiganCrew, beforeTipOff))
        val offer = listen(row.bottomFor(michiganCrew, opens))
        assertEquals("Michigan crew", offer.crew)
        assertEquals(michigan.contentUid, offer.playable.id)
    }

    @Test
    fun `a crew nothing names offers Listen with no name, not the row's`() {
        val opens = Instant.parse("2026-12-05T18:45:00Z")
        // Michigan's call as an alternate with no title and no school.
        val unnamed = oklahoma.copy(alternates = oklahoma.alternates.map { if (it.contentUid == michigan.contentUid) it.copy(title = null, sources = emptyList()) else it })
        val row = unnamed.rowAt(opens)

        assertNull(listen(row.bottomFor(row.crews.single { it.id == michigan.contentUid }, opens)).crew)
    }

    @Test
    fun `a broadcast not open yet says when it starts in the words of a tap on its row, with the day when it is not today`() {
        val early = Instant.parse("2026-12-05T12:00:00Z")
        val drexelOpens = Instant.parse("2026-12-05T14:00:00Z")

        assertEquals(GameBottom.NotOpen("Starts at 2:00 pm", drexelOpens), drexel.rowAt(early).bottomFor(crew = null, now = early))
        assertEquals(GameBottom.NotOpen("Starts at 3:30 pm", Instant.parse("2026-12-05T20:30:00Z")), finals[2].rowAt(savedAt).bottomFor(crew = null, now = savedAt))
        // Listed the day before: the same start, with its weekday.
        val dayBefore = Instant.parse("2026-12-04T22:00:00Z")
        assertEquals(GameBottom.NotOpen("Starts Sat 2:00 pm", drexelOpens), drexel.rowAt(dayBefore).bottomFor(crew = null, now = dayBefore))
        // Listed before its window opened, and tapped after: it plays.
        assertEquals(drexel.contentUid, listen(drexel.rowAt(early).bottomFor(crew = null, now = drexelOpens)).playable.id)
    }

    @Test
    fun `a game with no clock time says Time TBD or All day until its window opens, then offers Listen`() {
        val night = Instant.parse("2026-12-05T07:00:00Z")
        val bowlingGreenOpens = Instant.parse("2026-12-05T08:00:00Z")
        assertEquals(GameBottom.NotOpen("Time TBD", bowlingGreenOpens), bowlingGreen.rowAt(night).bottomFor(crew = null, now = night))
        assertTrue(bowlingGreen.rowAt(bowlingGreenOpens).status is BroadcastStatus.UntimedOpen)
        listen(bowlingGreen.rowAt(bowlingGreenOpens).bottomFor(crew = null, now = bowlingGreenOpens))

        val wrestlingOpens = Instant.parse("2026-12-06T09:00:00Z")
        val saturday = Instant.parse("2026-12-05T20:00:00Z")
        val sunday = Instant.parse("2026-12-06T06:00:00Z")
        assertEquals(GameBottom.NotOpen("Sun All day", wrestlingOpens), wrestling.rowAt(saturday).bottomFor(crew = null, now = saturday))
        assertEquals(GameBottom.NotOpen("All day", wrestlingOpens), wrestling.rowAt(sunday).bottomFor(crew = null, now = sunday))
        listen(wrestling.rowAt(wrestlingOpens).bottomFor(crew = null, now = wrestlingOpens))
    }

    @Test
    fun `a broadcast that lists no stream offers nothing once open, and before that says when it starts`() {
        val silent: (ContentItem, Instant) -> Matchup = { item, now -> item.copy(playbackFormats = emptyMap()).rowAt(now) }
        val arkansasOpens = Instant.parse("2026-12-05T20:30:00Z")

        assertEquals(GameBottom.NoStream, silent(finals[1], savedAt).bottomFor(crew = null, now = savedAt))
        assertEquals(GameBottom.NoStream, silent(finals[0], savedAt).bottomFor(crew = null, now = savedAt))
        assertEquals(GameBottom.NotOpen("Starts at 3:30 pm", arkansasOpens), silent(finals[2], savedAt).bottomFor(crew = null, now = savedAt))
        assertEquals(GameBottom.NoStream, silent(finals[2], savedAt).bottomFor(crew = null, now = arkansasOpens))
    }

    private fun listen(bottom: GameBottom): GameBottom.Listen {
        assertTrue("Listen, not $bottom", bottom is GameBottom.Listen)
        return bottom as GameBottom.Listen
    }

    private fun items(name: String): List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/$name")).readText())
}
