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
    fun `an image is missing only when its server says so`() {
        for (code in listOf(403, 404, 410)) assertTrue("$code", meansNoImage(code))
        for (code in listOf(200, 400, 408, 429, 500, 503)) assertFalse("$code", meansNoImage(code))
    }

    @Test
    fun `a card's discs keep clear of the band One UI's notification shows`() {
        val band = 0.5f - 430f / 1040f / 2..0.5f + 430f / 1040f / 2
        for (place in discPlaces(CoverLayout.Card, pair = true) + discPlaces(CoverLayout.Card, pair = false)) {
            val top = place.centerY - place.diameter / 2
            val bottom = place.centerY + place.diameter / 2
            assertTrue("$place", bottom < band.start || top > band.endInclusive)
        }
    }

    @Test
    fun `every disc is inside the square`() {
        val places = CoverLayout.entries.flatMap { layout -> discPlaces(layout, pair = true) + discPlaces(layout, pair = false) }

        assertEquals(CoverLayout.entries.size * 3, places.size)
        assertTrue("$places", places.all { it.centerX - it.diameter / 2 >= 0 && it.centerX + it.diameter / 2 <= 1 })
    }

    @Test
    fun `the away disc lies over the home disc from its right`() {
        for (layout in listOf(CoverLayout.Centered, CoverLayout.Icon)) {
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
