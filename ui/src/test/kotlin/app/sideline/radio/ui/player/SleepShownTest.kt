package app.sideline.radio.ui.player

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.SleepChoice
import app.sideline.radio.core.SleepTimer
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.ReplayTeam
import app.sideline.radio.rules.Playable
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
        assertEquals("Stops in 29 minutes", sleepLine(timer, left = 29.minutes, item = null))
        assertNull(sleepLine(timer = null, left = null, item = null))
    }

    @Test
    fun `the end of an item counts what is left of it at the speed it plays`() {
        assertEquals(20.minutes, itemLeft(position = 30.minutes, duration = 1.hours, speed = 1.5f))
        assertEquals(Duration.ZERO, itemLeft(position = 61.minutes, duration = 1.hours, speed = 1f))

        val timer = SleepTimer(SleepChoice.EndOfItem, endsAt = null)
        assertEquals(SleepShown(label = "20m", description = "Sleep timer, stops at the end of this"), sleepShown(timer, left = 20.minutes))
        assertEquals("End", sleepShown(timer, left = null).label)
    }

    @Test
    fun `the end of a game is given no time`() {
        val timer = SleepTimer(SleepChoice.EndOfGame, endsAt = null)

        assertEquals(SleepShown(label = "Game", description = "Sleep timer, stops at the end of the game"), sleepShown(timer, left = 3.minutes))
        assertEquals("Stops at the end of the game", sleepLine(timer, left = 3.minutes, item = null))
    }

    @Test
    fun `the sheet offers the end of a replay or an episode by name, and of a live game while it can be waited for`() {
        val replay = ListenedItem.Replay(home = ReplayTeam(name = "Oklahoma State", logoUrl = null), away = null, title = "Oklahoma State", sport = null)
        val onDemand = NowPlaying(item(isLive = false))
        val live = NowPlaying(item(isLive = true))

        assertEquals("End of replay", sleepLabel(SleepChoice.EndOfItem, replay))
        assertEquals("End of episode", sleepLabel(SleepChoice.EndOfItem, item = null))
        assertEquals("Stops at the end of the replay", sleepLine(SleepTimer(SleepChoice.EndOfItem, endsAt = null), left = null, item = replay))
        assertEquals(SleepChoice.EndOfItem, endChoice(onDemand, gameToWait = false, running = null))
        // Played to its end, there is no end left to wait for, and the timer would not take the choice.
        assertNull(endChoice(onDemand.copy(status = NowPlaying.Status.Ended), gameToWait = false, running = null))
        assertEquals(SleepChoice.EndOfGame, endChoice(live, gameToWait = true, running = null))
        // Over by the feed, and still waited for by the timer that runs.
        assertEquals(SleepChoice.EndOfGame, endChoice(live, gameToWait = false, running = SleepChoice.EndOfGame))
        assertNull(endChoice(live, gameToWait = false, running = null))
        assertNull(endChoice(NowPlaying(), gameToWait = false, running = null))
    }

    @Test
    fun `the sheet's choices are Off and the lengths in minutes, the last as an hour`() {
        val written = (listOf(null) + SLEEP_LENGTHS.map(SleepChoice::After)).map { sleepLabel(it, item = null) }

        assertEquals(listOf("Off", "5 min", "10 min", "15 min", "30 min", "45 min", "1 hour"), written)
    }

    private fun item(isLive: Boolean): Playable = Playable(id = "item", streamUrl = "https://example.com/item", title = null, subtitle = null, artworkUrl = null, isLive = isLive, description = null)
}
