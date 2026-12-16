package app.sideline.radio.ui.settings

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.reminders.Reminder
import app.sideline.radio.reminders.reminders
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

class ScheduledTodayTest {

    // The reminders as Reminders sets them from saved responses: Iowa @ Pitt at 22:35Z and Liberty
    // and Jacksonville State at 22:50Z on Dec 4, Drexel and La Salle at 18:50Z on Dec 5.
    private val stored: List<Reminder> = reminders(
        items("/content-live-two.json") + items("/content-live-pregame.json"),
        starred = setOf("oas-2055", "oas-2308", "oas-41"),
        now = Instant.parse("2026-12-04T15:00:00Z"),
        zone = TimeZone.of("America/Chicago"),
        undelivered = emptySet(),
    )
    private val iowa = stored.single { it.title == "Iowa @ Pitt" }
    private val liberty = stored.single { it.title == "Liberty and Jacksonville State" }
    private val drexel = stored.single { it.title == "Drexel and La Salle" }

    private val central = TimeZone.of("America/Chicago")

    /** 9:00 am on Dec 4 in Chicago. */
    private val morning = Instant.parse("2026-12-04T15:00:00Z")

    @Test
    fun `a reminder on a later day is not listed`() {
        assertEquals(listOf(iowa, liberty), scheduledToday(stored, morning, central).reminders)
    }

    @Test
    fun `today ends at midnight where the listener is`() {
        // 6:00 am on Dec 5 in Chicago; 9:00 pm in Tokyo, where Drexel's reminder falls at 3:50 am on Dec 6.
        val now = Instant.parse("2026-12-05T12:00:00Z")

        assertEquals(listOf(drexel), scheduledToday(stored, now, central).reminders)
        assertEquals(emptyList<Reminder>(), scheduledToday(stored, now, TimeZone.of("Asia/Tokyo")).reminders)
    }

    @Test
    fun `a reminder at midnight where the listener is belongs to the next day`() {
        // Midnight starting Dec 5 in Chicago is 06:00Z.
        val atMidnight = liberty.copy(at = Instant.parse("2026-12-05T06:00:00Z"))
        val justBefore = liberty.copy(at = Instant.parse("2026-12-05T05:59:59Z"))

        assertEquals(emptyList<Reminder>(), scheduledToday(listOf(atMidnight), morning, central).reminders)
        assertEquals(listOf(justBefore), scheduledToday(listOf(justBefore), morning, central).reminders)
    }

    @Test
    fun `the soonest comes first whatever order they are stored in, and two at one time go by name, then by broadcast`() {
        assertEquals(listOf(iowa, liberty), scheduledToday(listOf(liberty, iowa), morning, central).reminders)

        val moved = iowa.copy(at = liberty.at)
        assertEquals(listOf(moved, liberty), scheduledToday(listOf(liberty, moved), morning, central).reminders)

        val twin = liberty.copy(contentUid = "libertyuni:allaccess-Live-771")
        assertEquals(listOf(twin, liberty), scheduledToday(listOf(liberty, twin), morning, central).reminders)
    }

    @Test
    fun `a reminder that has gone off is not listed`() {
        // Iowa's went off at 22:35; Liberty's goes off at 22:50 exactly.
        assertEquals(listOf(liberty), scheduledToday(stored, Instant.parse("2026-12-04T22:49:59Z"), central).reminders)
        assertEquals(emptyList<Reminder>(), scheduledToday(stored, Instant.parse("2026-12-04T22:50:00Z"), central).reminders)
    }

    @Test
    fun `the list next changes when its first reminder goes off, or else at midnight where the listener is`() {
        assertEquals(iowa.at, scheduledToday(stored, morning, central).changesAt)
        assertEquals(Instant.parse("2026-12-05T06:00:00Z"), scheduledToday(stored, Instant.parse("2026-12-04T23:00:00Z"), central).changesAt)
        // Chicago's clocks go forward on Mar 14, 2027, so that day ends 23 hours after it starts.
        assertEquals(Instant.parse("2027-03-15T05:00:00Z"), scheduledToday(emptyList(), Instant.parse("2027-03-14T12:00:00Z"), central).changesAt)
    }

    private fun items(resource: String): List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource(resource)).readText())
}
