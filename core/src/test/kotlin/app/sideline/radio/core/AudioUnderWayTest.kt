package app.sideline.radio.core

import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.rules.Playable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** What an update of the app must not cut off. */
class AudioUnderWayTest {
    private val item = Playable(id = "game", streamUrl = "https://example.com/stream", title = null, subtitle = null, artworkUrl = null, isLive = true, description = null)
    private val idle = stateAt(Instant.parse("2026-12-31T18:00:00Z"))

    @Test
    fun `what plays, connects or reconnects is under way, and what has stopped is not`() {
        val underWay = Status.entries.filter { status -> idle.copy(playing = NowPlaying(item, status)).audioUnderWay }

        assertEquals(listOf(Status.Loading, Status.Playing, Status.Pregame, Status.Postgame), underWay)
        assertFalse("nothing loaded", idle.audioUnderWay)
    }

    @Test
    fun `a pause counts only while the listener wants it heard, as a phone call holds it back`() {
        assertTrue(idle.copy(playing = NowPlaying(item, Status.Paused, wantsAudio = true)).audioUnderWay)
        assertFalse(idle.copy(playing = NowPlaying(item, Status.Paused, wantsAudio = false)).audioUnderWay)
        // The player stays set to play once an item has ended.
        assertFalse(idle.copy(playing = NowPlaying(item, Status.Ended, wantsAudio = true)).audioUnderWay)
    }

    @Test
    fun `a play asked for is under way before the player has it`() {
        val asked = PlayIntent(sequence = 1, from = PlayFrom.Session, picked = null)

        assertTrue(idle.copy(intents = Intents(latest = 1, pending = asked)).audioUnderWay)
        assertFalse("once dropped", idle.copy(intents = Intents(latest = 1, pending = null)).audioUnderWay)
    }
}
