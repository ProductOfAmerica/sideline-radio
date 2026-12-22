package app.sideline.radio.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class EarLagMeterTest {

    private val t0 = Instant.parse("2026-12-12T20:00:00Z")
    private val meter = EarLagMeter()

    @Test
    fun `says nothing until its samples span eight seconds`() {
        val readings = (1..9).map { second -> sample(second, unplayed = 8.seconds) }

        assertEquals(List(8) { null } + 8.seconds, readings)
    }

    @Test
    fun `is the most of the last thirty seconds, rounded up to a second`() {
        // A live window that once listed the most at the tenth second.
        (1..39).forEach { second -> sample(second, unplayed = if (second == 10) 19_200.milliseconds else 14.seconds) }

        assertEquals(20.seconds, sample(second = 40, unplayed = 14.seconds))
        assertEquals(14.seconds, sample(second = 41, unplayed = 14.seconds))
    }

    @Test
    fun `starts over when reset`() {
        (1..10).forEach { second -> sample(second, unplayed = 30.seconds) }

        meter.reset()

        assertNull(sample(second = 11, unplayed = 8.seconds))
        assertNull(sample(second = 18, unplayed = 8.seconds))
        assertEquals(8.seconds, sample(second = 19, unplayed = 8.seconds))
    }

    /** What the meter says at [second] seconds in, with [unplayed] audio waiting. */
    private fun sample(second: Int, unplayed: Duration): Duration? = meter.sample(t0 + second.seconds, unplayed)
}
