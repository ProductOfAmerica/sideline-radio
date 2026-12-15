package app.sideline.radio.rules

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.rowAt
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.TimeZone
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** How a list spanning days dates a start: by its weekday within the week from today, with its date outside it. */
class DayLabelsTest {

    private val zone = TimeZone.getDefault()

    // A Sunday, as on the tester's screenshot l02.
    private val sunday = LocalDate(year = 2026, month = 12, day = 6)

    @Before
    fun inNewYork() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
    }

    @After
    fun back() {
        TimeZone.setDefault(zone)
    }

    @Test
    fun `a day outside today and the six after it gets its date, so a week away never reads like today`() {
        val table = listOf(
            sunday to "Sun 1:00 pm",
            LocalDate(year = 2026, month = 12, day = 7) to "Mon 1:00 pm",
            LocalDate(year = 2026, month = 12, day = 12) to "Sat 1:00 pm",
            // Georgia v Alabama A&M on l02, which read "Sun 1:00 pm".
            LocalDate(year = 2026, month = 12, day = 13) to "Sun Dec 13, 1:00 pm",
            // Search reaches 21 days ahead.
            LocalDate(year = 2026, month = 12, day = 27) to "Sun Dec 27, 1:00 pm",
            LocalDate(year = 2026, month = 12, day = 5) to "Sat Dec 5, 1:00 pm",
        )
        for ((day, label) in table) assertEquals("$day", label, onDay(day, sunday, "1:00 pm"))
        assertEquals("Sun Dec 13, Time TBD", dayAndUntimed(BroadcastStatus.UntimedOpen(LocalDate(year = 2026, month = 12, day = 13), BroadcastStatus.Untimed.Kind.TimeTbd, endsAt = null), sunday))
    }

    @Test
    fun `a tap on a row a week before its game names its date`() {
        // Drexel v La Salle: its window opens at 14:00Z on Saturday 5 December, its game at 19:00Z (2:00 pm here).
        val drexel = JSON.decodeFromString<List<ContentItem>>(checkNotNull(javaClass.getResource("/content-live-pregame.json")).readText())[0]
        val saturdayBefore = Instant.parse("2026-11-28T22:00:00Z")
        val sundayBefore = Instant.parse("2026-11-29T22:00:00Z")

        assertEquals("Starts Sat Dec 5, 2:00 pm", notStartedNotice(drexel.rowAt(saturdayBefore), saturdayBefore))
        assertEquals("Starts Sat 2:00 pm", notStartedNotice(drexel.rowAt(sundayBefore), sundayBefore))
    }

    @Test
    fun `a replay from before this year names its year, so Akron's replays read in the order they are listed`() {
        // Akron's replays as the content API answered on 2026-12-12: newest first, one from 2026 above the 2025 ones.
        val now = Instant.parse("2026-12-12T21:00:00Z")
        val items = JSON.decodeFromString<List<ContentItem>>(checkNotNull(javaClass.getResource("/content-replays-akron.json")).readText())
        val dates = items.map { (it.rowAt(now).status as BroadcastStatus.Replay).date }
        assertEquals(dates.sortedDescending(), dates)

        val labels = dates.map { publishedOn(day = it.toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).date, today = LocalDate(year = 2026, month = 12, day = 12)) }
        assertEquals(
            listOf("Mar 20", "Mar 21, 2025", "Mar 15, 2025", "Mar 14, 2025", "Mar 13, 2025", "Mar 13, 2025", "Mar 8, 2025", "Mar 8, 2025", "Mar 7, 2025", "Mar 5, 2025"),
            labels,
        )
    }
}
