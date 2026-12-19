package app.sideline.radio.ui.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class TitlePartsTest {

    @Test
    fun `a score splits after the first side`() {
        assertEquals(TitleParts(lead = "Michigan 58, ", trail = "Louisville 51"), splitScoredTitle("Michigan 58, Louisville 51", scored = true))
    }

    @Test
    fun `a comma in a team's name is not the split`() {
        assertEquals(TitleParts(lead = "Miami, OH 58, ", trail = "Kent State 51"), splitScoredTitle("Miami, OH 58, Kent State 51", scored = true))
    }

    @Test
    fun `a title with no score is not split`() {
        assertEquals(TitleParts(lead = "Michigan v Louisville", trail = null), splitScoredTitle("Michigan v Louisville", scored = false))
    }

    @Test
    fun `a scored title with no comma after a digit is not split`() {
        assertEquals(TitleParts(lead = "Army Football Tailgate Show", trail = null), splitScoredTitle("Army Football Tailgate Show", scored = true))
    }
}
