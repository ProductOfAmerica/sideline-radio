package app.sideline.radio.ui.components

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the size of the window decides. */
class WideWindowTest {

    @Test
    fun `a window is wide from 600 dp and short under 480`() {
        assertFalse(isWide(DpSize(width = 599.dp, height = 900.dp)))
        assertTrue(isWide(DpSize(width = 600.dp, height = 900.dp)))
        assertTrue(isShort(DpSize(width = 832.dp, height = 384.dp)))
        assertFalse(isShort(DpSize(width = 800.dp, height = 1280.dp)))
    }

    @Test
    fun `rows stand in as many columns as fit, one to three`() {
        // A phone upright, and the narrowest wide window past its rail.
        assertEquals(1, columnsFor(360.dp))
        assertEquals(1, columnsFor(515.dp))
        // A phone sideways, past its camera, its buttons and the rail.
        assertEquals(2, columnsFor(664.dp))
        // A tablet upright and sideways.
        assertEquals(2, columnsFor(715.dp))
        assertEquals(3, columnsFor(1195.dp))
        assertEquals(3, columnsFor(2000.dp))
        assertEquals(1, columnsFor(0.dp))
    }
}
