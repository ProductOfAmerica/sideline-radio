package app.sideline.radio.playback

import app.sideline.radio.core.CoreState
import app.sideline.radio.core.picked
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

/** The speed the loaded item plays at: the chosen one on demand, 1x live. */
class PlaybackSpeedTest {

    private val fake = FakePlayer()
    private val state = MutableStateFlow(CoreState(now = Instant.parse("2026-12-12T20:00:00Z")))
    private val speed = PlaybackSpeed(fake.player, state)

    @Test
    fun `a replay plays at the chosen speed, a live broadcast after it at 1x, and the next replay at the chosen one again`() {
        speed.choose(1.5f)
        load("replay", isLive = false)
        assertEquals(1.5f, fake.speed)

        load("game", isLive = true)
        assertEquals(1f, fake.speed)

        load("episode", isLive = false)
        assertEquals(1.5f, fake.speed)
    }

    @Test
    fun `a choice made while a replay is loaded takes effect on it, and none on a live broadcast`() {
        load("replay", isLive = false)
        speed.choose(2f)
        assertEquals(2f, fake.speed)

        load("game", isLive = true)
        speed.choose(1.25f)
        assertEquals(1f, fake.speed)
    }

    /** The play intent's facts are in the state before the player has the item. */
    private fun load(id: String, isLive: Boolean) {
        state.value = state.value.copy(picked = loaded(id, isLive = isLive).picked())
        fake.load(id, speed)
    }
}
