package app.sideline.radio.playback

import androidx.media3.common.Player
import app.sideline.radio.core.Clock
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.ListenerChoices
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.SleepChoice
import app.sideline.radio.core.SleepTimer
import app.sideline.radio.core.Switches
import app.sideline.radio.core.picked
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.HeldGame
import app.sideline.radio.data.scores.Listening
import app.sideline.radio.data.scores.Phase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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

    private val state = MutableStateFlow(CoreState(now = NOW, choices = ListenerChoices(switches = Switches(scores = true, tipOffReminders = false))))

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

    @Test
    fun `the end of a replay pauses the ended player without a fade`() = runTest {
        val runner = runner()
        fake.load("replay", runner)
        runner.set(SleepChoice.EndOfItem)
        pass(1.hours)
        assertEquals(listOf(SleepTimer(SleepChoice.EndOfItem, endsAt = null)), told)
        assertEquals(1f, fake.volume)

        fake.playbackState = Player.STATE_ENDED
        runner.onPlaybackStateChanged(Player.STATE_ENDED)

        assertEquals(1, fake.pauses)
        assertEquals(null, told.last())
    }

    @Test
    fun `a choice for another kind of item changes nothing`() = runTest {
        val runner = runner()
        listen("game", OKLAHOMA_STATE_HOSTS, runner)
        runner.set(SleepChoice.EndOfItem)
        listen("replay", game = null, runner)
        runner.set(SleepChoice.EndOfGame)

        assertEquals(emptyList<SleepTimer?>(), told)
    }

    @Test
    fun `the end of a game pauses a minute and the listener's lag after the feed has it over, fading at the end`() = runTest {
        val runner = runner()
        listen("game", OKLAHOMA_STATE_HOSTS, runner)
        // Ten minutes behind the live edge of the window.
        fake.timeline = LiveWindow(defaultPosition = 40.minutes)
        fake.position = 30.minutes
        state.value = state.value.copy(listening = Listening(window = true))
        runner.set(SleepChoice.EndOfGame)
        pass(2.hours)
        assertEquals(listOf(SleepTimer(SleepChoice.EndOfGame, endsAt = null)), told)
        assertEquals(0, fake.pauses)

        state.value = state.value.copy(board = boardWith(game(OKLAHOMA_STATE_HOSTS, Phase.Post)))
        pass(10.minutes + 40.seconds)
        assertEquals(1f, fake.volume)
        pass(12.seconds)
        assertTrue("fading, at ${fake.volume}", fake.volume < 1f)
        assertEquals(0, fake.pauses)
        pass(10.seconds)
        assertEquals(1, fake.pauses)
        assertEquals(1f, fake.volume)
    }

    @Test
    fun `set behind live after the feed's final, it still waits for the listener to hear it`() = runTest {
        val runner = runner()
        listen("game", OKLAHOMA_STATE_HOSTS, runner)
        fake.timeline = LiveWindow(defaultPosition = 40.minutes)
        fake.position = 35.minutes
        state.value = state.value.copy(listening = Listening(window = true), board = boardWith(game(OKLAHOMA_STATE_HOSTS, Phase.Post)), hold = HeldGame("mbball", game(OKLAHOMA_STATE_HOSTS)))

        runner.set(SleepChoice.EndOfGame)
        pass(5.minutes + 59.seconds)

        assertEquals(0, fake.pauses)
        pass(3.seconds)
        assertEquals(1, fake.pauses)
    }

    @Test
    fun `a listener who pauses falls further behind, and the timer waits for them`() = runTest {
        val runner = runner()
        listen("game", OKLAHOMA_STATE_HOSTS, runner)
        fake.timeline = LiveWindow(defaultPosition = 40.minutes)
        fake.position = 40.minutes
        state.value = state.value.copy(listening = Listening(window = true))
        runner.set(SleepChoice.EndOfGame)
        state.value = state.value.copy(board = boardWith(game(OKLAHOMA_STATE_HOSTS, Phase.Post)))
        pass(2.seconds)

        // Paused for five minutes: the live edge goes on, the playhead stays.
        fake.playWhenReady = false
        repeat(300) { second ->
            fake.timeline = LiveWindow(defaultPosition = 40.minutes + (second + 1).seconds)
            pass(1.seconds)
        }
        assertEquals(1, told.size)
        fake.playWhenReady = true
        runner.onPlayWhenReadyChanged(true, 0)
        pass(50.seconds)
        assertEquals(0, fake.pauses)

        pass(20.seconds)
        assertEquals(1, fake.pauses)
    }

    @Test
    fun `in the tail a rewind or a pause keeps the measured lag until it is measured again`() = runTest {
        val runner = runner()
        listen("game", OKLAHOMA_STATE_HOSTS, runner)
        // Measured 24 s behind the newest audio, where the window shows 10.
        fake.timeline = LiveWindow(defaultPosition = 40.minutes)
        fake.position = 40.minutes - 10.seconds
        state.value = state.value.copy(listening = Listening(window = true, earLag = 24.seconds))
        runner.set(SleepChoice.EndOfGame)
        state.value = state.value.copy(board = boardWith(game(OKLAHOMA_STATE_HOSTS, Phase.Post)))
        pass(1.minutes + 11.seconds)
        assertEquals(0, fake.pauses)

        // Ten seconds back: the lag is forgotten, and the timer waits that much longer at once.
        fake.position -= 10.seconds
        state.value = state.value.copy(listening = Listening(window = true))
        pass(10.seconds)
        assertEquals(0, fake.pauses)

        // Paused, the listener falls further behind as fast as the time goes.
        fake.playWhenReady = false
        repeat(60) { second ->
            fake.timeline = LiveWindow(defaultPosition = 40.minutes + (second + 1).seconds)
            pass(1.seconds)
        }
        assertEquals(1, told.size)
        fake.playWhenReady = true
        runner.onPlayWhenReadyChanged(true, 0)
        pass(20.seconds)

        assertEquals(1, fake.pauses)
    }

    @Test
    fun `a radio stream started again in the last minute gets the whole minute once more`() = runTest {
        val runner = runner()
        listen("game", OKLAHOMA_STATE_HOSTS, runner)
        state.value = state.value.copy(listening = Listening(played = true))
        runner.set(SleepChoice.EndOfGame)
        state.value = state.value.copy(board = boardWith(game(OKLAHOMA_STATE_HOSTS, Phase.Post)))
        pass(50.seconds)

        runner.onPlayWhenReadyChanged(true, 0)
        pass(55.seconds)
        assertEquals(0, fake.pauses)
        pass(10.seconds)

        assertEquals(1, fake.pauses)
    }

    @Test
    fun `a radio stream started again well after the game is over plays on, and the timer goes`() = runTest {
        val runner = runner()
        listen("game", OKLAHOMA_STATE_HOSTS, runner)
        // Paused for long enough that the listener would be ten minutes behind.
        state.value = state.value.copy(listening = Listening(stalled = 10.minutes, played = true))
        runner.set(SleepChoice.EndOfGame)
        state.value = state.value.copy(board = boardWith(game(OKLAHOMA_STATE_HOSTS, Phase.Post)))
        pass(70.seconds)

        runner.onPlayWhenReadyChanged(true, 0)

        assertEquals(null, told.last())
        assertEquals(0, fake.pauses)
    }

    @Test
    fun `another crew of the game keeps its end, another game does not, and the same item set again keeps any`() = runTest {
        val runner = runner()
        listen("home call", OKLAHOMA_STATE_HOSTS, runner)
        runner.set(SleepChoice.EndOfGame)

        listen("home call", OKLAHOMA_STATE_HOSTS, runner)
        listen("away call", OKLAHOMA_HOSTS, runner)
        pass(1.seconds)
        assertEquals(1, told.size)
        listen("another game", TEXAS_HOSTS, runner)

        assertEquals(null, told.last())
    }

    @Test
    fun `another item ends the wait for an item's end`() = runTest {
        val runner = runner()
        listen("replay", game = null, runner)
        runner.set(SleepChoice.EndOfItem)

        listen("episode", game = null, runner)

        assertEquals(null, told.last())
        assertEquals(0, fake.pauses)
    }

    @Test
    fun `with Scores switched off nothing follows the game, and its end is off`() = runTest {
        val runner = runner()
        listen("game", OKLAHOMA_STATE_HOSTS, runner)
        runner.set(SleepChoice.EndOfGame)

        state.value = state.value.copy(choices = ListenerChoices(switches = Switches(scores = false, tipOffReminders = false)))
        pass(1.seconds)

        assertEquals(null, told.last())
    }

    private fun TestScope.runner(): SleepTimerRunner = SleepTimerRunner(fake.player, state, Clock { NOW }, backgroundScope, { event -> told += (event as CoreEvent.SleepTimerChanged).timer }, sinceBoot)

    /**
     * Loads [id], a live broadcast of [game] or else a replay, as a play intent does: its facts in the state first. The
     * board holds the two games, in play.
     */
    private fun listen(id: String, game: FeedKey?, runner: SleepTimerRunner) {
        val item = loaded(id, isLive = game != null).copy(feedKey = game)
        state.value = state.value.copy(picked = item.picked(), playing = NowPlaying(item), board = boardWith(game(OKLAHOMA_STATE_HOSTS), game(TEXAS_HOSTS)))
        fake.load(id, runner)
    }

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
