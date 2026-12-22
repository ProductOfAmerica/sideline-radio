package app.sideline.radio.data

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.api.Game
import app.sideline.radio.data.api.Team
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class GameListingTest {

    @Test
    fun `with an opponent on record it is a game whatever its window, unless its title says show or countdown`() {
        assertTrue(item("Northern Iowa @ UIC", 1.minutes, opponent = "UIC").isGame())
        assertTrue(item("Army vs. Navy", (-19).hours, opponent = "Navy").isGame())
        assertTrue(item("Tennessee vs Norfolk St + Mike Keith Show", 6.hours, opponent = "Norfolk State").isGame())
        assertTrue(item("Holiday Showdown", 1.hours, opponent = "Navy").isGame())
        assertFalse(item("Army Football Tailgate Show", 90.minutes, opponent = "Virginia Tech").isGame())
        assertFalse(item("The Duke Womens Basketball Countdown to Tipoff", 55.minutes, opponent = "Syracuse").isGame())
    }

    @Test
    fun `without a record it is a game by a window of three to twelve hours and no show in the title`() {
        assertTrue(item("Iowa vs. South Dakota", 3.hours).isGame())
        assertTrue(item("Iowa vs. South Dakota", 12.hours).isGame())
        assertFalse(item("Iowa vs. South Dakota", 150.minutes).isGame())
        assertFalse(item("Iowa vs. South Dakota", 13.hours).isGame())
        assertFalse(item("Iowa vs. South Dakota", null).isGame())
        assertFalse(item("Rocket Coach's Show", 4.hours).isGame())
    }

    @Test
    fun `a window of a whole day with no record is a game of its day at an unknown time, wherever the listener is`() {
        // As the API lists South Alabama's, from midnight Central, and Memphis's, from midnight UTC.
        val central = item("MBB at Marshall", 23.hours, opens = "2026-12-31T06:00:00Z")
        val utc = item("Memphis vs. Tulsa", 24.hours, opens = "2026-12-31T00:00:00Z")

        for (zone in listOf("America/New_York", "America/Chicago", "Pacific/Honolulu").map(TimeZone::of)) {
            assertEquals(LocalDate(year = 2026, month = 12, day = 31), central.dayOfGameAtUnknownTime(zone))
            assertEquals(LocalDate(year = 2026, month = 12, day = 31), utc.dayOfGameAtUnknownTime(zone))
        }
        assertFalse(central.isGame())
        val zone = TimeZone.UTC
        assertNull(item("MBB at Marshall", 12.hours).dayOfGameAtUnknownTime(zone))
        assertNull(item("The Coach's Show", 23.hours).dayOfGameAtUnknownTime(zone))
        assertNull(item("MBB at Marshall", 23.hours, opponent = "Marshall").dayOfGameAtUnknownTime(zone))
    }

    private fun item(title: String, window: Duration?, opponent: String? = null, opens: String = "2026-12-31T06:00:00Z"): ContentItem {
        val opening = Instant.parse(opens)
        return ContentItem(
            contentUid = title,
            type = "av",
            title = title,
            publishDate = opening,
            expireDate = window?.let { opening + it },
            isLive = true,
            game = opponent?.let { name -> Game(opponent = Team(name = name), dateInfo = DateInfo(startDateTime = opening + 1.hours)) },
        )
    }
}
