package app.sideline.radio.ui.components

import androidx.compose.ui.graphics.luminance
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.ui.player.contrastRatio
import app.sideline.radio.ui.theme.Sideline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WashTest {

    @Test
    fun `washColor falls back to field for null and preserves contrast on bright, green, and dark team colors`() {
        assertEquals(Sideline.colors.field, washColor(null))

        val colorsToCheck = listOf(
            0xFF01274C.toInt(), // Michigan navy
            0xFF880000.toInt(), // Oklahoma crimson
            0xFF00693E.toInt(), // Dartmouth green
            0xFFB54D00.toInt(), // Texas burnt orange
            0xFF3DA1ED.toInt(), // Sky blue
            0xFFF1B300.toInt(), // Athletic gold
            0xFFFFD200.toInt(), // Bright yellow
            0xFFFFFFFF.toInt(), // Pure white
        )
        for (hex in colorsToCheck) {
            val wash = washColor(ArgbColor(hex))
            val inkContrast = contrastRatio(first = Sideline.colors.ink, second = wash)
            val onAirContrast = contrastRatio(first = Sideline.colors.onAir, second = wash)
            assertTrue("white ink contrast >= 7:1 for ${Integer.toHexString(hex)} (got $inkContrast)", inkContrast >= 7f)
            assertTrue("onAir green contrast >= 4.5:1 for ${Integer.toHexString(hex)} (got $onAirContrast)", onAirContrast >= 4.5f)
        }
    }

    @Test
    fun `muted ink keeps 4_5 to 1 on the wash of every school the baseline captured, where secondary falls short on gold`() {
        // The school list's colors on 2026-12-12: Indiana, Milwaukee's gold, Iowa's yellow, Providence's black and
        // Omaha's near black; Akron gives none.
        val captured = listOf(0xFF990000, 0xFFFFBD00, 0xFFFFD200, 0xFF000000, 0xFF0A0A0A).map { it.toInt() } + null
        for (color in captured) {
            val muted = contrastRatio(first = Sideline.colors.mutedOnWash, second = washColor(color?.let(::ArgbColor)))
            assertTrue("muted ink contrast >= 4.5:1 for ${color?.let(Integer::toHexString)} (got $muted)", muted >= 4.5f)
        }
        val secondaryOnGold = contrastRatio(first = Sideline.colors.secondary, second = washColor(ArgbColor(0xFFFFBD00.toInt())))
        assertTrue("secondary on Milwaukee's wash (got $secondaryOnGold)", secondaryOnGold < 4.5f)
    }

    @Test
    fun `a black or near black school gets no wash, as a school with no color, rather than a top darker than the field`() {
        // Providence's black and Omaha's near black in the school list on 2026-12-12.
        assertEquals(Sideline.colors.field, washColor(ArgbColor(0xFF000000.toInt())))
        assertEquals(Sideline.colors.field, washColor(ArgbColor(0xFF0A0A0A.toInt())))
        // A grey a little lighter than the field still washes, lighter than the field.
        val grey = washColor(ArgbColor(0xFF1E1E1E.toInt()))
        assertTrue("wash of #1E1E1E (got $grey) lighter than the field", grey.luminance() > Sideline.colors.field.luminance())
    }
}
