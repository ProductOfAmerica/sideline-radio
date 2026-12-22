package app.sideline.radio.playback

import app.sideline.radio.core.SleepChoice
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.Listening
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class SleepRulesTest {

    private val now = Instant.parse("2026-12-12T21:00:00Z")

    @Test
    fun `the volume is full until 20 s are left, then falls as the square of what is left of them`() {
        val volumes = listOf(10.minutes, 20.seconds, 10.seconds, 5.seconds, Duration.ZERO, (-3).seconds).map(::fadeVolume)

        assertEquals(listOf(1f, 1f, 0.25f, 0.0625f, 0f, 0f), volumes)
    }

    @Test
    fun `behind live in a window is how far the playhead trails where the player joins it`() {
        val window = Listening(window = true, stalled = 5.minutes)

        assertEquals(10.minutes, behindLive(window, position = 50.minutes, defaultPosition = 60.minutes, now = now))
        assertEquals(Duration.ZERO, behindLive(window, position = 61.minutes, defaultPosition = 60.minutes, now = now))
        assertEquals("unknown", Duration.ZERO, behindLive(window, position = 50.minutes, defaultPosition = null, now = now))
    }

    @Test
    fun `behind live on a radio stream is what it holds unplayed, the stall under way included`() {
        val playing = Listening(played = true, stalled = 2.minutes)
        val paused = playing.copy(notPlayingSince = now - 30.seconds)

        assertEquals(2.minutes, behindLive(playing, position = 9.minutes, defaultPosition = Duration.ZERO, now = now))
        assertEquals(2.minutes + 30.seconds, behindLive(paused, position = 9.minutes, defaultPosition = null, now = now))
        // Still connecting: a stream sends what is live once it answers.
        assertEquals(Duration.ZERO, behindLive(Listening(notPlayingSince = now - 30.seconds), position = Duration.ZERO, defaultPosition = null, now = now))
    }

    @Test
    fun `the measured lag of the ear stands for both kinds of stream once it is known`() {
        val window = Listening(window = true, earLag = 14.seconds)
        val radio = Listening(played = true, stalled = 2.minutes, earLag = 8.seconds)

        assertEquals(14.seconds, behindLive(window, position = 50.minutes, defaultPosition = 60.minutes, now = now))
        assertEquals(8.seconds, behindLive(radio, position = 9.minutes, defaultPosition = null, now = now))
    }

    @Test
    fun `a choice applies only to what has its end`() {
        val length = SleepChoice.After(5.minutes)

        assertTrue(applies(length, isLive = true, ended = true, game = null))
        assertTrue(applies(SleepChoice.EndOfItem, isLive = false, ended = false, game = null))
        assertFalse(applies(SleepChoice.EndOfItem, isLive = true, ended = false, game = null))
        assertFalse(applies(SleepChoice.EndOfItem, isLive = false, ended = true, game = null))
        assertTrue(applies(SleepChoice.EndOfGame, isLive = true, ended = false, game = OKLAHOMA_STATE_HOSTS))
        assertFalse(applies(SleepChoice.EndOfGame, isLive = true, ended = false, game = null))
    }

    @Test
    fun `the end of a game stays with another crew of it, which names the teams the other way round`() {
        val board = boardWith(game(OKLAHOMA_STATE_HOSTS), game(TEXAS_HOSTS))

        fun kept(next: FeedKey?) = keepsAcross(SleepChoice.EndOfGame, board, waited = OKLAHOMA_STATE_HOSTS, next = next)

        assertTrue(kept(OKLAHOMA_STATE_HOSTS))
        assertTrue(kept(OKLAHOMA_HOSTS))
        assertFalse(kept(TEXAS_HOSTS))
        assertFalse(kept(null))
        assertFalse("neither on the board", keepsAcross(SleepChoice.EndOfGame, boardWith(), waited = OKLAHOMA_STATE_HOSTS, next = OKLAHOMA_HOSTS))
        assertTrue(keepsAcross(SleepChoice.After(5.minutes), board, waited = null, next = null))
        assertFalse(keepsAcross(SleepChoice.EndOfItem, board, waited = null, next = null))
    }
}
