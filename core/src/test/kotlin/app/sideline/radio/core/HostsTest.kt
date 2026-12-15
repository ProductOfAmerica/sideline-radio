package app.sideline.radio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the image pipeline is told by the hosts attached: whether an old kept file may be fetched again. */
class HostsTest {

    @Test
    fun `old files are fetched again only while a screen is attached`() {
        assertFalse("nothing attached, as at process start", Hosts().remakesOldFiles)
        assertTrue(Hosts().attach(Host.Screen).remakesOldFiles)
        assertTrue("a screen beside the media service", Hosts().attach(Host.Playback).attach(Host.Screen).remakesOldFiles)
    }

    @Test
    fun `a process run for the media service, the game-time service or the daily job alone fetches no old file again`() {
        val alone = listOf(Host.Playback, Host.GameTime, Host.DailyJob).associateWith { host -> Hosts().attach(host).remakesOldFiles }

        assertEquals(mapOf(Host.Playback to false, Host.GameTime to false, Host.DailyJob to false), alone)
    }

    @Test
    fun `a screen counts until each that attached has detached`() {
        val two = Hosts().attach(Host.Screen).attach(Host.Screen)

        assertTrue("one of two stopped", two.detach(Host.Screen).remakesOldFiles)
        assertFalse("both stopped", two.detach(Host.Screen).detach(Host.Screen).remakesOldFiles)
    }
}
