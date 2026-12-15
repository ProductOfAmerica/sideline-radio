package app.sideline.radio.playback

import androidx.media3.common.C
import app.sideline.radio.rules.LiveEdge
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveEdgeTest {

    // A two-minute window whose default position is 15 s from its end (three 5 s segments).
    private val default = 105_000L
    private val duration = 120_000L

    @Test
    fun `at the default position, or ahead of it until the playlist reloads, is the edge`() {
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.Unknown, trailingMs = 0))
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.AtEdge, trailingMs = -5_000))
        // Jump to live lands on the default position.
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.Behind, trailingMs = 0))
    }

    @Test
    fun `up to the margin behind is still the edge`() {
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.AtEdge, trailingMs = 6_000))
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.AtEdge, trailingMs = 10_000))
    }

    @Test
    fun `further back is behind`() {
        assertEquals(LiveEdge.Behind, read(LiveEdge.AtEdge, trailingMs = 10_001))
        assertEquals(LiveEdge.Behind, read(LiveEdge.AtEdge, trailingMs = 15_000))
        assertEquals(LiveEdge.Behind, read(LiveEdge.AtEdge, trailingMs = 58_000))
    }

    @Test
    fun `behind stays behind until back within a few seconds of the edge`() {
        assertEquals(LiveEdge.Behind, read(LiveEdge.Behind, trailingMs = 9_000))
        assertEquals(LiveEdge.Behind, read(LiveEdge.Behind, trailingMs = 3_000))
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.Behind, trailingMs = 2_999))
    }

    @Test
    fun `a window with long segments takes half its end-to-default distance as the margin`() {
        // Default position 30 s from the end: three 10 s segments.
        val long = default + 30_000
        assertEquals(LiveEdge.AtEdge, read(LiveEdge.AtEdge, trailingMs = 15_000, durationMs = long))
        assertEquals(LiveEdge.Behind, read(LiveEdge.AtEdge, trailingMs = 15_001, durationMs = long))
    }

    @Test
    fun `an unknown window length or default position says nothing`() {
        // A radio stream's live window has no length.
        assertEquals(LiveEdge.Unknown, read(LiveEdge.Behind, trailingMs = 58_000, durationMs = C.TIME_UNSET))
        assertEquals(LiveEdge.Unknown, liveEdge(LiveEdge.AtEdge, positionMs = 40_000, defaultPositionMs = C.TIME_UNSET, duration))
    }

    private fun read(before: LiveEdge, trailingMs: Long, durationMs: Long = duration) = liveEdge(before, positionMs = default - trailingMs, default, durationMs)
}
