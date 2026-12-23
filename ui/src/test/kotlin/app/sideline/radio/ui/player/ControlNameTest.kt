package app.sideline.radio.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class ControlNameTest {

    @Test
    fun `the mini player's button says what it plays or pauses`() {
        assertEquals("Pause Michigan v Louisville", controlName(MainAction.Pause, "Michigan v Louisville"))
        assertEquals("Play Michigan v Louisville", controlName(MainAction.Play, "Michigan v Louisville"))
        assertEquals("Try again: Michigan v Louisville", controlName(MainAction.Retry, "Michigan v Louisville"))
        assertEquals("Pause", controlName(MainAction.Pause, title = null))
    }
}
