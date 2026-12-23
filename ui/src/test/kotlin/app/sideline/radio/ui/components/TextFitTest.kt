package app.sideline.radio.ui.components

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.Side
import app.sideline.radio.data.Sport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What keeps text whole in a narrow place: the end of a row going under, a name breaking, a word drawn smaller. */
class TextFitTest {

    @Test
    fun `a row's end goes under its texts only when it is wide and would leave them too little`() {
        assertTrue(goesUnder(end = 140, control = 56, room = 100, needed = 232))
        assertFalse(goesUnder(end = 70, control = 56, room = 174, needed = 130))
        // A ring or a chevron stays beside, however little it leaves.
        assertFalse(goesUnder(end = 48, control = 56, room = 100, needed = 232))
    }

    @Test
    fun `a line breaks at a space, never at a no-break space`() {
        val text = "Georgia Southern\u00A014,  Toledo\u00A03"
        assertEquals(listOf("Georgia", "Southern\u00A014,", "Toledo\u00A03"), words(text).map(text::substring))
    }

    @Test
    fun `a word longer than its line is drawn smaller, and any other at its size`() {
        assertEquals(1f, shrink(longest = 100, room = 100), 0f)
        assertEquals(0.49f, shrink(longest = 200, room = 100), 0.001f)
    }

    @Test
    fun `scored names break between the sides, or between words with each score on its side's last`() {
        val row = game(homeScore = "14", awayScore = "3")

        assertEquals("Georgia\u00A0Southern\u00A014, Bowling\u00A0Green\u00A03", rowNames(row, unbreakable = true).text)
        assertEquals("Georgia Southern\u00A014, Bowling Green\u00A03", rowNames(row).text)
        assertEquals(rowNames(row), brokenNames(row))
        assertNull(brokenNames(game(homeScore = null, awayScore = null)))
    }

    @Test
    fun `a row's second line says its sport first, then its crew`() {
        assertEquals("Football · Georgia Southern crew", rowMeta(game(homeScore = null, awayScore = null)))
    }

    private fun game(homeScore: String?, awayScore: String?) = Matchup(
        id = "game",
        title = "Georgia Southern vs. Bowling Green",
        home = Side(name = "Georgia Southern", logoUrl = null, score = homeScore),
        away = Side(name = "Bowling Green", logoUrl = null, score = awayScore),
        sport = null,
        status = BroadcastStatus.OnAir(null),
        streamUrl = null,
        sourceUids = emptyList(),
        genderedSport = Sport(key = "mfootball", label = "Football"),
        conference = null,
        school = null,
        crew = "Georgia Southern crew",
        game = null,
        crews = emptyList(),
        carriesGame = true,
        feedKey = null,
        gameScore = null,
    )
}
