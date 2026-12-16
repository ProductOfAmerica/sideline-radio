package app.sideline.radio.ui.player

import androidx.compose.ui.graphics.Color
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.parseHexColor
import app.sideline.radio.data.playableAt
import app.sideline.radio.data.rowAt
import app.sideline.radio.data.toPlayable
import app.sideline.radio.data.toPodcastEpisode
import app.sideline.radio.data.toPodcastShow
import app.sideline.radio.ui.theme.Sideline
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

class MiniPlayerColorsTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `parseHexColor parses 6-digit, 3-digit and 8-digit hex strings and rejects invalid ones`() {
        assertEquals(ArgbColor(0xFF01274C.toInt()), parseHexColor("#01274c"))
        assertEquals(ArgbColor(0xFFB54D00.toInt()), parseHexColor(" #b54d00 "))
        assertEquals(ArgbColor(0xFFFFD200.toInt()), parseHexColor("FFD200"))
        assertEquals(ArgbColor(0xFFFF8800.toInt()), parseHexColor("#f80"))
        assertEquals(ArgbColor(0x80123456.toInt()), parseHexColor("#80123456"))
        assertNull(parseHexColor(null))
        assertNull(parseHexColor(""))
        assertNull(parseHexColor("#"))
        assertNull(parseHexColor("#12345"))
        assertNull(parseHexColor("not-a-color"))
    }

    @Test
    fun `a 3-digit colour is each digit twice, and one with a sign is unreadable`() {
        assertEquals(ArgbColor(0xFFAABBCC.toInt()), parseHexColor("#abc"))
        assertEquals(ArgbColor(0xFF001122.toInt()), parseHexColor("012"))
        // A sign is no hex digit, though Kotlin's number parsing takes one ahead of the digits.
        assertNull(parseHexColor("#+12"))
        assertNull(parseHexColor("#-12"))
    }

    @Test
    fun `miniPlayerPalette falls back to the default dark panel when no team color is known`() {
        val palette = miniPlayerPalette(null)
        assertEquals(Sideline.colors.panel, palette.background)
        assertEquals(Sideline.colors.ink, palette.ink)
        assertEquals(Sideline.colors.secondary, palette.secondary)
        assertEquals(Sideline.colors.onAir, palette.onAir)
        assertEquals(Sideline.colors.inner, palette.button)
        assertEquals(Color.Transparent, palette.artworkBacking)
    }

    @Test
    fun `miniPlayerPalette keeps white ink and green on-air on dark non-clashing team colors`() {
        val michigan = miniPlayerPalette(ArgbColor(0xFF01274C.toInt()))
        assertEquals(Color(0xFF01274C), michigan.background)
        assertEquals(Sideline.colors.ink, michigan.ink)
        assertEquals(Sideline.colors.onAir, michigan.onAir)
        assertTrue(contrastRatio(first = michigan.ink, second = michigan.background) >= 4.5f)
    }

    @Test
    fun `miniPlayerPalette falls back to crisp ink for on-air when green lacks contrast`() {
        // Texas burnt orange and Dartmouth green: white ink stays legible, green would clash.
        for (color in listOf(0xFFB54D00.toInt(), 0xFF00693E.toInt(), 0xFFCC0000.toInt())) {
            val palette = miniPlayerPalette(ArgbColor(color))
            assertEquals(Sideline.colors.ink, palette.ink)
            assertEquals(Sideline.colors.ink, palette.onAir)
            assertTrue(contrastRatio(first = palette.ink, second = palette.background) >= 4.5f)
        }
    }

    @Test
    fun `miniPlayerPalette flips to dark ink on bright yellow and light blue team colors`() {
        for (color in listOf(0xFFFFD200.toInt(), 0xFF3DA1ED.toInt())) {
            val palette = miniPlayerPalette(ArgbColor(color))
            assertEquals(Sideline.colors.onButton, palette.ink)
            assertEquals(Sideline.colors.onButton, palette.onAir)
            assertTrue(contrastRatio(first = palette.ink, second = palette.background) >= 4.5f)
        }
    }

    @Test
    fun `broadcast and crew playables carry their respective school colors`() {
        val items = json.decodeFromString<List<ContentItem>>(fixture("content-live-linked.json"))
        val now = Instant.parse("2026-12-05T19:05:00Z")
        val row = items.first { it.contentUid == "oklahoma:allaccess-Live-2617" }.rowAt(now)

        assertEquals(ArgbColor(0xFF880000.toInt()), row.toPlayable()?.color)
        val michiganCrew = row.crews.first { it.school?.name == "Michigan" }
        assertEquals(ArgbColor(0xFF01274C.toInt()), row.playableAt(michiganCrew, now)?.color)
    }

    @Test
    fun `podcast playables carry their school color`() {
        val showItem = json.decodeFromString<ContentItem>(fixture("content-item-podcast.json"))
        val episodes = json.decodeFromString<List<ContentItem>>(fixture("episodes-latest.json"))
        val show = showItem.toPodcastShow()
        val episode = episodes.first().toPodcastEpisode()

        assertEquals(ArgbColor(0xFFB54D00.toInt()), show.color)
        assertEquals(ArgbColor(0xFF01274C.toInt()), episode.color)
        assertEquals(ArgbColor(0xFF01274C.toInt()), episode.toPlayable(show)?.color)
    }

    private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResourceAsStream(name)) { "missing fixture $name" }
        .bufferedReader()
        .use { it.readText() }
}
