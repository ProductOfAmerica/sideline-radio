package app.sideline.radio.ui.player

import androidx.compose.ui.input.key.Key
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.playback.loaded
import app.sideline.radio.rules.LiveEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

class ArrowSkipTest {

    private val replay = NowPlaying(loaded("replay"), status = NowPlaying.Status.Playing, duration = 30.minutes)
    private val window = NowPlaying(loaded("live", isLive = true), status = NowPlaying.Status.Playing, duration = 30.minutes)

    @Test
    fun `left and right make the back and forward skips`() {
        assertEquals(listOf("back"), skipped(Key.DirectionLeft, replay))
        assertEquals(listOf("forward"), skipped(Key.DirectionRight, replay))
    }

    @Test
    fun `right steps a live window only while it is behind live, as forward does`() {
        assertEquals(emptyList<String>(), skipped(Key.DirectionRight, window.copy(liveEdge = LiveEdge.AtEdge)))
        assertEquals(listOf("forward"), skipped(Key.DirectionRight, window.copy(liveEdge = LiveEdge.Behind)))
        assertEquals(listOf("back"), skipped(Key.DirectionLeft, window.copy(liveEdge = LiveEdge.AtEdge)))
    }

    @Test
    fun `any other key is left to the rest of the screen`() {
        for (key in listOf(Key.DirectionUp, Key.Tab)) assertNull(arrowSkip(key, replay, back = {}, forward = {}))
    }

    /** The skips the arrow [key] makes on [player]'s seek bar. */
    private fun skipped(key: Key, player: NowPlaying): List<String> = buildList {
        arrowSkip(key, player, back = { add("back") }, forward = { add("forward") })!!()
    }
}
