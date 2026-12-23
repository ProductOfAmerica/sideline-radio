package app.sideline.radio.ui.drive

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveDuoTest {

    @Test
    fun `the two buttons stand side by side while each label fits its half`() {
        assertTrue(fitsBeside(labels = listOf(150, 150), width = 324, gap = 24))
        assertFalse(fitsBeside(labels = listOf(151, 100), width = 324, gap = 24))
    }
}
