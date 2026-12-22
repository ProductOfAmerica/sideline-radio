package app.sideline.radio.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration

class LateAudioTest {
    @Test
    fun `a station on a server that runs late is late, whichever of its hosts serves it`() {
        val late = lateAudio("img.leanstream.co")
        assertTrue("late by $late", late > Duration.ZERO)
        assertEquals(late, lateAudio("leanstream.co"))
    }

    @Test
    fun `any other is taken to be on time`() {
        assertEquals(Duration.ZERO, lateAudio("ice25.securenetsystems.net"))
        assertEquals(Duration.ZERO, lateAudio("notleanstream.co"))
        assertEquals(Duration.ZERO, lateAudio(null))
    }
}
