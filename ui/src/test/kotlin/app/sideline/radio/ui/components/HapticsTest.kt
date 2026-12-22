package app.sideline.radio.ui.components

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import app.sideline.radio.ui.player.MainAction
import app.sideline.radio.ui.player.haptic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HapticsTest {

    @Test
    fun `a star and a play or pause are felt as a toggle turned on or off`() {
        assertEquals(HapticFeedbackType.ToggleOn, toggleHaptic(turnsOn = true))
        assertEquals(HapticFeedbackType.ToggleOff, toggleHaptic(turnsOn = false))
    }

    @Test
    fun `the main button is felt as what it does, and trying again as nothing`() {
        assertEquals(HapticFeedbackType.ToggleOn, MainAction.Play.haptic())
        assertEquals(HapticFeedbackType.ToggleOff, MainAction.Pause.haptic())
        assertNull(MainAction.Retry.haptic())
    }

    @Test
    fun `a listen control is felt as playback starting or pausing, not as the player opening or a game not open yet`() {
        assertEquals(HapticFeedbackType.ToggleOff, listenHaptic(playing = true, loaded = true))
        assertEquals(HapticFeedbackType.ToggleOn, listenHaptic(playing = false, loaded = false))
        assertNull(listenHaptic(playing = false, loaded = true))
        assertNull(listenHaptic(playing = false, loaded = false, playable = false))
    }

    @Test
    fun `a row is felt when its tap plays, not when it opens the player or a sheet`() {
        assertEquals(HapticFeedbackType.ToggleOn, tapHaptic(RowTap.Play))
        for (tap in listOf(RowTap.OpenPlayer, RowTap.GameDetails, RowTap.ShowDetails, null)) assertNull("$tap", tapHaptic(tap))
    }

    @Test
    fun `choosing a crew on the player is felt, but not the one already loaded`() {
        assertEquals(HapticFeedbackType.ToggleOn, crewHaptic("theirs", loaded = "mine"))
        assertNull(crewHaptic("mine", loaded = "mine"))
    }
}
