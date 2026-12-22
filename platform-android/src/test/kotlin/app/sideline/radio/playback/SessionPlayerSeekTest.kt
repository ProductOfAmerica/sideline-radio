package app.sideline.radio.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val DEFAULT_POSITION = 3_600.seconds

class SessionPlayerSeekTest {

    @Test
    fun `previous steps back on a replay, an episode and a live window`() {
        for (previous in listOf(Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)) {
            assertEquals(Player.COMMAND_SEEK_BACK, skipFor(previous, isLive = false))
            assertEquals(Player.COMMAND_SEEK_BACK, skipFor(previous, isLive = true))
        }
    }

    @Test
    fun `next steps forward on a replay or an episode and keeps going to the live edge on a live item`() {
        for (next in listOf(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)) {
            assertEquals(Player.COMMAND_SEEK_FORWARD, skipFor(next, isLive = false))
            assertNull(skipFor(next, isLive = true))
        }
    }

    @Test
    fun `any other seek stands`() {
        assertNull(skipFor(Player.COMMAND_SEEK_BACK, isLive = false))
        assertNull(skipFor(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, isLive = false))
        assertNull(skipFor(Player.COMMAND_SEEK_TO_DEFAULT_POSITION, isLive = true))
    }

    @Test
    fun `clampsLiveSeekForward clamps when a step forward on a live window reaches or passes the default position`() {
        // 2 seconds less than a step behind the live target offset: the step would overshoot, so clamp to seekToDefaultPosition.
        assertTrue(
            clampsLiveSeekForward(
                isLive = true,
                position = DEFAULT_POSITION - SEEK_FORWARD + 2.seconds,
                increment = SEEK_FORWARD,
                defaultPosition = DEFAULT_POSITION,
            ),
        )
        // Exact boundary (a step from here lands on the default position): clamps cleanly to the live edge.
        assertTrue(
            clampsLiveSeekForward(
                isLive = true,
                position = DEFAULT_POSITION - SEEK_FORWARD,
                increment = SEEK_FORWARD,
                defaultPosition = DEFAULT_POSITION,
            ),
        )
    }

    @Test
    fun `clampsLiveSeekForward lets a normal step forward run when further behind live, unset, or on demand`() {
        // 2 minutes behind live: a step advances normally without snapping all the way to live.
        assertFalse(
            clampsLiveSeekForward(
                isLive = true,
                position = DEFAULT_POSITION - 2.minutes,
                increment = SEEK_FORWARD,
                defaultPosition = DEFAULT_POSITION,
            ),
        )
        // A default position Media3 does not know: do not clamp.
        assertFalse(
            clampsLiveSeekForward(
                isLive = true,
                position = 10.seconds,
                increment = SEEK_FORWARD,
                defaultPosition = knownTime(C.TIME_UNSET),
            ),
        )
        // On-demand replay/episode: never clamps to the default position (which is 0 on VOD).
        assertFalse(
            clampsLiveSeekForward(
                isLive = false,
                position = 60.seconds,
                increment = SEEK_FORWARD,
                defaultPosition = Duration.ZERO,
            ),
        )
    }
}
