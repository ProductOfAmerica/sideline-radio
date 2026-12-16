package app.sideline.radio.playback

import androidx.media3.common.C
import app.sideline.radio.rules.LiveEdge
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class LiveEdgeTest {

    // A two-minute window whose default position is 15 s from its end (three 5 s segments).
    private val default = 105.seconds
    private val length = 2.minutes

    @Test
    fun `at the default position, or ahead of it until the playlist reloads, is the edge`() {
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.Unknown, trailing = Duration.ZERO))
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.AtEdge, trailing = (-5).seconds))
        // Jump to live lands on the default position.
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.Behind, trailing = Duration.ZERO))
    }

    @Test
    fun `up to the margin behind is still the edge`() {
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.AtEdge, trailing = 6.seconds))
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.AtEdge, trailing = 10.seconds))
    }

    @Test
    fun `further back is behind`() {
        assertEquals(LiveEdge.Behind, read(LiveEdge.AtEdge, trailing = 10_001.milliseconds))
        assertEquals(LiveEdge.Behind, read(LiveEdge.AtEdge, trailing = 15.seconds))
        assertEquals(LiveEdge.Behind, read(LiveEdge.AtEdge, trailing = 58.seconds))
    }

    @Test
    fun `behind stays behind until back within a few seconds of the edge`() {
        assertEquals(LiveEdge.Behind, read(LiveEdge.Behind, trailing = 9.seconds))
        assertEquals(LiveEdge.Behind, read(LiveEdge.Behind, trailing = 3.seconds))
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.Behind, trailing = 2_999.milliseconds))
    }

    @Test
    fun `a window with long segments takes half its end-to-default distance as the margin`() {
        // Default position 30 s from the end: three 10 s segments.
        val long = default + 30.seconds
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.AtEdge, trailing = 15.seconds, windowLength = long))
        assertEquals(LiveEdge.Behind, read(LiveEdge.AtEdge, trailing = 15_001.milliseconds, windowLength = long))
    }

    @Test
    fun `an unknown window length or default position says nothing`() {
        // A radio stream's live window has no length.
        assertEquals(LiveEdge.Unknown, read(LiveEdge.Behind, trailing = 58.seconds, windowLength = knownTime(C.TIME_UNSET)))
        assertEquals(LiveEdge.Unknown, liveEdge(LiveEdge.AtEdge, position = 40.seconds, defaultPosition = knownTime(C.TIME_UNSET), windowLength = length))
    }

    private fun read(before: LiveEdge, trailing: Duration, windowLength: Duration? = length) = liveEdge(before, position = default - trailing, defaultPosition = default, windowLength = windowLength)
}
