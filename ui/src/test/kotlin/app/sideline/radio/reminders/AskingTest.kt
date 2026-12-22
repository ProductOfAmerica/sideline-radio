package app.sideline.radio.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AskingTest {

    @Test
    fun `a tap goes on where notifications show, asks where Android has not granted them, and else says they are off`() {
        assertEquals(AskingStep.GoOn, askingTapped(shown = true, permissionMissing = false))
        assertEquals(AskingStep.Ask, askingTapped(shown = false, permissionMissing = true))
        // Allowed, but switched off in Android's settings: said, and its page is not opened by itself.
        assertEquals(AskingStep.SayOff, askingTapped(shown = false, permissionMissing = false))
    }

    @Test
    fun `a refusal says they are off, and a dialog backed out of or taken down says nothing`() {
        assertEquals(AskingStep.GoOn, askingAnswered(granted = true, shown = true))
        assertEquals(AskingStep.SayOff, askingAnswered(granted = false, shown = false))
        assertEquals(AskingStep.SayOff, askingAnswered(granted = true, shown = false))
        assertEquals(AskingStep.Nothing, askingAnswered(granted = null, shown = false))
    }

    @Test
    fun `back from Android's settings, it goes on only once allowed and for what is still on screen`() {
        assertTrue(goesOnAfterSettings(awaited = "game", onScreen = "game", shown = true))
        assertFalse(goesOnAfterSettings(awaited = "game", onScreen = "game", shown = false))
        assertFalse(goesOnAfterSettings(awaited = "game", onScreen = "another", shown = true))
        // Nothing was waited for, as after a first way back without allowing them.
        assertFalse(goesOnAfterSettings(awaited = null, onScreen = null, shown = true))
    }
}
