package app.sideline.radio.reminders

import app.sideline.radio.data.api.ContentItem
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

class ScheduledRemindersTest {

    private val items: List<ContentItem> =
        JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-two.json")).readText())
    private val liberty = items[0] // opens 2026-12-04T21:30Z, game at 23:00Z, source oas-2308
    private val iowa = items[1] // starts 2026-12-04T22:45Z, source oas-2055

    private val morning = Instant.parse("2026-12-04T15:00:00Z")
    private val zone = TimeZone.of("America/Chicago")

    @Test
    fun `a scheduled broadcast reads back as the reminder set for it`() {
        val set = reminders(items, starred = setOf("oas-2308", "oas-2055"), morning, zone, undelivered = emptySet())

        // Read back during Liberty's pregame, which opened at 21:30.
        val read = scheduledReminders(items, set.mapTo(mutableSetOf()) { it.contentUid }, Instant.parse("2026-12-04T22:00:00Z"), zone)

        assertEquals(set.toSet(), read.toSet())
    }

    @Test
    fun `only the broadcasts listed as scheduled are read`() {
        assertEquals(listOf(iowa.contentUid), scheduledReminders(items, setOf(iowa.contentUid), morning, zone).map { it.contentUid })
    }

    @Test
    fun `once its game starts a scheduled broadcast has no reminder`() {
        assertEquals(emptyList<Reminder>(), scheduledReminders(listOf(liberty), setOf(liberty.contentUid), Instant.parse("2026-12-04T23:00:00Z"), zone))
    }
}
