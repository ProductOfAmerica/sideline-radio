package app.sideline.radio.playback

import androidx.media3.common.C
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.picked
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

/** What the loaded item does while another app speaks: ExoPlayer pauses speech and turns music down. */
class UnderOtherVoicesTest {

    private val fake = FakePlayer()
    private val state = MutableStateFlow(CoreState(now = Instant.parse("2026-12-12T20:00:00Z")))
    private val voices = UnderOtherVoices(fake.player, state)

    @Test
    fun `a replay pauses under another voice, and a live broadcast is turned down`() {
        load("replay", isLive = false)
        assertEquals(C.AUDIO_CONTENT_TYPE_SPEECH, fake.audio.contentType)

        load("game", isLive = true)
        assertEquals(C.AUDIO_CONTENT_TYPE_MUSIC, fake.audio.contentType)
    }

    @Test
    fun `with a screen reader on, a replay is turned down too`() {
        voices.screenReader(on = true)
        load("replay", isLive = false)
        assertEquals(C.AUDIO_CONTENT_TYPE_MUSIC, fake.audio.contentType)
    }

    @Test
    fun `a screen reader turned on or off while a replay is loaded takes effect on it`() {
        load("replay", isLive = false)
        voices.screenReader(on = true)
        assertEquals(C.AUDIO_CONTENT_TYPE_MUSIC, fake.audio.contentType)

        voices.screenReader(on = false)
        assertEquals(C.AUDIO_CONTENT_TYPE_SPEECH, fake.audio.contentType)
    }

    @Test
    fun `attributes the player has already are not set again`() {
        load("replay", isLive = false)
        load("episode", isLive = false)
        voices.screenReader(on = false)
        assertEquals(1, fake.audioSets)
    }

    /** The play intent's facts are in the state before the player has the item. */
    private fun load(id: String, isLive: Boolean) {
        state.value = state.value.copy(picked = loaded(id, isLive = isLive).picked())
        fake.load(id, voices)
    }
}
