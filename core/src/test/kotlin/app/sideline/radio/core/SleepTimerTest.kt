package app.sideline.radio.core

import app.sideline.radio.core.CoreEvent.SleepTimerChanged
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class SleepTimerTest {

    private val now = Instant.parse("2026-12-12T20:00:00Z")

    @Test
    fun `the core keeps the sleep timer as the service last reported it`() {
        val timer = SleepTimer(SleepChoice.After(5.minutes), now + 5.minutes)

        val set = reduce(CoreState(now = now), SleepTimerChanged(timer), now).state
        assertEquals(timer, set.sleepTimer)

        assertNull(reduce(set, SleepTimerChanged(timer = null), now).state.sleepTimer)
    }
}
