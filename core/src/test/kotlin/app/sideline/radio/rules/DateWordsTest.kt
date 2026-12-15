package app.sideline.radio.rules

import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.TimeZone
import kotlin.time.Instant

/** The words a start and a replay's date are written in, in the listener's zone: what DayLabelsTest does not reach. */
class DateWordsTest {

    private val zone = TimeZone.getDefault()

    @Before
    fun inNewYork() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
    }

    @After
    fun back() {
        TimeZone.setDefault(zone)
    }

    @Test
    fun `a start reads as the hour without a zero, minutes, and am or pm in lower case`() {
        // New York is on UTC-5 in December.
        val table = listOf(
            "2026-12-05T05:00:00Z" to "12:00 am",
            "2026-12-05T05:05:00Z" to "12:05 am",
            "2026-12-05T14:05:00Z" to "9:05 am",
            "2026-12-05T17:00:00Z" to "12:00 pm",
            "2026-12-05T17:59:59Z" to "12:59 pm",
            "2026-12-05T20:30:00Z" to "3:30 pm",
            "2026-12-06T04:59:00Z" to "11:59 pm",
        )
        for ((instant, words) in table) assertEquals(instant, words, startTime(Instant.parse(instant)))
    }

    @Test
    fun `a start in the zone of the listener names the day there, not the day in UTC`() {
        val today = LocalDate(year = 2026, month = 12, day = 5)

        // 01:30Z on the 6th is 8:30 pm on the 5th in New York.
        assertEquals("Sat 8:30 pm", dayAndTime(Instant.parse("2026-12-06T01:30:00Z"), today))
        assertEquals("Sat Dec 12, 8:30 pm", dayAndTime(Instant.parse("2026-12-13T01:30:00Z"), today))
    }

    @Test
    fun `a replay is dated by its day in the listener's zone, with its year only outside the year of today`() {
        val today = LocalDate(year = 2026, month = 12, day = 12)

        assertEquals("Dec 4", replayDate(Instant.parse("2026-12-05T02:00:00Z"), today))
        assertEquals("Jan 1", replayDate(Instant.parse("2026-01-01T12:00:00Z"), today))
        assertEquals("Dec 31, 2025", replayDate(Instant.parse("2026-01-01T03:00:00Z"), today))
        assertEquals("Mar 5, 2025", replayDate(Instant.parse("2025-03-05T21:00:00Z"), today))
        assertEquals("Jan 2, 2027", replayDate(Instant.parse("2027-01-02T21:00:00Z"), today))
    }
}
