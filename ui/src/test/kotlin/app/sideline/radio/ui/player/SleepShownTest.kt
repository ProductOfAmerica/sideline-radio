package app.sideline.radio.ui.player

import app.sideline.radio.core.SleepChoice
import app.sideline.radio.core.SleepTimer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class SleepShownTest {

    private val now = Instant.parse("2026-12-12T20:00:00Z")

    @Test
    fun `the time left is rounded up, to a second under a minute and to a minute over it`() {
        val written = listOf(4.hours + 5.minutes, 1.hours, 60.minutes - 30.seconds, 90.seconds, 60.seconds, 59.seconds, 58.seconds + 1.milliseconds).map(::timeLeft)

        assertEquals(listOf("4h05m", "60m", "60m", "2m", "1m", "59s", "59s"), written)
    }

    @Test
    fun `the countdown changes each minute, then each second of the last one, until it has passed`() {
        fun next(left: Duration) = nextLeftChange(endsAt = now + left, now = now)?.let { it - now }

        assertEquals(30.seconds, next(29.minutes + 30.seconds))
        assertEquals(1.minutes, next(29.minutes))
        assertEquals(1.seconds, next(61.seconds))
        assertEquals(1.seconds, next(60.seconds))
        assertEquals(500.milliseconds, next(10.seconds + 500.milliseconds))
        assertNull(next(Duration.ZERO))
        assertNull(next((-5).seconds))
    }

    @Test
    fun `the button says the time left of a timer that runs, and only its name with none`() {
        val timer = SleepTimer(SleepChoice.After(30.minutes), now + 30.minutes)

        assertEquals(SleepShown(label = null, description = "Sleep timer"), sleepShown(timer = null, left = null))
        assertEquals(SleepShown(label = "29m", description = "Sleep timer, 29 minutes left"), sleepShown(timer, left = 28.minutes + 30.seconds))
        assertEquals(SleepShown(label = "45s", description = "Sleep timer, 45 seconds left"), sleepShown(timer, left = 45.seconds))
        assertEquals("Stops in 29 minutes", sleepLine(timer, left = 29.minutes))
        assertNull(sleepLine(timer = null, left = null))
    }

    @Test
    fun `the sheet's choices are Off and the lengths in minutes, the last as an hour`() {
        val written = (listOf(null) + SLEEP_LENGTHS.map(SleepChoice::After)).map(::sleepLabel)

        assertEquals(listOf("Off", "5 min", "10 min", "15 min", "30 min", "45 min", "1 hour"), written)
    }
}
