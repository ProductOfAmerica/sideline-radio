package app.sideline.radio.ui.player

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.core.StreamTrouble
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.rules.PlayingScore
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class ScoreLinesTest {
    private val score = PlayingScore(title = "Syracuse 26, Binghamton 15", state = ScoreState.Current("4:44 - 1st"), homeScore = "26", awayScore = "15")

    @Test
    fun `the clock follows the status, but not a line that says why nothing is heard`() {
        assertEquals("Paused · 4:44 - 1st", line(Status.Paused))
        assertEquals("No internet, still trying", line(Status.Loading, StreamTrouble.NoInternet))
        assertEquals("Stopped: no internet", line(Status.Failed, StreamTrouble.NoInternet))
        assertEquals("Not on air yet", line(Status.NotOnAir))
    }

    private fun line(status: Status, trouble: StreamTrouble? = null): String? = NowPlaying(status = status, score = score, trouble = trouble).scoredStatusLine(TimeZone.UTC)
}
