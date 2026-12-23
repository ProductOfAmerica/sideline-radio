package app.sideline.radio.playback

import app.sideline.radio.data.Crest
import app.sideline.radio.data.Crests
import app.sideline.radio.data.api.ArgbColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What an artwork address stands for, and where a picture's teams stand. */
class ArtworkTest {

    private val logo = "https://example.com/a.png?w=1&n=Café"
    private val crests = Crests(home = Crest(logo, ArgbColor(0xFF00274C.toInt()), schoolId = 7), away = Crest("https://example.com/b.png"))

    @Test
    fun `an address reads back as what it was made of`() {
        for (artwork in listOf(Artwork.Image(logo), Artwork.Cover(CoverLayout.Card, crests, logo), Artwork.Cover(CoverLayout.Centered, Crests(Crest(logo)), address = null))) {
            assertEquals(artwork, decodedArtwork(artwork.encoded()))
        }
    }

    @Test
    fun `a cover this build cannot read is refused`() {
        assertNull(decodedArtwork("""cover:{"layout":"Sideways"}"""))
    }

    @Test
    fun `an item with teams has a picture of them, one without keeps its own image`() {
        assertEquals(Artwork.Cover(CoverLayout.Card, crests, logo), artworkOf(logo, crests, CoverLayout.Card))
        assertEquals(Artwork.Image(logo), artworkOf(logo, crests = null, CoverLayout.Card))
        assertNull(artworkOf(address = null, crests = null, CoverLayout.Card))
    }

    @Test
    fun `on a car's screen the pair is centered, whatever the phone's card takes`() {
        assertEquals(CoverLayout.Centered, cardLayout(inCar = true, phone = CoverLayout.Card))
        assertEquals(CoverLayout.Card, cardLayout(inCar = false, phone = CoverLayout.Card))
        assertEquals(CoverLayout.Centered, cardLayout(inCar = false, phone = CoverLayout.Centered))
    }

    @Test
    fun `an image is missing only when its server says so`() {
        for (code in listOf(403, 404, 410)) assertTrue("$code", meansNoImage(code))
        for (code in listOf(200, 400, 408, 429, 500, 503)) assertFalse("$code", meansNoImage(code))
    }

    @Test
    fun `only a Samsung's media card takes the pair small at the right`() {
        assertEquals(CoverLayout.Card, layoutOn("samsung"))
        assertEquals(CoverLayout.Card, layoutOn("Samsung"))
        assertEquals(CoverLayout.Centered, layoutOn("Google"))
        assertEquals(CoverLayout.Centered, layoutOn(manufacturer = null))
    }

    @Test
    fun `every disc is inside the square`() {
        val places = CoverLayout.entries.flatMap { layout -> discPlaces(layout, pair = true) + discPlaces(layout, pair = false) }

        assertEquals(CoverLayout.entries.size * 3, places.size)
        assertTrue("$places", places.all { it.centerX - it.diameter / 2 >= 0 && it.centerX + it.diameter / 2 <= 1 })
    }

    @Test
    fun `the away disc lies over the home disc from its right`() {
        for (layout in CoverLayout.entries) {
            val (home, away) = discPlaces(layout, pair = true)

            assertTrue("$layout", home.centerX < away.centerX && away.centerX - home.centerX < home.diameter)
        }
    }

    @Test
    fun `a team's color is its own, else its school's in the school list`() {
        val own = ArgbColor(0xFF111111.toInt())
        val listed = ArgbColor(0xFF222222.toInt())
        val teams = listOf(Crest(null, own, schoolId = 1), Crest(null, schoolId = 1), Crest(null, schoolId = 2), Crest(null))

        assertEquals(listOf(own, listed, null, null), crestColors(teams, mapOf(1 to listed)))
    }

    @Test
    fun `a logo is sampled down only while it stays as large as wanted`() {
        assertEquals(1, sampleFor(pixels = 500, wanted = 512))
        assertEquals(1, sampleFor(pixels = 1000, wanted = 512))
        assertEquals(2, sampleFor(pixels = 1024, wanted = 512))
        assertEquals(4, sampleFor(pixels = 2100, wanted = 512))
    }
}
