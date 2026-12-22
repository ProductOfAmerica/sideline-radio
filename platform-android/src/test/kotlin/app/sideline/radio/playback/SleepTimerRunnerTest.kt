package app.sideline.radio.playback

import app.sideline.radio.core.Clock
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.SleepChoice
import app.sideline.radio.core.SleepTimer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TestTimeSource

private val NOW = Instant.parse("2026-12-12T20:00:00Z")
private val FIVE_MINUTES = SleepChoice.After(5.minutes)

/** The service's sleep timer on a player, its waits and its clock run by the test. */
@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerRunnerTest {

    private val fake = FakePlayer()

    /** What the core was told, each the timer as it then ran. */
    private val told = mutableListOf<SleepTimer?>()

    /** Time since boot: it runs on in deep sleep, where the waits do not. */
    private val sinceBoot = TestTimeSource()

    @Test
    fun `after its time it has faded the sound out, paused, and put the volume back`() = runTest {
        val runner = runner()
        fake.load("replay", runner)

        runner.set(FIVE_MINUTES)

        assertEquals(listOf(SleepTimer(FIVE_MINUTES, NOW + 5.minutes)), told)
        pass(4.minutes + 40.seconds)
        assertEquals(1f, fake.volume)
        pass(10.seconds)
        // Ten seconds left: a quarter.
        assertEquals(0.25f, fake.volume, 0.02f)
        assertEquals(0, fake.pauses)
        pass(10.seconds)
        assertEquals(1, fake.pauses)
        assertEquals(1f, fake.volume)
        assertEquals(listOf(SleepTimer(FIVE_MINUTES, NOW + 5.minutes), null), told)
    }

    @Test
    fun `switched off, or with the item unloaded, it goes and the volume comes back`() = runTest {
        for (end in listOf<(SleepTimerRunner) -> Unit>({ it.set(null) }, { fake.load(null, it) })) {
            val runner = runner()
            fake.load("replay", runner)
            runner.set(FIVE_MINUTES)
            pass(4.minutes + 50.seconds)
            assertTrue(fake.volume < 1f)

            end(runner)

            assertEquals(null, told.last())
            assertEquals(1f, fake.volume)
            pass(1.minutes)
            assertEquals(0, fake.pauses)
        }
    }

    @Test
    fun `setting it again starts its time over`() = runTest {
        val runner = runner()
        fake.load("replay", runner)
        runner.set(FIVE_MINUTES)
        pass(4.minutes)

        runner.set(FIVE_MINUTES)
        pass(4.minutes)

        assertEquals(0, fake.pauses)
        pass(1.minutes)
        assertEquals(1, fake.pauses)
    }

    @Test
    fun `with nothing loaded a choice changes nothing`() = runTest {
        runner().set(FIVE_MINUTES)

        assertEquals(emptyList<SleepTimer?>(), told)
    }

    @Test
    fun `an end that passed while the device slept is not a pause of what is played again`() = runTest {
        val runner = runner()
        fake.load("replay", runner)
        runner.set(FIVE_MINUTES)
        fake.playWhenReady = false

        // Deep sleep: an hour since boot, and no wait ended.
        sinceBoot += 1.hours
        fake.playWhenReady = true
        runner.onPlayWhenReadyChanged(true, 0)
        pass(1.minutes)

        assertEquals(0, fake.pauses)
        assertEquals(null, told.last())
    }

    private fun TestScope.runner(): SleepTimerRunner = SleepTimerRunner(fake.player, Clock { NOW }, backgroundScope, { event -> told += (event as CoreEvent.SleepTimerChanged).timer }, sinceBoot)

    /** Lets [length] go by awake: the waits end as it passes. */
    private fun TestScope.pass(length: Duration) {
        val step = 100.milliseconds
        repeat((length / step).toInt()) {
            sinceBoot += step
            advanceTimeBy(step)
            runCurrent()
        }
    }
}
