package app.sideline.radio.ui.player

import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.rules.PlayingScore
import org.junit.Assert.assertEquals
import org.junit.Test

class MiniTitleTest {

    @Test
    fun `a score's title comes apart into its names and its scores, a comma or a number in a name kept`() {
        val score = PlayingScore(title = "Miami (OH) 1, 58, St. John's, NY 51", state = ScoreState.Final, homeScore = "58", awayScore = "51")
        assertEquals(ScoreTitle(home = "Miami (OH) 1,", homeScore = "58", away = "St. John's, NY", awayScore = "51"), score.titleParts())
    }

    @Test
    fun `names that fit keep their widths, else the longer gives way first, and two long ones have half each`() {
        assertEquals(100 to 60, nameWidths(room = 200, first = 100, second = 60))
        assertEquals(140 to 60, nameWidths(room = 200, first = 300, second = 60))
        assertEquals(60 to 140, nameWidths(room = 200, first = 60, second = 300))
        assertEquals(100 to 101, nameWidths(room = 201, first = 300, second = 300))
    }
}
