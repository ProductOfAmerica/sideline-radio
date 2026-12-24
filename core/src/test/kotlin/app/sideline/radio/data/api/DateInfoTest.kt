package app.sideline.radio.data.api

import app.sideline.radio.time.EPOCH
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** The largest Date of JavaScript, as its toISOString writes it: the form of the API's times. */
private const val LAST_JAVASCRIPT_DATE = "+275760-09-13T00:00:00.000Z"

private const val FIRST_IN_EVERY_ZONE = "-999999998-01-01T00:00:00Z"
private const val LAST_IN_EVERY_ZONE = "+999999998-12-31T23:59:59Z"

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
    fun `a start date in a year no date can hold has no day, and one merely far off has its own`() {
        assertNull(dateOf("+1000000000-01-01T00:00:00Z"))
        assertNull(dateOf("-1000000000-12-31T00:00:00Z"))
        assertEquals(LocalDate(year = 275760, month = 9, day = 13), dateOf(LAST_JAVASCRIPT_DATE))
    }

    @Test
    fun `a broadcast's times are read as instants that every zone has a date for`() {
        val first = Instant.parse(FIRST_IN_EVERY_ZONE)
        val last = Instant.parse(LAST_IN_EVERY_ZONE)
        assertEquals(List(5) { first }, timesOf(broadcastAt("-1000000000-01-01T00:00:00Z")))
        assertEquals(List(5) { last }, timesOf(broadcastAt("+1000000000-12-31T23:59:59Z")))
        for (zone in (TimeZone.availableZoneIds + listOf("UTC+18", "UTC-18")).map { id -> TimeZone.of(id) }) {
            assertTrue(zone.id, first.toLocalDateTime(zone) < last.toLocalDateTime(zone))
        }
    }

    @Test
    fun `a broadcast's times that a date can hold are read as they are, however far off`() {
        for (text in listOf(LAST_JAVASCRIPT_DATE, FIRST_IN_EVERY_ZONE, LAST_IN_EVERY_ZONE)) {
            assertEquals(List(5) { Instant.parse(text) }, timesOf(broadcastAt(text)))
        }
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

    /** A broadcast as the API writes it, with [text] for each of its times. */
    private fun broadcastAt(text: String): ContentItem = Json.decodeFromString(
        """{"contentUid":"a","type":"av","publishDate":"$text","expireDate":"$text","game":{"dateInfo":{"startDateTime":"$text"}},"alternates":[{"publishDate":"$text","expireDate":"$text"}]}""",
    )

    private fun timesOf(item: ContentItem): List<Instant> = listOfNotNull(item.publishDate, item.expireDate, item.game?.dateInfo?.startDateTime) +
        item.alternates.flatMap { alternate -> listOfNotNull(alternate.publishDate, alternate.expireDate) }
}
