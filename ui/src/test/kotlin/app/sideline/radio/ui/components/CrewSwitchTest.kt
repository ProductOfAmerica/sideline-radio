package app.sideline.radio.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrewSwitchTest {

    @Test
    fun `crews stand side by side while each name's longest word fits its share, else one over another`() {
        assertTrue(segmentsFit(words = listOf(150, 160), width = 320))
        assertFalse(segmentsFit(words = listOf(100, 161), width = 320))
        assertFalse(segmentsFit(words = listOf(100, 110, 90), width = 320))
    }
}
