package app.sideline.radio.playback

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class SleepRulesTest {

    @Test
    fun `the volume is full until 20 s are left, then falls as the square of what is left of them`() {
        val volumes = listOf(10.minutes, 20.seconds, 10.seconds, 5.seconds, Duration.ZERO, (-3).seconds).map(::fadeVolume)

        assertEquals(listOf(1f, 1f, 0.25f, 0.0625f, 0f, 0f), volumes)
    }
}
