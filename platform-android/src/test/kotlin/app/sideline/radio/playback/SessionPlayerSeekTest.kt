package app.sideline.radio.playback

import androidx.media3.common.C
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPlayerSeekTest {

    @Test
    fun `clampsLiveSeekForward clamps when a 30s step on a live window reaches or passes defaultPositionMs`() {
        // 18 seconds behind the live target offset: +30s would overshoot, so clamp to seekToDefaultPosition.
        assertTrue(
            clampsLiveSeekForward(
                isLive = true,
                positionMs = 3_582_000L,
                incrementMs = 30_000L,
                defaultPositionMs = 3_600_000L,
            ),
        )
        // Exact boundary (position + 30s == defaultPositionMs): clamps cleanly to the live edge.
        assertTrue(
            clampsLiveSeekForward(
                isLive = true,
                positionMs = 3_570_000L,
                incrementMs = 30_000L,
                defaultPositionMs = 3_600_000L,
            ),
        )
    }

    @Test
    fun `clampsLiveSeekForward lets normal 30s seek run when further behind live, unset, or on demand`() {
        // 2 minutes behind live: +30s advances normally without snapping all the way to live.
        assertFalse(
            clampsLiveSeekForward(
                isLive = true,
                positionMs = 3_480_000L,
                incrementMs = 30_000L,
                defaultPositionMs = 3_600_000L,
            ),
        )
        // Unset defaultPositionMs: do not clamp.
        assertFalse(
            clampsLiveSeekForward(
                isLive = true,
                positionMs = 10_000L,
                incrementMs = 30_000L,
                defaultPositionMs = C.TIME_UNSET,
            ),
        )
        // On-demand replay/episode: never clamps to defaultPositionMs (which is 0 on VOD).
        assertFalse(
            clampsLiveSeekForward(
                isLive = false,
                positionMs = 60_000L,
                incrementMs = 30_000L,
                defaultPositionMs = 0L,
            ),
        )
    }
}
