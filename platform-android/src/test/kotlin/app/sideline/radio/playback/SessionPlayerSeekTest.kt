package app.sideline.radio.playback

import androidx.media3.common.C
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class SessionPlayerSeekTest {

    @Test
    fun `clampsLiveSeekForward clamps when a 30s step on a live window reaches or passes the default position`() {
        // 18 seconds behind the live target offset: +30s would overshoot, so clamp to seekToDefaultPosition.
        assertTrue(
            clampsLiveSeekForward(
                isLive = true,
                position = 3_582.seconds,
                increment = 30.seconds,
                defaultPosition = 3_600.seconds,
            ),
        )
        // Exact boundary (position + 30s == default position): clamps cleanly to the live edge.
        assertTrue(
            clampsLiveSeekForward(
                isLive = true,
                position = 3_570.seconds,
                increment = 30.seconds,
                defaultPosition = 3_600.seconds,
            ),
        )
    }

    @Test
    fun `clampsLiveSeekForward lets normal 30s seek run when further behind live, unset, or on demand`() {
        // 2 minutes behind live: +30s advances normally without snapping all the way to live.
        assertFalse(
            clampsLiveSeekForward(
                isLive = true,
                position = 3_480.seconds,
                increment = 30.seconds,
                defaultPosition = 3_600.seconds,
            ),
        )
        // A default position Media3 does not know: do not clamp.
        assertFalse(
            clampsLiveSeekForward(
                isLive = true,
                position = 10.seconds,
                increment = 30.seconds,
                defaultPosition = knownTime(C.TIME_UNSET),
            ),
        )
        // On-demand replay/episode: never clamps to the default position (which is 0 on VOD).
        assertFalse(
            clampsLiveSeekForward(
                isLive = false,
                position = 60.seconds,
                increment = 30.seconds,
                defaultPosition = Duration.ZERO,
            ),
        )
    }
}
