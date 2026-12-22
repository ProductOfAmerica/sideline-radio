package app.sideline.radio.ui.player

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

/** The development phone's track: 384 dp, less 24 dp of padding and the 7 dp thumb inset each side. */
private val TRACK = 322.dp

class ScrubRulesTest {

    @Test
    fun `a dp moves the thumb with the finger at full, a second at most at finest, and half way by ratio between`() {
        // Seconds a dp: length, full, fine, finest.
        val rates = listOf(
            listOf(5.hours, 55.9, 7.48, 1.0),
            listOf(1.hours, 11.18, 3.34, 1.0),
            listOf(30.minutes, 5.59, 2.36, 1.0),
            // Under four times finest at full, so finest is a quarter of full.
            listOf(8.minutes, 1.49, 0.745, 0.373),
        )

        for ((length, full, fine, finest) in rates) {
            val perDp = ScrubBand.entries.map { band -> scrubPerDp(band, length as Duration, TRACK).toDouble(DurationUnit.SECONDS) }
            listOf(full, fine, finest).zip(perDp).forEach { (expected, actual) -> assertEquals("$length", expected as Double, actual, 0.01) }
        }
    }

    @Test
    fun `a band starts at 48 and at 120 dp up, and is left only 8 dp under its start`() {
        assertEquals(ScrubBand.Full, ScrubBand.Full.moved(47.dp))
        assertEquals(ScrubBand.Fine, ScrubBand.Full.moved(48.dp))
        assertEquals(ScrubBand.Finest, ScrubBand.Full.moved(120.dp))
        assertEquals(ScrubBand.Fine, ScrubBand.Fine.moved(41.dp))
        assertEquals(ScrubBand.Full, ScrubBand.Fine.moved(39.dp))
        assertEquals(ScrubBand.Finest, ScrubBand.Finest.moved(112.dp))
        assertEquals(ScrubBand.Fine, ScrubBand.Finest.moved(111.dp))
        assertEquals(ScrubBand.Full, ScrubBand.Finest.moved(0.dp))
    }

    @Test
    fun `going up leaves the target where it is, and changes only what later travel moves`() {
        val at = Scrub(1.hours, ScrubBand.Full, 0.dp)

        val up = at.dragged(travel = 0.dp, lift = 130.dp, length = 5.hours, track = TRACK)
        val along = up.dragged(travel = 10.dp, lift = 130.dp, length = 5.hours, track = TRACK)

        assertEquals(Scrub(1.hours, ScrubBand.Finest, 130.dp), up)
        assertEquals(1.hours + 10.seconds, along.target)
    }

    @Test
    fun `a target stays inside the item`() {
        val at = Scrub(1.minutes, ScrubBand.Full, 0.dp)

        assertEquals(Duration.ZERO, at.dragged(travel = (-300).dp, lift = 0.dp, length = 1.hours, track = TRACK).target)
        assertEquals(1.hours, at.dragged(travel = 400.dp, lift = 0.dp, length = 1.hours, track = TRACK).target)
    }

    @Test
    fun `a tick step is the first that takes 16 dp of travel or more`() {
        assertEquals(1.seconds, tickStep(10.milliseconds))
        assertEquals(10.seconds, tickStep(600.milliseconds))
        assertEquals(30.seconds, tickStep(1.seconds))
        assertEquals(5.minutes, tickStep(15.seconds))
        assertEquals(15.minutes, tickStep(56.seconds))
        assertEquals(30.minutes, tickStep(5.minutes))
    }

    @Test
    fun `a new band is felt at once, a passed step at most each 60 ms`() {
        val ticks = ScrubTicks()

        // Full on 5 hours: a step of 15 minutes.
        fun felt(from: Duration, to: Duration, uptime: Duration, band: ScrubBand = ScrubBand.Full) = ticks.take(before = Scrub(from, ScrubBand.Full, 0.dp), after = Scrub(to, band, 0.dp), 5.hours, TRACK, uptime = uptime)

        assertNull(felt(from = 1.minutes, to = 14.minutes, uptime = 0.seconds))
        assertEquals(HapticFeedbackType.SegmentFrequentTick, felt(from = 14.minutes, to = 16.minutes, uptime = 10.milliseconds))
        assertNull(felt(from = 16.minutes, to = 31.minutes, uptime = 69.milliseconds))
        assertEquals(HapticFeedbackType.SegmentTick, felt(from = 31.minutes, to = 31.minutes, uptime = 69.milliseconds, band = ScrubBand.Fine))
        assertEquals(HapticFeedbackType.SegmentFrequentTick, felt(from = 31.minutes, to = 46.minutes, uptime = 70.milliseconds))
    }

    @Test
    fun `a screen reader's swipe steps 10 s, 30 s, a minute or 5 minutes by how long the item is`() {
        fun step(length: Duration) = length / (talkBackSteps(length) + 1)

        assertEquals(10.seconds, step(8.minutes))
        assertEquals(30.seconds, step(30.minutes))
        assertEquals(1.minutes, step(90.minutes))
        assertEquals(5.minutes, step(5.hours))
        assertEquals(0, talkBackSteps(Duration.ZERO))
    }

    @Test
    fun `the position is said in words, with its seconds only for a short item`() {
        assertEquals("1 hour 23 minutes", spokenTime(1.hours + 23.minutes + 45.seconds, withSeconds = false))
        assertEquals("2 hours 1 minute 1 second", spokenTime(2.hours + 1.minutes + 1.seconds, withSeconds = true))
        assertEquals("0 minutes", spokenTime(59.seconds, withSeconds = false))
        assertEquals("0 seconds", spokenTime(Duration.ZERO, withSeconds = true))

        assertEquals("1 hour 23 minutes of 5 hours 2 minutes", spokenPosition(position = 1.hours + 23.minutes + 45.seconds, duration = 5.hours + 2.minutes, live = false))
        assertEquals("1 minute 5 seconds of 8 minutes", spokenPosition(position = 65.seconds, duration = 8.minutes, live = false))
    }

    @Test
    fun `a live window is said as how far behind live it is`() {
        assertEquals("Live", spokenPosition(position = 1.hours - 900.milliseconds, duration = 1.hours, live = true))
        assertEquals("12 minutes behind live", spokenPosition(position = 48.minutes, duration = 1.hours, live = true))
        assertEquals("30 seconds behind live", spokenPosition(position = 1.hours - 30.seconds, duration = 1.hours, live = true))
        assertTrue(spokenPosition(position = Duration.ZERO, duration = 1.hours, live = true).startsWith("1 hour"))
    }
}
