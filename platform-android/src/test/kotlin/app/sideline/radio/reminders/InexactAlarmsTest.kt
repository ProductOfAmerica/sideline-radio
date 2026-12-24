package app.sideline.radio.reminders

import android.app.usage.UsageStatsManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class InexactAlarmsTest {
    private val start = Instant.parse("2026-12-24T19:30:00Z")
    private val reminder = Reminder("wyoming", at = start - LEAD, startsAt = start, title = "Wyoming v Tulane", sport = "Football", sourceUids = emptyList())

    @Test
    fun `a reminder comes ten to five minutes before the start, however long Android holds its alarms back`() {
        for (ahead in listOf(5.days, 3.hours, 71.minutes, 30.minutes, 15.minutes)) {
            for (held in listOf(0.0, 0.3, 0.7, 1.0)) {
                val comes = alarmTimes(start - ahead, held).last()
                assertTrue("set $ahead ahead, held back $held of the most: $comes", comes in reminder.at..start - 5.minutes)
            }
        }
    }

    @Test
    fun `with no alarm held back it comes ten minutes before, after four on the way`() {
        val times = alarmTimes(start - 5.days, held = 0.0)

        assertEquals(reminder.at, times.last())
        assertEquals(listOf(70, 35, 21, 14, 10), times.map { (start - it).inWholeMinutes.toInt() })
    }

    @Test
    fun `one already due is set for its own time, so goes off at once`() {
        assertEquals(reminder.at, inexactTrigger(reminder, reminder.at + 1.seconds))
    }

    @Test
    fun `Android's limit on an app's alarms, by how much it is used, is how far apart they come`() {
        assertEquals(Duration.ZERO, alarmsApart(UsageStatsManager.STANDBY_BUCKET_ACTIVE))
        assertEquals(Duration.ZERO, alarmsApart(UsageStatsManager.STANDBY_BUCKET_WORKING_SET))
        assertEquals(30.minutes, alarmsApart(UsageStatsManager.STANDBY_BUCKET_FREQUENT))
        assertEquals(1.hours, alarmsApart(UsageStatsManager.STANDBY_BUCKET_RARE))
        assertEquals(1.days, alarmsApart(UsageStatsManager.STANDBY_BUCKET_RESTRICTED))
    }

    /** When the reminder's alarms go off, the first set at [from] and each held back [held] of the most Android may, until one is due. */
    private fun alarmTimes(from: Instant, held: Double): List<Instant> = generateSequence(from) { now ->
        val trigger = inexactTrigger(reminder, now)
        trigger + minOf((trigger - now) * 0.75, 1.hours) * held
    }.drop(1).take(10).toList().let { times -> times.takeWhile { time -> time < reminder.at } + times.first { time -> time >= reminder.at } }
}
