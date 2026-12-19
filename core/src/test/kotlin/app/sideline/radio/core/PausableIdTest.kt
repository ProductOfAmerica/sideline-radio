package app.sideline.radio.core

import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.rules.Playable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PausableIdTest {
    private val item = Playable(id = "game", streamUrl = "https://example.com/stream", title = null, subtitle = null, artworkUrl = null, isLive = true, description = null)

    @Test
    fun `whatever is playing can be paused, its pregame, postgame and a rebuffer too`() {
        val pausable = Status.entries.filter { status -> NowPlaying(item, status).pausableId == "game" }

        assertEquals(listOf(Status.Loading, Status.Playing, Status.Pregame, Status.Postgame), pausable)
    }

    @Test
    fun `a rebuffer keeps the playing id the widget's ring is drawn from`() {
        val turns = listOf(Status.Playing, Status.Loading, Status.Playing).map { status -> NowPlaying(item, status).pausableId }

        assertEquals(listOf("game", "game", "game"), turns)
    }

    @Test
    fun `only audio playing is listened to`() {
        assertEquals("game", NowPlaying(item, Status.Playing).listeningId)
        assertNull(NowPlaying(item, Status.Pregame).listeningId)
    }
}
