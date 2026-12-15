package app.sideline.radio.playback

import app.sideline.radio.playback.ControllerLink.Lost
import app.sideline.radio.playback.ControllerLink.Open
import app.sideline.radio.playback.ControllerLink.Released
import app.sideline.radio.playback.LinkEvent.Command
import app.sideline.radio.playback.LinkEvent.Connect
import app.sideline.radio.playback.LinkEvent.Disconnected
import app.sideline.radio.playback.LinkEvent.Release
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerLinkTest {

    @Test
    fun `starting the activity opens the link`() {
        assertEquals(Open, Released.after(Connect))
    }

    @Test
    fun `a command while the activity is stopped is dropped and opens nothing`() {
        assertEquals(Released, Released.after(Command))
    }

    @Test
    fun `the disconnect that follows our own release changes nothing`() {
        assertEquals(Released, Released.after(Disconnected))
    }

    @Test
    fun `releasing twice changes nothing`() {
        assertEquals(Released, Released.after(Release))
    }

    @Test
    fun `an open link stays open for a second connect and for commands`() {
        assertEquals(Open, Open.after(Connect))
        assertEquals(Open, Open.after(Command))
    }

    @Test
    fun `stopping the activity releases an open link`() {
        assertEquals(Released, Open.after(Release))
    }

    @Test
    fun `the service going away leaves the link lost`() {
        assertEquals(Lost, Open.after(Disconnected))
    }

    @Test
    fun `a command or a restart reopens a lost link`() {
        assertEquals(Open, Lost.after(Command))
        assertEquals(Open, Lost.after(Connect))
    }

    @Test
    fun `stopping the activity releases a lost link`() {
        assertEquals(Released, Lost.after(Release))
    }

    @Test
    fun `a disconnect with no controller is rejected, naming the state and the event`() {
        val error = assertThrows(IllegalStateException::class.java) { Lost.after(Disconnected) }
        assertTrue(error.message, error.message!!.contains("Disconnected") && error.message!!.contains("Lost"))
    }
}
