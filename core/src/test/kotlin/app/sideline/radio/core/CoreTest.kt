package app.sideline.radio.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class CoreTest {

    private var reading = Instant.parse("2026-12-14T18:00:00Z")
    private val chicago = TimeZone.of("America/Chicago")
    private val clock = object : Clock {
        override fun now(): Instant = reading

        override fun zone(): TimeZone = chicago
    }
    private val noStep: (CoreStep) -> Unit = { step -> fail("carried out $step") }

    @Test
    fun `starts at the time it is made, in the clock's zone, with nothing attached`() = runTest {
        val core = Core(clock, backgroundScope, noStep)
        assertEquals(CoreState(now = reading, zone = chicago), core.state.value)
    }

    @Test
    fun `applies each event posted, in the order posted, at the time and in the zone the clock gives as it is applied`() = runTest {
        val core = Core(clock, backgroundScope, noStep)
        // In any other order the screen would be detached with none attached.
        core.post(CoreEvent.Attached(Host.Screen))
        core.post(CoreEvent.Attached(Host.DailyJob))
        core.post(CoreEvent.Detached(Host.Screen))
        reading = reading.plus(5.seconds)
        runCurrent()
        // The screen's attach asked the reminders' refresh, which waits for what a plan is made from.
        val waiting = RemindersPlan(pending = PendingRefresh(ReminderRefresh.InApp))
        assertEquals(CoreState(now = reading, zone = chicago, hosts = Hosts().attach(Host.DailyJob), reminders = waiting), core.state.value)
    }
}
