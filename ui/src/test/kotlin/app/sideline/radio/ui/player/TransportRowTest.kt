package app.sideline.radio.ui.player

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.playback.loaded
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

class TransportRowTest {

    // The row is the window less 12 dp each side.
    @Test
    fun `the skips stand 8 dp off the disc, and stop 34 dp off forward on a 384 dp phone and 22 dp at 360 dp`() {
        for (row in listOf(360.dp, 336.dp)) assertEquals(8.dp, skipGap(row))
        assertEquals(34.dp, outerGap(360.dp))
        assertEquals(22.dp, outerGap(336.dp))
    }

    @Test
    fun `in a narrow row the gap at the disc closes before the one at the end`() {
        assertEquals(2.dp, skipGap(312.dp))
        assertEquals(16.dp, outerGap(312.dp))
        assertEquals(0.dp, skipGap(296.dp))
    }

    @Test
    fun `the row's ends stand where they will before the length is known, and a radio stream keeps its own`() {
        val replay = NowPlaying(loaded("replay"))
        val window = NowPlaying(loaded("live", isLive = true))
        for (player in listOf(replay, window)) {
            assertEquals(12.dp, transportSides(player))
            assertEquals(12.dp, transportSides(player.copy(duration = 30.minutes)))
        }
        assertEquals(22.dp, transportSides(NowPlaying(loaded("radio", isLive = true), isRadioStream = true)))
    }

    /** What is left between a skip and the button at the row's end: half the row less the disc's half, the two targets and the gap at the disc. */
    private fun outerGap(row: Dp): Dp = (row - 84.dp) / 2 - 48.dp * 2 - skipGap(row)
}
