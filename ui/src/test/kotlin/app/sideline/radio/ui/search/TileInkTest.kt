package app.sideline.radio.ui.search

import androidx.compose.ui.graphics.Color
import app.sideline.radio.ui.player.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ink of a directory tile, over the schools' own colors. */
class TileInkTest {

    // The primary background of each of the 205 sources the school list held on 2026-12-12 (174 distinct; 6 give none).
    private val captured = (
        "000000 00205B 002144 002263 002855 002A5C 002E62 002F86 003087 003366 0033A0 0033A1 003594 003767 " +
            "003D7D 003DA5 004477 004488 004B8D 005035 0051BA 00539F 005710 00583D 005BAC 005BBB 0064B1 006747 " +
            "006938 00693E 006F71 007680 007940 008752 009A44 00AF43 011C3C 011E41 01265A 01274C 03244D 041E42 " +
            "07294D 081F57 091F40 09347A 0A0A0A 0A2240 0A254E 0A2F87 0B2240 0B2451 0C2340 0F1D41 0F2439 112E51 " +
            "13294B 134B8E 143460 154734 182B49 1D5733 1E4D2B 21304E 224E92 271B4F 2C2A29 2D68C4 320B57 33006F " +
            "330072 3B1D81 3DA1ED 441166 46231E 492F24 492F91 4B116F 4B2682 4C0027 4C1F24 4C2481 4CA94F 4D1979 " +
            "4F2682 500000 510C76 522398 552500 582899 582C83 59118E 5D1725 5E0009 5E001D 612233 640031 653819 " +
            "660000 69B3E7 73000A 73253E 76232F 782F40 82C120 862833 87733B 880000 881C1C 8E152B 8F0000 900028 " +
            "907051 990000 9D2235 9E2A2F A00000 A10209 A50000 A60C31 A71930 B01E24 B0D7FF B54D00 B61E2E B7142E " +
            "BA0C2F BB0000 C20430 C41230 C41E3A C80000 C9001F CC0000 CC092F CD2028 CE0E2D CE0F3D CE1126 CE181E " +
            "CEB888 CF0000 CF102D CFB87C D01732 D0202E D1152E D1BA93 D21533 D44500 D61F27 DC4405 E00122 E13A3E " +
            "E5182D E51A38 EA002A EBA91B ECAA00 F1B300 FB471F FDB913 FDBB30 FE5C00 FF5F05 FF6000 FF8200 FFAB00 " +
            "FFB300 FFBD00 FFC629 FFC82E FFD200 FFFFFF"
        ).split(' ').map { Color(0xFF000000L or it.toLong(16)) }

    @Test
    fun `the ink holds 4_5 to 1 on every color the school list held`() {
        assertEquals(174, captured.size)
        for (fill in captured) {
            val contrast = contrastRatio(first = tileInk(fill), second = fill)
            assertTrue("ink on ${fill.value.toString(16)} (got $contrast)", contrast >= 4.5f)
        }
    }

    @Test
    fun `it is the one of white and black with more contrast`() {
        for (fill in captured) {
            val other = if (tileInk(fill) == Color.White) Color.Black else Color.White
            assertTrue(contrastRatio(first = tileInk(fill), second = fill) >= contrastRatio(first = other, second = fill))
        }
    }

    @Test
    fun `white, gold and black tiles get the ink that reads on them`() {
        assertEquals(Color.Black, tileInk(Color(0xFFFFFFFF)))
        // Iowa's yellow and Milwaukee's gold.
        assertEquals(Color.Black, tileInk(Color(0xFFFFD200)))
        assertEquals(Color.Black, tileInk(Color(0xFFFFBD00)))
        // Providence's black and Omaha's near black.
        assertEquals(Color.White, tileInk(Color(0xFF000000)))
        assertEquals(Color.White, tileInk(Color(0xFF0A0A0A)))
        assertEquals(Color.White, tileInk(Color(0xFF990000)))
    }
}
