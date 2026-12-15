package app.sideline.radio.data.api

import app.sideline.radio.time.EPOCH
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.time.Instant

/** The shapes of a game's date that the API writes and the code takes on purpose. */
class DateInfoTest {

    @Test
    fun `a start date is the calendar day it names in UTC`() {
        // Midnight UTC on the 5th is the 5th, though it is the evening of the 4th in America.
        assertEquals(LocalDate(year = 2026, month = 12, day = 5), dateOf("2026-12-05T00:00:00.000Z"))
        assertEquals(LocalDate(year = 2026, month = 12, day = 5), dateOf("2026-12-05T23:59:59.999Z"))
        assertEquals(LocalDate(year = 2026, month = 12, day = 6), dateOf("2026-12-06T06:00:00.000Z"))
        assertEquals(LocalDate(year = 2028, month = 2, day = 29), dateOf("2028-02-29T00:00:00.000Z"))
    }

    @Test
    fun `a start date that is not an instant in a string has no day`() {
        assertNull(dateOf("not a date"))
        assertNull(dateOf("2026-12-05"))
        assertNull(DateInfo().date)
        assertNull(DateInfo(startDate = JsonPrimitive(20261205)).date)
        assertNull(DateInfo(startDate = JsonPrimitive(null as String?)).date)
    }

    @Test
    fun `an instant is read from its ISO 8601 text and written back by the same text`() {
        val item = Json.decodeFromString<DateInfo>("""{"startDateTime":"2026-12-04T21:30:00.000Z"}""")

        assertEquals(Instant.parse("2026-12-04T21:30:00Z"), item.startDateTime)
        assertEquals("""{"startDateTime":"2026-12-04T21:30:00Z"}""", Json { encodeDefaults = false }.encodeToString(DateInfo.serializer(), item))
    }

    @Test
    fun `an instant is written with its fraction of a second in groups of three digits, and none when whole`() {
        for (text in listOf("2026-12-04T21:30:00Z", "2026-12-04T21:30:00.500Z", "2026-12-04T21:30:00.123Z", "2026-12-04T21:30:00.123456Z", "2026-12-04T21:30:00.000000001Z")) {
            assertEquals(text, Instant.parse(text).toString())
        }
        assertEquals("1970-01-01T00:00:00Z", EPOCH.toString())
    }

    @Test
    fun `text that is not an instant fails the read`() {
        assertThrows(SerializationException::class.java) { Json.decodeFromString<DateInfo>("""{"startDateTime":"yesterday"}""") }
    }

    private fun dateOf(startDate: String): LocalDate? = DateInfo(startDate = JsonPrimitive(startDate)).date
}
