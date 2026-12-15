package app.sideline.radio.ui.components

import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** A team logo, no longer clipped to its badge, is drawn small enough to stay inside the badge's ring. */
class InsideCircleTest {

    @Test
    fun `a logo's corners reach the circle of its box and no further, whatever its shape`() {
        val box = Size(55f, 55f)
        for (logo in listOf(Size(79f, 79f), Size(79f, 40f), Size(20f, 79f), Size(10f, 10f))) {
            assertEquals("$logo", 55f, drawn(logo, box).diagonal(), 0.01f)
        }
    }

    @Test
    fun `a wide logo is drawn wider than a square one, and a box's shorter side is its circle`() {
        val square = drawn(logo = Size(79f, 79f), box = Size(55f, 55f))
        val wide = drawn(logo = Size(79f, 40f), box = Size(55f, 55f))

        assertTrue(wide.width > square.width)
        assertEquals(55f, drawn(logo = Size(79f, 79f), box = Size(80f, 55f)).diagonal(), 0.01f)
    }

    private fun drawn(logo: Size, box: Size): Size {
        val scale = InsideCircle.computeScaleFactor(srcSize = logo, dstSize = box)
        assertEquals(scale.scaleX, scale.scaleY, 0f)
        return Size(logo.width * scale.scaleX, logo.height * scale.scaleY)
    }

    private fun Size.diagonal(): Float = hypot(width, height)
}
